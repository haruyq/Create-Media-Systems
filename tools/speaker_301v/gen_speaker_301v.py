"""Writes the resources of the BOZE 301V speaker: its textures, its two OBJ models and their JSON, its blockstate.

The cabinet is 15 wide, 9.5 high and 10.5 deep in sixteenths, the 371 x 238 x 267 mm of the real one at about the
scale of the hi-fi speaker. Its front is an arc, 2 sixteenths further back at its ends than in its middle, which a
JSON model's boxes can't make: the models are OBJ. Standing, the cabinet is on the floor of its block; hanging, it is
under a ceiling bracket, its top 3 sixteenths below the block above.

A pair is two mirror images: one has its tweeter at the left end of its front and its port at the right end, the
other the reverse. The cabinet is the same either way, so the two share a model and differ in the front's texture
(the material library names it #front, which each model's JSON sets).

Speaker301vBlock's shapes and mouth use the same numbers (Speaker301vGameTests holds the two together).

Run from the repository root: python tools/speaker_301v/gen_speaker_301v.py
"""
import json
import math
import os

from PIL import Image, ImageDraw

NS = "create_media_systems"
ASSETS = "src/main/resources/assets/" + NS
FOLDER = "block/speaker/301v"
TEXTURES = ASSETS + "/textures/" + FOLDER
MODELS = ASSETS + "/models/" + FOLDER

# The cabinet, in sixteenths of a block, facing north.
WEST, EAST = 0.5, 15.5
FRONT, BACK = 2.75, 13.25
HEIGHT, SAGITTA = 9.5, 2.0
HUNG = 3.5  # the cabinet's bottom when it hangs
SEGMENTS = 12
RADIUS = ((EAST - WEST) ** 2 / 4 + SAGITTA ** 2) / (2 * SAGITTA)
HALF_ANGLE = math.asin((EAST - WEST) / 2 / RADIUS)

# Texels a sixteenth. A sprite's sides are powers of two, or the whole block atlas loses mip levels.
T = 8
FRONT_SIZE = (round(2 * HALF_ANGLE * RADIUS * T), round(HEIGHT * T))
BODY_SHEET = 256
TOP_AT, BACK_AT, SIDE_AT, METAL_AT = (0, 80), (128, 0), (0, 168), (72, 168)

BODY, LIP, EDGE, SHINE = (37, 38, 43), (44, 45, 51), (22, 22, 26), (58, 60, 67)
CLOTH_A, CLOTH_B, SEAM, HOLE = (27, 28, 32), (33, 34, 39), (14, 14, 17), (9, 9, 11)
LOGO, METAL = (232, 232, 234), (24, 24, 27)
POD, POD_SHINE = (56, 58, 65), (86, 88, 97)

LETTERS = {
    "B": ("#####.", "##..##", "##..##", "#####.", "##..##", "##..##", "#####."),
    "O": (".####.", "##..##", "##..##", "##..##", "##..##", "##..##", ".####."),
    "Z": ("######", "....##", "...##.", "..##..", ".##...", "##....", "######"),
    "E": ("######", "##....", "##....", "#####.", "##....", "##....", "######"),
}


def arc_z(x):
    """How far north the front reaches at x."""
    return FRONT + RADIUS - math.sqrt(RADIUS ** 2 - (x - 8) ** 2)


