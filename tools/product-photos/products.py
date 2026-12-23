"""Os produtos da loja de exemplo. Cada função monta um deles e devolve o tamanho aproximado."""
import math

import bpy

from studio import cut, group, label, lathe, loft, material, mesh_object, place, ring, rounded, slab, tube

BONE, GRAPHITE, ESC, INK = '#E9E4D8', '#3A3D3C', '#C2301E', '#141616'
U = 1.905

ROWS = [
    [('Esc', 1)] + [(c, 1) for c in '1234567890-='] + [('Backspace', 2)],
    [('Tab', 1.5)] + [(c, 1) for c in 'QWERTYUIOP'] + [('´', 1), ('[', 1), ('Enter', 1.5)],
    [('Caps', 1.75)] + [(c, 1) for c in 'ASDFGHJKLÇ'] + [('~', 1), (']', 1), (None, 1.25)],
    [('Shift', 1.25), ('\\', 1)] + [(c, 1) for c in 'ZXCVBNM,.;'] + [('Shift', 2.75)],
    [('Ctrl', 1.25), ('Win', 1.25), ('Alt', 1.25), ('', 6.25), ('Alt', 1.25), ('Fn', 1.25), ('/', 1.25), ('Ctrl', 1.25)],
]


def keycap(w, d, mat, loc, tilt=0.0, name='key'):
    gap = 0.07
    hw, hd = w * U / 2 - gap, d * U / 2 - gap
    rings = [(hw, hd, 0.16, 0.0), (hw - 0.02, hd - 0.02, 0.18, 0.12)]
    for i in range(1, 7):
        t = i / 7
        rings.append((hw - 0.30 * t ** 1.15, hd - 0.24 * t ** 1.15, 0.18 + 0.12 * t, 0.12 + 0.70 * t))
    for i in range(7):
        a = math.pi / 2 * i / 6
        inset = 0.30 + 0.09 * (1 - math.cos(a))
        rings.append((hw - inset, hd - inset + 0.06, 0.32, 0.82 + 0.09 * math.sin(a)))
    return loft(rings, name, mat, loc, (tilt, 0, 0), dish=0.05 if w < 3 else 0.0)


def keyboard(caps, mods, accent, case, legend, legend_mods, knob=None, paint=None, metal=False):
    parts = []
    body = material('case', case, 0.38 if metal else 0.55, 0.9 if metal else 0.0, grain=0.04, grain_scale=9)
    width, depth = 15 * U + 1.5, 5 * U + 1.5
    parts.append(slab((width, depth, 2.0), 1.1, 0.28, 'case', body, (0, 0, 1.0)))
    well = material('well', INK, 0.8)
    parts.append(slab((15 * U + 0.3, 5 * U + 0.3, 0.1), 0.4, 0.04, 'well', well, (0, 0, 2.0)))
    base = 2.02
    for r, row in enumerate(ROWS):
        x, y = -7.5 * U, (2 - r) * U
        tilt = [-5, -2, 1, 4, 5][r]
        lift = [0.14, 0.07, 0.0, 0.03, 0.05][r]
        for text, w in row:
            cx = x + w * U / 2
            x += w * U
            if text is None:
                continue
            is_mod = len(text) > 1 or w > 1 and w < 6
            color = accent if text in ('Esc', 'Enter') else mods if is_mod else caps
            if paint:
                color = paint((cx / (7.5 * U) + 1) / 2, r)
            mat = material('cap', color, 0.52, grain=0.05, grain_scale=22)
            at = (cx, y, base + lift)
            parts.append(keycap(w, 1, mat, at, tilt))
            if text == 'Enter':
                parts.append(keycap(1.25, 2, mat, (cx + 0.125 * U, y - U / 2, base + lift - 0.03), tilt))
            if text:
                dark = legend_mods if color in (mods, accent) and not paint else legend
                ink = material('legend', dark, 0.6)
                small = len(text) > 1
                parts.append(label(text, 0.30 if small else 0.52, 'legend', ink,
                                   (cx - (w * U / 2 - 0.55 if small else 0.26), y + 0.16, base + lift + 0.892),
                                   (tilt, 0, 0), 'LEFT' if small else 'CENTER'))
    if knob:
        brass = material('knob', knob, 0.25, 1.0)
        parts.append(lathe(rounded(0.95, 1.5, 0.12), 'knob', brass, (7 * U - 0.1, 2 * U, base)))
    return parts


