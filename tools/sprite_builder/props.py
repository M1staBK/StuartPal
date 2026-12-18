"""Props for the watch-the-screen scene and the silly bits: couch (seen from behind), popcorn bucket, banana, peel, popcorn kernel.
   python3 props.py <outdir>      (everything is drawn at 4x and box-downsampled to the shipped 2x)"""
import sys, math
import numpy as np, cv2
from PIL import Image

OUT = sys.argv[1] if len(sys.argv) > 1 else 'props_out'
SS = 4          # supersample
PX = 2          # shipped pixels per logical pixel


def canvas(w, h):
    return np.zeros((h * PX * SS, w * PX * SS, 4), np.float32)


def grid(w, h):
    y, x = np.mgrid[0:h * PX * SS, 0:w * PX * SS].astype(np.float32) / (PX * SS)
    return x, y


def over(dst, rgb, a):
    a = np.clip(a, 0, 1)[..., None]
    dst[..., :3] = rgb * a + dst[..., :3] * (1 - a * 1.0) * 1.0 if False else dst[..., :3] * (1 - a) + rgb * a
    dst[..., 3:4] = a + dst[..., 3:4] * (1 - a)


def rrect_sd(x, y, x0, y0, x1, y1, r):
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    qx = np.abs(x - cx) - ((x1 - x0) / 2 - r); qy = np.abs(y - cy) - ((y1 - y0) / 2 - r)
    return np.sqrt(np.maximum(qx, 0) ** 2 + np.maximum(qy, 0) ** 2) + np.minimum(np.maximum(qx, qy), 0) - r


def col(h):
    return np.array([int(h[i:i + 2], 16) / 255 for i in (1, 3, 5)], np.float32)


def vgrad(y, y0, y1, c0, c1):
    t = np.clip((y - y0) / (y1 - y0), 0, 1)[..., None]
    return c0 * (1 - t) + c1 * t


