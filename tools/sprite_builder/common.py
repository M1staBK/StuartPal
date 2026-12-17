import numpy as np, cv2, math
from PIL import Image
np.seterr(all='ignore')

# ---------------- logical sprite space (same as Spec.kt) ----------------
LW, LH = 324, 510
X0 = 162.0
K = 4            # render pixels per logical pixel (then box-downsampled to OUT)
OUT = 2          # shipped pixels per logical pixel
S = 3.18         # photo px per logical px
R = 116.5        # body radius
XC = 619.0       # photo x of body axis
ROW_HY = 246.0   # photo row of goggle centre
HY = 117.0       # logical y of goggle centre
Y_TOP, DOME_B, DOME_N = 24.0, 96.0, 2.3
Y_BOT, BOT_B, BOT_N = 452.0, 74.0, 2.5
RI, RO, TUBE_H, EYE_DEPTH = 58.8, 69.0, 19.0, 9.0
HOLE_X0 = X0 - 41.8            # goggle centre x at yaw 0
YAW_MIN, YAW_MAX, YAW_STEP = -50.0, 90.0, 5.0   # real turn-around frames both ways (no mirroring: the light stays on his upper left)
FRAMES = int(round((YAW_MAX - YAW_MIN) / YAW_STEP)) + 1
YAWS = [YAW_MIN + YAW_STEP * i for i in range(FRAMES)]
ARM_Y = 262.0                  # shoulder joint
LIGHT = np.array([-0.55, -0.50, 0.67], np.float32)
LIGHT /= np.linalg.norm(LIGHT)


def r_of_y(y):
    y = np.asarray(y, np.float32)
    r = np.zeros_like(y)
    t = (y - Y_TOP) / DOME_B
    m = (t > 0) & (t <= 1)
    r = np.where(m, R * np.power(np.clip(1 - np.power(1 - np.clip(t, 0, 1), DOME_N), 0, 1), 1 / DOME_N), r)
    m2 = (y > Y_TOP + DOME_B) & (y <= Y_BOT - BOT_B)
    r = np.where(m2, R, r)
    tb = (y - (Y_BOT - BOT_B)) / BOT_B
    m3 = (tb > 0) & (tb < 1)
    r = np.where(m3, R * np.power(np.clip(1 - np.power(np.clip(tb, 0, 1), BOT_N), 0, 1), 1 / BOT_N), r)
    return r


def dr_dy(y):
    return (r_of_y(y + 0.6) - r_of_y(y - 0.6)) / 1.2


def shade(nx, ny, nz):
    d = np.clip(nx * LIGHT[0] + ny * LIGHT[1] + nz * LIGHT[2], 0, 1)
    return 0.50 + 0.62 * d + 0.10 * np.clip(-ny, 0, 1)


def surf_normal(sinp, cosp, y):
    ny = -dr_dy(y)
    n = np.sqrt(sinp ** 2 + ny ** 2 + cosp ** 2) + 1e-6
    return sinp / n, ny / n, cosp / n


# ---------------- photo ----------------
REF = np.array(Image.open('reference.jpg').convert('RGB')).astype(np.float32) / 255.0
PH, PW = REF.shape[:2]


def clean_photo():
    img = REF.copy()
    # remove the photographed mouth: per-column vertical interpolation of the skin above and below it
    r0, r1 = 535, 668
    c0, c1 = 360, 745
    top = img[r0 - 3:r0 + 1, c0:c1].mean(0)
    bot = img[r1:r1 + 4, c0:c1].mean(0)
    t = np.linspace(0, 1, r1 - r0)[:, None, None]
    fill = top[None] * (1 - t) + bot[None] * t
    # keep the slow horizontal shading: soften
    m = np.zeros((PH, PW), np.float32)
    m[r0:r1, c0:c1] = 1
    m = cv2.GaussianBlur(m, (0, 0), 7)[..., None]
    full = img.copy()
    full[r0:r1, c0:c1] = fill
    return img * (1 - m) + full * m


