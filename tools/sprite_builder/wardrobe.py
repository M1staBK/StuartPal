"""3D wardrobe: lit surfaces of revolution on his body, one WebP per turn frame (app/src/main/assets/wear)."""
import re, numpy as np, cv2
from PIL import Image
from multiprocessing import Pool
A = '../../app/src/main/assets'
S, TOP = 3, -120
X, Y = np.meshgrid((np.arange(324 * S) + .5) / S, (np.arange(630 * S) + .5) / S + TOP)
YAWS = [-50 + 5 * i for i in range(29)] + [100 + 10 * i for i in range(9)]
L = np.array([-.5, -.45, .74]); L /= np.linalg.norm(L)
al = np.array(Image.open(f'{A}/body_10.png').split()[-1]) > 127
ys = np.arange(26, 480)
hw = [(lambda i: (i[-1] - i[0] + 1) / 4 if len(i) else 0)(np.flatnonzero(al[y * 2, 80:568])) if y < 510 else 0 for y in ys]
BH = np.interp(Y[:, 0], ys, hw); BH[(BH < 20) | (Y[:, 0] < 27)] = 0
spec = open('../../app/src/main/java/com/stuartpal/Spec.kt').read()
arr = lambda n: [float(v.strip().rstrip('f')) for v in re.search(n + r' = floatArrayOf\(([^)]*)\)', spec)[1].split(',')]
HX, HR = arr('HOLE_CX'), arr('HOLE_RX')

def shell(half, cx, psi, back=False):
    nx = (X - cx[:, None]) / np.maximum(half, 1e-3)[:, None]
    m = (np.abs(nx) <= 1) & (half[:, None] > .5)
    nx = np.clip(nx, -1, 1); a = np.arcsin(nx)
    th = ((np.pi - a if back else a) - psi + np.pi) % (2 * np.pi) - np.pi
    sl = np.clip(-np.gradient(half) * S, -3, 3)[:, None]; ny = sl / np.sqrt(1 + sl * sl); k = np.sqrt(1 - ny * ny)
    d = np.clip(nx * k * L[0] + ny * L[1] + np.sqrt(1 - nx * nx) * k * L[2], 0, 1)
    return m, th, d

grow = lambda k: np.where(BH > 0, BH + k, 0)          # adding to 0 used to leave a line under him
HOODIES = [(206, 36, 50), (58, 122, 218), (36, 36, 44), (34, 148, 88), (122, 70, 190)]
JERSEYS = [((200, 28, 46), (244, 243, 240), 0, (244, 243, 240)), ((34, 88, 190), (244, 243, 240), 1, (244, 243, 240)),
           ((24, 132, 76), (244, 243, 240), 2, (244, 243, 240)), ((248, 196, 32), (30, 58, 132), 0, (30, 58, 132)),
           ((28, 28, 34), (244, 243, 240), 1, (30, 30, 36)), ((108, 178, 236), (244, 243, 240), 0, (36, 48, 92))]
def star(t, y, a, b, r, points=5):
    dx = (t - a) * 116; dy = y - b
    return np.hypot(dx, dy) < r * (1 - .52 * np.abs(np.sin(np.arctan2(dx, -dy) * points / 2)))
def fill(*c): return np.full(X.shape + (3,), c, np.float32)
def put(img, m, c): img[m] = c
class Out:
    def __init__(s): s.c = np.zeros(X.shape + (3,), np.float32); s.a = np.zeros(X.shape, np.float32)
    def add(s, col, m, d=None, gloss=.08, alpha=1.0):
        if d is not None:
            col = col * (.42 + .72 * d)[..., None] + 255 * gloss * (d ** 16)[..., None]
        s.c[m] = s.c[m] * (1 - alpha) + np.clip(col[m], 0, 255) * alpha
        s.a[m] = s.a[m] * (1 - alpha) + alpha