def teclado():
    parts = keyboard(BONE, '#4A4E4C', ESC, '#DAD5C8', '#33302A', '#F3EFE6')
    cable = material('cable', '#4A4E4C', 0.7)
    group(parts, rot=(5, 0, 0))
    tube([(-6, 5.2, 1.0), (-6, 7.5, 0.6), (-9, 9.0, 0.3), (-13, 8.0, 0.3), (-17, 9.4, 0.3)], 0.24, 'cable', cable)
    return 30


def edicao_limitada():
    stops = [(0.0, (92, 16, 24)), (0.35, (194, 48, 30)), (0.7, (238, 122, 60)), (1.0, (243, 214, 170))]

    def paint(t, r):
        t = min(1, max(0, t + (r - 2) * 0.035))
        for (a, ca), (b, cb) in zip(stops, stops[1:]):
            if t <= b:
                k = (t - a) / (b - a)
                return '#%02x%02x%02x' % tuple(round(x + (y - x) * k) for x, y in zip(ca, cb))
        return '#f3d6aa'

    parts = keyboard(BONE, BONE, ESC, '#24201F', '#FFF3E2', '#FFF3E2', paint=paint, metal=True)
    group(parts, rot=(5, 0, 0))
    return 30


def dome(hw, hd, height, name, mat, power=2.5, lean=0.0, rings=40, around=160):
    """Casco do mouse: base em superelipse e altura que cai suave até a borda."""
    verts, faces = [(0, 0, height + 0.35)], []
    for i in range(1, rings + 1):
        t = math.sin(math.pi / 2 * i / rings)
        for j in range(around):
            a = 2 * math.pi * j / around
            c, s = math.cos(a), math.sin(a)
            x = hw * math.copysign(abs(c) ** (2 / power), c) * t
            y = hd * math.copysign(abs(s) ** (2 / power), s) * t
            waist = 1 - 0.10 * math.exp(-((y / hd + 0.05) ** 2) / 0.09)
            z = height * (1 - t ** 2.4) ** (1 / 2.0)
            z *= 1 - 0.20 * (y / hd) - 0.22 * (y / hd) ** 2 + lean * x / hw
            verts.append((x * waist, y, z + 0.35 * (1 if i < rings else 0)))
    faces += [(0, 1 + j, 1 + (j + 1) % around) for j in range(around)]
    for i in range(rings - 1):
        a, b = 1 + i * around, 1 + (i + 1) * around
        faces += [(a + j, b + j, b + (j + 1) % around, a + (j + 1) % around) for j in range(around)]
    faces.append([1 + (rings - 1) * around + j for j in reversed(range(around))])
    return place(mesh_object(verts, faces), name, mat)


def mouse():
    shell = material('shell', '#2348C7', 0.42, coat=0.15, grain=0.02, grain_scale=30)
    dark = material('rubber', INK, 0.7)
    body = dome(3.2, 6.1, 3.7, 'shell', shell)
    cut(body, slab((0.09, 6.0, 6.0), 0.04, 0.02, 'split', None, (0, 4.6, 5.55)))
    cut(body, slab((0.95, 2.5, 3.0), 0.45, 0.05, 'slot', None, (0, 3.5, 3.4)))
    slab((0.80, 2.3, 0.6), 0.38, 0.05, 'bed', dark, (0, 3.5, 2.05))
    wheel = lathe(rounded(1.02, 0.56, 0.14), 'wheel', material('wheel', '#D8D5CC', 0.6), (-0.28, 3.5, 2.42), (0, 90, 0), 384)
    for vert in wheel.data.vertices:
        x, y, _ = vert.co
        if math.hypot(x, y) > 0.9:
            tooth = 1 + 0.035 * math.tanh(4 * math.sin(32 * math.atan2(y, x)))
            vert.co.x, vert.co.y = x * tooth, y * tooth
    slab((0.5, 1.3, 0.16), 0.24, 0.06, 'side', dark, (-2.72, 0.9, 2.0), (0, -62, 4))
    slab((0.5, 1.3, 0.16), 0.24, 0.06, 'side', dark, (-2.72, -0.7, 2.12), (0, -62, -3))
    return 12