PHOTO = clean_photo()
bgc = np.array([28, 29, 34], np.float32) / 255
_nb = (np.abs(PHOTO - bgc).sum(2) > 0.27)
PH_VALID = np.zeros((PH, PW), np.float32)
for _r in range(PH):
    _c = np.where(_nb[_r])[0]
    if len(_c) > 20:
        PH_VALID[_r, _c.min() + 14:_c.max() - 14] = 1.0
PH_VALID = cv2.erode(PH_VALID, np.ones((5, 5), np.uint8))

# ---------------- unwrapped texture grid ----------------
TPX = 4                      # texture px per logical px vertically
NPHI = 2880                  # 8 px per degree
NY = 465 * TPX
PHI_T = ((np.arange(NPHI) + 0.5) * 360.0 / NPHI - 180.0).astype(np.float32)
Y_T = ((np.arange(NY) + 0.5) / TPX).astype(np.float32)
PHI_G, Y_G = np.meshgrid(PHI_T, Y_T)        # (NY,NPHI)
PHI_R = np.radians(PHI_G)


def photo_xy(phi_deg, y):
    p = np.radians(phi_deg)
    xr = XC + S * R * np.sin(p)
    yr = ROW_HY + (y - HY) * S + 78.0 * (1 - np.cos(p))     # undo the low camera angle (bands look arched)
    return xr.astype(np.float32), yr.astype(np.float32)


def sample_photo(img, phi_deg, y, interp=cv2.INTER_LINEAR):
    xr, yr = photo_xy(phi_deg, y)
    return cv2.remap(img, xr, yr, interp, borderMode=cv2.BORDER_REFLECT)


def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def build_albedo():
    # shading of the photo at yaw 0 (so albedo = photo / shade)
    r = r_of_y(Y_G)
    rr = np.maximum(r, 1e-3)
    sp, cp = np.sin(PHI_R), np.cos(PHI_R)
    nx, ny, nz = surf_normal(sp, cp, Y_G)
    sh_b = np.maximum(shade(nx, ny, nz), 0.45)

    ph = sample_photo(PHOTO, PHI_G, Y_G, cv2.INTER_CUBIC)
    # clip bottom rows (below photo) -> mirror extension handled by BORDER_REFLECT; validity:
    xr, yr = photo_xy(PHI_G, Y_G)
    valid = cv2.remap(PH_VALID, xr, yr, cv2.INTER_LINEAR, borderMode=cv2.BORDER_REFLECT)
    a_ph = np.clip(ph / sh_b[..., None], 0, 1.4)
    yel = (a_ph[..., 2] < 0.45 * a_ph[..., 0]) & (a_ph[..., 0] > 0.45)

    absphi = np.abs(PHI_G)
    w_phi = smoothstep(66, 52, absphi)
    w_top = smoothstep(72, 90, Y_G)                         # no photo on the bare dome (hair, cropped top)
    ringm = (((xr - 505.0) / 285.0) ** 2 + ((yr - 248.0) / 262.0) ** 2) < 1.0
    ringm = cv2.GaussianBlur(ringm.astype(np.float32), (0, 0), 6.0)
    w_ph = valid * w_phi * w_top * (1 - np.clip(ringm * 1.6, 0, 1))
    # the photo has a soft shadow cast by the goggle onto the face (and the face is shaded by the renderer anyway),
    # so use clean synthesised skin for the whole face above the bib: no baked shadow under the goggle
    w_ph = w_ph * 0.0          # the denim now comes from the hand-fixed picture (the photo's hip flaps/smudges are gone)
    w_ph = w_ph * (1 - smoothstep(98, 106, Y_G) * (1 - smoothstep(146, 154, Y_G)))     # strap band is synthesised
    # photo only reaches y~412; below that fade to the mirrored extension (BORDER_REFLECT) -> fine

    def med(phi0, phi1, y0, y1):
        m = (PHI_G >= phi0) & (PHI_G <= phi1) & (Y_G >= y0) & (Y_G <= y1) & (valid > 0.9)
        return np.median(a_ph[m], axis=0)

    skin = med(18, 40, 238, 270)

    skin_top = med(-5, 15, 238, 268)
    denim = np.array([0.22, 0.41, 0.54], np.float32)
    sl = 0.30 * skin[0] + 0.59 * skin[1] + 0.11 * skin[2]
    lum = 0.30 * a_ph[..., 0] + 0.59 * a_ph[..., 1] + 0.11 * a_ph[..., 2]
    ratio = np.clip(lum / sl, 0.72, 1.22)[..., None]
    bor = a_ph[..., 2] / np.maximum(a_ph[..., 0], 1e-3)
    wsk = smoothstep(0.62, 0.36, bor)[..., None]
    wsk = cv2.GaussianBlur(wsk[..., 0], (0, 0), 1.0)[..., None]
    a_ph = a_ph * (1 - wsk) + skin[None, None, :] * ratio * wsk
    strap = med(42, 56, 119, 136)
    print('skin', skin, 'denim', denim, 'strap', strap)
    return dict(a_ph=a_ph, w_ph=w_ph, skin=skin, denim=denim, strap=strap, valid=valid)