def outfit(name, t, y):
    u = np.abs(t); top = 236 + 36 * np.maximum(0, np.cos(t))
    dot = lambda a, b, r: ((t - a) * 116) ** 2 + (y - b) ** 2 < r * r
    v = lambda w, depth: u < w * (1 - (y - 268) / depth)
    white, gold = (244, 243, 240), (238, 184, 48)
    if name == 'tux':
        c = fill(32, 32, 42); put(c, v(.8, 130), (58, 58, 76)); put(c, v(.52, 100), white)
        put(c, (u < .22) & (np.abs(y - 280) < 3 + u * 42), (16, 16, 20))
        for b in (318, 338): put(c, dot(0, b, 4), (28, 28, 34))
        put(c, (np.abs(t - .7) < .13) & (np.abs(y - 322) < 4), (232, 58, 80))
    elif name.startswith('hoodie'):
        base = np.array(HOODIES[int(name[6:] or 1) - 1]); c = fill(*base)
        pk = (u < .5 + (y - 348) / 160) & (y > 346) & (y < 394)
        put(c, pk, base * .86); put(c, pk & (y < 350), base * .55)
        put(c, y < top + 16, base * .78); put(c, (y > top + 16) & (y < top + 20), base * .55)
        put(c, y > 410, base * .72); put(c, (y > 410) & (np.sin(t * 70) > .5), base * .55)
        for s in (-.13, .13): put(c, ((np.abs(t - s) < .022) & (y < 326)) | dot(s, 329, 4.5), white)
    elif name.startswith('jersey'):
        base, alt, kind, shorts = JERSEYS[int(name[6:] or 1) - 1]; c = fill(*base)
        if kind == 1: put(c, np.sin(t * 13) > .1, alt)
        if kind == 2: put(c, ((y - 304) % 36 < 15) & (y > 304), alt)
        trim = alt if kind == 0 else gold
        put(c, (y < top + 11) | (v(.3, 40) & (y < top + 20)), trim); put(c, y < top + 5, np.array(base) * .6)
        put(c, dot(.55, 322, 14), gold); put(c, dot(.55, 322, 10), base)
        put(c, y > 392, shorts); put(c, (y > 392) & (y < 396), np.array(shorts) * .6)
        put(c, (np.abs(u - 1.45) < .07) & (y > 396), trim); put(c, (u < .02) & (y > 414), np.array(shorts) * .6)
    elif name == 'space':
        c = fill(230, 233, 240); put(c, np.abs(u - .9) < .02, (160, 168, 186))
        put(c, y < top + 15, (150, 156, 172)); put(c, (y < top + 15) & (np.sin(t * 40) > .6), (92, 98, 116))
        panel = (u < .5) & (y > 303) & (y < 350); put(c, panel, (66, 72, 90))
        for s, k in ((-.27, (236, 70, 70)), (0, (80, 212, 122)), (.27, (72, 152, 246))): put(c, dot(s, 318, 6.5), k)
        put(c, panel & (np.abs(y - 338) < 3) & (u < .38), (182, 192, 214))
        put(c, (y > 372) & (y < 386), (242, 132, 40)); put(c, dot(-.78, 314, 11), (48, 84, 196))
    elif name == 'cowboy':
        c = fill(182, 46, 42); put(c, np.sin(t * 28) > .55, (146, 32, 36)); put(c, (y % 18) < 5, (132, 30, 34))
        edge = .34 + (y - 270) * .0015; put(c, u > edge, (132, 82, 40)); put(c, (u > edge) & (u < edge + .05), (80, 46, 22))
        put(c, (u < .8) & (y < top + 8 + 36 * (1 - u / .8)), (214, 38, 44))
        put(c, dot(.68, 328, 10), gold); put(c, dot(.68, 328, 4), (150, 108, 20))
        put(c, y > 376, (58, 34, 20)); put(c, (u < .15) & (y > 373) & (y < 395), gold); put(c, (u < .08) & (y > 378) & (y < 390), (58, 34, 20))
        put(c, y > 394, (64, 100, 146))
    elif name == 'labcoat':
        c = fill(240, 242, 246); put(c, v(.55, 150), (188, 196, 208)); put(c, v(.4, 135), (86, 148, 214))
        put(c, (u < .018) & (y > 396), (170, 176, 188))
        for b in (368, 392, 416): put(c, dot(.1, b, 4.5), (120, 128, 146))
        put(c, (np.abs(t - .68) < .24) & (np.abs(y - 345) < 2), (150, 158, 174))
        put(c, (np.abs(t - .6) < .035) & (y > 325) & (y < 346), (40, 70, 190)); put(c, (np.abs(t - .73) < .035) & (y > 329) & (y < 346), (210, 50, 50))
    elif name == 'ninja':
        c = fill(36, 38, 50); put(c, (u > 1.05) & (y < top + 44), (62, 66, 86))
        for s in (1, -1):
            line = np.abs(t * s - (y - 270) / 120 + .45)
            put(c, (line < .09) & (y < 350), (74, 78, 100)); put(c, (line < .012) & (y < 350), (18, 18, 24))
        put(c, star(t, y, -.55, 318, 15, 4), (196, 204, 220)); put(c, dot(-.55, 318, 3.5), (40, 42, 54))
        belt = (y > 350) & (y < 378); put(c, belt, (192, 30, 46)); put(c, belt & ((y - 350) % 9 < 1.6), (122, 14, 28))
        put(c, dot(.42, 364, 13), (150, 18, 32))
        for s in (.34, .52): put(c, (np.abs(t - s - (y - 376) * .0015 * (1 if s > .4 else -1)) < .06) & (y >= 376) & (y < 416), (192, 30, 46))
        put(c, (y > 400) & ((y + t * 14) % 11 < 2.5), (66, 70, 90))
    elif name == 'sailor':
        c = fill(242, 244, 248); navy = (32, 52, 112)
        flap = (u < 1.3) & (y < top + 14 + 34 * np.maximum(0, 1 - u / .7)); put(c, flap, navy)
        put(c, flap & (y > top + 6 + 34 * np.maximum(0, 1 - u / .7)) & (y < top + 10 + 34 * np.maximum(0, 1 - u / .7)), white)
        put(c, dot(0, 322, 9) | ((u < .05 + (y - 322) * .003) & (y > 322) & (y < 354)), (210, 40, 52)); put(c, y > 392, navy)
    elif name == 'pyjama':
        c = fill(148, 196, 242); put(c, np.sin(t * 34) > .6, (232, 242, 252)); put(c, y < top + 8, (62, 104, 180))
        put(c, (u < .016) & (y > 280), (62, 104, 180))
        for b in (300, 332, 364, 396): put(c, dot(.08, b, 5), (62, 104, 180))
    elif name == 'varsity':
        cream = (242, 234, 212); navy = (28, 32, 58); c = fill(146, 24, 46); put(c, u > 1.2, cream)
        rib = (y < top + 15) | (y > 402); put(c, rib, navy)
        for lo in (4, 10): put(c, (y > top + lo) & (y < top + lo + 3), cream)
        for lo in (408, 418): put(c, (y > lo) & (y < lo + 4), cream)
        put(c, (u < .02) & ~rib, (86, 10, 28)); put(c, (u > 1.18) & (u < 1.22) & ~rib, navy)
        for b in (302, 328, 354, 380): put(c, dot(0, b, 5.5), cream); put(c, dot(0, b, 2.5), (140, 140, 150))
        put(c, (np.abs(u - .76 - (y - 372) * .004) < .035) & (y > 354) & (y < 392), cream)
        put(c, star(t, y, .55, 326, 27), cream); put(c, star(t, y, .55, 326, 20), navy)
    elif name == 'chef':
        c = fill(246, 246, 248); grey = (60, 62, 74)
        put(c, (np.abs(t - .38 - (y - 300) * .0003) < .016) & (y > 288) & (y < 396), (176, 178, 188))
        for b in (310, 338, 366):
            for s in (-.22, .22): put(c, dot(s, b, 5.5), grey)
        put(c, (u < .62) & (y < top + 4 + 32 * np.maximum(0, 1 - u / .62)), (206, 36, 46)); put(c, dot(0, top + 22, 8), (160, 22, 34))
        put(c, (y > 386) & (u < 1.15), (232, 232, 236)); put(c, (y > 384) & (y < 391), (150, 152, 166))
        put(c, y > 412, (230, 230, 232)); put(c, (y > 412) & ((np.sin(t * 24) > 0) ^ ((y % 12) < 6)), (52, 54, 66))
    grain = 1 + .035 * np.sin(t * 131) * np.sin(y * 2.3)
    return c * grain[..., None], y > top

