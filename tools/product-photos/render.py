import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import studio  # noqa: E402
from products import CATALOG  # noqa: E402

args = sys.argv[sys.argv.index('--') + 1:]
draft = '--draft' in args
args = [a for a in args if not a.startswith('--')]
out, wanted = args[0], args[1:] or list(CATALOG)
side, samples = (800, 32) if draft else (1600, 56)

for name in wanted:
    build, views = CATALOG[name]
    for number, (azimuth, elevation, fill) in enumerate(views, 1):
        studio.reset()
        size = build()
        studio.floor()
        studio.world(0.55)
        studio.softboxes(size)
        import bpy
        bpy.context.scene.render.resolution_x = bpy.context.scene.render.resolution_y = side
        studio.camera(azimuth, elevation, fill)
        studio.render(os.path.join(out, f'{name}-{number}.png'), (side, side), samples)
        print('FOTO', name, number, flush=True)