def fbm(shape, seed, scales=((8, 1.0), (32, 0.6), (96, 0.4))):
    rng = np.random.RandomState(seed)
    out = np.zeros(shape, np.float32)
    for sc, amp in scales:
        small = rng.randn(shape[0] // sc + 2, shape[1] // sc + 2).astype(np.float32)
        out += amp * cv2.resize(small, (shape[1], shape[0]), interpolation=cv2.INTER_CUBIC)
    return out / sum(a for _, a in scales)


def stitched_edges(mask, px_in=5, dash=9, width=1.3):
    """orange stitching just inside the edge of mask; returns 0..1 coverage"""
    d = cv2.distanceTransform((mask > 0.5).astype(np.uint8), cv2.DIST_L2, 5)
    line = np.clip(1 - np.abs(d - px_in) / width, 0, 1)
    dashes = ((np.arange(mask.shape[1])[None, :] // dash + np.arange(mask.shape[0])[:, None] // dash) % 2 == 0)
    # use both axes so dashes show on vertical and horizontal runs
    return line * (dashes * 0.55 + 0.45)


def poly_mask(points, width, shape):
    """polyline in (phi_deg, y_logical) -> mask in texture space"""
    m = np.zeros(shape, np.uint8)
    pts = []
    for ph, y in points:
        pts.append([(ph + 180.0) / 360.0 * NPHI, y * TPX])
    pts = np.array(pts, np.float32)
    # smooth with spline-ish: densify with cubic interpolation
    t = np.linspace(0, 1, len(pts))
    tt = np.linspace(0, 1, 200)
    xs = np.interp(tt, t, pts[:, 0]); ys = np.interp(tt, t, pts[:, 1])
    from scipy.ndimage import gaussian_filter1d
    xs = gaussian_filter1d(xs, 6, mode='nearest'); ys = gaussian_filter1d(ys, 6, mode='nearest')
    line = np.stack([xs, ys], 1).astype(np.int32)
    cv2.polylines(m, [line], False, 255, int(width * TPX), cv2.LINE_AA)
    return m.astype(np.float32) / 255.0


FIX = np.array(Image.open('fixed_front.png').convert('RGB')).astype(np.float32) / 255.0
FIX_CX, FIX_S, FIX_Y0 = 990.5, 3.11, 349.0     # your painted front view: body axis px, px per logical unit, head-top row


def fixed_albedo():
    """Your hand-fixed front view, turned back into flat colour (picture / the lighting the renderer applies at yaw 0)."""
    p = np.radians(PHI_G)
    xr = (FIX_CX + FIX_S * r_of_y(Y_G) * np.sin(p)).astype(np.float32)      # r(y): the body narrows at the bottom dome
    yr = (FIX_Y0 + (Y_G - Y_TOP) * FIX_S).astype(np.float32)
    img = cv2.remap(FIX, xr, yr, cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)
    sp, cp = np.sin(p), np.cos(p)
    nx, ny, nz = surf_normal(sp, cp, Y_G)
    sh = np.maximum(shade(nx, ny, nz), 0.45) * (0.80 + 0.20 * np.power(np.maximum(cp, 0), 0.6))
    return np.clip(img / sh[..., None], 0, 1.4), img


def hip_line(ap):
    """Top edge of the hip denim: leaves the bib edge at y~339 and flares down to ~362 at the rim (as in the fixed picture)."""
    return 339.0 + 23.0 * smoothstep(46, 90, ap)


def fixed_weight(img):
    ap = np.abs(PHI_G)
    ap = np.where(ap > 180, 360 - ap, ap)
    below_neck = smoothstep(266, 284, Y_G)
    not_bottom = 1 - smoothstep(444, 451, Y_G)
    strap = smoothstep(77, 71, ap) * smoothstep(36, 42, ap) * smoothstep(232, 242, Y_G) * (1 - smoothstep(280 - 16 * smoothstep(46, 62, ap) + 16, 296 - 16 * smoothstep(46, 62, ap) + 16, Y_G))   # straps run right out to the rim
    bib = smoothstep(48, 43, ap)                                                  # bib and belly (stops at the bib edge: your edit has a smudge beside it)
    he = hip_line(ap)
    hips = smoothstep(80, 74, ap) * smoothstep(he + 6, he + 16, Y_G)              # smooth denim hips (below the smudge)
    # straps: only where the picture really is denim (plus its stitching), so no patch of painted skin comes along
    den = ((img[..., 2] > 0.8 * img[..., 0]) | (img[..., 0] - img[..., 2] < 0.12)).astype(np.float32)
    den = cv2.dilate(den, np.ones((9, 9), np.uint8))
    strap = strap * cv2.GaussianBlur(den, (0, 0), 2.0)
    w = np.maximum(np.maximum(strap, bib * below_neck), hips) * not_bottom
    return cv2.GaussianBlur(w.astype(np.float32), (0, 0), 1.5)


def build_texture():
    A = build_albedo()
    skin, denim, strap = A['skin'], A['denim'], A['strap']
    h, w = Y_G.shape
    tex = np.ones((h, w, 3), np.float32) * skin
    # gentle vertical skin variation + tiny mottling
    n = fbm((h, w), 3)
    tex *= (1 + 0.025 * n)[..., None]

    # ---- denim region masks ----
    ph = PHI_G
    apf = np.abs(PHI_G)
    side_panel = (Y_G >= hip_line(apf)).astype(np.float32)             # hip panels all the way round, flaring out from the bib
    bib_front = ((np.abs(ph + 2) < 47) & (Y_G >= 293)).astype(np.float32)
    back_panel = ((np.abs(np.abs(ph) - 180 + 2) < 47) & (Y_G >= 270)).astype(np.float32)
    # back panel wraps around +-180 -> handle via angular distance
    dback = np.abs(((ph - 178 + 180) % 360) - 180)
    back_panel = ((dback < 47) & (Y_G >= 270)).astype(np.float32)
    den_mask = np.clip(side_panel + bib_front + back_panel, 0, 1)
    den_mask = cv2.GaussianBlur(den_mask, (0, 0), 1.2)

    # straps over the shoulders (centre lines in phi/y)
    L = [(-37, 290), (-48, 274), (-60, 260), (-74, 249), (-92, 244), (-112, 247), (-128, 258), (-135, 270)]
    Rr = [(60, 290), (66, 276), (74, 262), (84, 251), (98, 245), (114, 248), (127, 258), (132, 270)]
    strap_mask = np.clip(poly_mask(L, 17, den_mask.shape) + poly_mask(Rr, 17, den_mask.shape), 0, 1)

    dn = fbm((h, w), 7, scales=((3, 1.0), (10, 0.8), (40, 0.5)))
    weave = 0.5 + 0.5 * np.sin((np.arange(w)[None, :] * 0.9 + np.arange(h)[:, None] * 0.9))
    den_tex = np.ones((h, w, 3), np.float32) * denim
    den_tex *= (1 + 0.07 * dn + 0.03 * weave)[..., None]
    # a little cloth-fold shading near the waistband
    den_tex *= (1 - 0.10 * np.exp(-np.maximum(Y_G - 352, 0) / 6.0) * side_panel)[..., None]

    garment = np.clip(den_mask + strap_mask, 0, 1)
    tex = tex * (1 - garment[..., None]) + den_tex * garment[..., None]
    stitch = np.maximum(stitched_edges(den_mask > 0.5), stitched_edges(strap_mask > 0.5, 4, 8, 1.1))
    tex = tex * (1 - 0.55 * stitch[..., None]) + np.array([0.86, 0.60, 0.30], np.float32) * (0.55 * stitch[..., None])

    # ---- goggle strap around the head ----
    sy0, sy1 = 112.0, 141.0
    band = smoothstep(sy0 - 1.0, sy0 + 1.0, Y_G) * (1 - smoothstep(sy1 - 1.0, sy1 + 1.0, Y_G))
    st = np.ones((h, w, 3), np.float32) * strap
    ridges = 0.5 + 0.5 * np.sin((Y_G - sy0) / (sy1 - sy0) * 2 * np.pi * 2.0 - 1.2)
    st *= (0.85 + 0.30 * ridges)[..., None]
    tex = tex * (1 - band[..., None]) + st * band[..., None]

    # ---- blend the real photo in the front hemisphere ----
    wph = A['w_ph'][..., None]
    tex = tex * (1 - wph) + A['a_ph'] * wph
    # ---- your hand-fixed denim / straps / shoulders on top ----
    fa, fimg = fixed_albedo()
    wf = fixed_weight(fimg)[..., None]
    tex = tex * (1 - wf) + fa * wf
    return np.clip(tex, 0, 1.3)


def sample_tex(tex, phi_deg, y):
    u = (phi_deg + 180.0) / 360.0 * NPHI - 0.5
    v = y * TPX - 0.5
    return cv2.remap(tex, u.astype(np.float32), v.astype(np.float32), cv2.INTER_LINEAR,
                     borderMode=cv2.BORDER_WRAP if False else cv2.BORDER_REPLICATE)


def render_body(tex, yaw_deg, W=LW * K, H=LH * K):
    """returns rgb (H,W,3), alpha, depth z (logical units), plus helper grids"""
    j = (np.arange(W, dtype=np.float32) + 0.5) / K
    i = (np.arange(H, dtype=np.float32) + 0.5) / K
    x, y = np.meshgrid(j, i)
    dx = x - X0
    r = r_of_y(y)
    inside = (np.abs(dx) < r) & (r > 0.5)
    rs = np.maximum(r, 1e-3)
    sinp = np.clip(dx / rs, -1, 1)
    cosp = np.sqrt(np.clip(1 - sinp ** 2, 0, 1))
    phiv = np.degrees(np.arcsin(sinp))
    phio = ((phiv - yaw_deg + 180.0) % 360.0) - 180.0
    alb = sample_tex(tex, phio, y)
    nx, ny, nz = surf_normal(sinp, cosp, y)
    sh = shade(nx, ny, nz)
    # soft ambient occlusion toward the silhouette and the bottom
    ao = 0.80 + 0.20 * np.power(cosp, 0.6)
    rgb = alb * (sh * ao)[..., None]
    z = r * cosp
    alpha = inside.astype(np.float32)
    return rgb, alpha, z, x, y
