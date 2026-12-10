#!/usr/bin/env python3
"""
一次性回填历史每日合刊归档:daily/<YYYY-MM-DD>/<HH-MM>-data.json + daily_history.json。

从本地数据仓库 checkout(如 repo/)中已有的 overview/ 归档与 8 源历史快照组装历史
每日合刊包(overview + 各源 ai_summary_v2),让 App「过刊」页上线即可对近 90 天历史
日期享受单请求加载与完整分源摘要。

用法:
  # 仅核对清单不落盘
  python3 scripts/backfill_daily.py --repo-dir repo --dry-run

  # 回填到指定本地数据仓库 checkout(不自动 commit/push)
  python3 scripts/backfill_daily.py --repo-dir repo

  # 强制重建已存在日期
  python3 scripts/backfill_daily.py --repo-dir repo --force
"""

import argparse
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import SOURCE_KEYS, now_cst
import today_bundle


_SNAP_RE = re.compile(r"^(\d{2}-\d{2})-data\.json$")


def _latest_file_in_day(repo_dir, subdir, date_str):
    """取 <subdir>/<date_str>/ 下字典序最大(=当日最后一次)的 <HH-MM>-data.json 相对路径。"""
    day_dir = os.path.join(repo_dir, subdir, date_str)
    if not os.path.isdir(day_dir):
        return None
    best = None
    for fname in os.listdir(day_dir):
        if _SNAP_RE.fullmatch(fname) and (best is None or fname > best):
            best = fname
    return f"{date_str}/{best}" if best else None


def _collect_day_sources(repo_dir, date_str):
    """读取指定日期各源最后一份快照里的 ai_summary_v2 + fetched_at_ms。"""
    sources = {}
    fetched_max = 0
    for key in SOURCE_KEYS:
        rel = _latest_file_in_day(repo_dir, key, date_str)
        if not rel:
            continue
        snap = today_bundle._load_json(repo_dir, os.path.join(key, rel))
        if not snap:
            continue
        summary = snap.get("ai_summary_v2")
        if not summary:
            continue
        fetched = int(snap.get("fetched_at_ms", 0))
        fetched_max = max(fetched_max, fetched)
        sources[key] = {"fetchedAtMs": fetched, "summary": summary}
    return sources, fetched_max


def backfill_daily(repo_dir, *, retention_days=today_bundle.DAILY_RETENTION_DAYS,
                   force=False, dry_run=False):
    """按 overview_history.json(缺则扫 overview/)回填历史每日合刊包。

    返回统计 dict: {written, skipped, failed, total_index}。
    """
    ov_hist = today_bundle._load_json(repo_dir, "overview_history.json")
    if isinstance(ov_hist, dict) and ov_hist:
        date_to_ov = {
            d: p for d, p in ov_hist.items()
            if isinstance(d, str) and isinstance(p, str) and p
        }
    else:
        ov_root = os.path.join(repo_dir, "overview")
        date_to_ov = {}
        if os.path.isdir(ov_root):
            for d in os.listdir(ov_root):
                if re.fullmatch(r"\d{4}-\d{2}-\d{2}", d):
                    rel = _latest_file_in_day(repo_dir, "overview", d)
                    if rel:
                        date_to_ov[d] = rel

    target_dates = sorted(date_to_ov, reverse=True)[:retention_days]
    history = today_bundle.load_daily_history(repo_dir)
    now_ms = int(now_cst().timestamp() * 1000)

    written = 0
    skipped = 0
    failed = 0

    for date_str in target_dates:
        if date_str in history and not force:
            skipped += 1
            continue
        ov_rel = date_to_ov[date_str]
        overview = today_bundle._load_json(repo_dir, os.path.join("overview", ov_rel))
        sources, fetched_max = _collect_day_sources(repo_dir, date_str)
        if overview is None and not sources:
            failed += 1
            continue

        # 文件名时刻沿用当日 overview 文件名(保持当日最后一批时间语义一致)
        m = re.search(r"(\d{2}-\d{2})-data\.json$", ov_rel)
        hhmm = m.group(1) if m else "23-59"
        rel = f"{date_str}/{hhmm}-data.json"
        data_fetched_at = max(
            [fetched_max] + ([int(overview.get("dataFetchedAt", 0))] if overview else [])
        )
        generated_at = int(overview.get("generatedAt", 0)) if overview else now_ms
        payload = today_bundle.build_daily_payload(
            date_str=date_str,
            overview=overview,
            sources=sources,
            data_fetched_at=data_fetched_at,
            generated_at_ms=generated_at or now_ms,
        )
        if not dry_run:
            arc_path = os.path.join(repo_dir, today_bundle.DAILY_DIR, *rel.split("/"))
            os.makedirs(os.path.dirname(arc_path), exist_ok=True)
            today_bundle._atomic_write_path(arc_path, payload)
        history[date_str] = rel
        written += 1

    keep = sorted(history, reverse=True)[:retention_days]
    if not dry_run and written > 0:
        today_bundle._atomic_write_path(
            os.path.join(repo_dir, today_bundle.DAILY_HISTORY_NAME),
            {d: history[d] for d in keep},
        )
    mode = "[DRY-RUN] " if dry_run else ""
    print(f"{mode}[BACKFILL DAILY] 写入 {written} 天,跳过 {skipped} 天,失败 {failed} 天;"
          f"索引共 {len(keep)} 天")
    return {"written": written, "skipped": skipped, "failed": failed, "total_index": len(keep)}


def main():
    parser = argparse.ArgumentParser(description="回填历史每日合刊包 daily/ 与 daily_history.json")
    parser.add_argument("--repo-dir", default="repo", help="数据仓库本地 checkout 目录(默认 ./repo)")
    parser.add_argument("--days", type=int, default=today_bundle.DAILY_RETENTION_DAYS,
                        help=f"回填保留天数(默认 {today_bundle.DAILY_RETENTION_DAYS})")
    parser.add_argument("--force", action="store_true", help="强制覆盖已回填日期")
    parser.add_argument("--dry-run", action="store_true", help="仅统计不落盘")
    args = parser.parse_args()
    backfill_daily(args.repo_dir, retention_days=args.days, force=args.force, dry_run=args.dry_run)
    return 0


if __name__ == "__main__":
    sys.exit(main())
