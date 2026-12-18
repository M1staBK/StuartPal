"""
Pose previewer: mirrors the maths of CompanionView.onDraw (Limb.rot, elbow bend, underlay, frame picking) so poses can be
checked on a desktop without building the app.   python3 pose_preview.py ../../app/src/main/assets out.png
Each pose: (yaw, armA, armB, legA, legB, rock) where an arm / leg is (e, cl, cf, bend) and legs lift is ignored.
"""
import sys, math
import numpy as np, cv2
from PIL import Image

A = sys.argv[1] if len(sys.argv) > 1 else '../../app/src/main/assets'
OUT = sys.argv[2] if len(sys.argv) > 2 else 'poses.png'
FW, FH, AXIS, SHOULDER_Y, HIP_Y = 324.0, 510.0, 162.0, 262.0, 420.0
ARM_LAT, LEG_LAT = 122.0, 40.5
ELBOW_Y = SHOULDER_Y + 82.0
YAWS = [-50.0 + 5.0 * i for i in range(29)] + [100.0 + 10.0 * i for i in range(9)]
FRAMES = len(YAWS)
LEFT_K = 48.0 / 84.0
S = 2.0                       # preview pixels per logical pixel (assets are 2x)
PAD = 260                     # logical margin around the sprite frame


def load(n):
    return np.array(Image.open(f'{A}/{n}.png').convert('RGBA'), np.float32) / 255.0


body = [load(f'body_{i}') for i in range(FRAMES)]
under = [load(f'under_{i}') for i in range(FRAMES)]
shoe = [load(f'shoe_{i}') for i in range(FRAMES)]
leg, arm = load('legbody'), load('arm')


class M:
    def __init__(self): self.m = np.eye(3)
    def copy(self): c = M(); c.m = self.m.copy(); return c
    def translate(self, x, y): self.m = self.m @ np.array([[1, 0, x], [0, 1, y], [0, 0, 1]])
    def scale(self, sx, sy, px=0, py=0):
        self.translate(px, py); self.m = self.m @ np.diag([sx, sy, 1]); self.translate(-px, -py)
    def rotate(self, deg, px=0, py=0):
        a = math.radians(deg); c, s = math.cos(a), math.sin(a)
        self.translate(px, py); self.m = self.m @ np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]]); self.translate(-px, -py)


def blit(canvas, sprite, ctm, clip=None):
    """draw an RGBA sprite (2x assets, logical size FW x FH) with the logical matrix ctm; clip = (x0,y0,x1,y1) in sprite space"""
    sp = sprite.copy()
    if clip:
        x0, y0, x1, y1 = [int(round(v * 2)) for v in clip]
        mask = np.zeros(sp.shape[:2], np.float32); mask[max(0, y0):y1, max(0, x0):x1] = 1
        sp[..., 3] *= mask
    full = ctm.m @ np.diag([0.5, 0.5, 1])                    # sprite px -> logical -> canvas
    to_canvas = np.diag([S, S, 1]) @ np.array([[1, 0, PAD], [0, 1, PAD], [0, 0, 1]]) @ full
    h, w = canvas.shape[:2]
    p = np.dstack([sp[..., :3] * sp[..., 3:4], sp[..., 3:4]])
    warped = cv2.warpAffine(p, to_canvas[:2], (w, h), flags=cv2.INTER_LINEAR, borderValue=(0, 0, 0, 0))
    a = warped[..., 3:4]
    canvas[...] = warped + canvas * (1 - a)


def disc(canvas, ctm, cx, cy, r, colors):
    h, w = canvas.shape[:2]
    to_canvas = np.diag([S, S, 1]) @ np.array([[1, 0, PAD], [0, 1, PAD], [0, 0, 1]]) @ ctm.m
    c = to_canvas @ np.array([cx, cy, 1]); rr = r * S * math.sqrt(abs(np.linalg.det(to_canvas[:2, :2])) / (S * S))
    yy, xx = np.mgrid[0:h, 0:w]
    d = np.hypot(xx - (c[0] - 0.3 * rr), yy - (c[1] - 0.3 * rr)) / (rr * 1.5)
    inside = (np.hypot(xx - c[0], yy - c[1]) <= rr).astype(np.float32)
    t = np.clip(d, 0, 1)[..., None]
    col = np.where(t < 0.5, colors[0] * (1 - t * 2) + colors[1] * (t * 2), colors[1] * (1 - (t - 0.5) * 2) + colors[2] * ((t - 0.5) * 2))
    canvas[...] = np.dstack([col, np.ones(col.shape[:2], np.float32)]) * inside[..., None] + canvas * (1 - inside[..., None])


