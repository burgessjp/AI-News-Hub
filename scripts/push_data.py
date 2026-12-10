#!/usr/bin/env python3
"""
把抓取产物推送到 gitcode 数据仓库(需求 b)。

把原本写在 .github/workflows/fetch-data.yml 里的 inline shell
(clone / cp / commit / push)固化成独立脚本,使「抓数据」与「推仓库」彻底解耦:

  - fetch_data.py 只负责抓 + 落盘到 out/
  - push_data.py  只负责把 out/ 提交到 gitcode 的 news-hub-data 分支
  - pipeline.sh   串起两者,并在执行前统一检测 4 个环境变量

执行前必须设置环境变量 GITCODE_TOKEN(需求 b-i),缺失直接退出码 2。

用法:
  # 单独推(产物已在 out/)
  python3 scripts/push_data.py --data-dir out

  # 自定义仓库 / 分支
  python3 scripts/push_data.py --data-dir out \\
      --repo-url https://gitcode.com/peng1818/AI-News-Hub-Data.git \\
      --branch news-hub-data
"""

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import time
from datetime import datetime

# 北京时间(UTC+8):提交信息里的时间戳与文件名一致(统一从 common 引入)
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import BEIJING_TZ as CST, SOURCE_KEYS

import ai_client
import today_bundle
import trend_keywords
import weekly_digest

_DATE_DIR_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_BATCH_FILE_RE = re.compile(r"^\d{2}-\d{2}-data\.json$")
_DAILY_PRUNE_DIRS = (*SOURCE_KEYS, "overview", "trends", "daily")
# 已下线/停产的遗留目录(存在即清理,幂等无副作用)
LEGACY_DIRS = ("linuxdo", "audio")

ENV_GITCODE_TOKEN = "GITCODE_TOKEN"

DEFAULT_REPO_URL = "https://gitcode.com/peng1818/AI-News-Hub-Data.git"
DEFAULT_BRANCH = "news-hub-data"

# push 重试次数与退避(对齐 fetch/summary 链路的 3 次重试)。
# push 是全链路最后一步,瞬时网络抖动 / 非快进会废掉整轮(下一轮要等次日 22:00),
# 故与抓取/AI 同等对待:失败重试,push 类失败时重 clone 规避脏本地状态。
PUSH_MAX_ATTEMPTS = 3


def run(cmd, cwd=None, check=True):
    """跑一条命令,失败抛 CalledProcessError(check=True 时)。

    打印命令前先脱敏:git clone/push 的 URL 可能含注入的 token
    (https://x-access-token:<token>@...),原样打印会泄露 secret。
    用 _redact 把 token 段替换成 *** 再输出。
    """
    safe = [_redact(arg) for arg in cmd]
    print(f"$ {' '.join(safe)}")
    return subprocess.run(cmd, cwd=cwd, check=check, capture_output=True, text=True)


def _redact(arg):
    """把字符串里 https://<user>:<token>@host 的 <token> 段替换成 ***。
    非 URL 原样返回。"""
    if "://" in arg and "@" in arg:
        # scheme://userinfo@rest → scheme://userinfo:***@rest
        at = arg.index("@")
        scheme_end = arg.index("://") + 3
        userinfo = arg[scheme_end:at]
        if ":" in userinfo:
            user = userinfo.split(":", 1)[0]
            return arg[:scheme_end] + user + ":***@" + arg[at + 1:]
    return arg


def clone_repo(repo_dir, repo_url, branch):
    """仅浅克隆目标分支到 repo_dir(供 pipeline.sh 前置克隆,失败按同样退避重试)。"""
    token = os.environ.get(ENV_GITCODE_TOKEN)
    if not token:
        print(f"[FATAL] 缺少环境变量 {ENV_GITCODE_TOKEN},无法克隆。"
              f"请先 export {ENV_GITCODE_TOKEN}=<gitcode 个人访问令牌>", file=sys.stderr)
        return 2
    authed_url = _inject_token(repo_url, token)
    last_err = None
    for attempt in range(1, PUSH_MAX_ATTEMPTS + 1):
        try:
            if os.path.isdir(repo_dir):
                shutil.rmtree(repo_dir)
            run(["git", "clone", "--depth", "1", "--branch", branch, authed_url, repo_dir])
            return 0
        except subprocess.CalledProcessError as e:
            last_err = e
            if attempt < PUSH_MAX_ATTEMPTS:
                wait = 2 ** attempt
                print(f"[CLONE] 第 {attempt}/{PUSH_MAX_ATTEMPTS} 次失败,{wait}s 后重试:\n{e.stderr}",
                      file=sys.stderr)
                time.sleep(wait)
    print(f"[FATAL] 克隆 {PUSH_MAX_ATTEMPTS} 次全败:{last_err.stderr if last_err else last_err}",
          file=sys.stderr)
    return 4


