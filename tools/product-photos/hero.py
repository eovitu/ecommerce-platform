"""Foto grande da página inicial: o teclado de edição limitada saindo do escuro."""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import bpy  # noqa: E402
from mathutils import Vector  # noqa: E402

import products  # noqa: E402
import studio  # noqa: E402

args = sys.argv[sys.argv.index('--') + 1:]
draft = '--draft' in args
out = args[0]
SHOTS = {
    # nome: (tamanho, posição da câmera, alvo, lente, foco, abertura)
    'hero-wide': ((2400, 1350), (-23, -25, 13.5), (-1.5, -0.5, 1.2), 52, (-7, -2, 3), 3.2),
    'hero-tall': ((1200, 1500), (-21, -23, 19), (-4.5, 0.3, 1.0), 46, (-7, -1, 3), 3.4),
}
for name, (size, at, target, lens, focus, fstop) in SHOTS.items():
    if len(args) > 1 and not args[1].startswith('--') and args[1] != name:
        continue
    studio.reset()
    products.edicao_limitada()
    studio.world(0.02)
    studio.light('strip', (10, 26, 13), 34, 11000, (0, 0, 1), (1, 0.93, 0.86), size_y=5)
    studio.light('left', (-34, 4, 16), 16, 12000, (-4, 0, 2), (1, 0.9, 0.84))
    studio.light('top', (0, -4, 46), 26, 9000, (0, 0, 0))
    data = bpy.data.cameras.new('Camera')
    data.lens, data.clip_end = lens, 1000
    data.dof.use_dof = True
    data.dof.aperture_fstop = fstop / 100
    camera = bpy.data.objects.new('CAM', data)
    camera.location = at
    direction = Vector(target) - Vector(at)
    camera.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
    data.dof.focus_distance = (Vector(focus) - Vector(at)).dot(direction.normalized())
    bpy.context.collection.objects.link(camera)
    bpy.context.scene.camera = camera
    scale = 0.35 if draft else 1
    studio.render(os.path.join(out, name + '.png'), tuple(round(s * scale) for s in size), 24 if draft else 96)
    print('FOTO', name, flush=True)