ELB = [np.array(c, np.float32) / 255 for c in [(0xF8, 0xC0, 0x40), (0xEB, 0xA5, 0x2A), (0xC9, 0x85, 0x12)]]


def limb_rot(side, e, cl, cf, psi, extra=0.0):
    er = math.radians(e + extra)
    x = math.sin(er) * (side * cl * math.cos(psi) + cf * math.sin(psi))
    y = math.cos(er)
    return math.degrees(math.atan2(-x, y))


def smooth01(x):
    t = min(1.0, max(0.0, x)); return t * t * (3 - 2 * t)


def arm_angle(s, bs, fl):
    return math.radians(bs * smooth01((s - 44) / 76) + fl * smooth01((s - 14) / 160))


MESH_H = 51


def draw_arm(canvas, base, side, e, cl, cf, bend, dx, psi, flop=0.0):
    """one continuous bending arm: the same centre-line walk the app does for drawBitmapMesh, drawn strip by strip"""
    c = base.copy()
    c.translate(dx, 0)
    ru = limb_rot(side, e, cl, cf, psi)
    c.rotate(ru, AXIS, SHOULDER_Y)
    bs = limb_rot(side, e, cl, cf, psi, bend) - ru
    while bs > 180: bs -= 360
    while bs < -180: bs += 360
    if abs(bs) < 1.5 and abs(flop) < 1.5:
        blit(canvas, arm, c)
        return
    rowH = FH / MESH_H
    pts = []
    px, py, prev = AXIS, SHOULDER_Y, 0.0
    for j in range(MESH_H + 1):
        y = j * rowH; sj = y - SHOULDER_Y
        if sj <= 0:
            px, py, nx, ny = AXIS, y, 1.0, 0.0
        else:
            ds = sj - prev
            mid = arm_angle(prev + ds * 0.5, bs, flop)
            px -= math.sin(mid) * ds; py += math.cos(mid) * ds; prev = sj
            ang = arm_angle(sj, bs, flop); nx, ny = math.cos(ang), math.sin(ang)
        pts.append(((px - AXIS * nx, py - AXIS * ny), (px + (FW - AXIS) * nx, py + (FW - AXIS) * ny)))
    h, w = canvas.shape[:2]
    to_canvas = np.diag([S, S, 1]) @ np.array([[1, 0, PAD], [0, 1, PAD], [0, 0, 1]]) @ c.m
    def cv(p): q = to_canvas @ np.array([p[0], p[1], 1.0]); return q[:2]
    for j in range(MESH_H):
        y0, y1 = j * rowH, (j + 1) * rowH
        if y1 < SHOULDER_Y - 40 or y0 > 470: continue
        tl, tr = cv(pts[j][0]), cv(pts[j][1]); bl, br = cv(pts[j + 1][0]), cv(pts[j + 1][1])
        sTL, sTR, sBL, sBR = [0, y0 * 2], [FW * 2, y0 * 2], [0, y1 * 2], [FW * 2, y1 * 2]
        strip = arm.copy(); strip[:int(y0 * 2) - 1] = 0; strip[int(y1 * 2) + 1:] = 0
        p = np.dstack([strip[..., :3] * strip[..., 3:4], strip[..., 3:4]])
        for tri_s, tri_d in (([sTL, sTR, sBL], [tl, tr, bl]), ([sTR, sBR, sBL], [tr, br, bl])):
            Mx = cv2.getAffineTransform(np.float32(tri_s), np.float32(tri_d))
            wp = cv2.warpAffine(p, Mx, (w, h), flags=cv2.INTER_LINEAR, borderValue=(0, 0, 0, 0))
            m = np.zeros((h, w), np.float32)
            cx_, cy_ = np.mean(tri_d, axis=0)
            grown = [np.array(q) + (np.array(q) - [cx_, cy_]) * 0.04 for q in tri_d]    # tiny overlap hides hairline seams
            cv2.fillConvexPoly(m, np.round(np.array(grown) * 16).astype(np.int32), 1.0, lineType=cv2.LINE_AA, shift=4)
            al = wp[..., 3:4] * m[..., None]
            canvas[...] = wp * m[..., None] + canvas * (1 - al)


