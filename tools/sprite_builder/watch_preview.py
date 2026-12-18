"""Mock of the watch-the-screen scene using the same constants as CompanionView (COUCH_TOP, body drop, bucket spot).
   python3 watch_preview.py <assets> <out.png>"""
import sys, math
import numpy as np, cv2
from PIL import Image
sys.argv = [sys.argv[0]] + sys.argv[1:]
A = sys.argv[1] if len(sys.argv) > 1 else '../../app/src/main/assets'
OUT = sys.argv[2] if len(sys.argv) > 2 else 'watch.png'
import pose_preview as P
P.A = A
COUCH_TOP = 282.0      # body-sprite y where the top of the couch's backrest is
DROP = 24.0            # how far he sinks into the couch
BUCKET_X, BUCKET_BOTTOM = 558.0, 44.0     # in couch-sprite coordinates


def scene(pose, label, mouth_arm_over_bucket=False):
    img = P.render(pose)
    S, PAD = P.S, P.PAD
    # redraw with drop: simple approach - render him on a shifted canvas
    return img


def compose(pose, label):
    yaw, armA, armB, legA, legB, rock = pose[:6]
    # render the rig lowered by DROP
    import types
    base = P.M(); base.translate(0, DROP)
    W = int((P.FW + 2 * P.PAD) * P.S); H = int((P.FH + 2 * P.PAD) * P.S)
    canvas = np.zeros((H, W, 4), np.float32); canvas[..., :3] = 0.10; canvas[..., 3] = 1
    flip = yaw < 0; ay = min(abs(yaw), 180.0)
    sprite_yaw = ay
    fi = min(range(P.FRAMES), key=lambda i: abs(P.YAWS[i] - sprite_yaw))
    psi = math.radians(ay); cs = math.cos(psi)
    P.draw_leg(canvas, base, +1, *legB[:3], +P.LEG_LAT * cs, 0, psi, fi)
    P.draw_leg(canvas, base, -1, *legA[:3], -P.LEG_LAT * cs, 0, psi, fi)
    b = base.copy(); b.rotate(rock, P.AXIS, P.HIP_Y)
    fl = lambda a: a[4] if len(a) > 4 else 0.0
    # arms first (they go behind the body and the couch), then the body
    P.draw_arm(canvas, b, -1, *armA[:4], -1 * P.ARM_LAT * cs, psi, fl(armA))
    P.draw_arm(canvas, b, +1, *armB[:4], +1 * P.ARM_LAT * cs, psi, fl(armB))
    P.blit(canvas, P.under[fi], b); P.blit(canvas, P.body[fi], b)
    # couch + bucket (drawn in window space: sprite origin so that the couch centre is on the body axis)
    couch = np.array(Image.open(f'{A}/couch_back.png').convert('RGBA'), np.float32) / 255
    bucket = np.array(Image.open(f'{A}/bucket.png').convert('RGBA'), np.float32) / 255
    cm = P.M(); cm.translate(P.AXIS - 300.0, COUCH_TOP)
    P.blit(canvas, couch, cm)       # blit expects a (FW x FH)-logical sprite; couch is 600x215 logical -> scale correctly below
    return canvas


def blit_free(canvas, sprite, x, y, lw, lh):
    """draw sprite (2x px) with its top-left at logical (x, y)"""
    S, PAD = P.S, P.PAD
    sc = S / 2.0
    M = np.float32([[sc, 0, (x + 0) * S + PAD * S], [0, sc, (y) * S + PAD * S]])
    h, w = canvas.shape[:2]
    p = np.dstack([sprite[..., :3] * sprite[..., 3:4], sprite[..., 3:4]])
    wp = cv2.warpAffine(p, M, (w, h), flags=cv2.INTER_AREA if sc < 1 else cv2.INTER_LINEAR, borderValue=(0, 0, 0, 0))
    a = wp[..., 3:4]
    canvas[...] = wp + canvas * (1 - a)


def make(pose, label):
    yaw, armA, armB, legA, legB, rock = pose[:6]
    base = P.M(); base.translate(0, DROP)
    W = int((P.FW + 2 * P.PAD) * P.S); H = int((P.FH + 2 * P.PAD) * P.S)
    canvas = np.zeros((H, W, 4), np.float32); canvas[..., :3] = 0.10; canvas[..., 3] = 1
    ay = min(abs(yaw), 180.0)
    fi = min(range(P.FRAMES), key=lambda i: abs(P.YAWS[i] - ay))
    psi = math.radians(ay); cs = math.cos(psi)
    P.draw_leg(canvas, base, +1, *legB[:3], +P.LEG_LAT * cs, 0, psi, fi)
    P.draw_leg(canvas, base, -1, *legA[:3], -P.LEG_LAT * cs, 0, psi, fi)
    b = base.copy(); b.rotate(rock, P.AXIS, P.HIP_Y)
    fl = lambda a: a[4] if len(a) > 4 else 0.0
    P.draw_arm(canvas, b, -1, *armA[:4], -1 * P.ARM_LAT * cs, psi, fl(armA))
    P.draw_arm(canvas, b, +1, *armB[:4], +1 * P.ARM_LAT * cs, psi, fl(armB))
    P.blit(canvas, P.under[fi], b); P.blit(canvas, P.body[fi], b)
    couch = np.array(Image.open(f'{A}/couch_back.png').convert('RGBA'), np.float32) / 255
    bucket = np.array(Image.open(f'{A}/bucket.png').convert('RGBA'), np.float32) / 255
    blit_free(canvas, couch, P.AXIS - 300.0, COUCH_TOP, 600, 215)
    blit_free(canvas, bucket, P.AXIS - 300.0 + BUCKET_X - 48, COUCH_TOP + BUCKET_BOTTOM - 130, 96, 130)
    out = (np.clip(canvas[..., :3], 0, 1) * 255).astype(np.uint8)
    cv2.putText(out, label, (12, 34), cv2.FONT_HERSHEY_SIMPLEX, 1.0, (255, 255, 255), 2)
    return out


POSES = {
    'watching: chew':   (162, (150, .8, 0, 60),   (8, 1, 0, 0),      (4, 1, 0, 0), (4, 1, 0, 0), 0),
    'reach for popcorn': (162, (100, 1, .2, 0),   (8, 1, 0, 0),      (4, 1, 0, 0), (4, 1, 0, 0), 0),
    'cheer':            (162, (155, 1, .2, -20),  (150, 1, .2, 20),  (4, 1, 0, 0), (4, 1, 0, 0), 3),
    'look back at you': (30,  (100, 1, .2, 0),    (8, 1, 0, 0),      (4, 1, 0, 0), (4, 1, 0, 0), 0),
}
if __name__ == '__main__':
    ims = [make(p, n) for n, p in POSES.items()]
    # crop to the interesting part
    crop = [im[int(60 * P.S):int((FH := 510 + 130) * P.S), int(60 * P.S):int((324 + 2 * P.PAD - 60) * P.S)] for im in ims]
    h, w = crop[0].shape[:2]
    sheet = np.hstack(crop[:2]); sheet2 = np.hstack(crop[2:4])
    full = np.vstack([sheet, sheet2])
    Image.fromarray(full).resize((full.shape[1] // 2, full.shape[0] // 2), Image.LANCZOS).save(OUT)
    print('wrote', OUT, full.shape)