def headphones(shell, pad, band, metal, mic=None, size=1.0):
    parts = []
    skin = material('shell', shell, 0.5, coat=0.1, grain=0.03, grain_scale=14)
    soft = material('pad', pad, 0.72, grain=0.12, grain_scale=6, sheen=0.3)
    strap = material('band', band, 0.7, grain=0.10, grain_scale=7)
    steel = material('steel', metal, 0.28, 1.0)
    reach, height = 8.0 * size, 17.5
    arc = [(reach * math.sin(t) * (1.0 + 0.05 * math.cos(2 * t)), 0, 8.5 + (height - 8.5) * math.cos(t))
           for t in [math.pi / 2 * k / 5 for k in range(-5, 6)]]
    parts.append(tube(arc, 0, 'band', steel, flat=(1.7, 0.22)))
    inner = [(x * 0.975, y, z - 0.42) for x, y, z in arc[2:-2]]
    parts.append(tube(inner, 0, 'cushion', strap, flat=(2.6, 0.9)))
    for side in (-1, 1):
        x = side * (reach - 0.15)
        parts.append(slab((0.55, 1.35, 4.6), 0.25, 0.12, 'arm', steel, (x + side * 0.15, 0, 7.6)))
        cup = [(0, 0), (2.6, 0), (3.6, 0.12), (4.1, 0.5), (4.25, 1.1), (4.1, 1.75), (3.7, 2.1), (0, 2.1)]
        smooth = lathe([(0, 2.35), (1.6, 2.35), (1.75, 2.28), (1.85, 2.12), (2.0, 2.1), (3.2, 2.02), (3.85, 1.75),
                        (4.2, 1.25), (4.25, 0.8), (4.15, 0.35), (3.9, 0.05), (0, 0)][::-1], 'cup', skin,
                       (x - side * 0.5, 0, 5.2), (0, side * 90, 0), squash=0.86)
        parts.append(smooth)
        parts.append(ring(3.05, 1.0, 'pad', soft, (x - side * 1.15, 0, 5.2), (0, 90, 0), (1.03, 0.88, 0.95)))
        parts.append(lathe([(0, 0), (2.3, 0), (2.3, 0.1), (0, 0.1)], 'driver', material('mesh', INK, 0.9),
                           (x - side * 0.8, 0, 5.2), (0, 90, 0)))
    if mic:
        x = -(reach - 0.15) - 1.0
        parts.append(tube([(x, 0, 4.2), (x + 0.2, -2.8, 2.4), (x + 1.6, -5.8, 1.4), (x + 4.2, -7.6, 1.5)], 0.20, 'boom', steel))
        parts.append(lathe(rounded(0.62, 1.9, 0.5), 'capsule', material('foam', mic, 0.95, grain=0.5, grain_scale=9),
                           (x + 3.9, -7.45, 1.48), (0, 82, -26)))
    return parts


def headset():
    group(headphones('#26302C', '#E2683A', '#26302C', '#8D9490', mic='#1B1F1D'), rot=(-9, 0, 0))
    return 19


def fone():
    group(headphones('#EFE8DA', '#A8744C', '#A8744C', '#C9C3B6', size=0.97), rot=(-9, 0, 0))
    return 19