def draw_leg(canvas, base, side, e, cl, cf, dx, lift, psi, fi):
    c = base.copy(); c.translate(dx, -lift); c.rotate(limb_rot(side, e, cl, cf, psi), AXIS, HIP_Y)
    blit(canvas, leg, c); blit(canvas, shoe[fi], c)


def render(pose):
    yaw, armA, armB, legA, legB, rock = pose[:6]
    lift = pose[6] if len(pose) > 6 else (0, 0)
    over_arms = pose[7] if len(pose) > 7 else False              # hands on his face: both arms are drawn in front of the body
    flip = yaw < 0
    ay = min(abs(yaw), 180.0)
    sprite_yaw = -ay * LEFT_K if flip else ay                 # real left-turning sprites, no mirroring
    fi = min(range(FRAMES), key=lambda i: abs(YAWS[i] - sprite_yaw))
    psi = math.radians(-ay if flip else ay); cs = math.cos(psi)
    W = int((FW + 2 * PAD) * S); H = int((FH + 2 * PAD) * S)
    canvas = np.zeros((H, W, 4), np.float32); canvas[..., :3] = 0.12; canvas[..., 3] = 1
    base = M()
    draw_leg(canvas, base, +1, *legB[:3], +LEG_LAT * cs, lift[1], psi, fi)
    draw_leg(canvas, base, -1, *legA[:3], -LEG_LAT * cs, lift[0], psi, fi)
    b = base.copy(); b.rotate(rock, AXIS, HIP_Y)
    near_front = ay >= 22
    from_behind = ay > 110                                    # seen from behind: both arms are on our side of the body
    far, near = (armA, armB) if flip else (armB, armA)
    far_sd = -1 if flip else 1
    fl = lambda a: a[4] if len(a) > 4 else 0.0
    if not over_arms: draw_arm(canvas, b, far_sd, *far[:4], far_sd * ARM_LAT * cs, psi, fl(far))
    if not near_front and not from_behind and not over_arms: draw_arm(canvas, b, -far_sd, *near[:4], -far_sd * ARM_LAT * cs, psi, fl(near))
    blit(canvas, under[fi], b); blit(canvas, body[fi], b)
    if over_arms: draw_arm(canvas, b, far_sd, *far[:4], far_sd * ARM_LAT * cs, psi, fl(far)); draw_arm(canvas, b, -far_sd, *near[:4], -far_sd * ARM_LAT * cs, psi, fl(near))
    elif from_behind: draw_arm(canvas, b, far_sd, *far[:4], far_sd * ARM_LAT * cs, psi, fl(far))
    if near_front: draw_arm(canvas, b, -far_sd, *near[:4], -far_sd * ARM_LAT * cs, psi, fl(near))
    return (np.clip(canvas[..., :3], 0, 1) * 255).astype(np.uint8)


def sheet(poses, names, cols=4):
    ims = [render(p) for p in poses]
    h, w = ims[0].shape[:2]
    rows = (len(ims) + cols - 1) // cols
    out = np.zeros((h * rows, w * cols, 3), np.uint8)
    for i, im in enumerate(ims):
        out[(i // cols) * h:(i // cols + 1) * h, (i % cols) * w:(i % cols + 1) * w] = im
        cv2.putText(out, names[i], ((i % cols) * w + 12, (i // cols) * h + 34), cv2.FONT_HERSHEY_SIMPLEX, 1.0, (255, 255, 255), 2)
    return out


if __name__ == '__main__':
    from poses import POSES
    names = list(POSES.keys())
    img = sheet([POSES[n] for n in names], names, cols=int(sys.argv[3]) if len(sys.argv) > 3 else 4)
    s = 0.5
    Image.fromarray(img).resize((int(img.shape[1] * s), int(img.shape[0] * s)), Image.LANCZOS).save(OUT)
    print('wrote', OUT, img.shape)
