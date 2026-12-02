#!/usr/bin/env python3
"""AI News Hub Product Showcase Renderer (Editorial Paper & Ink, 16:9).

Generates 5-act 1920x1080@30fps animated editorial backdrops + realistic phone frame mask/overlay
for compositing with real device screen recordings in build_showcase.sh.

Highlights:
- Zero-delay product-first design: opens directly on the live Today feed
- Refined typography: Apple New York (serif) + SF Pro + SF Mono
- Synchronized Paper -> Ink dark mode transition in Act 5
- Outputs intermediate frames into design/promo2/showcase_frames/ (gitignored)
"""
import os
import math
import shutil
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
OUT_DIR = os.path.join(ROOT, "design", "promo2", "showcase_frames")
ASSETS_OUT = os.path.join(ROOT, "design", "promo2", "showcase_assets")
ICON_PATH = os.path.join(ROOT, "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png")

FPS = 30
LW, LH = 1920, 1080

# Phone screen viewport inside 1920x1080 (exact 9:20 ratio matching 1080x2400)
SCR_W, SCR_H = 440, 978
SCR_X, SCR_Y = 1230, 51
SCR_R = 46          # inner screen corner radius
BEZEL = 14          # phone frame bezel width
OUTER_R = SCR_R + BEZEL

# Palette: Paper (Light) & Ink (Dark)
PAPER_BG = (250, 247, 242)
PAPER_INK = (26, 23, 21)
PAPER_MUTED = (108, 100, 92)
PAPER_RED = (185, 59, 29)
PAPER_PILL_BG = (240, 234, 225)
PAPER_PILL_BD = (222, 213, 200)
PAPER_GLOW = (232, 206, 182)

DARK_BG = (20, 18, 16)
DARK_INK = (244, 239, 232)
DARK_MUTED = (158, 149, 138)
DARK_RED = (224, 100, 72)
DARK_PILL_BG = (34, 30, 27)
DARK_PILL_BD = (56, 50, 44)
DARK_GLOW = (64, 38, 28)

FONT_SERIF = "/System/Library/Fonts/NewYork.ttf"
FONT_SERIF_BOLD = "/System/Library/Fonts/Supplemental/Georgia Bold.ttf"
FONT_SANS = "/System/Library/Fonts/SFNS.ttf"
FONT_MONO = "/System/Library/Fonts/SFNSMono.ttf"

ACTS = [
    {
        "seg": "today",
        "dur": 3.6,
        "idx": 0,
        "kicker": "01 / DAILY BRIEFING",
        "h1": "All of AI,",
        "h2": "one daily feed.",
        "desc": "AI digest, breaking hero cards, Top 10 & 8-source deck.",
        "pills": ["8 Sources", "Top 10", "AI Summaries"],
    },
    {
        "seg": "weekly",
        "dur": 3.0,
        "idx": 1,
        "kicker": "02 / WEEKLY EDITION",
        "h1": "Magazine-style",
        "h2": "AI Weekly.",
        "desc": "A structured weekly essay with themed sections & past issues.",
        "pills": ["Weekly Essay", "Themed Picks", "Past Issues"],
    },
    {
        "seg": "trends",
        "dur": 3.8,
        "idx": 2,
        "kicker": "03 / SIGNAL & TRENDS",
        "h1": "Spot rising",
        "h2": "AI hotwords.",
        "desc": "14-day momentum leaderboard & interactive trend word cloud.",
        "pills": ["14-Day Trends", "Word Cloud", "Instant Search"],
    },
    {
        "seg": "read",
        "dur": 3.8,
        "idx": 3,
        "kicker": "04 / CLEAN READING",
        "h1": "Read & save,",
        "h2": "all in-app.",
        "desc": "Built-in WebView with Reader Mode, translation & bookmarks.",
        "pills": ["Reader Mode", "Full-Page Translate", "Favorites"],
    },
    {
        "seg": "dark",
        "dur": 3.6,
        "idx": 4,
        "kicker": "05 / PAPER & INK",
        "h1": "Crafted for",
        "h2": "night reading.",
        "desc": "Adaptive light & ink-dark themes with serif typography.",
        "pills": ["Adaptive Dark", "Serif Type", "Offline Cache"],
        "dark_transition": (16, 28),  # frame range matching device night mode switch
    },
]


