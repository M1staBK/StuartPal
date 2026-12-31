"""3D wardrobe: lit surfaces of revolution on his body, one WebP per turn frame (app/src/main/assets/wear)."""
import re, numpy as np
from PIL import Image
from multiprocessing import Pool
A = '../../app/src/main/assets'
S, TOP = 3, -120
X, Y = np.meshgrid((np.arange(324 * S) + .5) / S, (np.arange(630 * S) + .5) / S + TOP)
YAWS = [-50 + 5 * i for i in range(29)] + [100 + 10 * i for i in range(9)]
L = np.array([-.5, -.45, .74]); L /= np.linalg.norm(L)
al = np.array(Image.open(f'{A}/body_10.png').split()[-1]) > 127
ys = np.arange(200, 480)
hw = [(lambda i: (i[-1] - i[0] + 1) / 4 if len(i) else 0)(np.flatnonzero(al[y * 2, 80:568])) if y < 510 else 0 for y in ys]
BH = np.interp(Y[:, 0], ys, hw); BH[BH < 20] = 0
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
    elif name == 'hoodie':
        c = fill(58, 122, 218); pk = (u < .5 + (y - 348) / 160) & (y > 346) & (y < 394)
        put(c, pk, (50, 106, 194)); put(c, pk & (y < 350), (30, 68, 130))
        put(c, y < top + 15, (44, 96, 180)); put(c, y > 410, (40, 86, 164)); put(c, (y > 410) & (np.sin(t * 70) > .5), (30, 66, 130))
        for s in (-.13, .13): put(c, ((np.abs(t - s) < .022) & (y < 322)) | dot(s, 325, 4), white)
    elif name == 'jersey':
        c = fill(26, 136, 80); put(c, ((y - 300) % 38 < 15) & (y > 300), white); put(c, y < top + 9, white)
        put(c, dot(.55, 322, 13), gold); put(c, dot(.55, 322, 8), (26, 136, 80))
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
        c = fill(40, 42, 54)
        for s in (1, -1): put(c, (np.abs(t * s - (y - 270) / 120 + .45) < .06) & (y < 352), (76, 80, 100))
        put(c, (y > 352) & (y < 373), (196, 34, 46)); put(c, dot(.42, 362, 11), (160, 22, 36))
        for s in (.36, .5): put(c, (np.abs(t - s - (y - 372) * .001) < .05) & (y >= 373) & (y < 408), (196, 34, 46))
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
        cream = (240, 232, 210); c = fill(152, 30, 46)
        rib = (y < top + 13) | (y > 405); put(c, rib, (44, 30, 40)); put(c, rib & (((y - top) % 8 < 3)), cream)
        put(c, (u < .016) & ~rib, (90, 16, 28))
        for b in (306, 336, 366): put(c, dot(0, b, 4.5), cream)
        put(c, dot(.58, 326, 17), cream); put(c, dot(.58, 326, 10), (152, 30, 46))
    grain = 1 + .035 * np.sin(t * 131) * np.sin(y * 2.3)
    return c * grain[..., None], y > top

def brim(o, cx, by, R, tilt, curl, col):
    q = (X - cx) / R; dy = (Y - (by - curl * q ** 4)) / tilt; e = q * q + dy * dy
    o.add(col * (1.02 - .3 * q + .14 * dy - .22 * (e > .84))[..., None], e <= 1)

