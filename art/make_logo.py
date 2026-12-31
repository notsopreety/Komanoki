"""Draws the Komanoki mark and writes every icon the app and README use.

The crown is one rounded shape cut into manga panels. The gutters between the panels are the
branches, and they meet the trunk below. Needs shapely; PNGs need rsvg-convert.
Run from the repository root: python3 art/make_logo.py
"""
import subprocess
from pathlib import Path
from shapely.affinity import affine_transform
from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import unary_union

GREEN, DEEP, CREAM, CORAL = "#2F6B4F", "#173B2B", "#F6F1E4", "#F2704E"
RES = Path("app/src/main/res")


def soften(shape, r):
    return shape.buffer(-r, quad_segs=12).buffer(r, quad_segs=12)


# The mark lives in a 100 x 100 square.
crown = unary_union([Point(50, 31).buffer(27, 48), Point(29, 44).buffer(21, 48), Point(71, 44).buffer(21, 48)])
crown = crown.union(box(29, 44, 71, 65)).buffer(14, quad_segs=32).buffer(-14, quad_segs=32)
gutters = unary_union([
    LineString([(50, 100), (50, 47), (62, -5)]).buffer(2.3, cap_style="flat", join_style="mitre"),
    LineString([(50, 58), (0, 33)]).buffer(2.3, cap_style="flat"),
    LineString([(50, 47), (100, 26)]).buffer(2.3, cap_style="flat"),
])
panels = [soften(p, 2.6) for p in crown.difference(gutters).geoms]
panels = sorted((p for p in panels if p.area > 20), key=lambda p: (p.centroid.y, p.centroid.x))
trunk = soften(Polygon([(45, 70), (55, 70), (57.5, 94), (42.5, 94)]), 3)


def path(shape, k=1.0, dx=0.0, dy=0.0):
    shape = shape.simplify(0.04)
    pts = [f"{x * k + dx:.2f},{y * k + dy:.2f}" for x, y in shape.exterior.coords[:-1]]
    return "M" + "L".join(pts) + "Z"


def shapes(leaf, accent, wood):
    top = max(panels, key=lambda p: p.centroid.x - p.centroid.y)
    return [(p, accent if p is top else leaf) for p in panels] + [(trunk, wood)]


def svg(size, items, k, dx, dy, back=""):
    body = "".join(f'<path fill="{c}" d="{path(s, k, dx, dy)}"/>' for s, c in items)
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {size} {size}" width="{size}" height="{size}">{back}{body}</svg>\n'


def vector(size, items, k, dx, dy, dp=None):
    body = "".join(f'    <path android:fillColor="{c}" android:pathData="{path(s, k, dx, dy)}" />\n' for s, c in items)
    dp = dp or size
    return (f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{dp}dp" android:height="{dp}dp"\n'
            f'    android:viewportWidth="{size}" android:viewportHeight="{size}">\n{body}</vector>\n')


def write(p, text):
    Path(p).write_text(text)


colour = shapes(CREAM, CORAL, CREAM)
# Adaptive icon: the visible part is the middle 66 of 108.
k = 0.56
at = (54 - 50 * k, 54 - 49 * k)
write(RES / "drawable/ic_launcher_foreground.xml", vector(108, colour, k, *at))
write(RES / "drawable/ic_launcher_monochrome.xml", vector(108, shapes("#000", "#000", "#000"), k, *at))
write(RES / "drawable/ic_notification.xml", vector(24, shapes("#FFF", "#FFF", "#FFF"), 0.24, 0, 0.3))
# A badge that reads on light and dark alike.
badge = '<rect width="512" height="512" rx="148" fill="%s"/>' % GREEN
write("art/icon.svg", svg(512, colour, 3.7, 256 - 185, 256 - 181, badge))
write("art/mark.svg", svg(100, shapes(GREEN, CORAL, DEEP), 1, 0, 0))
disc = [(Point(50, 50).buffer(50, 48), GREEN)]
small = [(affine_transform(s, [0.62, 0, 0, 0.62, 19, 19.6]), c) for s, c in colour]
write(RES / "drawable/logo.xml", vector(100, disc + small, 1, 0, 0, 136))
for name, px in (("icon", 512), ("mark", 512)):
    subprocess.run(["rsvg-convert", "-w", str(px), f"art/{name}.svg", "-o", f"art/{name}.png"], check=True)