def caixa():
    cloth = material('cloth', '#D4472C', 0.9, weave=1.0, grain_scale=4.2, sheen=0.4)
    trim = material('trim', '#8E2A1B', 0.55)
    # Corpo deitado: o contorno redondo olha para a frente.
    slab((19, 8.6, 6.4), 4.25, 0.55, 'body', cloth, (0, 0, 4.6), (90, 0, 0), steps=24)
    slab((19.1, 8.7, 0.5), 4.3, 0.2, 'seam', trim, (0, -2.2, 4.6), (90, 0, 0), steps=24)
    slab((19.1, 8.7, 0.5), 4.3, 0.2, 'seam', trim, (0, 2.2, 4.6), (90, 0, 0), steps=24)
    rubber = material('rubber', '#2A1512', 0.75)
    slab((8.4, 1.9, 0.3), 0.92, 0.12, 'panel', rubber, (0, 0, 8.93))
    white = material('icon', '#F6E9E2', 0.6)
    for x, text in ((-2.9, '–'), (0, '●'), (2.9, '+')):
        if text == '●':
            lathe([(0, 0), (0.34, 0), (0.34, 0.03), (0, 0.03)], 'icon', white, (x, 0, 9.08))
        else:
            slab((0.8, 0.16, 0.03), 0.05, 0.01, 'icon', white, (x, 0, 9.09))
            if text == '+':
                slab((0.16, 0.8, 0.03), 0.05, 0.01, 'icon', white, (x, 0, 9.09))
    for x in (-6, 6):
        slab((3.2, 3.6, 0.5), 0.6, 0.15, 'foot', rubber, (x, 0, 0.25))
    tube([(9.2, 0, 5.6), (11.6, -0.4, 5.4), (12.2, -0.6, 3.4), (10.9, -0.4, 2.2), (9.0, 0, 3.2)], 0, 'loop', trim, flat=(0.9, 0.28))
    return 21


def microfone():
    body = material('mic', '#ECE7DC', 0.4, coat=0.1, grain=0.02, grain_scale=20)
    steel = material('steel', '#7C807E', 0.3, 1.0)
    dark = material('dark', '#1C1F1E', 0.6)
    mesh = material('grille', '#5A5E5C', 0.42, 0.9, weave=1.0, grain_scale=3.6)
    parts = [lathe(rounded(2.7, 8.4, 0.35), 'body', body, (0, 0, 10)),
             lathe([(2.45, 0), (2.62, 0.05), (2.68, 0.3), (2.68, 5.2)]
                   + [(2.68 * math.cos(a), 5.2 + 2.68 * math.sin(a)) for a in [math.pi / 2 * i / 14 for i in range(1, 15)]],
                   'grille', mesh, (0, 0, 18.4)),
             ring(2.70, 0.16, 'band', steel, (0, 0, 18.45)),
             ring(2.70, 0.10, 'band', steel, (0, 0, 21.8)),
             lathe(rounded(0.85, 0.55, 0.12), 'dial', steel, (0, -2.5, 13.2), (90, 0, 0)),
             lathe([(0, 0), (0.16, 0), (0.16, 0.05), (0, 0.05)], 'led', material('led', ESC, 0.4, emit=2.0), (0, -2.70, 15.6), (90, 0, 0))]
    group(parts, rot=(0, 0, 0))
    yoke = [(-3.5, 0, 14.6), (-3.5, 0, 10.5), (-2.6, 0, 7.6), (0, 0, 6.6), (2.6, 0, 7.6), (3.5, 0, 10.5), (3.5, 0, 14.6)]
    tube(yoke, 0, 'yoke', steel, flat=(1.3, 0.42))
    for side in (-1, 1):
        lathe(rounded(0.95, 0.9, 0.15), 'screw', dark, (side * 3.35, 0, 14.4), (0, side * 90, 0))
        lathe(rounded(0.3, 1.2, 0.05), 'pin', steel, (side * 2.4, 0, 14.4), (0, side * 90, 0))
    lathe(rounded(0.55, 6.0, 0.08), 'stem', steel, (0, 0, 0.9))
    lathe(rounded(5.6, 1.3, 0.35), 'base', body)
    return 26