def brim(o, cx, by, R, tilt, curl, col):
    q = (X - cx) / R; dy = (Y - (by - curl * q ** 4)) / tilt; e = q * q + dy * dy
    o.add(col * .5, q * q + (dy - 7 / tilt) ** 2 <= 1)
    o.add(col * (1.08 - .34 * q + .2 * dy - .24 * (e > .84) + .16 * ((e > .68) & (e < .74) & (np.sin(q * 70) > 0)))[..., None], e <= 1)

def shadow(o, psi, by, depth):
    m, th, d = shell(grow(.5), np.full(len(Y), 162.0), psi)
    fade = np.clip(1 - (Y - by) / depth, 0, 1)
    for lo, hi in ((0, .4), (.4, .75), (.75, 1.01)):
        o.add(fill(60, 20, 0), m & (fade > lo) & (fade <= hi) & (Y > by), alpha=.34 * (lo + hi) / 2)

def render(job):
    name, fi = job
    psi = np.radians(YAWS[fi]); o = Out(); back = Out()
    rows = Y[:, 0]; mid = np.full(len(rows), 162.0); cx = 162 + 8 * np.sin(psi)
    if name not in ('wizard', 'shades', 'chain', 'cape'):
        m, th, d = shell(grow(1), mid, psi)
        col, on = outfit(name, th, Y)
        o.add(col, m & on, d)
    if name == 'space':                                  # astronaut: bubble helmet, gold sun visor, life-support pack
        bx = 162 - 108 * np.sin(psi); bw = 140 * abs(np.cos(psi)) + 62 * abs(np.sin(psi))
        pack = back if np.cos(psi) > 0 else o
        q = (X - bx) / bw
        box = q ** 6 + ((Y - 322) / 78) ** 6 <= 1
        pack.add(fill(214, 218, 228) * (1.02 - .3 * q)[..., None], box)
        pack.add(fill(120, 126, 142), box & (np.abs(Y - 296) < 3))
        for s, k in ((-.45, (214, 50, 56)), (.45, (52, 100, 210))): pack.add(fill(*k), (X - bx - s * bw) ** 2 + (Y - 272) ** 2 < 140)
        e = ((X - 162) / 150) ** 2 + ((Y - 122) / 146) ** 2
        glass = e <= 1
        o.add(fill(170, 205, 255), glass, alpha=.09)
        o.add(fill(190, 220, 255), glass & (e > .84), alpha=.22)
        o.add(fill(238, 184, 60) * (1.1 - (X - 40) / 500)[..., None], glass & (Y < 44 + 22 * ((X - 162) / 150) ** 2), alpha=.72)
        o.add(fill(255, 255, 255), (e > .70) & (e < .82) & (X < 118) & (Y < 112) & (Y > 30), alpha=.55)
        o.add(fill(240, 243, 250) * (1.04 - (X - 20) / 900)[..., None], (e <= 1.04) & (e > .965))
        m, th, d = shell(grow(10), mid, psi)
        ring = m & (Y > 252) & (Y < 278)
        o.add(fill(232, 235, 242), ring, d)
        o.add(fill(52, 100, 210), ring & (np.abs(Y - 265) < 3.5), d)
        for s in (-np.pi / 2, np.pi / 2):
            a = psi + s
            if np.cos(a) > -.2:
                px = 162 + 148 * np.sin(a); w = 11 + 17 * max(0, np.cos(a))
                r = ((X - px) / w) ** 2 + ((Y - 128) / 36) ** 2
                o.add(fill(228, 232, 240) * (1.05 - .25 * (X - px) / w)[..., None], r <= 1)
                o.add(fill(70, 78, 98), r <= .3)
    if name == 'wizard':
        v = np.clip((42 - rows) / 150, 0, 1)
        half = np.where((rows >= -108) & (rows <= 60), 76 * (1 - v) ** 1.05, 0)
        bend = cx - (30 * np.sin(psi) + 18 * np.cos(psi)) * v ** 2
        shadow(o, psi, 44, 34); brim(o, cx, 44, 128, 19, 4, fill(82, 50, 158))
        m, th, d = shell(half, bend, psi)
        m &= Y <= 42 + 10 * np.sqrt(np.clip(1 - ((X - bend[:, None]) / np.maximum(half, 1)[:, None]) ** 2, 0, 1))
        col = fill(94, 60, 176); gold = (255, 208, 70)
        put(col, (Y > 28 + 8 * np.cos(th)) , gold)
        for a, b, r in ((.2, 0, 12), (-.75, 14, 8), (1.9, -14, 9), (-2.2, -8, 11), (3.0, 12, 9), (-.1, -52, 6)):
            dx = ((th - a + np.pi) % (2 * np.pi) - np.pi) * half[:, None]
            put(col, np.abs(dx) ** .6 + np.abs(Y - b) ** .6 < r ** .6, gold)
        o.add(col, m, d, .14)
    if name == 'chef':
        puff = 94 * np.sqrt(np.clip(1 - ((rows + 30) / 50) ** 2, 0, 1))
        shadow(o, psi, 44, 26); m, th, d = shell(puff, mid - 162 + cx, psi)
        o.add(fill(250, 250, 252) * (.9 + .1 * np.abs(np.cos(th * 3.5)))[..., None], m, d * .8 + .15)
        half = np.where((rows >= -8) & (rows <= 60), 70 + (rows + 8) * .08, 0)
        m, th, d = shell(half, mid - 162 + cx, psi)
        m &= Y <= 40 + 12 * np.sqrt(np.clip(1 - ((X - cx) / 74) ** 2, 0, 1))
        o.add(fill(250, 250, 252) * (.91 + .09 * np.cos(th * 14))[..., None], m, d * .8 + .15)
    if name == 'cowboy':
        brown = fill(156, 100, 52)
        shadow(o, psi, 48, 44); brim(o, cx, 48, 160, 22, 32, brown)
        up = np.clip((46 - rows) / 112, 0, 1)
        half = np.where((rows >= -66) & (rows <= 64), (82 - 18 * up) * np.sqrt(np.clip((rows + 66) / 30, 0, 1)), 0)
        m, th, d = shell(half, mid - 162 + cx, psi)
        nx = (X - cx) / 80
        m &= (Y <= 42 + 14 * np.sqrt(np.clip(1 - nx ** 2, 0, 1))) & (Y > -68 + 26 * np.clip(1 - (nx / .52) ** 2, 0, 1))
        col = brown * (1 - .3 * np.exp(-((np.abs(nx) - .45) / .13) ** 2) * (Y < -14))[..., None]
        put(col, (Y > 12 + 10 * np.cos(th)) & (Y < 36 + 12 * np.cos(th)), (62, 36, 20))
        for a in (-2.4, -1.6, -.8, 0, .8, 1.6, 2.4, 3.14):
            dx = ((th - a + np.pi) % (2 * np.pi) - np.pi) * 74
            put(col, dx ** 2 + (Y - 24 - 10 * np.cos(a)) ** 2 < 36, (226, 230, 238))
        o.add(col, m, d, .14)
    if name == 'ninja':
        m, th, d = shell(grow(2.5), mid, psi)
        open_ = (np.abs(th) < 1.5) & (Y > 54 + 6 * (th / 1.5) ** 2) & (Y < 186 - 12 * (th / 1.5) ** 2)
        hood = m & (Y < 266) & ~open_
        col = fill(36, 38, 50) * (1 + .12 * np.sin(Y * .16 + th * 4))[..., None]
        put(col, (Y > 196) & (np.abs((Y - 196) % 22 - 11) < 1.2), (20, 20, 28))
        put(col, (Y > 38) & (Y < 56), (194, 30, 46))
        put(col, (np.abs(th) < .38) & (Y > 40) & (Y < 54), (202, 208, 222))
        o.add(col, hood, d, .1)
        side = 1 if np.sin(np.pi + psi) >= -.05 else -1
        for pts in (((100, 40), (168, 52), (150, 70), (100, 54)), ((100, 48), (148, 86), (128, 98), (96, 58))):
            poly = np.zeros(X.shape, np.uint8)
            cv2.fillPoly(poly, [np.array([((162 + side * x) * S, (y - TOP) * S) for x, y in pts], np.int32)], 1)
            back.add(fill(176, 26, 42), poly > 0)
    if name == 'chain':
        m, th, d = shell(grow(3), mid, psi)
        yc = 280 + 52 * np.clip(1 - (th / 1.05) ** 2, 0, 1)
        link = (np.abs(th) < 1.05) & (np.abs(Y - yc) < 5) & (np.sin(th * 62) > -.45)
        pend = (th * 116) ** 2 + (Y - 340) ** 2 < 144
        o.add(fill(246, 190, 44), m & (link | pend), d, .5)
    if name == 'cape':
        half = np.where((rows >= 258) & (rows <= 446), np.interp(rows, ys, hw) + 9 + np.clip(rows - 270, 0, None) * .16, 0)
        for layer, is_back in ((o, False), (back, True)):
            m, th, d = shell(half, mid, psi, is_back)
            wrap = np.abs((th - np.pi + np.pi) % (2 * np.pi) - np.pi)
            on = m & (wrap < 1.75) & (Y < 428 + 9 * np.cos(th * 7))
            col = fill(196, 28, 44) * ((.8 + .2 * np.sin(th * 11 + Y * .02)) * (.62 if is_back else 1))[..., None]
            layer.add(col, on, d * .7 + .2)
        m, th, d = shell(grow(4), mid, psi)
        for s in (-1.2, 1.2): o.add(fill(246, 190, 44), m & (((th - s) * 116) ** 2 + (Y - 270) ** 2 < 100), d, .5)
    if name == 'shades' and HR[fi] > 5:
        qx = (X - HX[fi]) / HR[fi]; qy = (Y - 117) / 50; e = qx * qx + qy * qy
        o.add(fill(246, 190, 44) * (1 - .25 * qx)[..., None], (e > 1) & (e < 1.2))
        lens = fill(22, 26, 40) + 46 * np.clip(qy, 0, 1)[..., None]
        put(lens, (np.abs(qx + qy * .8 + .35) < .11) | (np.abs(qx + qy * .8 + .05) < .04), (168, 190, 226))
        o.add(lens, e <= 1, alpha=.95)
    for suffix, layer in (('', o), ('b', back)):
        if suffix and name not in ('space', 'ninja'): continue
        rgba = np.dstack([layer.c * layer.a[..., None], layer.a * 255]).astype(np.float32)
        h, w = 630 * 3 // 2, 324 * 3 // 2
        small = rgba.reshape(h, 2, w, 2, 4).mean((1, 3))
        a = np.maximum(small[..., 3:] / 255, 1e-4)
        img = np.dstack([np.clip(small[..., :3] / a, 0, 255), small[..., 3]]).astype(np.uint8)
        Image.fromarray(img, 'RGBA').save(f'{A}/wear/{name}{suffix}_{fi}.webp', quality=88, method=3)

