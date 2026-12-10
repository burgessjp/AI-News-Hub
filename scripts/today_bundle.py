#!/usr/bin/env python3
"""
今日聚合包(today.json)—— 「今天」页冷启动单请求的数据载体。

push 阶段(write_weekly 之后同位置挂载)从仓库 checkout 组装:latest_overview
(index.json)+ 各源 latest 快照的 ai_summary_v2 + 最新一期周刊(weekly.json
原文)→ 根级 today.json。App 端「今天」页命中即 1 次请求拿全首屏(Hero /
Top10 / 分源摘要 / 关注语料 / 周刊入口),未命中(404 = 流水线旧版本 /
组装失败未写)自动回退既有 index + 快照路径,新旧两态并存灰度安全。

组装规则:
  - overview:index.latest_overview **原样内嵌**(App 端 parseDigest 零改动);
    缺失 → 键缺席,App 总览段走旧路径,分源段仍可用
  - sources:index.latest 各源 → 快照 ai_summary_v2 全量条目(「查看全部」
    弹层同源)+ fetched_at_ms(App 已查看指纹与断供判定都依赖);
    快照缺失 / 无 ai_summary_v2(v1 纯文本旧批次)→ 该源键缺席,App 单源回退
  - weekly:weekly.json 存在则原文内嵌(App 周刊入口与最新期直达);
    缺失 → 键缺席,App 周刊走旧路径
  - 顶层 generatedAt = 组装时刻(毫秒);dataFetchedAt = 各输入快照
    fetched_at_ms 与 latest_overview.dataFetchedAt 的最大值;schema = 1

失败语义:组装中任何异常只告警不抛(同 write_trends / write_weekly 挂载
语义,不阻断推送);today.json「成功才写」—— 组装失败保持上一版。
体量:8 源摘要 + Top10 + 周刊 ≈ 50~150KB,批次覆盖写,无继承语义。
"""

import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import now_cst

BUNDLE_NAME = "today.json"
DAILY_DIR = "daily"
DAILY_HISTORY_NAME = "daily_history.json"
DAILY_RETENTION_DAYS = 90
SCHEMA = 1
DAILY_SCHEMA_VERSION = 1


def write_today_bundle(repo_dir):
    """组装并写根级 today.json，并同步落盘每日合刊归档 daily/ 与 daily_history.json。

    成功返回 True;任何失败告警返回 False(不抛)。
    """
    try:
        return _write(repo_dir)
    except Exception as e:  # noqa: BLE001 —— 挂载点约定:只告警不阻断推送
        print(f"[TODAY] 聚合包组装失败(不阻断推送,保持上一版):"
              f"{type(e).__name__}: {e}", file=sys.stderr)
        return False


def _write(repo_dir):
    index = _load_json(repo_dir, "index.json")
    if index is None:
        print("[TODAY] index.json 缺失或损坏,跳过 today.json", file=sys.stderr)
        return False

    overview = index.get("latest_overview") or None
    sources, fetched_max = _collect_sources(repo_dir, index.get("latest") or {})
    if overview is None and not sources:
        print("[TODAY] 无 overview 也无任何源快照,不写 today.json", file=sys.stderr)
        return False

    now = now_cst()
    now_ms = int(now.timestamp() * 1000)
    data_fetched_at = max(
        [fetched_max] + ([overview.get("dataFetchedAt", 0)] if overview else [])
    )
    bundle = {
        "schema": SCHEMA,
        "generatedAt": now_ms,
        "dataFetchedAt": data_fetched_at,
    }
    if overview is not None:
        bundle["overview"] = overview
    if sources:
        bundle["sources"] = sources
    weekly = _load_json(repo_dir, "weekly.json")
    if weekly is not None:
        bundle["weekly"] = weekly

    _atomic_write_path(os.path.join(repo_dir, BUNDLE_NAME), bundle)
    n_src = len(sources)
    print(f"[TODAY] today.json 已组装:{n_src} 源,overview "
          f"{'✓' if overview is not None else '✗'},weekly "
          f"{'✓' if weekly is not None else '✗'}")

    # 每日合刊归档(过刊单请求载体):独立容错,失败只告警不影响 today.json
    try:
        _write_daily_archive(repo_dir, overview, sources, data_fetched_at, now)
    except Exception as e:  # noqa: BLE001
        print(f"[DAILY] 每日合刊归档失败(不阻断,today.json 已写入):"
              f"{type(e).__name__}: {e}", file=sys.stderr)
    return True