def mousepad():
    # Perfil em espiral: a ponta enrolada mostra a base de borracha.
    path, turns, inner, pitch = [], 2.1, 1.7, 0.62
    outer = inner + pitch * turns
    for i in range(141):
        a = 2 * math.pi * turns * i / 140
        radius = inner + pitch * a / (2 * math.pi)
        angle = -math.pi / 2 - 2 * math.pi * turns + a
        path.append((radius * math.cos(angle), outer + radius * math.sin(angle)))
    path = [(x, z) for x, z in path] + [(x, 0) for x in [1, 3, 6, 12, 20, 30, 40, 50]]
    thickness, depth = 0.36, 34
    verts, faces = [], []
    for i, (x, z) in enumerate(path):
        nx, nz = path[min(i + 1, len(path) - 1)], path[max(i - 1, 0)]
        dx, dz = nx[0] - nz[0], nx[1] - nz[1]
        size = math.hypot(dx, dz) or 1
        ox, oz = -dz / size * thickness, dx / size * thickness
        verts += [(x, -depth / 2, z), (x, depth / 2, z), (x + ox, depth / 2, z + oz), (x + ox, -depth / 2, z + oz)]
    cloth = material('cloth', '#4C6A45', 0.95, grain=0.35, grain_scale=16, sheen=0.5)
    base = material('rubber', '#1E211F', 0.8, weave=0.3, grain_scale=5)
    stitch = material('stitch', '#22301F', 0.8, grain=0.4, grain_scale=14)
    top, bottom, sides = [], [], []
    for i in range(len(path) - 1):
        a, b = i * 4, i * 4 + 4
        bottom.append((a, a + 1, b + 1, b))
        top.append((a + 3, b + 3, b + 2, a + 2))
        sides += [(a, b, b + 3, a + 3), (a + 1, a + 2, b + 2, b + 1)]
    place(mesh_object(verts, top), 'top', cloth)
    place(mesh_object(verts, bottom), 'bottom', base)
    place(mesh_object(verts, sides), 'side', stitch, smooth=False)
    for y in (-depth / 2, depth / 2):
        tube([(verts[i * 4][0] * 0.5 + verts[i * 4 + 3][0] * 0.5, y, verts[i * 4][2] * 0.5 + verts[i * 4 + 3][2] * 0.5)
              for i in list(range(0, len(path), 6)) + [len(path) - 1]], 0.23, 'hem', stitch, resolution=8)
    tube([(50, -depth / 2, 0.18), (50, 0, 0.18), (50, depth / 2, 0.18)], 0.23, 'hem', stitch)
    return 45


def suporte():
    metal = material('metal', '#B9BDBC', 0.34, 1.0, grain=0.02, grain_scale=30)
    rubber = material('rubber', '#1E2120', 0.8)
    slab((24, 21, 0.45), 2.2, 0.12, 'base', metal, (0, 0, 0.32))
    cut(bpy.data.objects['GEO-base'], slab((15, 12, 3), 1.6, 0.05, 'hole', None, (0, 1.0, 0.3)))
    for x in (-8.6, 8.6):
        for y in (-8.4, 8.4):
            slab((3.4, 1.0, 0.16), 0.45, 0.04, 'foot', rubber, (x, y, 0.08))
    # Braço inclinado para trás e mesa inclinada para a frente.
    arm = [slab((13, 0.5, 15.5), 0.2, 0.1, 'arm', metal, (0, 0, 7.75))]
    group(arm, (0, 8.6, 0.9), (24, 0, 0))
    lathe(rounded(0.85, 15.4, 0.12), 'hinge', metal, (-7.7, 8.6, 1.05), (0, 90, 0))
    top_y, top_z = 8.6 - 15.5 * math.sin(math.radians(24)), 0.9 + 15.5 * math.cos(math.radians(24))
    lathe(rounded(0.85, 15.4, 0.12), 'hinge', metal, (-7.7, top_y, top_z), (0, 90, 0))
    plate = slab((25, 23, 0.45), 2.2, 0.12, 'plate', metal, (0, 0, 0))
    cut(plate, slab((12, 9, 3), 1.6, 0.05, 'hole', None, (0, 1.5, 0)))
    tray = [plate]
    for x in (-8.2, 8.2):
        tray.append(slab((3.6, 0.5, 2.5), 0.22, 0.12, 'lip', metal, (x, -11.4, 1.0)))
        tray.append(slab((3.4, 0.9, 0.2), 0.4, 0.05, 'grip', rubber, (x, -9.4, 0.3)))
        tray.append(slab((3.4, 0.9, 0.2), 0.4, 0.05, 'grip', rubber, (x, 8.8, 0.3)))
    group(tray, (0, top_y - 1.0, top_z + 1.0), (17, 0, 0))
    return 30