NAMES = ['tux', 'hoodie', 'hoodie2', 'hoodie3', 'hoodie4', 'hoodie5', 'jersey', 'jersey2', 'jersey3', 'jersey4', 'jersey5', 'jersey6', 'space', 'cowboy', 'ninja', 'sailor', 'pyjama', 'varsity', 'wizard', 'chef', 'chain', 'shades']

def preview(path, names, frames):
    rows = []
    for n in names:
        row = []
        for fi in frames:
            cv = Image.new('RGBA', (486, 945), (42, 43, 56, 255))
            def put_(f, box):
                im = Image.open(f).convert('RGBA'); im = im.resize((486, box[1]), Image.LANCZOS) if box[1] != im.height else im
                cv.alpha_composite(im, (0, box[0]))
            if n in ('space', 'ninja'): put_(f'{A}/wear/{n}b_{fi}.webp', (0, 945))
            for b in ('under', 'body'): put_(f'{A}/{b}_{fi}.png', (180, 765))
            put_(f'{A}/wear/{n}_{fi}.webp', (0, 945))
            row.append(cv.crop((0, 0, 486, 870)))
        rows.append(row)
    out = Image.new('RGB', (486 * len(frames), 870 * len(rows)))
    for j, r in enumerate(rows):
        for i, im in enumerate(r): out.paste(im, (i * 486, j * 870))
    out.resize((out.width // 3, out.height // 3), Image.LANCZOS).save(path)

if __name__ == '__main__':
    with Pool() as p: p.map(render, [(n, f) for n in NAMES for f in range(38)])
