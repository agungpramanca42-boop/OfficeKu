#!/usr/bin/env python3
"""Generate OfficeKu launcher icons (adaptive foreground + monochrome) and in-app logo.

OfficeKu rebrand: a clean white document sheet with a folded corner and a bold "K",
on a deep-teal tile (background colour in res/values/ic_launcher_background.xml).
Replaces the upstream Libreon fox. Run from the repo root; needs Pillow.
"""
from PIL import Image, ImageDraw, ImageFont
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
NAVY = (15, 44, 76, 255)
TEAL = (14, 116, 144, 255)
ORANGE = (234, 88, 12, 255)
WHITE = (255, 255, 255, 255)
LINE = (148, 184, 205, 255)
SIZES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}


def draw_icon(size, monochrome=False):
    """Document sheet centred in the adaptive-icon safe zone (~66% of the canvas)."""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    s = size / 432.0
    # Sheet bounds
    x0, y0, x1, y1 = 126 * s, 84 * s, 306 * s, 348 * s
    fold = 52 * s
    sheet = (0, 0, 0, 255) if monochrome else WHITE
    outline = (0, 0, 0, 255) if monochrome else NAVY
    # Sheet with folded top-right corner
    d.polygon(
        [(x0, y0), (x1 - fold, y0), (x1, y0 + fold), (x1, y1), (x0, y1)],
        fill=sheet, outline=outline, width=max(2, int(10 * s)),
    )
    # Fold triangle
    d.polygon(
        [(x1 - fold, y0), (x1 - fold, y0 + fold), (x1, y0 + fold)],
        fill=(0, 0, 0, 255) if monochrome else TEAL,
        outline=outline, width=max(2, int(6 * s)),
    )
    if monochrome:
        # Cut the K out of the silhouette
        mask = Image.new("L", (size, size), 0)
        md = ImageDraw.Draw(mask)
        font = ImageFont.truetype(FONT, int(150 * s))
        md.text((size / 2, 238 * s), "K", font=font, fill=255, anchor="mm")
        alpha = img.split()[3]
        from PIL import ImageChops
        img.putalpha(ImageChops.subtract(alpha, mask))
        return img
    # Text lines
    for i, w in enumerate((104, 78)):
        ly = (150 + i * 34) * s
        d.rounded_rectangle([158 * s, ly, (158 + w) * s, ly + 15 * s],
                            radius=7 * s, fill=LINE)
    # Bold K
    font = ImageFont.truetype(FONT, int(132 * s))
    d.text((216 * s, 282 * s), "K", font=font, fill=NAVY, anchor="mm")
    # Orange accent dot (scan/edit cue)
    r = 17 * s
    d.ellipse([306 * s - r, 348 * s - r, 306 * s + r, 348 * s + r], fill=ORANGE,
              outline=WHITE, width=max(2, int(6 * s)))
    return img


def main():
    for density, size in SIZES.items():
        folder = os.path.join(ROOT, "app/src/main/res", f"mipmap-{density}")
        os.makedirs(folder, exist_ok=True)
        draw_icon(size).save(os.path.join(folder, "ic_launcher_foreground.png"))
        draw_icon(size, monochrome=True).save(
            os.path.join(folder, "ic_launcher_monochrome.png"))
    logo_dir = os.path.join(ROOT, "app/src/main/res/drawable-nodpi")
    draw_icon(768).save(os.path.join(logo_dir, "officeku_logo.png"))
    print("OfficeKu icons written")


if __name__ == "__main__":
    main()
