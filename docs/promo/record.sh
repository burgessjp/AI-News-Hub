#!/bin/bash
# 宣传视频重录(2026-12-03 新版现代杂志风 UI;源脚本在 docs/promo,工作区 design/promo2):
#   - 录前清空 Room 数据库(ainewshub.db*),保证今天页全未读墨色 & 收藏从「未藏→已藏」反馈完整
#   - read 段打开今日重点 #1(Amazon Ergo · HackerNews → www.aboutamazon.com)
# 从仓库根执行。产物 design/promo2/raw/。
set -u
ADB="$HOME/Library/Android/sdk/platform-tools/adb"
DEV="emulator-5554"
PKG=com.peng.ainewshub.debug
OUT=design/promo2/raw
mkdir -p "$OUT"

# 固定坐标(2026-12-03 标定,1080x2400,来自 uiautomator dump)
TAP_MORE="input tap 1001 221"        # 今天页报头右上「更多」
TAP_MORE_HOT="input tap 540 588"     # 更多页「热词」
TAP_MORE_WEEKLY="input tap 540 754"  # 更多页「AI 周刊」
TAP_CLOUD="input tap 290 398"        # 热词榜页「词云」操作卡
TAP_HN_ITEM="input tap 540 1050"     # 今日重点 #1(Amazon Ergo · HackerNews)
TAP_FAV="input tap 873 216"          # WebView 顶栏「收藏」
TAP_ICON="input tap 910 1970"        # 主屏 App 图标
SWIPE="input swipe 540 1700 540 700 700"
SWIPE_SMALL="input swipe 540 1500 540 1000 500"

reset_db() {   # 清空浏览历史/收藏(保留 DataStore onboarding_done)
  $ADB -s "$DEV" shell am force-stop $PKG
  $ADB -s "$DEV" shell run-as $PKG rm -f databases/ainewshub.db databases/ainewshub.db-shm databases/ainewshub.db-wal
}
start_app() {  # 冷启动到今天页顶部
  $ADB -s "$DEV" shell am force-stop $PKG
  sleep 0.8
  $ADB -s "$DEV" shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 3.5
}
rec_on()  { $ADB -s "$DEV" shell "screenrecord --bit-rate 16000000 /sdcard/$1 >/dev/null 2>&1 </dev/null &"; }
rec_off() { $ADB -s "$DEV" shell pkill -INT screenrecord; sleep 2; $ADB -s "$DEV" pull "/sdcard/$1" "$OUT/$1" >/dev/null; }
home()    { $ADB -s "$DEV" shell input keyevent HOME; }

$ADB -s "$DEV" shell cmd uimode night no >/dev/null 2>&1
reset_db

echo "== S1 今天页滚动 =="
start_app
rec_on seg_today.mp4
sleep 0.7;  $ADB -s "$DEV" shell $SWIPE
sleep 0.6;  $ADB -s "$DEV" shell $SWIPE
sleep 0.6;  $ADB -s "$DEV" shell $SWIPE
sleep 1.2
rec_off seg_today.mp4

echo "== S2 AI 周刊 =="
start_app
$ADB -s "$DEV" shell $TAP_MORE
sleep 0.9
rec_on seg_weekly.mp4
sleep 0.3;  $ADB -s "$DEV" shell $TAP_MORE_WEEKLY
sleep 1.8;  $ADB -s "$DEV" shell $SWIPE
sleep 0.6;  $ADB -s "$DEV" shell $SWIPE
sleep 1.5
rec_off seg_weekly.mp4

echo "== S3 热词榜 + 词云 =="
start_app
$ADB -s "$DEV" shell $TAP_MORE
sleep 0.9
$ADB -s "$DEV" shell $TAP_MORE_HOT
sleep 1.8
rec_on seg_trends.mp4
sleep 0.8;  $ADB -s "$DEV" shell $SWIPE_SMALL
sleep 0.8;  $ADB -s "$DEV" shell input swipe 540 1000 540 1600 400
sleep 0.5;  $ADB -s "$DEV" shell $TAP_CLOUD
sleep 2.2;  $ADB -s "$DEV" shell input tap 990 216   # 切换词云布局(螺旋/气泡)
sleep 2.2
rec_off seg_trends.mp4

echo "== S4 阅读收藏(HackerNews 条目) =="
reset_db
start_app
sleep 2.5
$ADB -s "$DEV" shell $TAP_HN_ITEM
sleep 5.0
rec_on seg_read.mp4
sleep 0.8;  $ADB -s "$DEV" shell $SWIPE          # 网页就绪后滚动阅读
sleep 1.2;  $ADB -s "$DEV" shell $TAP_FAV        # 点顶栏收藏 →「已藏」
sleep 2.5
rec_off seg_read.mp4

echo "== S5 深色模式 =="
# 教训(承 v1):uimode 切换触发 activity 重建,须等数据稳定再切、切换后等 3s 再滚动
$ADB -s "$DEV" shell svc power stayon true
reset_db
start_app
sleep 2
rec_on seg_dark.mp4
sleep 0.6;  $ADB -s "$DEV" shell cmd uimode night yes
sleep 3.2;  $ADB -s "$DEV" shell input swipe 540 1700 540 700 900
sleep 2.0
rec_off seg_dark.mp4
$ADB -s "$DEV" shell cmd uimode night no
sleep 1

echo "== S0 冷启动(主屏点图标) =="
reset_db
home; sleep 1.5
rec_on seg_launch.mp4
sleep 1.0;  $ADB -s "$DEV" shell $TAP_ICON
sleep 4.2
rec_off seg_launch.mp4

echo "== 校验 =="
for f in "$OUT"/seg_*.mp4; do
  printf "%s  " "$(basename "$f")"
  ffprobe -v error -show_entries format=duration -of csv=p=0 "$f"
done