def luminaria():
    paint = material('paint', '#F1B51D', 0.36, coat=0.3)
    steel = material('steel', '#B9BDBC', 0.25, 1.0)
    dark = material('dark', '#2A2B29', 0.6)
    lathe(rounded(8.0, 1.7, 0.4), 'base', paint)
    lathe(rounded(1.15, 0.35, 0.12), 'dial', steel, (0, -4.6, 1.65))
    tube([(0, 3.6, 1.2), (0, 3.6, 12), (0, 3.6, 24), (0, 3.6, 33.5)], 0.5, 'stem', steel)
    lathe(rounded(1.1, 2.6, 0.2), 'joint', dark, (-1.3, 3.6, 33.5), (0, 90, 0))
    tube([(0, 3.6, 33.5), (0, -4, 36.2), (0, -12.0, 39.0)], 0.5, 'arm', steel)
    shade = [(1.2, 5.2), (1.6, 5.4), (2.2, 5.3), (2.7, 4.8), (4.2, 3.1), (6.4, 1.1), (7.3, 0.1), (7.35, 0),
             (7.15, 0.02), (6.2, 1.0), (4.0, 2.9), (2.4, 4.4), (0, 4.5)]
    glow = [(0, 1.6), (4.9, 1.6), (4.9, 1.5), (0, 1.5)]
    head = [lathe([(0, 5.4)] + shade, 'shade', paint), lathe(glow, 'glow', material('glow', '#FFE9BF', 0.5, emit=5.0))]
    head.append(lathe(rounded(0.9, 1.4, 0.15), 'neck', dark, (0, 0, 5.0)))
    group(head, (0, -13.2, 33.4), (-14, 0, 0))
    cable = material('cable', '#2A2B29', 0.7)
    tube([(0, 7.6, 0.6), (0.5, 10, 0.3), (5, 13, 0.3), (12, 12, 0.3)], 0.25, 'cable', cable)
    return 42