def grain(image, box, color):
    """A face of the cabinet: its colour with a faint grain along it, a dark edge and a lighter line inside that."""
    x0, y0, x1, y1 = box
    for y in range(y0, y1):
        for x in range(x0, x1):
            shade = ((x // 5 * 7 + y * 13) % 5 == 0) * 2 - ((x // 3 + y * 5) % 7 == 0) * 2
            image.putpixel((x, y), tuple(c + shade for c in color) + (255,))
    draw = ImageDraw.Draw(image)
    draw.rectangle((x0, y0, x1 - 1, y1 - 1), outline=EDGE)
    draw.rectangle((x0 + 1, y0 + 1, x1 - 2, y1 - 2), outline=tuple(c + 5 for c in color))


def logo(draw, middle, top):
    """BOZE in slanted letters, a line running on from the foot of its B and one from the head of its E."""
    word = "BOZE"
    width = 7 * len(word) - 1 + 3
    left = middle - width // 2
    for row in range(7):
        lean = (6 - row) // 2
        for index, letter in enumerate(word):
            for column, mark in enumerate(LETTERS[letter][row]):
                if mark == "#":
                    draw.point((left + lean + 7 * index + column, top + row), fill=LOGO)
    draw.line((left - 9, top + 6, left - 1, top + 6), fill=LOGO)
    draw.line((left + width, top, left + width + 8, top), fill=LOGO)


def front(mirrored):
    """The front unrolled, as seen: the tweeter's pod at its left end, the cloth, the port's slot at its right end."""
    width, height = FRONT_SIZE
    sheet = Image.new("RGBA", (128, 128), BODY + (255,))
    image = Image.new("RGBA", FRONT_SIZE)
    grain(image, (0, 0, width, height), LIP)
    draw = ImageDraw.Draw(image)

    cloth = (26, 3, width - 27, height - 4)
    for y in range(cloth[1], cloth[3] + 1):
        for x in range(cloth[0], cloth[2] + 1):
            image.putpixel((x, y), (CLOTH_A if (x // 2 + y // 2) % 2 == 0 else CLOTH_B) + (255,))
    draw.rectangle((cloth[0] - 1, cloth[1] - 1, cloth[2] + 1, cloth[3] + 1), outline=SEAM)
    for x in (cloth[0] - 2, cloth[2] + 2):
        draw.line((x, cloth[1], x, cloth[3]), fill=SHINE)

    # The tweeter: a round pod turned outwards, a bar across it holding the dome.
    cx, cy = 12, 31
    draw.ellipse((cx - 11, cy - 11, cx + 11, cy + 11), fill=SEAM)
    draw.ellipse((cx - 10, cy - 10, cx + 10, cy + 10), fill=POD)
    draw.arc((cx - 10, cy - 10, cx + 10, cy + 10), 150, 300, fill=POD_SHINE)
    draw.arc((cx - 10, cy - 10, cx + 10, cy + 10), 330, 120, fill=LIP)
    draw.ellipse((cx - 7, cy - 7, cx + 7, cy + 7), fill=EDGE)
    draw.rectangle((cx - 9, cy - 2, cx + 9, cy + 2), fill=POD)
    draw.line((cx - 9, cy - 2, cx + 9, cy - 2), fill=POD_SHINE)
    draw.ellipse((cx - 4, cy - 4, cx + 4, cy + 4), fill=SEAM)
    draw.ellipse((cx - 3, cy - 3, cx + 3, cy + 3), fill=CLOTH_B)
    draw.rectangle((cx - 1, cy - 1, cx, cy), fill=POD_SHINE)

    # The port: an upright slot in a raised rim, darker the deeper it goes.
    px = width - 20
    draw.rectangle((px, 10, px + 13, 52), fill=SHINE)
    draw.rectangle((px + 1, 11, px + 12, 51), fill=LIP)
    draw.rectangle((px + 2, 12, px + 11, 50), fill=HOLE)
    draw.line((px + 2, 12, px + 2, 50), fill=SEAM)
    draw.line((px + 11, 13, px + 11, 50), fill=(20, 20, 23))
    draw.line((px + 3, 50, px + 11, 50), fill=(20, 20, 23))

    if mirrored:
        image = image.transpose(Image.FLIP_LEFT_RIGHT)
    logo(ImageDraw.Draw(image), width // 2, height // 2 - 4)
    sheet.paste(image, (0, 0))
    return sheet


def body():
    """The rest of the cabinet on one sheet: its top (and bottom), its back, a side, and the bracket's metal."""
    sheet = Image.new("RGBA", (BODY_SHEET, BODY_SHEET), BODY + (255,))
    draw = ImageDraw.Draw(sheet)

    # The top, north up. The front's plastic runs back 1.5 sixteenths from the arc.
    x0, y0 = TOP_AT
    width, depth = round((EAST - WEST) * T), round((BACK - FRONT) * T)
    grain(sheet, (x0, y0, x0 + width, y0 + depth), BODY)
    for x in range(width):
        edge = (arc_z(WEST + (x + .5) / T) - FRONT) * T
        for y in range(int(edge) + 12):
            sheet.putpixel((x0 + x, y0 + y), LIP + (255,))
        sheet.putpixel((x0 + x, y0 + int(edge) + 12), SEAM + (255,))

    # The back: a cup with the two terminals, and the plate with its model number above it.
    x0, y0 = BACK_AT
    grain(sheet, (x0, y0, x0 + width, y0 + FRONT_SIZE[1]), BODY)
    draw.rectangle((x0 + 48, y0 + 14, x0 + 71, y0 + 25), fill=(150, 152, 158), outline=EDGE)
    for y in (17, 20, 22):
        draw.line((x0 + 51, y0 + y, x0 + 68, y0 + y), fill=(70, 72, 78))
    draw.rectangle((x0 + 46, y0 + 38, x0 + 73, y0 + 57), fill=EDGE, outline=SHINE)
    for x, color in ((53, (150, 34, 34)), (66, (16, 16, 18))):
        draw.ellipse((x0 + x - 4, y0 + 44, x0 + x + 4, y0 + 52), fill=color, outline=SEAM)
        draw.point((x0 + x - 1, y0 + 47), fill=SHINE)

    # A side, its front at the left: the plastic of the front, then the cabinet.
    x0, y0 = SIDE_AT
    side = round((BACK - FRONT - SAGITTA) * T)
    grain(sheet, (x0, y0, x0 + side, y0 + FRONT_SIZE[1]), BODY)
    grain(sheet, (x0, y0, x0 + 12, y0 + FRONT_SIZE[1]), LIP)
    draw.line((x0 + 12, y0 + 1, x0 + 12, y0 + FRONT_SIZE[1] - 2), fill=SEAM)

    x0, y0 = METAL_AT
    grain(sheet, (x0, y0, x0 + 32, y0 + 32), METAL)
    return sheet


class Obj:
    """Quads with their texture corners. Corners are given anticlockwise as seen from outside."""

    def __init__(self):
        self.lines = ["# Written by tools/speaker_301v/gen_speaker_301v.py", "mtllib speaker_301v.mtl", "o speaker"]
        self.count = 0

    def quad(self, material, corners):
        """corners: ((x, y, z) in sixteenths, (u, v) in texels of the material's sheet, v from the top)."""
        size = 128 if material == "front" else BODY_SHEET
        self.lines.append("usemtl " + material)
        for (x, y, z), (u, v) in corners:
            self.lines.append("v %.5f %.5f %.5f" % (x / 16, y / 16, z / 16))
            self.lines.append("vt %.5f %.5f" % (u / size, v / size))
        self.lines.append("f " + " ".join("%d/%d" % (self.count + i, self.count + i) for i in range(1, 5)))
        self.count += 4

    def box(self, x0, y0, z0, x1, y1, z1):
        """A box of the bracket's metal."""
        u, v = METAL_AT

        def face(a, b, c, d):
            self.quad("body", ((a, (u + 2, v + 30)), (b, (u + 30, v + 30)), (c, (u + 30, v + 2)), (d, (u + 2, v + 2))))

        face((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0))  # north
        face((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1))  # south
        face((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0))  # west
        face((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1))  # east
        face((x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0))  # up
        face((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1))  # down


def cabinet(obj, bottom):
    top = bottom + HEIGHT
    xs = [8 + RADIUS * math.sin(-HALF_ANGLE + 2 * HALF_ANGLE * i / SEGMENTS) for i in range(SEGMENTS + 1)]
    tx, ty = TOP_AT

    def on_top(x, z):
        return tx + (x - WEST) * T, ty + (z - FRONT) * T

    for i in range(SEGMENTS):
        a, b = xs[i], xs[i + 1]
        za, zb = arc_z(a), arc_z(b)
        # The front is seen from the north, where east is at the left: the sheet's left is the arc's east end.
        ua, ub = (FRONT_SIZE[0] * (1 - j / SEGMENTS) for j in (i, i + 1))
        obj.quad("front", (((b, bottom, zb), (ub, FRONT_SIZE[1])), ((a, bottom, za), (ua, FRONT_SIZE[1])),
                           ((a, top, za), (ua, 0)), ((b, top, zb), (ub, 0))))
        obj.quad("body", (((a, top, BACK), on_top(a, BACK)), ((b, top, BACK), on_top(b, BACK)),
                          ((b, top, zb), on_top(b, zb)), ((a, top, za), on_top(a, za))))
        obj.quad("body", (((a, bottom, za), on_top(a, za)), ((b, bottom, zb), on_top(b, zb)),
                          ((b, bottom, BACK), on_top(b, BACK)), ((a, bottom, BACK), on_top(a, BACK))))

    bx, by = BACK_AT
    width, tall = (EAST - WEST) * T, HEIGHT * T
    obj.quad("body", (((WEST, bottom, BACK), (bx + width, by + tall)), ((EAST, bottom, BACK), (bx, by + tall)),
                      ((EAST, top, BACK), (bx, by)), ((WEST, top, BACK), (bx + width, by))))
    sx, sy = SIDE_AT
    side, corner = (BACK - FRONT - SAGITTA) * T, FRONT + SAGITTA
    obj.quad("body", (((WEST, bottom, corner), (sx, sy + tall)), ((WEST, bottom, BACK), (sx + side, sy + tall)),
                      ((WEST, top, BACK), (sx + side, sy)), ((WEST, top, corner), (sx, sy))))
    obj.quad("body", (((EAST, bottom, BACK), (sx + side, sy + tall)), ((EAST, bottom, corner), (sx, sy + tall)),
                      ((EAST, top, corner), (sx, sy)), ((EAST, top, BACK), (sx + side, sy))))


def bracket(obj):
    """Two plates screwed under the ceiling, the joint between them, and the arm down to the cabinet's top."""
    obj.box(5.25, 15.5, 6.25, 7.25, 16, 9.75)
    obj.box(8.75, 15.5, 6.25, 10.75, 16, 9.75)
    obj.box(7.25, 14.5, 7.25, 8.75, 16, 8.75)
    obj.box(7.625, HUNG + HEIGHT, 7.625, 8.375, 14.5, 8.375)


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", newline="\n") as file:
        file.write(text)


def write_json(path, value):
    write(path, json.dumps(value, indent=2) + "\n")


def main():
    os.makedirs(TEXTURES, exist_ok=True)
    front(False).save(TEXTURES + "/front.png")
    front(True).save(TEXTURES + "/front_mirrored.png")
    body().save(TEXTURES + "/body.png")

    standing, hanging = Obj(), Obj()
    cabinet(standing, 0)
    cabinet(hanging, HUNG)
    bracket(hanging)
    write(MODELS + "/standing.obj", "\n".join(standing.lines) + "\n")
    write(MODELS + "/hanging.obj", "\n".join(hanging.lines) + "\n")
    write(MODELS + "/speaker_301v.mtl", "".join(
        "newmtl %s\nKd 1.0 1.0 1.0\nmap_Kd #%s\n\n" % (name, name) for name in ("front", "body")).rstrip("\n") + "\n")

    texture = NS + ":" + FOLDER + "/"
    for mount in ("standing", "hanging"):
        model = {
            "parent": "minecraft:block/block",
            "loader": "neoforge:obj",
            "model": "%s:models/%s/%s.obj" % (NS, FOLDER, mount),
            # The cabinet is well inside its block: a block beside it hides none of its faces.
            "automatic_culling": False,
            "textures": {"particle": texture + "body", "front": texture + "front", "body": texture + "body"},
        }
        if mount == "standing":
            # The item: lifted to the middle of its slot and of the hand.
            model["display"] = {
                "gui": {"rotation": [30, 225, 0], "translation": [0, 2.25, 0], "scale": [0.7, 0.7, 0.7]},
                "ground": {"translation": [0, 3, 0], "scale": [0.25, 0.25, 0.25]},
                "fixed": {"rotation": [0, 180, 0], "translation": [0, 2, 0], "scale": [0.6, 0.6, 0.6]},
                "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 1.5],
                                          "scale": [0.375, 0.375, 0.375]},
                "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 2, 0], "scale": [0.4, 0.4, 0.4]},
                "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 2, 0], "scale": [0.4, 0.4, 0.4]},
            }
        write_json("%s/%s.json" % (MODELS, mount), model)
        write_json("%s/%s_mirrored.json" % (MODELS, mount), {
            "parent": "%s:%s/%s" % (NS, FOLDER, mount),
            "textures": {"front": texture + "front_mirrored"},
        })
    write_json(ASSETS + "/models/item/speaker_301v.json", {"parent": "%s:%s/standing" % (NS, FOLDER)})

    # A speaker's block state can face up or down; this one never does, and those states show it facing north.
    variants = {}
    for facing, turn in (("north", 0), ("east", 90), ("south", 180), ("west", 270), ("up", 0), ("down", 0)):
        for hanging_state in (False, True):
            for mirrored in (False, True):
                variant = {"model": "%s:%s/%s%s" % (NS, FOLDER, "hanging" if hanging_state else "standing",
                                                    "_mirrored" if mirrored else "")}
                if turn:
                    variant["y"] = turn
                variants["facing=%s,hanging=%s,mirrored=%s" % (facing, str(hanging_state).lower(),
                                                              str(mirrored).lower())] = variant
    write_json(ASSETS + "/blockstates/speaker_301v.json", {"variants": variants})


if __name__ == "__main__":
    main()