def build_daily_payload(date_str, overview, sources, data_fetched_at, generated_at_ms):
    """组装每日合刊对象(与 today.json 去掉 weekly 同构,严格 camelCase + schemaVersion)。"""
    payload = {
        "schemaVersion": DAILY_SCHEMA_VERSION,
        "date": date_str,
        "generatedAt": generated_at_ms,
        "dataFetchedAt": data_fetched_at,
    }
    if overview is not None:
        payload["overview"] = overview
    if sources:
        payload["sources"] = sources
    return payload


def load_daily_history(repo_dir):
    """读根级 daily_history.json:{date: relpath}。缺失/损坏返回 {}。"""
    data = _load_json(repo_dir, DAILY_HISTORY_NAME)
    if not isinstance(data, dict):
        return {}
    return {
        d: p for d, p in data.items()
        if isinstance(d, str) and d and isinstance(p, str) and p
    }


def _write_daily_archive(repo_dir, overview, sources, data_fetched_at, now):
    """写 daily/<YYYY-MM-DD>/<HH-MM>-data.json 并更新根级 daily_history.json(保留 90 天)。"""
    date_str = now.strftime("%Y-%m-%d")
    rel = f"{date_str}/{now.strftime('%H-%M')}-data.json"
    arc_path = os.path.join(repo_dir, DAILY_DIR, *rel.split("/"))
    os.makedirs(os.path.dirname(arc_path), exist_ok=True)
    payload = build_daily_payload(
        date_str=date_str,
        overview=overview,
        sources=sources,
        data_fetched_at=data_fetched_at,
        generated_at_ms=int(now.timestamp() * 1000),
    )
    _atomic_write_path(arc_path, payload)

    history = load_daily_history(repo_dir)
    history[date_str] = rel
    keep = sorted(history, reverse=True)[:DAILY_RETENTION_DAYS]
    _atomic_write_path(
        os.path.join(repo_dir, DAILY_HISTORY_NAME),
        {d: history[d] for d in keep},
    )
    print(f"[DAILY] 每日合刊已归档 → {DAILY_DIR}/{rel} (索引 {len(keep)} 天)")


def _collect_sources(repo_dir, latest):
    """逐源读 latest 快照的 ai_summary_v2 + fetched_at_ms;缺一即省略该源。"""
    sources = {}
    fetched_max = 0
    for key, relpath in latest.items():
        snapshot = _load_json(repo_dir, os.path.join(key, relpath))
        if snapshot is None:
            print(f"[TODAY] 源 {key} 快照读取失败,键缺席(App 单源回退)",
                  file=sys.stderr)
            continue
        summary = snapshot.get("ai_summary_v2")
        if not summary:
            print(f"[TODAY] 源 {key} 无 ai_summary_v2(v1 纯文本批次),键缺席",
                  file=sys.stderr)
            continue
        fetched = int(snapshot.get("fetched_at_ms", 0))
        fetched_max = max(fetched_max, fetched)
        sources[key] = {"fetchedAtMs": fetched, "summary": summary}
    return sources, fetched_max


def _load_json(repo_dir, relpath):
    """读仓库内 JSON 文件;缺失/损坏/非对象返回 None。"""
    path = os.path.join(repo_dir, relpath)
    if not os.path.isfile(path):
        return None
    try:
        with open(path, "r", encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, dict) else None
    except (OSError, ValueError):
        return None


def _atomic_write_path(path, payload):
    """tmp 写 + os.replace:中断不会留半截文件(半截会被 App 当损坏回退)。"""
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2)
    os.replace(tmp, path)