def hub():
    metal = material('metal', '#565B5A', 0.36, 1.0, grain=0.02, grain_scale=40)
    void = material('void', '#070808', 0.6)
    blue = material('usb', '#2348C7', 0.5)
    cable = material('cable', '#2348C7', 0.8, weave=0.7, grain_scale=26)
    body = slab((11.6, 4.6, 1.45), 0.7, 0.28, 'body', metal, (0, 0, 0.75))
    ports = [(-4.2, 1.35, 0.62, 'A'), (-2.2, 1.35, 0.62, 'A'), (0.2, 1.55, 0.60, 'H'), (2.4, 0.92, 0.36, 'C'), (4.2, 0.92, 0.36, 'C')]
    for x, w, h, kind in ports:
        cut(body, slab((w, h, 2.4), 0.17 if kind == 'C' else 0.05, 0.02, 'port', None, (x, -2.0, 0.75), (90, 0, 0)))
        slab((w + 0.1, 0.1, h + 0.1), 0.03, 0.02, 'back', void, (x, -0.9, 0.75))
        if kind == 'A':
            slab((w * 0.86, 0.9, 0.16), 0.02, 0.01, 'tongue', blue, (x, -1.6, 0.86))
        else:
            slab((w * 0.72, 0.9, 0.12), 0.02, 0.01, 'tongue', void, (x, -1.6, 0.75))
    lathe([(0, 0), (0.10, 0), (0.10, 0.02), (0, 0.02)], 'led', material('led', '#EAF2FF', 0.4, emit=3.0), (5.2, -1.6, 1.475))
    lathe(rounded(0.42, 1.3, 0.12), 'relief', cable, (-5.6, 0.4, 0.75), (0, -90, 0))
    tube([(-6.6, 0.4, 0.75), (-8.8, 0.8, 0.45), (-9.4, 3.8, 0.3), (-5.5, 6.0, 0.3), (-0.5, 5.6, 0.3), (2.6, 6.8, 0.42)], 0.27, 'cable', cable)
    plug = [slab((1.15, 2.0, 0.62), 0.3, 0.12, 'plug', metal), slab((0.84, 1.0, 0.26), 0.12, 0.05, 'tip', material('steel', '#C9CCCB', 0.25, 1.0), (0, 1.3, 0))]
    group(plug, (3.7, 7.15, 0.46), (0, 0, -72))
    return 16


def carregador():
    shell = material('shell', '#B7A3E3', 0.42, coat=0.15, grain=0.02, grain_scale=30)
    void = material('void', '#0B0A10', 0.6)
    steel = material('steel', '#D5D2CB', 0.22, 1.0)
    body = slab((4.6, 6.4, 3.9), 0.85, 0.42, 'body', shell, (0, 0, 1.95))
    for z in (2.75, 1.2):
        cut(body, slab((0.95, 0.36, 2.0), 0.17, 0.02, 'port', None, (0, -3.2, z), (90, 0, 0)))
        slab((1.1, 0.1, 0.5), 0.03, 0.02, 'back', void, (0, -2.25, z))
        slab((0.66, 0.7, 0.12), 0.02, 0.01, 'tongue', void, (0, -2.75, z))
    label('65W', 0.95, 'label', material('ink', '#5B4691', 0.5), (0, 0.3, 3.902), (0, 0, 0))
    slab((3.4, 0.5, 2.2), 0.9, 0.1, 'plate', material('plate', '#8F7AC4', 0.6), (0, 3.25, 1.95))
    for x, z in ((-0.95, 1.95), (0.95, 1.95), (0, 1.65)):
        lathe(rounded(0.2, 1.9, 0.1), 'pin', steel, (x, 3.3, z), (-90, 0, 0))
    return 8


# produto: (função, [(azimute, elevação, preenchimento), ...])
CATALOG = {
    'teclado-mecanico': (teclado, [(-24, 38, 0.86), (24, 20, 0.86)]),
    'mouse-sem-fio': (mouse, [(-38, 32, 0.74), (150, 48, 0.74)]),
    'headset': (headset, [(-32, 12, 0.80), (58, 10, 0.78)]),
    'caixa-de-som-bluetooth': (caixa, [(-26, 18, 0.80), (28, 42, 0.80)]),
    'fone-de-ouvido': (fone, [(32, 12, 0.80), (-62, 10, 0.78)]),
    'microfone-usb': (microfone, [(-22, 10, 0.86), (40, 24, 0.86)]),
    'mouse-pad': (mousepad, [(-34, 30, 0.86), (30, 16, 0.86)]),
    'suporte-para-notebook': (suporte, [(-34, 20, 0.80), (140, 16, 0.80)]),
    'luminaria-de-mesa': (luminaria, [(-58, 10, 0.86), (38, 6, 0.86)]),
    'hub-usb-c': (hub, [(-28, 34, 0.82), (24, 22, 0.82)]),
    'carregador-gan': (carregador, [(-34, 26, 0.70), (142, 24, 0.72)]),
    'teclado-edicao-limitada': (edicao_limitada, [(-24, 38, 0.86), (24, 20, 0.86)]),
}
