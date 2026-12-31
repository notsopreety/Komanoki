"""README banner (1600 x 480). Needs Pillow and rsvg-convert, after make_logo.py.
Usage: python3 art/make_banner.py /path/to/a/Japanese/font
"""
import io, subprocess, sys
from PIL import Image, ImageDraw, ImageFont

GREEN, DEEP, CREAM, CORAL = "#2F6B4F", "#173B2B", "#F6F1E4", "#F2704E"
FLEX = "app/src/main/res/font/google_sans_flex.ttf"


def flex(size, weight):
    f = ImageFont.truetype(FLEX, size)
    axes = f.get_variation_axes()
    f.set_variation_by_axes([weight if b"eight" in a["name"] else a["default"] for a in axes])
    return f


def mark(px):
    svg = open("art/icon.svg").read()
    svg = svg[:svg.index("<rect")] + svg[svg.index("/>", svg.index("<rect")) + 2:]
    png = subprocess.run(["rsvg-convert", "-w", str(px)], input=svg.encode(), capture_output=True, check=True).stdout
    return Image.open(io.BytesIO(png)).convert("RGBA")


def draw(w, h, name):
    img = Image.new("RGB", (w, h), GREEN)
    d = ImageDraw.Draw(img)
    # Slanted gutters, as on a manga page.
    d.polygon([(w * .80, 0), (w, 0), (w, h * .46), (w * .757, h * .60)], fill=DEEP)
    d.polygon([(w * .754, h * .645), (w, h * .505), (w, h), (w * .70, h)], fill=CORAL)
    m = mark(int(h * .86))
    img.paste(m, (int(w * .02), int(h * .07)), m)
    x, y, k = w * .335, h * .22, h / 480
    d.text((x, y), "Komanoki", font=flex(int(118 * k), 800), fill=CREAM)
    d.text((x + 6, y + 140 * k), "コマの木", font=ImageFont.truetype(sys.argv[1], int(44 * k)), fill="#BFD8C9")
    d.text((x + 4, y + 212 * k), "Every panel is a leaf.", font=flex(int(46 * k), 500), fill=CREAM)
    img.save(f"art/{name}.png", optimize=True)


draw(1600, 480, "banner")