def render(job):
    name, fi = job
    psi = np.radians(YAWS[fi]); o = Out(); back = Out()
    rows = Y[:, 0]; mid = np.full(len(rows), 162.0); cx = 162 + 8 * np.sin(psi)
    if name in ('wizard', 'chef', 'cowboy'):
        pass
    if name not in ('wizard', 'chef', 'shades', 'chain', 'cape'):
        m, th, d = shell(BH + 1, mid, psi)
        col, on = outfit(name, th, Y)
        o.add(col, m & on, d)
    if name == 'wizard':
        v = np.clip((42 - rows) / 150, 0, 1)
        half = np.where((rows >= -108) & (rows <= 60), 76 * (1 - v) ** 1.05, 0)
        bend = cx - (30 * np.sin(psi) + 18 * np.cos(psi)) * v ** 2
        brim(o, cx, 44, 118, 15, 0, fill(78, 48, 150))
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
        m, th, d = shell(puff, mid - 162 + cx, psi)
        o.add(fill(250, 250, 252) * (.9 + .1 * np.abs(np.cos(th * 3.5)))[..., None], m, d * .8 + .15)
        half = np.where((rows >= -8) & (rows <= 60), 70 + (rows + 8) * .08, 0)
        m, th, d = shell(half, mid - 162 + cx, psi)
        m &= Y <= 40 + 12 * np.sqrt(np.clip(1 - ((X - cx) / 74) ** 2, 0, 1))
        o.add(fill(250, 250, 252) * (.91 + .09 * np.cos(th * 14))[..., None], m, d * .8 + .15)
    if name == 'cowboy':
        brown = fill(150, 98, 52)
        brim(o, cx, 46, 134, 17, 20, brown)
        half = np.where((rows >= -34) & (rows <= 62), 72 * np.sqrt(np.clip((rows + 34) / 26, 0, 1)), 0)
        m, th, d = shell(half, mid - 162 + cx, psi)
        nx = (X - cx) / 72
        m &= (Y <= 40 + 12 * np.sqrt(np.clip(1 - nx ** 2, 0, 1))) & (Y > -36 + 15 * np.clip(1 - (nx / .55) ** 2, 0, 1))
        col = brown.copy(); put(col, Y > 24 + 10 * np.cos(th), (66, 38, 22))
        put(col, ((th - .5) * 72) ** 2 + (Y - 36) ** 2 < 49, (240, 190, 60))
        o.add(col, m, d)
    if name == 'chain':
        m, th, d = shell(BH + 3, mid, psi)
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
        m, th, d = shell(BH + 4, mid, psi)
        for s in (-1.2, 1.2): o.add(fill(246, 190, 44), m & (((th - s) * 116) ** 2 + (Y - 270) ** 2 < 100), d, .5)
    if name == 'shades' and HR[fi] > 5:
        qx = (X - HX[fi]) / HR[fi]; qy = (Y - 117) / 50; e = qx * qx + qy * qy
        o.add(fill(246, 190, 44) * (1 - .25 * qx)[..., None], (e > 1) & (e < 1.2))
        lens = fill(22, 26, 40) + 46 * np.clip(qy, 0, 1)[..., None]
        put(lens, (np.abs(qx + qy * .8 + .35) < .11) | (np.abs(qx + qy * .8 + .05) < .04), (168, 190, 226))
        o.add(lens, e <= 1, alpha=.95)
    for suffix, layer in (('', o), ('b', back)):
        if suffix and name != 'cape': continue
        rgba = np.dstack([layer.c * layer.a[..., None], layer.a * 255]).astype(np.float32)
        h, w = 630 * 3 // 2, 324 * 3 // 2
        small = rgba.reshape(h, 2, w, 2, 4).mean((1, 3))
        a = np.maximum(small[..., 3:] / 255, 1e-4)
        img = np.dstack([np.clip(small[..., :3] / a, 0, 255), small[..., 3]]).astype(np.uint8)
        Image.fromarray(img, 'RGBA').save(f'{A}/wear/{name}{suffix}_{fi}.webp', quality=88, method=3)

NAMES = ['tux', 'hoodie', 'jersey', 'space', 'cowboy', 'labcoat', 'ninja', 'sailor', 'pyjama', 'varsity', 'wizard', 'chef', 'chain', 'cape', 'shades']

def preview(path, names, frames):
    rows = []
    for n in names:
        row = []
        for fi in frames:
            cv = Image.new('RGBA', (486, 945), (42, 43, 56, 255))
            def put_(f, box):
                im = Image.open(f).convert('RGBA'); im = im.resize((486, box[1]), Image.LANCZOS) if box[1] != im.height else im
                cv.alpha_composite(im, (0, box[0]))
            if n == 'cape': put_(f'{A}/wear/capeb_{fi}.webp', (0, 945))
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
