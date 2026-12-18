"""Face previewer: mirrors CompanionView.drawEye / drawEyeContent / drawMouth so expressions can be judged on a desktop.
   python3 face_preview.py <assets dir> <out.png>"""
import sys, math
import numpy as np, cv2
from PIL import Image

A = sys.argv[1] if len(sys.argv) > 1 else '../../app/src/main/assets'
OUT = sys.argv[2] if len(sys.argv) > 2 else 'faces.png'
FW, FH, HY, ER, IRIS, MOUTH_Y = 324.0, 510.0, 142.0, 58.8, 41.7, 228.3
YAWS = [-50.0 + 5.0 * i for i in range(29)] + [100.0 + 10.0 * i for i in range(9)]
import re
kt = open(f'{A}/../java/com/stuartpal/Spec.kt').read()
def arr(n): return [float(v) for v in re.search(n + r' = floatArrayOf\(([^)]*)\)', kt).group(1).replace('f', '').split(',')]
HOLE_CX, HOLE_RX, EYE_CX, MOUTH_CX, MOUTH_SC = [arr(n) for n in ('HOLE_CX', 'HOLE_RX', 'EYE_CX', 'MOUTH_CX', 'MOUTH_SC')]
HY = float(re.search(r'const val HY = ([\d.]+)f', kt).group(1))
S = 2


def load(n): return np.array(Image.open(f'{A}/{n}.png').convert('RGBA'), np.float32) / 255
iris = load('iris')


def lerp(a, b, t): return a + (b - a) * t


def over(dst, rgb, a):
    a = np.clip(a, 0, 1)[..., None]
    dst[..., :3] = dst[..., :3] * (1 - a) + np.asarray(rgb, np.float32) * a
    dst[..., 3:4] = a + dst[..., 3:4] * (1 - a)


def bez(p0, p1, p2, p3, n=24):
    t = np.linspace(0, 1, n)[:, None]
    return ((1 - t) ** 3) * p0 + 3 * ((1 - t) ** 2) * t * p1 + 3 * (1 - t) * t * t * p2 + (t ** 3) * p3


def quad(p0, p1, p2, n=24):
    t = np.linspace(0, 1, n)[:, None]
    return ((1 - t) ** 2) * p0 + 2 * (1 - t) * t * p1 + (t * t) * p2


def poly_mask(shape, pts, ss=4):
    h, w = shape
    m = np.zeros((h * ss, w * ss), np.uint8)
    cv2.fillPoly(m, [np.round(np.asarray(pts) * S * ss).astype(np.int32)], 255)
    return cv2.resize(m, (w, h), interpolation=cv2.INTER_AREA).astype(np.float32) / 255


