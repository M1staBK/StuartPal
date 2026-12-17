from common import *
import os, sys

OUTDIR = sys.argv[1] if len(sys.argv) > 1 else '../out_assets'
os.makedirs(OUTDIR, exist_ok=True)

STEEL = np.array([0.74, 0.75, 0.78], np.float32)
PHI_C = math.degrees(math.asin(-41.8 / (R + TUBE_H)))        # goggle sits slightly to the left of the face centre
MOUTH_PHI = -10.0
MOUTH_Y = HY + (600 - ROW_HY) / S
LEG_LAT = 40.5
ARM_LAT = 122.0
HIP_Y = 420.0

tex = build_texture()
SKIN = np.array([1.158, 0.765, 0.222], np.float32)
DENIM_LIT = None


def premult_resize(rgb, a, w, h):
    p = np.dstack([rgb * a[..., None], a])
    p = cv2.resize(p, (w, h), interpolation=cv2.INTER_AREA)
    aa = p[..., 3]
    rgb2 = np.where(aa[..., None] > 1e-4, p[..., :3] / np.maximum(aa[..., None], 1e-4), 0)
    return np.dstack([np.clip(rgb2, 0, 1), aa])


def save_png(path, rgba):
    Image.fromarray((np.clip(rgba, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGBA').save(path, optimize=True)


# ------------------------------------------------------------------ hair
HAIR = [  # rho, azimuth(deg, object), height, curl direction(deg, object), width
    (5, -35, 15, -70, 3.6), (12, 20, 13, 60, 3.2), (9, 110, 12, 160, 3.0),
    (16, -110, 11, -150, 2.8), (3, 65, 17, 20, 3.4), (14, 160, 10, 200, 2.6),
]


def hair_layers(yaw, W, H):
    back = np.zeros((H, W, 4), np.float32)
    front = np.zeros((H, W, 4), np.float32)
    for rho, beta, Lh, gam, wd in HAIR:
        t = 1 - (1 - (rho / R) ** DOME_N) ** (1 / DOME_N)
        yr = Y_TOP + DOME_B * t
        b = math.radians(beta + yaw)
        xr = X0 + rho * math.sin(b)
        zr = rho * math.cos(b)
        g = math.radians(gam + yaw)
        pts = []
        ws = []
        for tt in np.linspace(0, 1, 14):
            px = xr + math.sin(g) * Lh * 0.55 * tt ** 1.7
            py = yr + 1.5 - Lh * (tt - 0.30 * tt * tt)
            pts.append((px * K, py * K))
            ws.append(wd * (1 - 0.8 * tt) * K)
        layer = front if zr > -2 else back
        buf = np.zeros((H, W), np.uint8)
        for (p0, w0), (p1, w1) in zip(zip(pts[:-1], ws[:-1]), zip(pts[1:], ws[1:])):
            cv2.line(buf, (int(p0[0]), int(p0[1])), (int(p1[0]), int(p1[1])), 255, max(1, int((w0 + w1) / 2)), cv2.LINE_AA)
        m = buf.astype(np.float32) / 255
        col = np.array([0.07, 0.07, 0.09], np.float32)
        layer[..., :3] = layer[..., :3] * (1 - m[..., None]) + col * m[..., None]
        layer[..., 3] = np.maximum(layer[..., 3], m)
    return back, front


def over(base_rgb, base_a, top_rgb, top_a):
    a = top_a + base_a * (1 - top_a)
    rgb = (top_rgb * top_a[..., None] + base_rgb * (base_a * (1 - top_a))[..., None]) / np.maximum(a[..., None], 1e-5)
    return rgb, a


# ------------------------------------------------------------------ body + goggle
def render_frame(yaw):
    W, H = LW * K, LH * K
    rgb, alpha, zb, x, y = render_body(tex, yaw)
    zb = np.where(alpha > 0, zb, -1e9)
    z = zb.copy()

    phig = math.radians(PHI_C + yaw)
    sg, cg = math.sin(phig), math.cos(phig)
    RF = R + TUBE_H
    Cx = X0 + RF * sg
    Cz = RF * cg
    face_vis = cg > 0.04
    dxg = x - Cx
    v = y - HY
    info = dict(Cx=Cx, cg=cg, sg=sg)
    win = np.zeros(alpha.shape, bool)

    # ---- tube wall (outer cylinder) ----
    q2 = RO ** 2 - v ** 2
    wall_ok = (q2 > 0) & (abs(sg) > 0.02)
    q = np.sqrt(np.maximum(q2, 0))
    sgn = 1.0 if sg > 0 else -1.0
    zw = Cz + (dxg * cg + sgn * q) / (sg if abs(sg) > 0.02 else 0.02)
    tax = dxg * sg + (zw - Cz) * cg
    wall = wall_ok & (tax <= 0.5) & (tax >= -90)
    u_s = -sgn * q
    nwx, nwy, nwz = (u_s / RO) * cg, v / RO, -(u_s / RO) * sg
    shw = 0.45 + 0.65 * np.clip(nwx * LIGHT[0] + nwy * LIGHT[1] + nwz * LIGHT[2], 0, 1)
    Hh = LIGHT + np.array([0, 0, 1], np.float32); Hh /= np.linalg.norm(Hh)
    spec = np.power(np.clip(nwx * Hh[0] + nwy * Hh[1] + nwz * Hh[2], 0, 1), 28)
    wall_col = (STEEL * 0.78)[None, None, :] * shw[..., None] + (0.30 * spec)[..., None]
    wall_col *= (0.88 + 0.12 * np.clip(-nwy, -1, 1) * 1.0 + 0.0)[..., None]
    # contact shadow where the tube meets the head
    ao = 0.62 + 0.38 * smoothstep(0.0, 9.0, zw - zb)
    wall_col *= ao[..., None]
    wm = wall & (zw > z + 0.05)
    rgb = np.where(wm[..., None], wall_col, rgb)
    alpha = np.where(wm, 1.0, alpha)
    z = np.where(wm, zw, z)

    # ---- front face annulus / hole ----
    if face_vis:
        u = dxg / cg
        rho = np.hypot(u, v)
        zf = Cz - dxg * (sg / cg)
        ann = (rho <= RO) & (rho >= RI)
        s = np.clip((rho - RI) / (RO - RI), 0, 1)
        th = np.arctan2(v, u)
        # radial bevel profile
        prof = np.where(s < 0.07, 0.42 + 6.0 * s,
               np.where(s < 0.30, 0.84 + 0.30 * (s - 0.07) / 0.23,
               np.where(s < 0.78, 1.14 - 0.14 * (s - 0.30) / 0.48,
               np.where(s < 0.94, 1.0 - 1.9 * (s - 0.78), 0.70 - 6.0 * (s - 0.94)))))
        ang = 0.80 + 0.28 * np.cos(th + 2.36) + 0.06 * np.cos(2 * th - 0.4)
        brushed = 1 + 0.025 * fbm(rho.shape, 5, scales=((2, 1.0), (6, 0.5)))
        fcol = STEEL[None, None, :] * (prof * ang * brushed)[..., None]
        fcol = np.clip(fcol, 0, 1)
        fm = ann & (zf > z - 0.3)
        rgb = np.where(fm[..., None], fcol, rgb)
        alpha = np.where(fm, 1.0, alpha)
        z = np.where(fm, zf, z)

        # hole: window onto the eye + visible inner wall
        hole = (rho < RI) & (zf > z - 0.3)
        xe = Cx - EYE_DEPTH * sg
        ue = (x - xe) / cg
        rho_e = np.hypot(ue, v)
        win = hole & (rho_e < RI)
        inner = hole & ~win
        # inner wall colour: darker deeper, brighter on the side that catches light
        side = np.clip(((ue / RI) * -0.6 + (v / RI) * -0.4), -1, 1)
        icol = np.array([0.20, 0.21, 0.24], np.float32)[None, None, :] * (0.7 + 0.3 * side)[..., None]
        rgb = np.where(inner[..., None], icol, rgb)
        alpha = np.where(inner, 1.0, alpha)
        z = np.where(inner, zf - 1.0, z)
        # window: transparent (the eye is drawn by the app underneath), with a glass sheen on top
        alpha = np.where(win, 0.0, alpha)
        shade_edge = smoothstep(0.72, 1.0, rho_e / RI)
        t = np.clip(-(ue / RI) * 0.72 - (v / RI) * 0.69, -1, 1)
        sheen = smoothstep(0.30, 0.95, t) * smoothstep(0.55, 0.78, rho_e / RI) * (1 - smoothstep(0.88, 0.98, rho_e / RI))
        gl_a = np.clip(0.38 * shade_edge + 0.0, 0, 1)
        sh_a = np.clip(0.55 * sheen, 0, 1)
        wa = np.where(win, np.clip(gl_a + sh_a * (1 - gl_a), 0, 1), 0)
        wc = (np.array([0.02, 0.02, 0.03], np.float32)[None, None, :] * gl_a[..., None] +
              np.array([1, 1, 1], np.float32)[None, None, :] * (sh_a * (1 - gl_a))[..., None]) / np.maximum(wa[..., None], 1e-4)
        rgb = np.where(win[..., None], wc, rgb)
        alpha = np.where(win, wa, alpha)

    # ---- hair ----
    hb, hf = hair_layers(yaw, W, H)
    # back strands are behind the head: only visible outside the body
    rgb, alpha = over(hb[..., :3], hb[..., 3], rgb, alpha)[0:2] if False else (rgb, alpha)
    comp_rgb, comp_a = over(hb[..., :3], hb[..., 3], rgb, alpha)
    comp_rgb, comp_a = over(comp_rgb, comp_a, hf[..., :3], hf[..., 3])
    info['win'] = win
    return comp_rgb, comp_a, info



SOCKET = np.array([0.09, 0.09, 0.11], np.float32)     # what you see deep inside the goggle


def make_underlay(out, win_small):
    """
    An opaque layer drawn UNDER the body sprite. The body sprite has see-through pixels on purpose (the goggle window,
    where the app paints the eye), but it also has enclosed see-through pixels that are not meant to be (pocket, bib,
    the part of the goggle window the eye does not cover when he turns sideways). This layer fills every enclosed hole
    with a solid colour, so nothing behind him can ever shine through. The outside of the silhouette is untouched.
    """
    from scipy import ndimage as ndi
    rgb, a = out[..., :3], out[..., 3]
    solid = a > 0.97
    bg = ~solid
    lab, n = ndi.label(bg)                                   # 4-connected background regions
    border = np.unique(np.concatenate([lab[0, :], lab[-1, :], lab[:, 0], lab[:, -1]]))
    exterior = np.isin(lab, border[border > 0])
    holes = bg & ~exterior                                   # enclosed see-through pixels
    holes = holes | (win_small & ~exterior)
    grown = ndi.binary_dilation(holes, iterations=2) & (holes | (a > 0.25))   # cover the seam, never poke outside
    idx = ndi.distance_transform_edt(~solid, return_distances=False, return_indices=True)
    col = rgb[idx[0], idx[1]]                                # nearest solid colour (denim, skin, steel ...)
    col = np.where(win_small[..., None], SOCKET, col)
    res = np.dstack([col, grown.astype(np.float32)])
    return res


def frame_outputs():
    spec = dict(HOLE_CX=[], HOLE_RX=[], EYE_CX=[], MOUTH_CX=[], MOUTH_SC=[])
    for i, yaw in enumerate(YAWS):
        rgb, a, info = render_frame(yaw)
        out = premult_resize(rgb, a, LW * OUT, LH * OUT)
        save_png(f'{OUTDIR}/body_{i}.png', out)
        wsmall = cv2.resize(info['win'].astype(np.float32), (LW * OUT, LH * OUT), interpolation=cv2.INTER_AREA) > 0.5
        save_png(f'{OUTDIR}/under_{i}.png', make_underlay(np.clip(out, 0, 1), wsmall))
        spec['HOLE_CX'].append(info['Cx'])
        spec['HOLE_RX'].append(max(1.0, RI * abs(info['cg'])) if info['cg'] > 0.04 else 0.0)
        spec['EYE_CX'].append(info['Cx'] - EYE_DEPTH * info['sg'])
        mp = math.radians(MOUTH_PHI + yaw)
        spec['MOUTH_CX'].append(X0 + R * math.sin(mp))
        spec['MOUTH_SC'].append(max(0.0, math.cos(mp)))
        print('frame', i, yaw, 'hole', round(info['Cx'], 1), round(RI * info['cg'], 1))
    return spec


# ------------------------------------------------------------------ limbs
def lit(nx, ny, nz):
    return shade(nx, ny, nz)


def render_arm():
    W, H = LW * K, LH * K
    j = (np.arange(W, dtype=np.float32) + 0.5) / K
    i = (np.arange(H, dtype=np.float32) + 0.5) / K
    x, y = np.meshgrid(j, i)
    y0, y1 = ARM_Y, 404.0
    s = np.clip((y - y0) / (y1 - y0), 0, 1)
    rad = 21.5 - 8.0 * smoothstep(0.0, 1.0, s) + 1.6 * np.sin(np.pi * np.clip(s * 0.9, 0, 1))    # slim, tapering noodle arm: soft shoulder -> thin wrist
    cen = X0 + 2.0 * np.sin(np.pi * np.clip(s, 0, 1) * 0.92)                                      # hugs the body
    dx = x - cen
    rgb = np.zeros((H, W, 3), np.float32)
    a = np.zeros((H, W), np.float32)
    tube = (y >= y0) & (y <= y1) & (np.abs(dx) < rad)
    nx = np.clip(dx / rad, -1, 1); nz = np.sqrt(np.clip(1 - nx ** 2, 0, 1))
    sh = shade(nx, 0.0 * nx, nz)
    sh = 0.80 * sh + 0.20 * 0.86                       # matte, soft shading (no hard metal highlight), same light as the body
    rgb = np.where(tube[..., None], SKIN[None, None, :] * sh[..., None], rgb); a = np.where(tube, 1.0, a)
    r0 = 21.5
    d = np.hypot(x - X0, y - y0)
    cap = (y < y0) & (d < r0)
    nxs, nys = (x - X0) / r0, (y - y0) / r0
    nzs = np.sqrt(np.clip(1 - nxs ** 2 - nys ** 2, 0, 1))
    csh = 0.80 * shade(nxs, nys, nzs) + 0.20 * 0.86                      # same matte shading as the tube: no seam at the shoulder
    rgb = np.where(cap[..., None], SKIN[None, None, :] * csh[..., None], rgb); a = np.where(cap, 1.0, a)
    gcx = X0 + 2.0 * math.sin(math.pi * 0.92)
    gc = (gcx, 424.0); gr = 19.0
    dg = np.hypot(x - gc[0], (y - gc[1]) * 0.96)
    gm = dg < gr
    gx, gy = (x - gc[0]) / gr, (y - gc[1]) / gr
    gz = np.sqrt(np.clip(1 - gx ** 2 - gy ** 2, 0, 1))
    gsh = shade(gx, gy, gz)
    gcol = np.array([0.10, 0.10, 0.12], np.float32)[None, None, :] * (0.55 + 0.9 * gsh[..., None])
    gcol += (0.14 * np.power(np.clip(gx * -0.45 + gy * -0.45 + gz * 0.77, 0, 1), 10))[..., None]   # soft glove sheen
    rgb = np.where(gm[..., None], gcol, rgb); a = np.where(gm, 1.0, a)
    tm = (np.hypot((x - (gc[0] - 13)), (y - (gc[1] - 8)) * 1.1) < 7.0) & ~gm            # thumb on the inner side
    rgb = np.where(tm[..., None], np.array([0.10, 0.10, 0.12], np.float32) * 0.95, rgb); a = np.where(tm, 1.0, a)
    return premult_resize(rgb, a, LW * OUT, LH * OUT)


DENIM_ALB = np.array([0.22, 0.41, 0.54], np.float32)


def render_leg():
    W, H = LW * K, LH * K
    j = (np.arange(W, dtype=np.float32) + 0.5) / K
    i = (np.arange(H, dtype=np.float32) + 0.5) / K
    x, y = np.meshgrid(j, i)
    dx = x - X0
    top, bot, hw = 414.0, 487.0, 26.0
    rr = 7.0
    qx = np.abs(dx) - (hw - rr)
    qy = np.abs(y - (top + bot) / 2) - ((bot - top) / 2 - rr)
    sd = np.sqrt(np.maximum(qx, 0) ** 2 + np.maximum(qy, 0) ** 2) + np.minimum(np.maximum(qx, qy), 0) - rr
    m = sd < 0
    nx = np.clip(dx / hw, -1, 1); nz = np.sqrt(np.clip(1 - nx ** 2, 0, 1))
    sh = shade(nx, 0 * nx, nz)
    noise = 1 + 0.07 * fbm(x.shape, 9, scales=((3, 1.0), (10, 0.6)))
    col = DENIM_ALB[None, None, :] * (sh * noise)[..., None] * 0.95
    # turned-up cuff
    cuff = y > 472
    col = np.where(cuff[..., None], col * 1.12, col)
    edge = np.clip(1 - np.abs(y - 472) / 1.2, 0, 1)
    col = col * (1 - 0.45 * edge[..., None])
    st = np.clip(1 - np.abs(y - 478.5) / 0.7, 0, 1) * (((x * 1.0) // 4) % 2 == 0)
    col = col * (1 - 0.6 * st[..., None]) + np.array([0.86, 0.60, 0.30], np.float32) * (0.6 * st[..., None])
    st2 = np.clip(1 - np.abs(y - 424) / 0.7, 0, 1)
    a = m.astype(np.float32)
    return premult_resize(np.clip(col, 0, 1), a, LW * OUT, LH * OUT)


def render_shoe(yaw):
    W, H = LW * K, LH * K
    j = (np.arange(W, dtype=np.float32) + 0.5) / K
    i = (np.arange(H, dtype=np.float32) + 0.5) / K
    x, y = np.meshgrid(j, i)
    ax, ay, az, zoff = 26.0, 20.0, 40.0, 9.0
    cy = 510.0 - ay
    Y = math.radians(yaw); cY, sY = math.cos(Y), math.sin(Y)
    dx = x - X0
    oy = y - cy
    A = sY ** 2 / ax ** 2 + cY ** 2 / az ** 2
    B = -2 * dx * cY * sY / ax ** 2 + 2 * cY * (dx * sY - zoff) / az ** 2
    C = dx ** 2 * cY ** 2 / ax ** 2 + oy ** 2 / ay ** 2 + (dx * sY - zoff) ** 2 / az ** 2 - 1
    disc = B ** 2 - 4 * A * C
    m = disc > 0
    vz = (-B + np.sqrt(np.maximum(disc, 0))) / (2 * A)
    ox = dx * cY - vz * sY
    oz = dx * sY + vz * cY - zoff
    gx, gy, gz = ox / ax ** 2, oy / ay ** 2, oz / az ** 2
    nxv = gx * cY + gz * sY
    nzv = -gx * sY + gz * cY
    nn = np.sqrt(nxv ** 2 + gy ** 2 + nzv ** 2) + 1e-6
    nxv, nyv, nzv = nxv / nn, gy / nn, nzv / nn
    sh = shade(nxv, nyv, nzv)
    col = np.array([0.075, 0.075, 0.09], np.float32)[None, None, :] * (0.5 + 1.1 * sh[..., None])
    spec = np.power(np.clip(nxv * Hh_[0] + nyv * Hh_[1] + nzv * Hh_[2], 0, 1), 18)
    col = col + (0.38 * spec)[..., None]
    sole = oy > 0.55 * ay
    scol = np.array([0.80, 0.80, 0.77], np.float32)[None, None, :] * (0.55 + 0.6 * sh[..., None])
    col = np.where(sole[..., None], scol, col)
    return premult_resize(np.clip(col, 0, 1), m.astype(np.float32), LW * OUT, LH * OUT)


Hh_ = LIGHT + np.array([0, 0, 1], np.float32); Hh_ /= np.linalg.norm(Hh_)

if __name__ == '__main__':
    spec = frame_outputs()
    save_png(f'{OUTDIR}/arm.png', render_arm())
    save_png(f'{OUTDIR}/legbody.png', render_leg())
    for i, yaw in enumerate(YAWS):
        save_png(f'{OUTDIR}/shoe_{i}.png', render_shoe(yaw))
    import json
    spec.update(dict(MOUTH_Y=MOUTH_Y, ARM_LAT=ARM_LAT, LEG_LAT=LEG_LAT, HIP_Y=HIP_Y, ARM_Y=ARM_Y))
    json.dump(spec, open(f'{OUTDIR}/spec.json', 'w'), indent=1)
    print(json.dumps(spec, indent=1))
    def arr(name):
        return '    val %s = floatArrayOf(%s)' % (name, ', '.join('%.3ff' % v for v in spec[name]))
    kt = '''package com.stuartpal

/** Geometry of the sprite pieces (generated by tools/sprite_builder/sprites.py; logical sprite pixels, assets are 2x). */
object Spec {
    const val FW = %.1ff
    const val FH = %.1ff
    const val HY = %.2ff            // eye centre y
    const val HRY = 58.80f            // eye radius
    const val IRIS = 41.70f
    const val SHOULDER_Y = %.1ff
    const val HIP_Y = %.1ff
    const val ARM_LAT = %.1ff
    const val LEG_LAT = %.1ff
    const val AXIS = %.1ff
    const val MOUTH_Y = %.1ff
    const val SEAT_DROP = 62f          // sitting: his bottom rests on the edge, legs dangle
    const val ASSET_SCALE = 2          // assets are drawn at 2x the logical size
    const val FRAMES = %d              // turn-around frames: real rotation, one every %.0f degrees
    const val YAW_MIN = %.1ff           // sprite angle of the first frame (negative = turned to his left, shown on the picture's left)
    const val YAW_STEP = %.1ff
%s
%s
%s
%s
%s
}
''' % (LW, LH, HY, ARM_Y, HIP_Y, ARM_LAT, LEG_LAT, X0, MOUTH_Y, FRAMES, YAW_STEP, YAW_MIN, YAW_STEP,
       arr('HOLE_CX'), arr('HOLE_RX'), arr('EYE_CX'), arr('MOUTH_CX'), arr('MOUTH_SC'))
    open(f'{OUTDIR}/Spec.kt', 'w').write(kt)
