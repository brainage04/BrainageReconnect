"""Drawing kit for the mod icons: alpha compositing, integer NEAREST scaling and
flat raster primitives, using only the standard library (see pngio.py).

The house icon scripts (docs/icon/provenance/pixel2/render.py) do the same work with
Pillow. This kit keeps the same rules - native pixel grid, integer NEAREST enlargement,
alpha compositing in source-over order, no interpolation, no antialiasing - so the
compositions are byte-for-byte deterministic and the icon can be regenerated anywhere
with a plain python3.
"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from pngio import Img, decode_png, write_png, scale  # noqa: F401  (re-exported)


def load(data):
    return decode_png(data)[0]


def canvas(w=32, h=None):
    return Img(w, h or w)


def over(dst, src, pos=(0, 0)):
    """Source-over alpha composite of src onto dst at pos, integer only."""
    ox, oy = pos
    for y in range(src.h):
        ty = oy + y
        if not 0 <= ty < dst.h:
            continue
        for x in range(src.w):
            tx = ox + x
            if not 0 <= tx < dst.w:
                continue
            sr, sg, sb, sa = src.get(x, y)
            if sa == 0:
                continue
            if sa == 255:
                dst.set(tx, ty, (sr, sg, sb, 255))
                continue
            dr, dg, db, da = dst.get(tx, ty)
            # Straight (non-premultiplied) source-over.
            na = sa + da * (255 - sa) // 255
            if na == 0:
                dst.set(tx, ty, (0, 0, 0, 0))
                continue
            nr = (sr * sa + dr * da * (255 - sa) // 255) // na
            ng = (sg * sa + dg * da * (255 - sa) // 255) // na
            nb = (sb * sa + db * da * (255 - sa) // 255) // na
            dst.set(tx, ty, (nr, ng, nb, na))


def rot90ccw(src):
    out = Img(src.h, src.w)
    for y in range(src.h):
        for x in range(src.w):
            out.set(y, src.w - 1 - x, src.get(x, y))
    return out


def rect(img, x0, y0, x1, y1, rgba):
    """Filled rectangle, inclusive coordinates."""
    for y in range(min(y0, y1), max(y0, y1) + 1):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            img.set(x, y, rgba)


def poly(img, points, rgba):
    """Even-odd scanline polygon fill on pixel centres (x+0.5, y+0.5)."""
    if len(points) < 3:
        return
    ys = [p[1] for p in points]
    ymin, ymax = int(min(ys)), int(max(ys))
    for y in range(ymin, ymax + 1):
        sy = y + 0.5
        xs = []
        n = len(points)
        for i in range(n):
            x0, y0 = points[i]
            x1, y1 = points[(i + 1) % n]
            if y0 == y1:
                continue
            lo, hi = min(y0, y1), max(y0, y1)
            if lo <= sy < hi:
                xs.append(x0 + (sy - y0) * (x1 - x0) / (y1 - y0))
        xs.sort()
        for i in range(0, len(xs) - 1, 2):
            xa = int(round(xs[i] - 0.5))
            xb = int(round(xs[i + 1] - 0.5)) - 1
            for x in range(xa, xb + 1):
                img.set(x, y, rgba)


def ellipse(img, x0, y0, x1, y1, rgba):
    """Filled ellipse inscribed in the inclusive pixel box."""
    cx, cy = (x0 + x1) / 2.0, (y0 + y1) / 2.0
    rx, ry = (x1 - x0) / 2.0 + 0.5, (y1 - y0) / 2.0 + 0.5
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            dx = (x + 0.5 - cx - 0.5) / rx
            dy = (y + 0.5 - cy - 0.5) / ry
            if dx * dx + dy * dy <= 1.0:
                img.set(x, y, rgba)


def expand(img, size=512):
    """Integer NEAREST enlargement to `size` (must be an exact multiple)."""
    if size % img.w:
        raise ValueError("cannot enlarge %dx%d to %d without resampling" % (img.w, img.h, size))
    return scale(img, size // img.w)


def box_downscale(img, w, h):
    """Area-average reduction to w x h, in premultiplied alpha so edges do not fringe.

    The only resampling step in this pipeline, and only ever used to bring an existing
    asset onto the 128 px working grid (the house icons do the same with Lanczos for their
    128 px in-jar copies).
    """
    sx, sy = img.w / w, img.h / h
    out = Img(w, h)
    for oy in range(h):
        y0, y1 = oy * sy, (oy + 1) * sy
        for ox in range(w):
            x0, x1 = ox * sx, (ox + 1) * sx
            ar = ag = ab = aa = wsum = 0.0
            for yy in range(int(y0), min(int(y1) + 1, img.h)):
                wy = min(y1, yy + 1) - max(y0, yy)
                if wy <= 0:
                    continue
                for xx in range(int(x0), min(int(x1) + 1, img.w)):
                    wx = min(x1, xx + 1) - max(x0, xx)
                    if wx <= 0:
                        continue
                    weight = wx * wy
                    r, g, b, a = img.get(xx, yy)
                    af = a / 255.0
                    ar += r * af * weight
                    ag += g * af * weight
                    ab += b * af * weight
                    aa += a * weight
                    wsum += weight
            if wsum == 0:
                continue
            a = aa / wsum
            if a <= 0:
                out.set(ox, oy, (0, 0, 0, 0))
                continue
            out.set(ox, oy, (round(ar * 255 / aa), round(ag * 255 / aa), round(ab * 255 / aa),
                             round(a)))
    return out
