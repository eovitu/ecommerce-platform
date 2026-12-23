"""Estúdio das fotos da loja de exemplo. Unidade: 1 = 1 cm.

blender -b -P render.py -- <pasta de saída> [produto ...] [--draft]
"""
import math

import bmesh
import bpy
from mathutils import Matrix, Vector


def srgb(value):
    value = value.lstrip('#')
    channels = [int(value[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in channels] + [1]


def material(name, color, rough=0.45, metal=0.0, coat=0.0, grain=0.0, grain_scale=60, emit=0.0, sheen=0.0, weave=0.0):
    key = f'{name}-{color}'
    if key in bpy.data.materials:
        return bpy.data.materials[key]
    mat = bpy.data.materials.new(key)
    mat.use_nodes = True
    nodes, links = mat.node_tree.nodes, mat.node_tree.links
    shader = nodes['Principled BSDF']
    shader.inputs['Base Color'].default_value = srgb(color)
    shader.inputs['Roughness'].default_value = rough
    shader.inputs['Metallic'].default_value = metal
    shader.inputs['Coat Weight'].default_value = coat
    shader.inputs['Coat Roughness'].default_value = 0.12
    shader.inputs['Sheen Weight'].default_value = sheen
    if emit:
        shader.inputs['Emission Color'].default_value = srgb(color)
        shader.inputs['Emission Strength'].default_value = emit
    if grain or weave:
        coords = nodes.new('ShaderNodeTexCoord')
        bump = nodes.new('ShaderNodeBump')
        bump.inputs['Distance'].default_value = 0.05
        if weave:
            texture = nodes.new('ShaderNodeTexVoronoi')
            texture.inputs['Scale'].default_value = grain_scale
            texture.inputs['Randomness'].default_value = 0.15
            links.new(texture.outputs['Distance'], bump.inputs['Height'])
            bump.inputs['Strength'].default_value = weave
        else:
            texture = nodes.new('ShaderNodeTexNoise')
            texture.inputs['Scale'].default_value = grain_scale
            texture.inputs['Detail'].default_value = 4
            links.new(texture.outputs['Fac'], bump.inputs['Height'])
            bump.inputs['Strength'].default_value = grain
        links.new(coords.outputs['Object'], texture.inputs['Vector'])
        links.new(bump.outputs['Normal'], shader.inputs['Normal'])
    return mat


def place(obj, name, mat, loc=(0, 0, 0), rot=(0, 0, 0), smooth=True):
    obj.name = f'GEO-{name}'
    obj.location = loc
    obj.rotation_euler = [math.radians(a) for a in rot]
    if mat:
        obj.data.materials.clear()
        obj.data.materials.append(mat)
    if smooth and obj.type == 'MESH':
        for face in obj.data.polygons:
            face.use_smooth = True
    return obj


def mesh_object(verts, faces):
    mesh = bpy.data.meshes.new('mesh')
    mesh.from_pydata(verts, [], faces)
    mesh.update()
    obj = bpy.data.objects.new('object', mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def outline(hw, hd, radius, steps=8):
    """Contorno de um retângulo de cantos redondos, sempre com o mesmo número de pontos."""
    radius = max(min(radius, hw, hd), 1e-4)
    points = []
    for quarter, (sx, sy) in enumerate([(1, 1), (-1, 1), (-1, -1), (1, -1)]):
        cx, cy = sx * (hw - radius), sy * (hd - radius)
        for step in range(steps + 1):
            angle = math.pi / 2 * (quarter + step / steps)
            points.append((cx + radius * math.cos(angle), cy + radius * math.sin(angle)))
    return points


def loft(rings, name, mat, loc=(0, 0, 0), rot=(0, 0, 0), dish=0.0, steps=8, cap_bottom=True):
    """Empilha contornos (meia largura, meia profundidade, raio, z). `dish` afunda o topo como uma tecla."""
    rows = [[(x, y, z) for x, y in outline(hw, hd, r, steps)] for hw, hd, r, z in rings]
    hw, hd, r, top = rings[-1]
    if dish:
        rim = rows[-1]
        for i in range(1, 9):
            k = 1 - i / 9
            rows.append([(x * k, y * k, top - dish * (1 - (x * k / hw) ** 2)
                          + dish * 0.0) for x, y, _ in rim])
        # A borda acompanha a curva da concavidade, para não haver degrau.
        rows[len(rings) - 1] = [(x, y, top - dish * (1 - min(1, abs(x) / hw) ** 2)) for x, y, _ in rim]
    count = len(rows[0])
    verts = [v for row in rows for v in row]
    faces = [(a * count + i, a * count + (i + 1) % count, (a + 1) * count + (i + 1) % count, (a + 1) * count + i)
             for a in range(len(rows) - 1) for i in range(count)]
    faces.append([(len(rows) - 1) * count + i for i in range(count)])
    if cap_bottom:
        faces.append(list(reversed(range(count))))
    return place(mesh_object(verts, faces), name, mat, loc, rot)


def slab(size, radius, edge, name, mat, loc=(0, 0, 0), rot=(0, 0, 0), steps=10):
    """Placa de cantos redondos com a aresta arredondada. A origem fica no centro."""
    w, d, h = (s / 2 for s in size)
    edge = min(edge, h)
    rings, arc = [], 6
    for i in range(arc + 1):
        a = math.pi / 2 * i / arc
        inset = edge * (1 - math.sin(a))
        rings.append((w - inset, d - inset, max(radius - inset, 0.01), -h + edge * (1 - math.cos(a))))
    for i in range(arc + 1):
        a = math.pi / 2 * i / arc
        inset = edge * (1 - math.cos(a))
        rings.append((w - inset, d - inset, max(radius - inset, 0.01), h - edge + edge * math.sin(a)))
    return loft(rings, name, mat, loc, rot, steps=steps)


def lathe(profile, name, mat, loc=(0, 0, 0), rot=(0, 0, 0), segments=128, squash=1.0):
    """Gira um perfil (raio, z) em torno do eixo Z."""
    verts, faces = [], []
    for radius, z in profile:
        for i in range(segments):
            a = 2 * math.pi * i / segments
            verts.append((max(radius, 1e-4) * math.cos(a), max(radius, 1e-4) * math.sin(a) * squash, z))
    for row in range(len(profile) - 1):
        for i in range(segments):
            j = (i + 1) % segments
            faces.append((row * segments + i, row * segments + j, (row + 1) * segments + j, (row + 1) * segments + i))
    return place(mesh_object(verts, faces), name, mat, loc, rot)


def rounded(radius, height, edge, base=0.0):
    """Perfil de cilindro com as duas arestas arredondadas, para o lathe."""
    points = [(0, base)]
    for i in range(9):
        a = math.pi / 2 * i / 8
        points.append((radius - edge + edge * math.sin(a), base + edge - edge * math.cos(a)))
    for i in range(9):
        a = math.pi / 2 * i / 8
        points.append((radius - edge + edge * math.cos(a), base + height - edge + edge * math.sin(a)))
    points.append((0, base + height))
    return points


def tube(points, radius, name, mat, flat=None, closed=False, resolution=24):
    """Cabo ou haste por uma curva suave. `flat` = (largura, espessura) faz uma fita."""
    curve = bpy.data.curves.new('curve', 'CURVE')
    curve.dimensions = '3D'
    curve.resolution_u = resolution
    spline = curve.splines.new('BEZIER')
    spline.bezier_points.add(len(points) - 1)
    for point, co in zip(spline.bezier_points, points):
        point.co = co
        point.handle_left_type = point.handle_right_type = 'AUTO'
    spline.use_cyclic_u = closed
    if flat:
        shape = bpy.data.curves.new('shape', 'CURVE')
        shape.dimensions = '2D'
        ring = shape.splines.new('POLY')
        contour = outline(flat[0] / 2, flat[1] / 2, min(flat) / 2.05, 6)
        ring.points.add(len(contour) - 1)
        for point, (x, y) in zip(ring.points, contour):
            point.co = (x, y, 0, 1)
        ring.use_cyclic_u = True
        profile = bpy.data.objects.new('GEO-shape', shape)
        bpy.context.collection.objects.link(profile)
        profile.hide_render = True
        curve.bevel_mode = 'OBJECT'
        curve.bevel_object = profile
    else:
        curve.bevel_depth = radius
        curve.bevel_resolution = 8
    curve.use_fill_caps = True
    obj = bpy.data.objects.new('object', curve)
    bpy.context.collection.objects.link(obj)
    return place(obj, name, mat)


def ring(major, minor, name, mat, loc=(0, 0, 0), rot=(0, 0, 0), scale=(1, 1, 1)):
    bpy.ops.mesh.primitive_torus_add(major_radius=major, minor_radius=minor, major_segments=128, minor_segments=32)
    obj = place(bpy.context.active_object, name, mat, loc, rot)
    obj.scale = scale
    return obj


def label(text, size, name, mat, loc, rot=(0, 0, 0), align='CENTER'):
    curve = bpy.data.curves.new('text', 'FONT')
    curve.body = text
    curve.size = size
    curve.align_x, curve.align_y = align, 'CENTER'
    curve.font = bpy.data.fonts.load('C:/Windows/Fonts/arialbd.ttf', check_existing=True)
    curve.extrude = 0.03
    obj = bpy.data.objects.new('object', curve)
    bpy.context.collection.objects.link(obj)
    return place(obj, name, mat, loc, rot)


def cut(target, cutter):
    modifier = target.modifiers.new('Cut', 'BOOLEAN')
    modifier.operation, modifier.object, modifier.solver = 'DIFFERENCE', cutter, 'EXACT'
    bpy.context.view_layer.objects.active = target
    bpy.ops.object.modifier_move_to_index(modifier=modifier.name, index=0)
    bpy.ops.object.modifier_apply(modifier=modifier.name)
    bpy.data.objects.remove(cutter, do_unlink=True)
    # O corte cria faces grandes e irregulares; sem isto a luz aparece dobrada em volta dele.
    bpy.ops.object.select_all(action='DESELECT')
    target.select_set(True)
    bpy.ops.object.shade_smooth_by_angle(angle=math.radians(28))
    if 'Weighted' not in target.modifiers:
        target.modifiers.new('Weighted', 'WEIGHTED_NORMAL').keep_sharp = True


def group(objects, loc=(0, 0, 0), rot=(0, 0, 0)):
    """Move várias peças juntas."""
    matrix = Matrix.Translation(loc)
    for axis, angle in zip('XYZ', rot):
        matrix = matrix @ Matrix.Rotation(math.radians(angle), 4, axis)
    bpy.context.view_layer.update()
    for obj in objects:
        obj.matrix_world = matrix @ obj.matrix_world
    return objects


def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def light(name, loc, size, power, target=(0, 0, 0), color=(1, 1, 1), shape='RECTANGLE', size_y=None):
    data = bpy.data.lights.new(name, 'AREA')
    data.energy, data.size, data.color, data.shape = power, size, color, shape
    data.size_y = size_y or size
    obj = bpy.data.objects.new(f'LGT-{name}', data)
    obj.location = loc
    obj.rotation_euler = (Vector(target) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
    bpy.context.collection.objects.link(obj)
    return obj


def world(strength, color='#ffffff'):
    space = bpy.data.worlds.new('World')
    bpy.context.scene.world = space
    space.use_nodes = True
    background = space.node_tree.nodes['Background']
    background.inputs[0].default_value = srgb(color)
    background.inputs[1].default_value = strength


def bounds():
    bpy.context.view_layer.update()
    graph = bpy.context.evaluated_depsgraph_get()
    points = []
    for obj in bpy.context.scene.objects:
        if obj.name.startswith('GEO-') and not obj.hide_render:
            shape = obj.evaluated_get(graph)
            mesh = shape.to_mesh()
            if mesh:
                step = max(1, len(mesh.vertices) // 400)
                points += [obj.matrix_world @ v.co for v in list(mesh.vertices)[::step]]
                shape.to_mesh_clear()
    return points


def camera(azimuth, elevation, fill=0.78, lens=90, shift=(0, 0)):
    """Enquadra tudo o que há na cena, visto do ângulo pedido."""
    scene = bpy.context.scene
    points = bounds()
    center = sum(points, Vector()) / len(points)
    data = bpy.data.cameras.new('Camera')
    data.lens, data.clip_end = lens, 5000
    obj = bpy.data.objects.new('CAM', data)
    bpy.context.collection.objects.link(obj)
    scene.camera = obj
    a, e = math.radians(azimuth), math.radians(elevation)
    direction = Vector((math.cos(e) * math.sin(a), -math.cos(e) * math.cos(a), math.sin(e)))
    rotation = direction.to_track_quat('Z', 'Y')
    right, up = rotation @ Vector((1, 0, 0)), rotation @ Vector((0, 1, 0))
    half = data.sensor_width / 2 / lens
    aspect = scene.render.resolution_y / scene.render.resolution_x
    distance = 100
    for _ in range(12):
        view = [((p - center).dot(right), (p - center).dot(up), distance - (p - center).dot(direction)) for p in points]
        xs = [x / z for x, _, z in view]
        ys = [y / z for _, y, z in view]
        center += right * ((max(xs) + min(xs)) / 2 * distance) + up * ((max(ys) + min(ys)) / 2 * distance)
        distance *= max((max(xs) - min(xs)) / 2 / half, (max(ys) - min(ys)) / 2 / half / aspect) / fill
    obj.location = center + direction * distance
    obj.rotation_euler = rotation.to_euler()
    data.shift_x, data.shift_y = shift
    return obj


def floor(level=None):
    if level is None:
        level = min(p.z for p in bounds())
    bpy.ops.mesh.primitive_plane_add(size=2000, location=(0, 0, level - 0.01))
    plane = bpy.context.active_object
    plane.name = 'FLOOR'
    plane.is_shadow_catcher = True
    return plane


def softboxes(scale):
    """Luz principal larga à esquerda, recorte atrás e um preenchimento fraco. `scale` é o tamanho do produto."""
    s = scale
    light('key', (-1.6 * s, -1.2 * s, 2.2 * s), 1.8 * s, 34 * s * s)
    light('rim', (1.5 * s, 1.9 * s, 1.5 * s), 1.4 * s, 20 * s * s)
    light('fill', (2.2 * s, -1.6 * s, 0.9 * s), 2.0 * s, 5 * s * s)


def render(path, size, samples, transparent=True):
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = samples
    scene.cycles.use_denoising = True
    scene.cycles.use_adaptive_sampling = True
    scene.cycles.adaptive_threshold = 0.05
    scene.cycles.max_bounces = 6
    scene.render.film_transparent = transparent
    scene.render.resolution_x, scene.render.resolution_y = size
    scene.view_settings.view_transform = 'Khronos PBR Neutral'
    scene.render.image_settings.file_format = 'PNG'
    scene.render.image_settings.color_mode = 'RGBA' if transparent else 'RGB'
    scene.render.filepath = path
    scene.render.threads_mode = 'FIXED'
    scene.render.threads = 7
    bpy.ops.render.render(write_still=True)
