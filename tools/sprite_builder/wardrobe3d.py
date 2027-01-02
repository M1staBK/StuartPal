"""Colours the ray-marched 3D geometry from render3d.c and writes app/src/main/assets/wear."""
import subprocess, sys, numpy as np
from PIL import Image
import wardrobe as w
A = w.A
rows = np.arange(-100, 600)
R = np.interp(rows, w.ys, w.hw).astype(np.float32); R[(rows < 27) | (R < 20)] = 0
R.tofile('/tmp/rows.bin')
GEO = {'tux': 0, 'hoodie': 1, 'jersey': 2, 'space': 3, 'cowboy': 4, 'ninja': 5, 'sailor': 6, 'pyjama': 7, 'varsity': 8, 'chef': 9, 'wizard': 10}
SPAN = {'cowboy': (-75, 480), 'chef': (-90, 480), 'wizard': (-116, 80), 'space': (-30, 480), 'ninja': (20, 480)}
VARIANTS = {'hoodie': 5, 'jersey': 6}
S = 2.25

def colour(name, mat, th, y):
    geo = name.rstrip('23456')
    if geo == 'wizard': base = np.full(th.shape + (3,), (94, 60, 180), np.float32)
    else: base = w.outfit(name, th, y)[0].astype(np.float32)
    c = base.copy()
    def put(m, col): c[m] = col
    weave = 1 + .045 * np.sin(th * 330) * np.sin(y * 3.1) + .035 * np.sin(th * 23 + y * .31) * np.sin(th * 51 - y * .17)
    c[mat == 2] *= .8
    belt = {'space': (240, 130, 40), 'cowboy': (66, 38, 20), 'ninja': (194, 30, 46), 'sailor': (208, 38, 52)}.get(geo, (60, 60, 70))
    put(mat == 3, belt)
    put(mat == 4, {'tux': (20, 20, 26), 'hoodie': (244, 243, 238), 'chef': (56, 58, 70), 'pyjama': (60, 100, 176), 'varsity': (240, 232, 210)}.get(geo, (230, 230, 230)))
    if geo == 'wizard':
        put(mat == 10, (94, 60, 180))
        for a, b, r in ((.2, -2, 13), (-.75, 14, 9), (1.9, -18, 10), (-2.2, -10, 12), (3.0, 10, 10), (-.1, -54, 7)):
            dx = ((th - a + np.pi) % (2 * np.pi) - np.pi) * 70 * np.clip(1 - (44 - y) / 152, .15, 1)
            put((mat == 10) & (np.abs(dx) ** .6 + np.abs(y - b) ** .6 < r ** .6), (255, 210, 72))
        put(mat == 11, (236, 180, 40))
    if geo == 'cowboy':
        grain = 1 + .07 * np.sin(th * 97 + y * .9) * np.sin(th * 41 - y * 1.7)
        put(mat == 10, (150, 94, 48)); c[mat == 10] *= grain[mat == 10][:, None]
        put(mat == 11, (56, 32, 18)); put(mat == 12, (222, 226, 236))
    put(mat == 12, (222, 200, 120) if geo != 'cowboy' else (222, 226, 236))
    put(mat == 13, (246, 246, 248))
    put(mat == 14, (234, 237, 244)); put((mat == 14) & (np.abs(y - 264) < 3.5), (52, 100, 210))
    put(mat == 15, (206, 210, 222)); put((mat == 15) & (np.abs(y - 296) < 3), (110, 116, 134))
    put((mat == 15) & (np.abs(y - 272) < 7) & (np.abs(np.abs(th) - 2.75) < .07), (214, 50, 56))
    put(mat == 16, (38, 40, 54)); put(mat == 17, (194, 28, 46))
    return c * weave[..., None]

def render(job):
    geo, fi = job
    psi = np.radians(w.YAWS[fi]); y0, y1 = SPAN.get(geo, (220, 480))
    raw = subprocess.run(['/tmp/r3d', str(GEO[geo]), str(psi), '/tmp/rows.bin', str(y0), str(y1), str(S)], capture_output=True, check=True).stdout
    W, H = int(324 * S), int(630 * S); w.X = np.zeros((H, W))
    g = np.frombuffer(raw, np.float32).reshape(H, W, 6)
    mat = np.rint(g[..., 0]).astype(int); th, y, light, spec, rim = (g[..., i] for i in range(1, 6))
    X = (np.arange(W) + .5) / S; Y = (np.arange(H) + .5) / S - 120; X, Y = np.meshgrid(X, Y)
    for k in range(1, VARIANTS.get(geo, 1) + 1):
        name = geo if k == 1 else f'{geo}{k}'
        gloss = np.select([mat == 14, mat == 15, mat == 12, mat == 4, mat == 10], [.34, .28, .6, .4, .07], .06)
        if geo in ('space', 'jersey'): gloss = np.maximum(gloss, .12 * (mat > 0))
        rgb = colour(name, mat, th, y) * (light * 1.08)[..., None] + 255 * (gloss * spec)[..., None] + (rim * 46)[..., None]
        a = np.where(mat > 0, 1.0, 0.0)
        skin = mat == -1
        rgb[skin] = (70, 26, 0); a[skin] = light[skin] * (.12 if geo == 'ninja' else 1)
        rgb = np.clip(rgb, 0, 255)
        if geo == 'space':                                  # glass bubble helmet: fresnel, reflections, gold visor
            nx = (X - 162) / 150; ny = (Y - 122) / 148; q = nx * nx + ny * ny
            m = q <= 1; nz = np.sqrt(np.clip(1 - q, 0, 1))
            h = np.array([-.28, -.31, .91])
            glint = np.clip(nx * h[0] + ny * h[1] + nz * h[2], 0, 1) ** 90
            edge = (1 - nz) ** 2.4
            ga = np.clip(.05 + .68 * edge + .9 * glint, 0, 1)
            col = np.array((178, 208, 250)) * (1 - glint)[..., None] + 255 * glint[..., None]
            visor = np.clip((52 + 20 * nx * nx - Y) / 6, 0, 1) * m
            gold = np.array((244, 186, 52)) * (.55 + .6 * np.clip(-.5 * nx - .55 * ny + .67 * nz, 0, 1))[..., None] + 255 * glint[..., None]
            col = col * (1 - visor[..., None]) + gold * visor[..., None]; ga = (ga * (1 - visor) + .8 * visor) * m
            rgb, a = (col * ga[..., None] + rgb * (a * (1 - ga))[..., None]) / np.maximum(ga + a * (1 - ga), 1e-4)[..., None], ga + a * (1 - ga)
        pre = Image.fromarray(np.dstack([rgb * a[..., None], a * 255]).clip(0, 255).astype(np.uint8), 'RGBa').resize((486, 945), Image.LANCZOS)
        pre.convert('RGBA').save(f'{A}/wear/{name}_{fi}.webp', quality=90, method=3)

if __name__ == '__main__':
    for geo in sys.argv[1:]:
        for fi in range(38): render((geo, fi))