def push(data_dir, repo_url, branch, dry_run=False, reuse_repo=False):
    """克隆目标分支(或复用已有 checkout) → 覆盖产物 → 提交 → 推送。无改动时跳过。push 失败重试。"""
    token = os.environ.get(ENV_GITCODE_TOKEN)
    if not token:
        print(f"[FATAL] 缺少环境变量 {ENV_GITCODE_TOKEN},无法推送。"
              f"请先 export {ENV_GITCODE_TOKEN}=<gitcode 个人访问令牌>", file=sys.stderr)
        return 2

    if not os.path.isdir(data_dir):
        print(f"[FATAL] 产物目录不存在: {data_dir}", file=sys.stderr)
        return 2

    # 把 token 注入到 URL(对齐原 workflow:https://x-access-token:<token>@gitcode.com/...)
    authed_url = _inject_token(repo_url, token)

    work_root = os.path.abspath(os.path.join(data_dir, os.pardir))
    repo_dir = os.path.join(work_root, "repo")

    # 首次 clone + overlay + commit;push 失败时重试(含重 clone 规避脏本地状态)。
    # 整体重试最多 PUSH_MAX_ATTEMPTS 次,对齐 fetch/summary 链路的容错强度。
    last_err = None
    for attempt in range(1, PUSH_MAX_ATTEMPTS + 1):
        try:
            return _clone_overlay_commit_push(
                data_dir, repo_dir, authed_url, branch, repo_url,
                is_retry=(attempt > 1),
                dry_run=dry_run,
                reuse_repo=reuse_repo,
            )
        except subprocess.CalledProcessError as e:
            last_err = e
            if attempt < PUSH_MAX_ATTEMPTS:
                wait = 2 ** attempt  # 2s, 4s
                print(f"[PUSH] 第 {attempt}/{PUSH_MAX_ATTEMPTS} 次失败,{wait}s 后重试"
                      f"(将重新 clone):\n{e.stderr}", file=sys.stderr)
                time.sleep(wait)
    print(f"[FATAL] 推送 {PUSH_MAX_ATTEMPTS} 次全败:{last_err.stderr if last_err else last_err}",
          file=sys.stderr)
    return 4


def _clone_overlay_commit_push(data_dir, repo_dir, authed_url, branch, repo_url, *,
                               is_retry=False, dry_run=False, reuse_repo=False):
    """
    单次完整推送:clone(或复用已有 checkout) → overlay → commit → push。任一步失败抛
    CalledProcessError(由 push 的重试循环捕获)。is_retry=True 时强制重新 clone。
    """
    if is_retry:
        print(f"[PUSH] 重新 clone 后重试推送")

    can_reuse = (
        reuse_repo
        and not is_retry
        and os.path.isdir(os.path.join(repo_dir, ".git"))
    )
    if can_reuse:
        print(f"[PUSH] 复用已克隆的数据仓库 checkout: {repo_dir}")
    else:
        # 清掉上次可能残留的 clone 目录(本地连跑 / 重试时复用 work_root)
        if os.path.isdir(repo_dir):
            shutil.rmtree(repo_dir)
        # 浅克隆目标分支(只要最新一次提交,省带宽)
        run(["git", "clone", "--depth", "1", "--branch", branch, authed_url, repo_dir])

    # 覆盖产物进仓库根:保留仓库既有历史快照,只覆盖 / 新增本次文件
    _overlay(data_dir, repo_dir)

    # 记录本进程 push 阶段(趋势精修 + 周刊)增量 AI 用量基线
    usage_before = ai_client.usage_snapshot()

    # 热词趋势:overlay 后仓库 checkout 含全部历史快照,是唯一能免费拿到全部
    # 历史的环节;纯统计+可选 AI 精修,失败只告警不阻断推送
    trend_keywords.write_trends(repo_dir)

    # AI 周刊:同款 push 阶段挂载理由(这里才有上周的 overview 归档);
    # 每周一首批自动生成上周刊,幂等(索引已含该周则跳过);失败只告警不阻断
    weekly_digest.write_weekly(repo_dir)

    # 今日聚合包 + 每日合刊归档:overlay + 周刊后,checkout 已含本批全量产物 → 组装根级
    # today.json 与 daily/ 归档;失败只告警不阻断,保持上一版
    today_bundle.write_today_bundle(repo_dir)

    # 合并 push 阶段(趋势精修 / 周刊)的 AI 用量回 manifest.json,补全全链路用量观测
    _merge_push_ai_usage(repo_dir, usage_before)

    # 清理早于今天的同日重复中间批次 + 已下线/停产遗留目录(全量留档:不删任何历史日期)
    today_str = datetime.now(CST).strftime("%Y-%m-%d")
    try:
        removed_legacy = prune_legacy_dirs(repo_dir)
        if removed_legacy:
            print(f"[PRUNE] 已清理遗留目录:{', '.join(removed_legacy)}")
        removed = prune_same_day_duplicates(repo_dir, today_str)
        if removed:
            print(f"[PRUNE] 已清理早于 {today_str} 的同日重复中间批次:{removed} 个文件")
    except Exception as e:  # noqa: BLE001 —— 清理失败不阻断推送
        print(f"[PRUNE] 清理失败(不阻断推送):{type(e).__name__}: {e}", file=sys.stderr)

    if dry_run:
        print(f"[PUSH] --dry-run 模式,跳过 git commit 与 push(产物目录: {repo_dir})")
        return 0

    # bot 身份(对齐原 workflow:github-actions[bot])
    run(["git", "config", "user.name", "github-actions[bot]"], cwd=repo_dir)
    run(["git", "config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com"],
        cwd=repo_dir)
    # gitcode 对 HTTP/2 大包推送易返回 514 断连(2026-08-26 18:05 三连败,
    # 强制 HTTP/1.1 后一次成功);每次推送都是全新 clone,必须固化到脚本里
    run(["git", "config", "http.version", "HTTP/1.1"], cwd=repo_dir)
    run(["git", "add", "-A"], cwd=repo_dir)

    # 无改动则跳过(对齐原 workflow 的 git diff --cached --quiet 判空)
    diff = subprocess.run(
        ["git", "diff", "--cached", "--quiet"], cwd=repo_dir
    )
    if diff.returncode == 0:
        print("[PUSH] 无改动,跳过提交")
        return 0

    now = datetime.now(CST)
    msg = f"chore(data): hub snapshot {now.strftime('%Y-%m-%d_%H:%M')} CST"
    run(["git", "commit", "-m", msg], cwd=repo_dir)
    run(["git", "push", "origin", branch], cwd=repo_dir)
    print(f"[PUSH] 已推送: {msg}")
    return 0