def render(face, yaw=18.0, tears=0.0, flush=0.0):
    fi = min(range(len(YAWS)), key=lambda i: abs(YAWS[i] - yaw))
    body = load(f'body_{fi}'); under = load(f'under_{fi}')
    h, w = body.shape[:2]
    canvas = np.zeros((h, w, 4), np.float32); canvas[..., :3] = 0.16; canvas[..., 3] = 1
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32) / S
    # underlay + eye
    over(canvas, under[..., :3], under[..., 3])
    hcx, hrx, ecx = HOLE_CX[fi], max(1.0, HOLE_RX[fi]), EYE_CX[fi]
    clip = (((xx - hcx) / (hrx * 1.05)) ** 2 + ((yy - HY) / (ER * 1.05)) ** 2) < 1
    eye = np.zeros((h, w, 4), np.float32); eye[..., :3] = np.array([0x26, 0x26, 0x2C]) / 255; eye[..., 3] = 1
    sx = max(0.02, hrx / ER)
    ex = (xx - ecx) / sx; ey = yy - HY                      # eye-space coordinates (x squashed by the turn)
    scl = (((ex - 3) / (ER * 0.94)) ** 2 + (ey / (ER * 0.94)) ** 2) < 1
    rr = np.hypot(ex + 14, ey + 18) / (ER * 1.5)
    sc = np.where(rr[..., None] < 0.55, np.array([1, 1, 1]) * (1 - rr[..., None] / 0.55 * 0.047) + 0 * ex[..., None],
                  np.array([0.953, 0.945, 0.918]) * (1 - np.clip((rr[..., None] - 0.55) / 0.45, 0, 1)) + np.array([0.79, 0.784, 0.76]) * np.clip((rr[..., None] - 0.55) / 0.45, 0, 1))
    over(eye, sc, scl.astype(np.float32))
    lx, ly = face['lx'], face['ly']
    ox = 0.05 * ER + lx * 0.48 * ER; oy = 0.03 * ER + ly * 0.42 * ER
    d = math.hypot(ox, oy); lim = 0.5 * ER
    if d > lim: ox *= lim / d; oy *= lim / d
    half = IRIS / 2 * face['iris']
    # iris bitmap, scaled
    ih = int(2 * half * S * 1.0); ir = cv2.resize(iris, (max(2, ih), max(2, ih)), interpolation=cv2.INTER_AREA)
    px = int(round((ecx + ox * sx - half * sx) * S)); py = int(round((HY + oy - half) * S))
    irw = max(2, int(ih * sx))
    ir2 = cv2.resize(iris, (irw, max(2, ih)), interpolation=cv2.INTER_AREA)
    x0, y0 = int(round((ecx + ox * sx) * S - irw / 2)), int(round((HY + oy) * S - ih / 2))
    xa, xb = max(0, x0), min(w, x0 + irw)
    for j in range(ir2.shape[0]):
        r_ = y0 + j
        if 0 <= r_ < h and xb > xa:
            seg = ir2[j, xa - x0:xb - x0]
            over(eye[r_:r_ + 1, xa:xb], seg[None, :, :3], seg[None, :, 3])
    gx, gy = ecx + (ox - half * 0.35) * sx, HY + oy - half * 0.4
    over(eye, (1, 1, 1), 0.8 * ((np.hypot((xx - gx) / max(sx, 0.05), yy - gy) < half * 0.16)).astype(np.float32))
    # lids
    top = -ER + 2 * ER * face['top']; bot = ER - 2 * ER * face['bot']; tilt = face['tilt'] * ER
    def to_px(pts): return [((ecx + px_ * sx), HY + py_) for px_, py_ in pts]
    skin_top = np.array([0xC9, 0x85, 0x12]) / 255; skin_mid = np.array([0xE8, 0xA6, 0x2A]) / 255; skin_bot = np.array([0xF2, 0xBE, 0x45]) / 255
    t = np.clip((ey + ER) / (2 * ER), 0, 1)[..., None]
    lidc = np.where(t < 0.5, skin_top * (1 - t * 2) + skin_mid * (t * 2), skin_mid * (1 - (t - 0.5) * 2) + skin_bot * ((t - 0.5) * 2))
    up = np.vstack([[(-ER * 1.1, -ER * 1.1)], [(ER * 1.1, -ER * 1.1)], [(ER * 1.1, top + tilt)], quad(np.array([ER * 1.1, top + tilt]), np.array([0, top + 0.18 * ER]), np.array([-ER * 1.1, top - tilt]))])
    lo = np.vstack([[(-ER * 1.1, ER * 1.1)], [(ER * 1.1, ER * 1.1)], [(ER * 1.1, bot)], quad(np.array([ER * 1.1, bot]), np.array([0, bot - 0.1 * ER]), np.array([-ER * 1.1, bot]))])
    for pts in (up, lo):
        m = poly_mask((h, w), to_px(pts))
        over(eye, lidc, m)
    over(eye, (0, 0, 0), 0.40 * np.clip((np.hypot(ex, ey) / ER - 0.7) / 0.3, 0, 1) * (np.hypot(ex, ey) < ER))
    over(canvas, eye[..., :3], eye[..., 3] * clip)
    bodyc = body.copy()
    if flush > 0:
        bodyc[..., 0] = np.clip(bodyc[..., 0] * (1 + 0.03 * flush), 0, 1)
        bodyc[..., 1] = bodyc[..., 1] * (1 - 0.20 * flush); bodyc[..., 2] = bodyc[..., 2] * (1 - 0.14 * flush)
    over(canvas, bodyc[..., :3], bodyc[..., 3])
    # mouth
    msc = MOUTH_SC[fi]
    if msc >= 0.12:
        mouth(canvas, face, MOUTH_CX[fi], msc, (h, w))
    # tears
    if tears > 0:
        for side in (-1, 1):
            ex0 = hcx + side * hrx * 0.55; ey0 = HY + ER * 0.78
            for k in range(7):
                ph = (k / 7 + 0.1 * side) % 1
                tx = ex0 + side * (ph * 26) * (0.5 + 0.5 * tears); ty = ey0 + ph * 62 * tears + ph * ph * 40
                r = 6.5 * (1 - 0.45 * ph)
                m = (((xx - tx) / r) ** 2 + ((yy - ty) / (r * 1.3)) ** 2 < 1).astype(np.float32)
                over(canvas, (0.45, 0.78, 1.0), m * 0.88); over(canvas, (1, 1, 1), 0.7 * (np.hypot(xx - tx + r * .35, yy - ty + r * .45) < r * .28))
            # watery rim under the eye
            over(canvas, (0.55, 0.82, 1.0), 0.55 * (((xx - hcx) / (hrx * 0.95)) ** 2 + ((yy - (HY + ER * 0.86)) / 4.5) ** 2 < 1))
    return canvas