def clamp01(x):
    return 0.0 if x < 0 else (1.0 if x > 1 else x)


def ease_out(t):
    t = clamp01(t)
    return 1.0 - (1.0 - t) ** 3


def ease_io(t):
    t = clamp01(t)
    return 4 * t * t * t if t < 0.5 else 1 - ((-2 * t + 2) ** 3) / 2


def lerp(a, b, t):
    return a + (b - a) * t


def lerp_rgb(c1, c2, t):
    return tuple(int(round(lerp(c1[i], c2[i], t))) for i in range(3))


def make_font(path, size):
    return ImageFont.truetype(path, size)


def make_backdrop(dark_t: float) -> Image.Image:
    """Create 1920x1080 backdrop with subtle radial editorial glow and phone drop shadow."""
    bg_rgb = lerp_rgb(PAPER_BG, DARK_BG, dark_t)
    glow_rgb = lerp_rgb(PAPER_GLOW, DARK_GLOW, dark_t)

    im = Image.new("RGBA", (LW, LH), bg_rgb + (255,))

    # Subtle radial warmth behind phone area
    glow = Image.new("RGBA", (LW, LH), (0, 0, 0, 0))
    dg = ImageDraw.Draw(glow)
    cx, cy = SCR_X + SCR_W // 2, SCR_Y + SCR_H // 2
    for r, a in [(620, 26), (440, 34), (260, 28)]:
        dg.ellipse([cx - r, cy - r, cx + r, cy + r], fill=glow_rgb + (a,))
    glow = glow.filter(ImageFilter.GaussianBlur(120))
    im = Image.alpha_composite(im, glow)

    # Subtle editorial framing hairlines (top & bottom margin)
    d = ImageDraw.Draw(im)
    line_rgb = lerp_rgb((226, 218, 206), (48, 43, 38), dark_t)
    d.line([(96, 56), (1120, 56)], fill=line_rgb + (255,), width=1)
    d.line([(96, LH - 56), (1120, LH - 56)], fill=line_rgb + (255,), width=1)

    # Multi-layer soft phone drop shadow
    bx0, by0 = SCR_X - BEZEL, SCR_Y - BEZEL
    bx1, by1 = SCR_X + SCR_W + BEZEL, SCR_Y + SCR_H + BEZEL

    for blur, alpha, dy in [(52, int(lerp(56, 130, dark_t)), 28), (18, int(lerp(42, 100, dark_t)), 10)]:
        sh = Image.new("RGBA", (LW, LH), (0, 0, 0, 0))
        ImageDraw.Draw(sh).rounded_rectangle(
            [bx0, by0 + dy, bx1, by1 + dy],
            radius=OUTER_R,
            fill=(10, 8, 6, alpha),
        )
        im = Image.alpha_composite(im, sh.filter(ImageFilter.GaussianBlur(blur)))

    # Phone titanium/ink outer chassis
    chassis = Image.new("RGBA", (LW, LH), (0, 0, 0, 0))
    dc = ImageDraw.Draw(chassis)
    dc.rounded_rectangle(
        [bx0, by0, bx1, by1],
        radius=OUTER_R,
        fill=(24, 22, 21, 255),
        outline=lerp_rgb((82, 76, 70), (74, 68, 62), dark_t) + (255,),
        width=2,
    )
    # Inner screen well
    dc.rounded_rectangle(
        [SCR_X - 2, SCR_Y - 2, SCR_X + SCR_W + 2, SCR_Y + SCR_H + 2],
        radius=SCR_R + 2,
        fill=(10, 10, 10, 255),
    )
    im = Image.alpha_composite(im, chassis)
    return im


