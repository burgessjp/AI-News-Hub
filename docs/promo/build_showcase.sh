#!/bin/bash
# Build new 5-act Product Showcase:
#   1) docs/promo/ai_news_hub_promo_creative_169.mp4 (1920x1080 · 30fps · 16.4s · H.264+AAC)
#   2) docs/promo/demo_loop.webp (960x540 · 12fps · 16.4s · full 5-act animated WebP for GitHub README)
set -euo pipefail
cd "$(dirname "$0")/../.."

DOCS=docs/promo
FRAMES=design/promo2/showcase_frames
ASSETS=design/promo2/showcase_assets
CLEAN=design/promo2/clean
WORK=design/promo2/showcase_work
LOOP_DIR=design/promo2/showcase_loop
mkdir -p "$WORK" "$LOOP_DIR"
rm -f "$LOOP_DIR"/f_*.png

MUSIC="$DOCS/assets/music_wallpaper.mp3"
[ -f "$MUSIC" ] || MUSIC=design/promo/assets/music_wallpaper.mp3

ENC="-c:v libx264 -preset medium -crf 16 -pix_fmt yuv420p"

# 1) Render animated backdrops + phone assets
scripts/.venv/bin/python "$DOCS/render_showcase.py"

# 2) Composite each act: backdrop + rounded device screen + subtle punch-hole overlay
compose_act() {
  local seg=$1 ss=$2 dur=$3
  echo "compose $seg (ss=$ss, dur=$dur)"
  ffmpeg -v error -y -framerate 30 -i "$FRAMES/${seg}_%04d.jpg" $ENC -an "$WORK/bg_${seg}.mp4"
  ffmpeg -v error -y \
    -ss "$ss" -i "$CLEAN/seg_${seg}.mp4" \
    -i "$WORK/bg_${seg}.mp4" \
    -framerate 30 -loop 1 -t "$dur" -i "$ASSETS/screen_mask.png" \
    -framerate 30 -loop 1 -t "$dur" -i "$ASSETS/screen_overlay.png" \
    -filter_complex \
"[0:v:0]fps=30,scale=440:978:flags=lanczos,setsar=1,tpad=stop_mode=clone:stop_duration=1.0[sc];\
[sc][2:v]alphamerge,format=rgba[scr];\
[scr][3:v]overlay=0:0,format=rgba[scfinal];\
[1:v]fps=30[bg];[bg][scfinal]overlay=1230:51,format=yuv420p[v]" \
    -map "[v]" -t "$dur" $ENC -an "$WORK/act_${seg}.mp4"
}

compose_act today  0.10 3.6
compose_act weekly 1.20 3.0
compose_act trends 2.40 3.8
compose_act read   0.50 3.8
compose_act dark   1.10 3.6

# 3) Stitch 5 acts with crisp 0.35s fade transitions + normalized BGM -> 16.4s master MP4
# Offsets: 3.6-0.35=3.25 | 3.25+3.0-0.35=5.90 | 5.90+3.8-0.35=9.35 | 9.35+3.8-0.35=12.80 | total=16.40
ffmpeg -v error -y \
  -i "$WORK/act_today.mp4" \
  -i "$WORK/act_weekly.mp4" \
  -i "$WORK/act_trends.mp4" \
  -i "$WORK/act_read.mp4" \
  -i "$WORK/act_dark.mp4" \
  -i "$MUSIC" \
  -filter_complex \
"[0][1]xfade=transition=fade:duration=0.35:offset=3.25[v1];\
[v1][2]xfade=transition=fade:duration=0.35:offset=5.90[v2];\
[v2][3]xfade=transition=fade:duration=0.35:offset=9.35[v3];\
[v3][4]xfade=transition=fade:duration=0.35:offset=12.80[vout];\
[5:a]atrim=0:17.0,loudnorm=I=-14:TP=-1.5:LRA=11,afade=t=in:st=0:d=0.3,afade=t=out:st=15.2:d=1.2[aout]" \
  -map "[vout]" -map "[aout]" -t 16.4 \
  -c:v libx264 -preset slow -crf 21 -pix_fmt yuv420p \
  -c:a aac -b:a 160k -movflags +faststart \
  "$DOCS/ai_news_hub_promo_creative_169.mp4"

# 4) Export full 5-act Animated WebP for GitHub README (auto-plays inline, crisp 960x540 @ 12fps)
ffmpeg -v error -y -i "$DOCS/ai_news_hub_promo_creative_169.mp4" \
  -vf "scale=960:540:flags=lanczos,fps=12" \
  "$LOOP_DIR/f_%04d.png"

scripts/.venv/bin/python -c "
from PIL import Image
import glob
fs = [Image.open(p).convert('RGB') for p in sorted(glob.glob('$LOOP_DIR/f_*.png'))]
fs[0].save(
    '$DOCS/demo_loop.webp',
    save_all=True,
    append_images=fs[1:],
    duration=83,
    loop=0,
    quality=74,
    method=4,
)
print('demo_loop.webp frames:', len(fs))
"

ls -lh "$DOCS/ai_news_hub_promo_creative_169.mp4" "$DOCS/demo_loop.webp"
ffprobe -v error -show_entries format=duration,size -of default=nw=1 "$DOCS/ai_news_hub_promo_creative_169.mp4"