def _inject_token(repo_url, token):
    """把 https://gitcode.com/... 注入成 https://x-access-token:<token>@gitcode.com/..."""
    if "://" not in repo_url:
        raise ValueError(f"repo-url 必须是 https URL: {repo_url}")
    scheme, rest = repo_url.split("://", 1)
    return f"{scheme}://x-access-token:{token}@{rest}"


def _collect_protected_paths(repo_dir):
    """收集全部根级索引当前指向的相对路径(形如 'hackernews/2026-08-29/11-01-data.json'),清理绝不触碰。"""
    protected = set()

    def _load(name):
        path = os.path.join(repo_dir, name)
        if not os.path.isfile(path):
            return None
        try:
            with open(path, "r", encoding="utf-8") as f:
                data = json.load(f)
            return data if isinstance(data, dict) else None
        except (OSError, ValueError):
            return None

    idx = _load("index.json")
    if isinstance(idx, dict) and isinstance(idx.get("latest"), dict):
        for src, rel in idx["latest"].items():
            if isinstance(src, str) and isinstance(rel, str) and rel:
                protected.add(f"{src}/{rel}")

    hist = _load("history.json")
    if isinstance(hist, dict):
        for src, dmap in hist.items():
            if isinstance(src, str) and isinstance(dmap, dict):
                for rel in dmap.values():
                    if isinstance(rel, str) and rel:
                        protected.add(f"{src}/{rel}")

    for index_name, subdir in (
        ("overview_history.json", "overview"),
        ("trends_history.json", "trends"),
        ("daily_history.json", "daily"),
    ):
        dmap = _load(index_name)
        if isinstance(dmap, dict):
            for rel in dmap.values():
                if isinstance(rel, str) and rel:
                    protected.add(f"{subdir}/{rel}")
    return protected


def prune_legacy_dirs(repo_dir):
    """删除已下线/停产的遗留根目录(如 linuxdo/、audio/),返回实际删除的目录名列表。"""
    removed = []
    for name in LEGACY_DIRS:
        path = os.path.join(repo_dir, name)
        if os.path.isdir(path):
            shutil.rmtree(path)
            removed.append(name)
    return removed