def build_phone_assets():
    """Generate screen alpha mask (440x978) and subtle punch-hole camera overlay."""
    os.makedirs(ASSETS_OUT, exist_ok=True)
    # 2x supersampled mask for crisp rounded corners
    s = 2
    mask = Image.new("L", (SCR_W * s, SCR_H * s), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, SCR_W * s - 1, SCR_H * s - 1],
        radius=SCR_R * s,
        fill=255,
    )
    mask = mask.resize((SCR_W, SCR_H), Image.LANCZOS)
    mask.save(os.path.join(ASSETS_OUT, "screen_mask.png"))

    # Subtle front camera dot + glass rim highlight overlay (1920x1080 RGBA)
    ov = Image.new("RGBA", (SCR_W, SCR_H), (0, 0, 0, 0))
    do = ImageDraw.Draw(ov)
    # Top punch-hole camera
    cam_r = 7
    cam_cx, cam_cy = SCR_W // 2, 19
    do.ellipse([cam_cx - cam_r, cam_cy - cam_r, cam_cx + cam_r, cam_cy + cam_r], fill=(16, 15, 15, 235))
    ov.save(os.path.join(ASSETS_OUT, "screen_overlay.png"))


def load_brand_icon(size=44):
    icon = Image.open(ICON_PATH).convert("RGBA").resize((size, size), Image.LANCZOS)
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size - 1, size - 1], radius=11, fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(icon, (0, 0), m)
    return out


