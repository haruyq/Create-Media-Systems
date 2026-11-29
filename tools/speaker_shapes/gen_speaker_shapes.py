"""Writes the resources of the speaker shapes: speaker layers, speaker half layers and speaker slopes.

Their textures are drawn from the speaker's own (speaker_side.png), so they keep its frame and weave: a grille with
a badge for a whole front, a lower one for a half layer's stack, a longer one for a slope's front, and a triangle of
the side for a slope's sides. Their models are one box a stack and a wedge (an OBJ) a slope, their blockstates turn those the
way SpeakerLayerBlock, SpeakerHalfLayerBlock and SpeakerSlopeBlock shape each state (SpeakerShapesTest holds the two
together), and their loot tables drop an item a layer.

Run from the repository root: python tools/speaker_shapes/gen_speaker_shapes.py
"""
import json
import os

from PIL import Image

NS = "create_media_systems"
ASSETS = "src/main/resources/assets/" + NS
DATA = "src/main/resources/data/" + NS
TEXTURES = ASSETS + "/textures/block/audio"
MODELS = "block/audio/speaker_shape"

FRAME, DARK, CLOTH, FAINT, BADGE, SHINE = "151516", "1e1f23", "292b31", "3a3d43", "969aa0", "aaaeb4"


def rgb(color):
    return tuple(int(color[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def panel(side, width, height):
    """A grille: the speaker's frame and bevel round a cloth of two darks, a badge low in its middle."""
    image = Image.new("RGBA", (width, height))
    for y in range(height):
        for x in range(width):
            edge = x in (0, width - 1) or y in (0, height - 1)
            bevel = x in (1, width - 2) or y in (1, height - 2)
            if edge:
                color = rgb(FRAME)
            elif bevel:
                # The bevel of the speaker's side, taken from the same place along its edge.
                sx = x if x < width // 2 else 16 - (width - x)
                sy = y if y < height // 2 else 16 - (height - y)
                color = side.getpixel((sx, sy))
            else:
                color = rgb(DARK if (x + y) % 2 == 0 else CLOTH)
            image.putpixel((x, y), color)
    for x in range(width // 2 - 2, width // 2 + 2):
        image.putpixel((x, height - 3), rgb(BADGE if x in (width // 2 - 2, width // 2 + 1) else SHINE))
    return image


def textures():
    side = Image.open(TEXTURES + "/speaker_side.png").convert("RGBA")
    front = Image.open(TEXTURES + "/speaker_front.png").convert("RGBA")

    grille = panel(side, 16, 16)
    # The cone behind the cloth, as the speaker's front has it, faintly.
    for y in range(2, 14):
        for x in range(2, 14):
            if front.getpixel((x, y))[:3] == rgb(BADGE)[:3] and y < 13:
                grille.putpixel((x, y), rgb(FAINT))
    grille.save(TEXTURES + "/speaker_grille.png")

    half = Image.new("RGBA", (16, 16))
    half.paste(panel(side, 16, 8), (0, 0))
    half.paste(panel(side, 16, 8), (0, 8))
    half.save(TEXTURES + "/speaker_grille_half.png")

    # A slope's front is 16 by 22.6 sixteenths: 23 texels long, in a sheet of a size that keeps mipmaps.
    slope = Image.new("RGBA", (32, 32), rgb(FRAME))
    slope.paste(panel(side, 16, 23), (0, 0))
    slope.save(TEXTURES + "/speaker_slope_front.png")

    # A slope's side is the half of the speaker's side under its diagonal, framed along it.
    triangle = side.copy()
    for y in range(16):
        for x in range(16):
            if x + y in (15, 16):
                triangle.putpixel((x, y), rgb(FRAME))
    triangle.save(TEXTURES + "/speaker_slope_side.png")


def write(path, value):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", newline="\n") as file:
        json.dump(value, file, indent=2)
        file.write("\n")


def model(name, value):
    write(ASSETS + "/models/" + MODELS + "/" + name + ".json", value)
    return NS + ":" + MODELS + "/" + name


# A model's front is its top, as the speaker's is. Each stack is a box from the block's bottom.
STACKS = {
    "layer": (0, 0, 16, 16),
    "half_x_low": (0, 0, 8, 16), "half_x_high": (8, 0, 16, 16),
    "half_z_low": (0, 0, 16, 8), "half_z_high": (0, 8, 16, 16),
}
# The way each half layer's stack lies from the block's middle.
LIES = {"half_x_low": (-1, 0, 0), "half_x_high": (1, 0, 0), "half_z_low": (0, 0, -1), "half_z_high": (0, 0, 1)}


def stack_model(kind, layers):
    x0, z0, x1, z1 = STACKS[kind]
    height = 2 * layers
    side = "#side"
    faces = {
        "down": {"uv": [0, 0, x1 - x0, z1 - z0], "texture": side, "cullface": "down"},
        "north": {"uv": [0, 0, x1 - x0, height], "texture": side},
        "south": {"uv": [0, 0, x1 - x0, height], "texture": side},
        "west": {"uv": [0, 0, z1 - z0, height], "texture": side},
        "east": {"uv": [0, 0, z1 - z0, height], "texture": side},
    }
    for face, at_edge in (("north", z0 == 0), ("south", z1 == 16), ("west", x0 == 0), ("east", x1 == 16)):
        if at_edge:
            faces[face]["cullface"] = face
    # Turned so that a front standing upright has its badge at the bottom.
    if kind == "layer":
        faces["up"] = {"uv": [0, 0, 16, 16], "texture": "#front", "rotation": 180}
    elif kind.startswith("half_z"):
        faces["up"] = {"uv": [0, 0, 16, 8], "texture": "#front", "rotation": 180}
    else:
        faces["up"] = {"uv": [0, 0, 16, 8], "texture": "#front", "rotation": 90}
    if layers == 8:
        faces["up"]["cullface"] = "up"
    front = "speaker_grille" if kind == "layer" else "speaker_grille_half"
    return model(kind + "_" + str(layers), {
        "parent": "minecraft:block/block",
        "textures": {
            "particle": NS + ":block/audio/speaker_side",
            "side": NS + ":block/audio/speaker_side",
            "front": NS + ":block/audio/" + front,
        },
        "elements": [{"from": [x0, 0, z0], "to": [x1, height, z1], "faces": faces}],
    })


def slope_model(name, badge_low):
    """
    A wedge on the floor facing north: its back to the south, its slope from the floor's north edge up to the back's
    top, its sides triangles (which is why it is an OBJ). Its front's badge is at the slope's foot if badge_low,
    else at its head: the wedge hung upside down has its head lowest.
    """
    head, foot = (0, 23 / 32) if badge_low else (23 / 32, 0)
    faces = [
        ("side", [((0, 0, 0), (0, 0)), ((1, 0, 0), (1, 0)), ((1, 0, 1), (1, 1)), ((0, 0, 1), (0, 1))]),
        ("side", [((0, 0, 1), (0, 1)), ((1, 0, 1), (1, 1)), ((1, 1, 1), (1, 0)), ((0, 1, 1), (0, 0))]),
        ("triangle", [((0, 0, 0), (0, 1)), ((0, 0, 1), (1, 1)), ((0, 1, 1), (1, 0))]),
        ("triangle", [((1, 0, 0), (0, 1)), ((1, 1, 1), (1, 0)), ((1, 0, 1), (1, 1))]),
        ("front", [((0, 0, 0), (0.5, foot)), ((0, 1, 1), (0.5, head)), ((1, 1, 1), (0, head)), ((1, 0, 0), (0, foot))]),
    ]
    lines = ["# Written by tools/speaker_shapes/gen_speaker_shapes.py", "mtllib speaker_slope.mtl", "o slope"]
    corner = 0
    for material, corners in faces:
        lines.append("usemtl " + material)
        for (x, y, z), (u, v) in corners:
            lines.append("v %d %d %d" % (x, y, z))
            lines.append("vt %.5f %.5f" % (u, v))
        lines.append("f " + " ".join("%d/%d" % (corner + i + 1, corner + i + 1) for i in range(len(corners))))
        corner += len(corners)
    path = ASSETS + "/models/" + MODELS + "/" + name
    with open(path + ".obj", "w", newline="\n") as file:
        file.write("\n".join(lines) + "\n")
    return model(name, {
        "parent": "minecraft:block/block",
        "loader": "neoforge:obj",
        "model": NS + ":models/" + MODELS + "/" + name + ".obj",
        "textures": {"particle": NS + ":block/audio/speaker_side"},
    })


def slope_materials():
    textures = {"side": "speaker_side", "triangle": "speaker_slope_side", "front": "speaker_slope_front"}
    with open(ASSETS + "/models/" + MODELS + "/speaker_slope.mtl", "w", newline="\n") as file:
        file.write("\n".join("newmtl %s\nKd 1.0 1.0 1.0\nmap_Kd %s:block/audio/%s\n" % (material, NS, texture)
                             for material, texture in textures.items()))


# Directions as vectors; a blockstate turns a model a quarter turn about x at a time (its top to the north), then
# about y (north to east).
VECTORS = {"down": (0, -1, 0), "up": (0, 1, 0), "north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0), "east": (1, 0, 0)}
AXES = {"x": (1, 0, 0), "y": (0, 1, 0), "z": (0, 0, 1)}
# The speaker's own blockstate: the turn that brings a model's top to each facing.
FACINGS = {"up": (0, 0), "down": (180, 0), "north": (90, 0), "east": (90, 90), "south": (90, 180), "west": (90, 270)}


def turn(vector, x, y):
    vx, vy, vz = vector
    for _ in range(x // 90):
        vx, vy, vz = vx, vz, -vy
    for _ in range(y // 90):
        vx, vy, vz = -vz, vy, vx
    return vx, vy, vz


def variant(name, x, y):
    value = {"model": name}
    if x:
        value["x"] = x
    if y:
        value["y"] = y
    return value


def blockstates():
    layers = {n: stack_model("layer", n) for n in range(1, 9)}
    halves = {(kind, n): stack_model(kind, n) for kind in LIES for n in range(1, 9)}
    slope = {"bottom": slope_model("slope", True), "top": slope_model("slope_top", False)}
    slope_materials()

    for facing, (x, y) in FACINGS.items():
        assert turn(VECTORS["up"], x, y) == VECTORS[facing], facing

    write(ASSETS + "/blockstates/speaker_layer.json", {"variants": {
        "facing=%s,layers=%d" % (facing, n): variant(layers[n], x, y)
        for facing, (x, y) in FACINGS.items() for n in range(1, 9)}})

    parts = []
    for facing, (x, y) in FACINGS.items():
        for split, axis in AXES.items():
            if VECTORS[facing][("x", "y", "z").index(split)] != 0:
                continue
            for sign, stack in ((-1, "negative_layers"), (1, "positive_layers")):
                lies = tuple(sign * c for c in axis)
                kind = next(k for k, v in LIES.items() if turn(v, x, y) == lies)
                for n in range(1, 9):
                    parts.append({"when": {"facing": facing, "split": split, stack: str(n)},
                                  "apply": variant(halves[(kind, n)], x, y)})
    write(ASSETS + "/blockstates/speaker_half_layer.json", {"multipart": parts})

    turns = {"north": 0, "east": 90, "south": 180, "west": 270, "up": 0, "down": 0}
    write(ASSETS + "/blockstates/speaker_slope.json", {"variants": {
        "facing=%s,half=%s" % (facing, half): variant(slope[half], 0 if half == "bottom" else 180,
                                                      (y + (0 if half == "bottom" else 180)) % 360)
        for facing, y in turns.items() for half in ("bottom", "top")}})

    # In a slot one layer would hide behind its count: the items are deeper stacks, lifted off the slot's foot.
    lifted = {"gui": {"rotation": [30, 225, 0], "translation": [0, 3, 0], "scale": [0.625, 0.625, 0.625]}}
    write(ASSETS + "/models/item/speaker_layer.json", {"parent": layers[2], "display": lifted})
    write(ASSETS + "/models/item/speaker_half_layer.json", {
        "parent": "minecraft:block/block",
        "loader": "neoforge:composite",
        "children": {"low": {"parent": halves[("half_z_low", 4)]}, "high": {"parent": halves[("half_z_high", 2)]}},
        "display": lifted,
    })
    write(ASSETS + "/models/item/speaker_slope.json", {"parent": slope["bottom"]})


def counted(block, properties):
    """A loot table that drops one of {@code block}'s item for each layer of each of {@code properties}."""
    functions = [{
        "function": "minecraft:set_count", "count": n, "add": True,
        "conditions": [{"condition": "minecraft:block_state_property", "block": NS + ":" + block,
                        "properties": {name: str(n)}}],
    } for name in properties for n in range(1, 9)]
    # The one the entry starts with.
    functions.append({"function": "minecraft:set_count", "count": -1, "add": True})
    return {"type": "minecraft:block", "pools": [{
        "rolls": 1,
        "entries": [{"type": "minecraft:item", "name": NS + ":" + block, "functions": functions}],
        "conditions": [{"condition": "minecraft:survives_explosion"}],
    }]}


def data():
    write(DATA + "/loot_table/blocks/speaker_layer.json", counted("speaker_layer", ["layers"]))
    write(DATA + "/loot_table/blocks/speaker_half_layer.json",
          counted("speaker_half_layer", ["negative_layers", "positive_layers"]))
    write(DATA + "/loot_table/blocks/speaker_slope.json", {"type": "minecraft:block", "pools": [{
        "rolls": 1,
        "entries": [{"type": "minecraft:item", "name": NS + ":speaker_slope"}],
        "conditions": [{"condition": "minecraft:survives_explosion"}],
    }]})
    # A speaker cuts into eight layers; a layer or a slope into two of the next smaller.
    for name, source, result, count in (
            ("speaker_layer", "speaker", "speaker_layer", 8),
            ("speaker_half_layer", "speaker", "speaker_half_layer", 16),
            ("speaker_half_layer_from_layer", "speaker_layer", "speaker_half_layer", 2),
            ("speaker_slope", "speaker", "speaker_slope", 2)):
        write(DATA + "/recipe/" + name + ".json", {
            "type": "minecraft:stonecutting",
            "ingredient": {"item": NS + ":" + source},
            "result": {"id": NS + ":" + result, "count": count},
        })


if __name__ == "__main__":
    textures()
    blockstates()
    data()