def fin(img):
    h, w = img.shape[:2]
    out = cv2.resize(img, (w // SS, h // SS), interpolation=cv2.INTER_AREA)
    a = out[..., 3:4]
    rgb = np.where(a > 1e-4, out[..., :3] / np.maximum(a, 1e-4), 0)       # un-premultiply for PNG
    return np.dstack([np.clip(rgb, 0, 1), np.clip(a, 0, 1)])


def save(name, img):
    arr = (fin(img) * 255 + 0.5).astype(np.uint8)
    Image.fromarray(arr, 'RGBA').save(f'{OUT}/{name}.png', optimize=True)


# ------------------------------------------------------------------ couch, seen from behind (logical 600 x 215)
def couch():
    W, H = 600, 215
    im = canvas(W, H); x, y = grid(W, H)
    base_c, dark_c, light_c = col('#2F7580'), col('#1F5560'), col('#4FA0A8')
    # legs
    for lx in (46, 536):
        sd = rrect_sd(x, y, lx - 9, 180, lx + 9, 214, 4)
        over(im, vgrad(y, 180, 214, col('#5B3A22'), col('#3A2314')), (sd < 0).astype(np.float32))
    # base / skirt between the arms
    sd = rrect_sd(x, y, 70, 118, 530, 192, 12)
    over(im, vgrad(y, 118, 192, base_c * 0.85, dark_c * 0.8), (sd < 0).astype(np.float32))
    # backrest: three puffy cushions with piping
    for i, (x0, x1) in enumerate([(48, 204), (200, 400), (396, 552)]):
        sd = rrect_sd(x, y, x0, 0, x1, 134, 34)
        m = (sd < 0).astype(np.float32)
        cx = (x0 + x1) / 2
        puff = np.clip(1 - ((x - cx) / ((x1 - x0) / 2)) ** 2, 0, 1)
        shade = 0.62 + 0.45 * puff ** 0.7 - 0.10 * np.clip((y - 90) / 44, 0, 1)
        top_hi = np.clip(1 - y / 30, 0, 1) * 0.25
        c = base_c * shade[..., None] + top_hi[..., None] * light_c
        over(im, c, m)
        edge = np.clip(1 + sd / 2.0, 0, 1) * (sd < 0)                  # darker rim = piping
        over(im, dark_c * 0.7, edge * 0.55 * m)
        # button tuft
        for by in (44, 92):
            d = np.hypot(x - cx, y - by)
            over(im, dark_c * 0.6, (d < 5.0).astype(np.float32) * 0.9)
            over(im, light_c, (np.hypot(x - cx + 1.5, y - by + 1.5) < 1.6).astype(np.float32) * 0.6)
    # armrests (rolled arms): top lower than the backrest
    for x0, x1 in ((0, 84), (516, 600)):
        sd = rrect_sd(x, y, x0, 44, x1, 196, 38)
        m = (sd < 0).astype(np.float32)
        cx = (x0 + x1) / 2
        puff = np.clip(1 - ((x - cx) / 42) ** 2, 0, 1)
        shade = 0.66 + 0.42 * puff ** 0.7 - 0.10 * np.clip((y - 130) / 66, 0, 1)
        c = base_c * shade[..., None] + (np.clip(1 - (y - 44) / 26, 0, 1) * 0.22)[..., None] * light_c
        over(im, c, m)
        over(im, dark_c * 0.7, np.clip(1 + sd / 2.0, 0, 1) * (sd < 0) * 0.5)
    # soft shadow where backrest meets the base
    sh = np.clip(1 - np.abs(y - 134) / 10, 0, 1) * ((x > 70) & (x < 530))
    over(im, np.zeros(3, np.float32), sh * 0.22 * (im[..., 3] > 0.5))
    save('couch_back', im)


# ------------------------------------------------------------------ popcorn bucket (logical 96 x 130)
def bucket():
    W, H = 96, 130
    im = canvas(W, H); x, y = grid(W, H)
    # popcorn heap on top
    rng = np.random.default_rng(3)
    for _ in range(34):
        cx, cy, r = rng.uniform(14, 82), rng.uniform(6, 34), rng.uniform(8, 12)
        for k in range(4):
            ox, oy = rng.uniform(-r * .5, r * .5, 2)
            d = np.hypot(x - cx - ox, y - cy - oy)
            m = (d < r * 0.62).astype(np.float32)
            sh = 0.92 + 0.12 * np.clip((cy + oy - y) / r, -1, 1)
            over(im, col('#FFF3C9') * sh[..., None] if False else (col('#FFF3C9')[None, None, :] * sh[..., None]), m)
            over(im, col('#E8B64A'), m * np.clip((d - r * 0.46) / (r * 0.16), 0, 1) * 0.55)
    # bucket body: tapered, red and white stripes
    top, bot = 34, 128
    t = np.clip((y - top) / (bot - top), 0, 1)
    halfw = 40 - 8 * t
    inside = (np.abs(x - 48) < halfw) & (y >= top) & (y <= bot)
    stripe = (np.floor((x - 48 + 60) / 12.5) % 2 == 0)
    base = np.where(stripe[..., None], col('#D7263D')[None, None, :], col('#FFFFFF')[None, None, :])
    sh = 0.72 + 0.38 * np.clip(1 - ((x - 48) / (halfw + 1)) ** 2, 0, 1) ** 0.6 + 0.05
    over(im, base * np.clip(sh, 0, 1.1)[..., None], inside.astype(np.float32))
    # rim
    rim = rrect_sd(x, y, 5, top - 6, 91, top + 8, 6)
    over(im, vgrad(y, top - 6, top + 8, col('#F7F7F7'), col('#CFCFCF')), (rim < 0).astype(np.float32))
    over(im, col('#9A1B2B'), np.clip(1 + rim / 1.6, 0, 1) * (rim < 0) * 0.5)
    save('bucket', im)


# ------------------------------------------------------------------ banana (logical 120 x 120) and peel
def _stroke(x, y, pts, widths):
    """distance-based variable-width stroke along a polyline -> (inside mask, signed side -1..1, along 0..1)"""
    best = np.full(x.shape, 1e9, np.float32); side = np.zeros(x.shape, np.float32); along = np.zeros(x.shape, np.float32)
    inside = np.zeros(x.shape, bool)
    n = len(pts)
    for i in range(n - 1):
        p0, p1 = np.array(pts[i]), np.array(pts[i + 1])
        d = p1 - p0; L = np.hypot(*d) + 1e-6; u = d / L; nrm = np.array([-u[1], u[0]])
        t = np.clip(((x - p0[0]) * u[0] + (y - p0[1]) * u[1]) / L, 0, 1)
        qx, qy = p0[0] + t * d[0], p0[1] + t * d[1]
        dist = np.hypot(x - qx, y - qy)
        w = widths[i] * (1 - t) + widths[i + 1] * t
        sd = ((x - qx) * nrm[0] + (y - qy) * nrm[1]) / np.maximum(w, 1e-3)
        ok = (dist < w) & (dist / np.maximum(w, 1e-3) < best)
        best = np.where(ok, dist / np.maximum(w, 1e-3), best); side = np.where(ok, sd, side)
        along = np.where(ok, (i + t) / (n - 1), along); inside |= ok
    return inside, side, along


def banana():
    W = H = 120
    im = canvas(W, H); x, y = grid(W, H)
    pts = [(14 + 92 * (t) , 26 + 70 * math.sin(math.pi * t * 0.92 + 0.35) * 0 ) for t in np.linspace(0, 1, 2)]
    # curved centre line: a bowl-shaped arc from upper-left to upper-right
    ts = np.linspace(0, 1, 48)
    pts = [(60 + 70 * math.cos(math.radians(138 - 96 * t)), 6 + 70 * math.sin(math.radians(138 - 96 * t))) for t in ts]   # one smooth circular arc
    widths = [1.5 + 15.5 * math.sin(math.pi * min(max(t, 0.03), 0.97)) ** 0.55 for t in ts]
    inside, side, along = _stroke(x, y, pts, widths)
    # shading across the width: light from the upper left, darker rim and a ridge line
    shade = 0.95 - 0.30 * side + 0.10 * np.cos(side * 2.2)
    c = col('#FFD83A')[None, None, :] * np.clip(shade, 0.55, 1.15)[..., None]
    over(im, c, inside.astype(np.float32))
    over(im, col('#B88A14'), (inside & (np.abs(np.abs(side) - 0.97) < 0.07)).astype(np.float32) * 0.55)
    over(im, col('#C79A1C'), (inside & (np.abs(side - 0.05) < 0.04)).astype(np.float32) * 0.35)   # ridge
    over(im, col('#4B3A12'), (inside & ((along < 0.045) | (along > 0.955))).astype(np.float32))     # dark tips
    over(im, col('#7A5E1E'), (inside & (along > 0.035) & (along < 0.07)).astype(np.float32) * 0.6)  # stalk
    save('banana', im)


def peel():
    W, H = 120, 70
    im = canvas(W, H); x, y = grid(W, H)
    # three drooping strips hanging from a stalk, plus a little ground shadow
    over(im, np.zeros(3, np.float32), (np.hypot((x - 60) / 52, (y - 60) / 7) < 1).astype(np.float32) * 0.18)
    for ang, ln in ((-62, 46), (62, 46), (-12, 40), (14, 38)):
        a = math.radians(ang)
        ts = np.linspace(0, 1, 16)
        pts = [(60 + math.sin(a) * ln * t + math.sin(a) * 6 * t * t * (1 if ang > 0 else -1) * 0, 34 + math.cos(a) * ln * 0.55 * t + 18 * t * t) for t in ts]
        widths = [7.5 - 3.0 * t for t in ts]
        ins, side, along = _stroke(x, y, pts, widths)
        sh = np.clip(0.95 - 0.25 * side, 0.6, 1.1)
        over(im, col('#F4C928')[None, None, :] * sh[..., None], ins.astype(np.float32))
        over(im, col('#6B5310'), (ins & (along > 0.88)).astype(np.float32) * 0.85)
        over(im, col('#B8921A'), (ins & (np.abs(np.abs(side) - 0.96) < 0.08)).astype(np.float32) * 0.5)
    m = rrect_sd(x, y, 52, 24, 68, 44, 6) < 0
    over(im, col('#E5B91F'), m.astype(np.float32))
    over(im, col('#8A6A12'), (rrect_sd(x, y, 54, 22, 66, 30, 3) < 0).astype(np.float32) * 0.9)
    save('peel', im)


def kernel():
    W = H = 28
    im = canvas(W, H); x, y = grid(W, H)
    for cx, cy, r in ((10, 15, 7.5), (18, 13, 7.0), (14, 9, 6.5), (14, 19, 6.0)):
        d = np.hypot(x - cx, y - cy); m = (d < r).astype(np.float32)
        over(im, col('#FFF6D8') * (0.88 + 0.16 * np.clip((cy - y) / r, -1, 1))[..., None], m)
        over(im, col('#E0A93E'), np.clip((d - r * 0.62) / (r * 0.2), 0, 1) * m * 0.45)
    save('kernel', im)


if __name__ == '__main__':
    import os
    os.makedirs(OUT, exist_ok=True)
    couch(); bucket(); banana(); peel(); kernel()
    print('props written to', OUT)