def prune_same_day_duplicates(repo_dir, today_str):
    """
    清理按日归档目录中「早于 today_str 的同日重复中间批次」(<HH-MM>-data.json)。

    全量留档原则:
      - 绝不删除任何历史日期目录(每天至少保留 1 份权威文件);
      - 当天(>= today_str)不清理,避免影响正在读取中的客户端缓存;
      - 任何被 index / *_history.json 指向的路径绝对保护;
      - 同日存在多份且超出索引窗口时,保留字典序最大(= 当日最后一次)的那一份。
    返回删除的文件数。
    """
    protected = _collect_protected_paths(repo_dir)
    removed = 0
    for subdir in _DAILY_PRUNE_DIRS:
        root = os.path.join(repo_dir, subdir)
        if not os.path.isdir(root):
            continue
        for date_dir in os.listdir(root):
            if not _DATE_DIR_RE.fullmatch(date_dir) or date_dir >= today_str:
                continue
            day_path = os.path.join(root, date_dir)
            if not os.path.isdir(day_path):
                continue
            batches = sorted(
                f for f in os.listdir(day_path)
                if _BATCH_FILE_RE.fullmatch(f) and os.path.isfile(os.path.join(day_path, f))
            )
            if len(batches) <= 1:
                continue
            keep = {f for f in batches if f"{subdir}/{date_dir}/{f}" in protected}
            if not keep:
                keep = {batches[-1]}
            for f in batches:
                if f not in keep:
                    os.remove(os.path.join(day_path, f))
                    removed += 1
    return removed


def _merge_push_ai_usage(repo_dir, usage_before):
    """把本进程 push 阶段(趋势精修 + 周刊)新增的 AI 用量合并写回 manifest.json。"""
    after = ai_client.usage_snapshot()
    delta = {
        k: max(0, int(after.get(k, 0)) - int((usage_before or {}).get(k, 0)))
        for k in ("calls", "prompt_tokens", "completion_tokens")
    }
    if not delta["calls"]:
        return
    manifest_path = os.path.join(repo_dir, "manifest.json")
    if not os.path.isfile(manifest_path):
        return
    try:
        with open(manifest_path, "r", encoding="utf-8") as f:
            manifest = json.load(f)
        if not isinstance(manifest, dict):
            return
        prev = manifest.get("ai_usage") if isinstance(manifest.get("ai_usage"), dict) else {}
        manifest["ai_usage"] = {
            k: int(prev.get(k, 0)) + delta[k]
            for k in ("calls", "prompt_tokens", "completion_tokens")
        }
        manifest["push_ai_usage"] = delta
        with open(manifest_path, "w", encoding="utf-8") as f:
            json.dump(manifest, f, ensure_ascii=False, indent=2)
    except Exception as e:  # noqa: BLE001 —— 观测字段失败不阻断推送
        print(f"[PUSH] 合并 push AI 用量到 manifest.json 失败(忽略):{type(e).__name__}: {e}",
              file=sys.stderr)


def _overlay(src_dir, dst_dir):
    """
    把 src_dir 下所有内容**合并**进 dst_dir(对应原 workflow 的 `cp -r out/. repo/`)。

    关键语义:**只新增/覆盖同名文件,绝不删除 dst 里 src 没有的内容**。
    历史快照目录(如 dst/hackernews/2026-07-15/)必须原样保留 —— CI 每次
    只产出当天数据(src 里只有 2026-07-16),若 rmtree 整个 dst/hackernews/
    再覆盖,会把历史日期目录全部删掉。

    用 dirs_exist_ok=True 让 copytree 递归合并到既有目录(Python 3.8+),
    自动实现「同名覆盖、异名保留」的合并语义。
    """
    for entry in os.listdir(src_dir):
        s = os.path.join(src_dir, entry)
        d = os.path.join(dst_dir, entry)
        if os.path.isdir(s):
            # 合并:目标目录已存在也只覆盖同名文件,保留 dst 里独有的历史目录/文件
            shutil.copytree(s, d, dirs_exist_ok=True)
        else:
            shutil.copy2(s, d)


def main():
    parser = argparse.ArgumentParser(description="把抓取产物推送到 gitcode 数据仓库")
    parser.add_argument("--data-dir", default="out", help="产物根目录(默认 ./out)")
    parser.add_argument("--repo-url", default=DEFAULT_REPO_URL, help="目标仓库 URL")
    parser.add_argument("--branch", default=DEFAULT_BRANCH, help="目标分支(默认 news-hub-data)")
    parser.add_argument("--dry-run", action="store_true",
                        help="完成 clone/overlay/趋势/周刊/聚合包后跳过 git commit 与 push")
    parser.add_argument("--clone-only", action="store_true",
                        help="仅浅克隆目标分支到与 --data-dir 同级的 repo/ 目录(供 pipeline.sh 前置克隆)")
    parser.add_argument("--reuse-repo", action="store_true",
                        help="首次推送复用已克隆的 repo/ checkout,避免与前置克隆重复拉取")
    args = parser.parse_args()
    if args.clone_only:
        work_root = os.path.abspath(os.path.join(args.data_dir, os.pardir))
        repo_dir = os.path.join(work_root, "repo")
        return clone_repo(repo_dir, args.repo_url, args.branch)
    return push(args.data_dir, args.repo_url, args.branch,
                dry_run=args.dry_run, reuse_repo=args.reuse_repo)


if __name__ == "__main__":
    sys.exit(main())
