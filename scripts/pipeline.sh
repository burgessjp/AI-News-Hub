#!/usr/bin/env bash
#
# AI HubReader 数据流水线(需求 b):抓数据 → AI 总结 → 推仓库。
#
# 这是 CI 的唯一入口(.github/workflows/fetch-data.yml 只调本脚本),
# 也可在本地手工跑:`bash scripts/pipeline.sh`。
#
# 执行前统一检测 4 个环境变量(需求 b-i),缺任一直接退出码 1:
#   AI_NEWS_HUB_AI_BASE_URL   AI 兼容服务根 URL(如 https://api.deepseek.com)
#   AI_NEWS_HUB_AI_MODEL      模型名(如 deepseek-chat)
#   AI_NEWS_HUB_AI_API_KEY    OpenAI 兼容 key
#   GITCODE_TOKEN             gitcode 个人访问令牌(推数据仓库用)
#
# 失败语义:
#   - 任一环境变量缺失 → exit 1(执行前检测,根本不跑抓取)
#   - 抓取全失败(fetch_data.py exit 1)→ set -e 让脚本停下,不推空数据
#   - 抓取部分成功 → 照常推送(单源失败不影响其余,对齐 fetch_data.py 策略)
#   - 支持 `--dry-run`:输出落盘到独立临时目录 /tmp/aihot-dry-run/out,跑完抓取/AI/
#     趋势/周刊/today.json 后跳过 git commit 与 push,不污染本地 out/ 与 repo/
#   - 每日防重跑:默认检查远端 index.json 今日(北京日期)是否已有批次产出,若已跑过则直接
#     exit 0 跳过(避免手动触发后 CI schedule 再跑一次);传 `--force` 可强制同日重跑
set -euo pipefail

# 切到仓库根(脚本可从任意目录调用)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$REPO_ROOT"

DRY_RUN=0
FORCE=0
OUT_DIR="out"
while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run)
      DRY_RUN=1
      OUT_DIR="/tmp/aihot-dry-run/out"
      shift
      ;;
    --force)
      FORCE=1
      shift
      ;;
    --out-dir)
      OUT_DIR="$2"
      shift 2
      ;;
    *)
      echo "[FATAL] 未知参数: $1 (支持 --dry-run / --force / --out-dir <dir>)" >&2
      exit 2
      ;;
  esac
done

# 优先使用本地 scripts/.venv/bin/python(CI 环境下自动回退系统 python3)
if [ -x "$SCRIPT_DIR/.venv/bin/python" ]; then
  PYTHON="$SCRIPT_DIR/.venv/bin/python"
else
  PYTHON="python3"
fi

# ===== 需求 b-i:执行前检测 4 个环境变量 =====
REQUIRED_ENVS=(
  AI_NEWS_HUB_AI_BASE_URL
  AI_NEWS_HUB_AI_MODEL
  AI_NEWS_HUB_AI_API_KEY
  GITCODE_TOKEN
)
missing=()
for env in "${REQUIRED_ENVS[@]}"; do
  if [ -z "${!env:-}" ]; then
    missing+=("$env")
  fi
done
if [ ${#missing[@]} -gt 0 ]; then
  echo "[FATAL] 缺少环境变量: ${missing[*]}" >&2
  echo "        请在 CI Secrets / 本地 export 中补齐后再跑。" >&2
  exit 1
fi

if [ "$DRY_RUN" -eq 1 ]; then
  rm -rf "$OUT_DIR"
  mkdir -p "$OUT_DIR"
  echo "=== [DRY-RUN] 输出目录: $OUT_DIR (将跳过 git commit 与 push) ==="
fi

# 计算与 OUT_DIR 同级的 repo/ 目录(与 push_data.py 约定一致)
mkdir -p "$(dirname "$OUT_DIR")"
WORK_ROOT="$(cd "$(dirname "$OUT_DIR")" && pwd)"
REPO_DIR="$WORK_ROOT/repo"

echo "=== [0/2] 浅克隆数据仓库(前置基线,供 fetch 本地直读与 push 复用) ==="
"$PYTHON" scripts/push_data.py --data-dir "$OUT_DIR" --clone-only

if [ "$DRY_RUN" -eq 0 ] && [ "$FORCE" -eq 0 ]; then
  set +e
  "$PYTHON" scripts/fetch_data.py --check-today --repo-dir "$REPO_DIR"
  check_rc=$?
  set -e
  if [ "$check_rc" -eq 10 ]; then
    exit 0
  elif [ "$check_rc" -ne 0 ]; then
    exit "$check_rc"
  fi
fi

echo "=== [1/2] 抓取数据 + AI 总结 ==="
"$PYTHON" scripts/fetch_data.py --out-dir "$OUT_DIR" --repo-dir "$REPO_DIR"

if [ "$DRY_RUN" -eq 1 ]; then
  echo "=== [2/2] 本地模拟 overlay + 趋势/周刊/聚合包 (--dry-run) ==="
  "$PYTHON" scripts/push_data.py --data-dir "$OUT_DIR" --reuse-repo --dry-run
else
  echo "=== [2/2] 推送到 gitcode (news-hub-data) ==="
  "$PYTHON" scripts/push_data.py --data-dir "$OUT_DIR" --reuse-repo
fi

echo "=== 流水线完成 ==="