def draw_text_layer(text, font_obj, rgb, tracking=0):
    tmp = ImageDraw.Draw(Image.new("RGBA", (4, 4)))
    if tracking:
        tw = sum(tmp.textlength(c, font=font_obj) for c in text) + tracking * max(0, len(text) - 1)
    else:
        tw = tmp.textlength(text, font=font_obj)
    asc, desc = font_obj.getmetrics()
    lay = Image.new("RGBA", (int(math.ceil(tw)) + 8, asc + desc + 8), (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    x = 2
    for c in text:
        d.text((x, 2), c, font=font_obj, fill=rgb + (255,))
        x += tmp.textlength(c, font=font_obj) + tracking
    return lay


def draw_pills_layer(pills, font_obj, bg_rgb, bd_rgb, text_rgb):
    tmp = ImageDraw.Draw(Image.new("RGBA", (4, 4)))
    pad_x, pad_y, gap = 22, 11, 14
    h = 46
    widths = [int(math.ceil(tmp.textlength(p, font=font_obj))) + pad_x * 2 for p in pills]
    total_w = sum(widths) + gap * (len(pills) - 1) + 4
    lay = Image.new("RGBA", (total_w, h + 4), (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    x = 2
    for p, w in zip(pills, widths):
        d.rounded_rectangle([x, 2, x + w, h], radius=22, fill=bg_rgb + (255,), outline=bd_rgb + (255,), width=1)
        tw = tmp.textlength(p, font=font_obj)
        d.text((x + (w - tw) / 2, pad_y), p, font=font_obj, fill=text_rgb + (255,))
        x += w + gap
    return lay


def paste_faded(base, layer, pos, progress, dy=0):
    if progress <= 0.0:
        return
    x = int(round(pos[0]))
    y = int(round(pos[1] + dy * (1.0 - progress)))
    if progress < 1.0:
        lay = layer.copy()
        lay.putalpha(lay.getchannel("A").point(lambda v: int(v * progress)))
    else:
        lay = layer
    base.alpha_composite(lay, (x, y))


def render_act(act, icon_img, fonts):
    seg = act["seg"]
    n_frames = round(act["dur"] * FPS)
    dark_range = act.get("dark_transition")

    # Static backdrop cache for non-transition acts
    cached_light_bg = make_backdrop(0.0) if not dark_range else None
    cached_dark_bg = make_backdrop(1.0) if dark_range else None
    cached_light_bg_for_dark = make_backdrop(0.0) if dark_range else None

    still_frame = 22 if not dark_range else dark_range[1] + 2
    static_path = os.path.join(OUT_DIR, f"{seg}_{still_frame:04d}.jpg")

    for i in range(n_frames):
        out_path = os.path.join(OUT_DIR, f"{seg}_{i:04d}.jpg")
        if i > still_frame:
            shutil.copyfile(static_path, out_path)
            continue

        if dark_range:
            d0, d1 = dark_range
            dark_t = ease_io((i - d0) / max(1, d1 - d0))
            if dark_t <= 0.0:
                im = cached_light_bg_for_dark.copy()
            elif dark_t >= 1.0:
                im = cached_dark_bg.copy()
            else:
                im = make_backdrop(dark_t)
        else:
            dark_t = 0.0
            im = cached_light_bg.copy()

        ink_rgb = lerp_rgb(PAPER_INK, DARK_INK, dark_t)
        muted_rgb = lerp_rgb(PAPER_MUTED, DARK_MUTED, dark_t)
        red_rgb = lerp_rgb(PAPER_RED, DARK_RED, dark_t)
        pill_bg = lerp_rgb(PAPER_PILL_BG, DARK_PILL_BG, dark_t)
        pill_bd = lerp_rgb(PAPER_PILL_BD, DARK_PILL_BD, dark_t)

        # Header brand bar (always crisp, no bounce)
        im.alpha_composite(icon_img, (96, 86))
        brand_lay = draw_text_layer("AI NEWS HUB", fonts["brand"], ink_rgb, tracking=3)
        im.alpha_composite(brand_lay, (156, 95))

        # Subtle top-right-of-editorial-column progress dots (5 acts)
        d = ImageDraw.Draw(im)
        dot_x = 962
        dot_y = 104
        for idx in range(len(ACTS)):
            if idx == act["idx"]:
                d.rounded_rectangle([dot_x, dot_y, dot_x + 34, dot_y + 8], radius=4, fill=red_rgb + (255,))
                dot_x += 44
            else:
                dot_c = lerp_rgb((210, 202, 192), (72, 65, 58), dark_t)
                d.ellipse([dot_x, dot_y, dot_x + 8, dot_y + 8], fill=dot_c + (255,))
                dot_x += 18

        # Animated editorial content
        p_kick = ease_out((i - 0) / 10)
        p_h1 = ease_out((i - 3) / 11)
        p_h2 = ease_out((i - 6) / 11)
        p_desc = ease_out((i - 9) / 11)
        p_pills = ease_out((i - 12) / 10)

        kick_lay = draw_text_layer(act["kicker"], fonts["kicker"], red_rgb, tracking=2)
        h1_lay = draw_text_layer(act["h1"], fonts["hero"], ink_rgb)
        h2_lay = draw_text_layer(act["h2"], fonts["hero"], ink_rgb)
        desc_lay = draw_text_layer(act["desc"], fonts["desc"], muted_rgb)
        pills_lay = draw_pills_layer(act["pills"], fonts["pill"], pill_bg, pill_bd, ink_rgb)

        paste_faded(im, kick_lay, (96, 290), p_kick, dy=16)
        # Accent rule under kicker
        rule_w = int(68 * p_kick)
        if rule_w > 0:
            d.rectangle([96, 338, 96 + rule_w, 342], fill=red_rgb + (255,))

        paste_faded(im, h1_lay, (94, 376), p_h1, dy=26)
        paste_faded(im, h2_lay, (94, 488), p_h2, dy=26)
        paste_faded(im, desc_lay, (96, 636), p_desc, dy=18)
        paste_faded(im, pills_lay, (94, 718), p_pills, dy=16)

        # Footer meta
        foot_lay = draw_text_layer("Android · Open Source · github.com/burgessjp/AI-News-Hub", fonts["footer"], muted_rgb)
        im.alpha_composite(foot_lay, (96, LH - 102))

        im.convert("RGB").save(out_path, "JPEG", quality=93, subsampling=0)

    print(f"rendered {seg}: {n_frames} frames")


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    build_phone_assets()
    icon_img = load_brand_icon(44)
    fonts = {
        "brand": make_font(FONT_MONO, 22),
        "kicker": make_font(FONT_MONO, 22),
        "hero": make_font(FONT_SERIF_BOLD, 92),
        "desc": make_font(FONT_SANS, 28),
        "pill": make_font(FONT_SANS, 21),
        "footer": make_font(FONT_MONO, 19),
    }
    for act in ACTS:
        render_act(act, icon_img, fonts)
    print("showcase frames done.")


if __name__ == "__main__":
    main()