def mouth(canvas, f, mcx, sc, shape):
    h, w = shape
    wd = 88 * f['W']; s = max(-1, min(1, f['S'])); o = max(0, min(1, f['O']))
    yc = -s * 13; um = 5 * s - o * 4; lm = um + 3 + o * 52 + max(0, s) * 9 * o
    def T(p): return (mcx + p[0] * sc, MOUTH_Y + p[1])
    cyl = (lm - 0.25 * yc) / 0.75
    edge = np.vstack([quad(np.array([-wd / 2, yc]), np.array([0, 2 * um - yc]), np.array([wd / 2, yc])),
                      bez(np.array([wd / 2, yc]), np.array([wd * .5, cyl]), np.array([-wd * .5, cyl]), np.array([-wd / 2, yc]))])
    pts = [T(p) for p in edge]
    m = poly_mask((h, w), pts)
    over(canvas, np.array([0x2A, 0x0C, 0x10]) / 255, m)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32) / S
    if o > 0.1:
        th = min(12, 3 + o * 16)
        x0, x1 = mcx - wd * .42 * sc, mcx + wd * .42 * sc
        teeth = ((xx > x0) & (xx < x1) & (yy > MOUTH_Y + um - 4) & (yy < MOUTH_Y + um + th)).astype(np.float32)
        over(canvas, np.array([0xED, 0xEB, 0xE4]) / 255, teeth * m)
        if o > 0.3 and f['T'] < 0.3:
            tg = (((xx - mcx) / (wd * .32 * sc)) ** 2 + ((yy - (MOUTH_Y + lm - o * 4)) / (o * 14 + 4)) ** 2 < 1).astype(np.float32)
            over(canvas, np.array([0xC4, 0x50, 0x5E]) / 255, tg * m)
    line = np.zeros((h * 4, w * 4), np.uint8)
    cv2.polylines(line, [np.round(np.array([T(p) for p in edge[:24]]) * S * 4).astype(np.int32)], False, 255, int(3.4 * S * 4 * (1 - o * 0.8) + 1), cv2.LINE_AA)
    lm_ = cv2.resize(line, (w, h), interpolation=cv2.INTER_AREA).astype(np.float32) / 255
    over(canvas, np.array([0x3A, 0x16, 0x0E]) / 255, lm_)
    if f['T'] > 0.03:
        ln = f['T'] * 44; tw = wd * .21
        tp = [T((-tw, lm - 20)), T((-tw * 1.05, lm + ln * .55))] + [T(p) for p in bez(np.array([-tw * 1.05, lm + ln * .55]), np.array([-tw * 1.05, lm + ln * 1.05]), np.array([tw * 1.05, lm + ln * 1.05]), np.array([tw * 1.05, lm + ln * .55]))] + [T((tw, lm - 20))]
        over(canvas, np.array([0xC4, 0x50, 0x5E]) / 255, poly_mask((h, w), tp))


# name: (lidTop, lidBot, tilt, iris, mouth S, O, W, T, lookX, lookY)
def F(top, bot, tilt, iris, S_, O, W, T=0, lx=0.0, ly=0.0):
    return dict(top=top, bot=bot, tilt=tilt, iris=iris, S=S_, O=O, W=W, T=T, lx=lx, ly=ly)


FACES = {
    'happy (existing)':   (F(0.15, 0.24, 0, 1.05, 0.9, 0.22, 1.05), {}),
    'angry (existing)':   (F(0.30, 0.10, 0.22, 0.95, -0.85, 0.25, 1.0), {}),
    'ouch (existing)':    (F(0.55, 0.50, 0, 1.0, -0.55, 0.2, 0.9), {}),
    'NEW sad':            (F(0.36, 0.08, -0.26, 1.12, -0.62, 0.12, 0.78, 0, 0.0, 0.35), {}),
    'NEW crying':         (F(0.44, 0.20, -0.30, 1.15, -0.95, 0.62, 1.1, 0, 0.0, 0.3), dict(tears=1.0)),
    'NEW tantrum':        (F(0.40, 0.10, 0.30, 0.80, -1.0, 0.85, 1.28), dict(flush=1.0)),
    'NEW laughing':       (F(0.40, 0.42, 0, 0.9, 1.0, 0.95, 1.25), {}),
    'NEW munching':       (F(0.30, 0.30, 0, 1.0, 0.6, 0.35, 0.95, 0, 0.0, -0.1), {}),
}

if __name__ == '__main__':
    names = list(FACES)
    ims = []
    for n in names:
        f, kw = FACES[n]
        im = render(f, **kw)
        crop = im[int(20 * S):int(335 * S), int(30 * S):int(300 * S), :3]
        crop = (np.clip(crop, 0, 1) * 255).astype(np.uint8).copy()
        cv2.putText(crop, n, (8, 28), cv2.FONT_HERSHEY_SIMPLEX, 0.8, (255, 255, 255), 2)
        ims.append(crop)
    cols = 4; rows = (len(ims) + cols - 1) // cols
    ch, cw = ims[0].shape[:2]
    sheet = np.zeros((ch * rows, cw * cols, 3), np.uint8)
    for i, im in enumerate(ims):
        sheet[(i // cols) * ch:(i // cols + 1) * ch, (i % cols) * cw:(i % cols + 1) * cw] = im
    Image.fromarray(sheet).save(OUT); print('wrote', OUT, sheet.shape)
