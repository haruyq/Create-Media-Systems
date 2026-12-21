#!/usr/bin/env python3
"""Build the stands, pedals, stool and cymbal finishes for the SBP2F5AZM-DUS."""
import argparse
import json
import math

from generate import ASSETS, MESHES, MODELS, NS, TEXTURES, TAU, Mesh, add, field, font, model_json, plate, poly_cap, rod, sub, texture, unit, write_json

DATA = json.loads((MESHES / "cymbal_layout.json").read_text(encoding="utf-8"))
ID = "stage_custom_birch_sbp2f5azm_dus"
SHELL_ID = "stage_custom_birch_sbp2f5_dus"
MTL = "complete.mtl"
SCRIPT = "complete.py"
KIT = "SBP2F5AZM-DUS"
INVENTORY_RADII = (.034, .18, .28, .60, 1.0)


def finish_textures():
    import numpy as np
    from PIL import Image, ImageDraw, ImageFont
    rng = np.random.default_rng(2078014)
    size = 384
    u, v = field(size, size)
    xx, zz = u*2-1, v*2-1
    r, angle = np.hypot(xx, zz), np.arctan2(zz, xx)
    stride = np.sin(TAU*(98*r+.12*np.sin(17*angle)))
    glancing = 36*np.maximum(0,np.cos(angle+.94))**10 + 22*np.maximum(0,np.cos(angle-2.57))**16
    glancing -= 22*np.maximum(0,np.cos(angle-1.05))**6
    hammer = np.zeros_like(r)
    for _ in range(73):
        a, b = rng.uniform(-.9,.9,2)
        spread = rng.uniform(.014,.044)
        hammer += rng.uniform(-5.8,4.8)*np.exp(-((xx-a)**2+(zz-b)**2)/spread**2)
    light = (glancing*np.minimum(r*2,1) + 8*stride + 4*np.sin(TAU*(57*r+.052*np.sin(12*angle)))
             + 17*np.exp(-((r-.18)/.022)**2) + hammer + rng.normal(0,1.28,r.shape))
    gold = (204 + light - 9*r, 156 + light*.92 - 7*r, 76 + light*.79 - 6*r)
    atlas = Image.new("RGB",(size*2,size*2))
    labels = (
        ('NEW BEAT HIHAT','14" / 36 CM'),
        ('MEDIUM CRASH','16" / 40 CM'),
        ('MEDIUM RIDE','20" / 51 CM'),
        ('NEW BEAT BOTTOM','14" / 36 CM'),
    )
    script_font = ImageFont.truetype("/usr/share/fonts/truetype/liberation2/LiberationSerif-BoldItalic.ttf",68)
    for index, (title, diameter) in enumerate(labels):
        tone = np.array((0,0,0) if index != 3 else (-17,-14,-5))
        img = Image.fromarray(np.uint8(np.clip(np.stack(gold,axis=2)+tone,0,255)))
        mark = ImageDraw.Draw(img)
        mark.text((size/2,53), "A", font=font(58), anchor="mt", fill=(53,40,24))
        mark.text((size/2,112), title, font=font(14), anchor="mt", fill=(59,43,23))
        mark.text((size/2,130), diameter, font=font(11), anchor="mt", fill=(65,48,26))
        mark.text((size/2,272), "Zildjam", font=script_font, anchor="mt", fill=(53,40,24))
        atlas.paste(img,((index%2)*size,(index//2)*size))
    # Use a power-of-two atlas for Minecraft's block mipmaps.
    atlas.resize((1024,1024), Image.Resampling.LANCZOS).save(TEXTURES/"cymbal_bronze.png")
    u, v = field(128,256)
    alum = 74 + 14*np.exp(-((u-.5)/.38)**2) + 3*np.sin(TAU*v*41) + rng.normal(0,1.7,u.shape)
    img = Image.fromarray(np.uint8(np.clip(np.dstack((alum,alum+3,alum+7)),0,255)))
    draw = ImageDraw.Draw(img)
    for row in range(25,162,19):
        draw.line((15,row,113,row-5),fill=(122,125,129),width=3)
        draw.line((15,row+4,113,row-1),fill=(49,52,57),width=2)
    draw.text((64,198), "YAHAMA", anchor="mt",font=font(16),fill=(201,204,207))
    img.save(TEXTURES/"footboard.png")
    for name,color,amount in (
        ("felt",(208,196,165),4.0), ("throne",(42,43,45),2.7), ("seat_seam",(65,66,69),2.6)
    ):
        texture(name, np.array(color)+rng.normal(0,amount,(64,64,1)))


def tripod(mesh, x, z, spread, angle, collar=.22, inventory=False):
    leg_n = 4 if inventory else 6
    foot_n = 5 if inventory else 6
    brace_n = 4
    for i in range(3):
        theta = math.radians(angle + i*120)
        foot = (x+spread*math.cos(theta),.019,z+spread*math.sin(theta))
        anchor = (x,collar,z)
        axis = unit(sub(anchor,foot))
        rubber = add(foot,(axis[0]*.036,axis[1]*.036,axis[2]*.036))
        rod(mesh, add(foot,(0,-.009,0)), rubber, .0152, "rubber", .0125, count=foot_n, caps=(True, True))
        rod(mesh, rubber, anchor, .0068, "chrome", .0074, count=leg_n, caps=(False, False))
        if not inventory:
            brace = tuple(.62*a+.38*b for a,b in zip(foot,anchor))
            rod(mesh, brace, (x,collar-.085,z), .0038, "chrome", .0042, count=brace_n, caps=(False, False))


def collar(mesh, x, y, z, radius, inventory=False):
    n = 6 if inventory else 8
    rod(mesh, (x,y-.009,z), (x,y+.010,z), radius, "chrome", radius*.93, count=n, caps=(True, True))
    if not inventory:
        rod(mesh, (x+radius-.002,y,z), (x+radius+.018,y,z), .0045, "chrome", count=4, caps=(False, False))
        rod(mesh, (x+radius+.018,y-.007,z), (x+radius+.018,y+.009,z), .0049, "hardware", count=4, caps=(True, True))


def feet_and_stands(mesh, clutch, inventory=False):
    thin = 4 if inventory else 6
    med = 6 if inventory else 8
    for kind, spec in DATA["plates"].items():
        x, z, top = spec["baseX"], spec["baseZ"], spec["mast"]
        tripod(mesh, x, z, spec["spread"], spec["legAngle"], .227, inventory=inventory)
        rod(mesh, (x,.048,z), (x,.438,z), .0136, "chrome", count=med, caps=(True, False))
        rod(mesh, (x,.415,z), (x,top-.168,z), .0108, "chrome", count=med, caps=(False, False))
        rod(mesh, (x,top-.174,z), (x,top,z), .0084, "chrome", count=thin, caps=(False, True))
        for y, radius in ((.227,.021),(.418,.017),(top-.17,.0142)):
            collar(mesh, x, y, z, radius, inventory=inventory)
        diskx, disky, diskz = spec["x"], spec["y"], spec["z"]
        peak = disky + spec["bowRise"] + spec["bellRise"]
        if kind == "hi_hat":
            rod(mesh, (x,top-.087,z), (x,peak+.080,z), .0045, "chrome", count=thin, caps=(False, True))
            rod(mesh, (x,top-.058,z), (x,top-.039,z), .0164, "hardware", .0152, count=med, caps=(True, False))
            rod(mesh, (x,top-.040,z), (x,top-.034,z), .0202, "rubber", count=med, caps=(False, True))
            # The clutch, felt stack, and upper plate move together on the pull rod.
            rod(clutch, (x,peak+.002,z), (x,peak+.015,z), .0132, "rubber", .0114, count=med, caps=(True, False))
            rod(clutch, (x,peak+.014,z), (x,peak+.048,z), .0112, "chrome", .0096, count=med, caps=(False, True))
            if not inventory:
                rod(clutch, (x+.009,peak+.035,z), (x+.025,peak+.035,z), .0044, "chrome", count=4, caps=(False, False))
                rod(clutch, (x+.025,peak+.029,z), (x+.025,peak+.041,z), .0062, "chrome", count=6, caps=(True, True))
        else:
            mount = (x,top,z)
            pivot = (diskx,disky-.060,diskz)
            rear = add(mount,tuple((a-b)*.31 for a,b in zip(mount,pivot)))
            rod(mesh, rear, pivot, .0089, "chrome", .0084, count=thin, caps=(True, True))
            rod(mesh, add(mount,(0,-.025,0)), add(mount,(0,.019,0)), .0193, "chrome", .0172, count=med, caps=(True, True))
            collar(mesh, x, top+.004, z, .020, inventory=inventory)
            rod(mesh, pivot, (diskx,peak+.036,diskz), .0046, "chrome", count=thin, caps=(False, True))
            if not inventory:
                rod(mesh, (diskx,peak-.017,diskz), (diskx,peak-.003,diskz), .0145, "rubber", .0113, count=med, caps=(True, True))
                rod(mesh, (diskx,peak+.003,diskz), (diskx,peak+.013,diskz), .0117, "rubber", .0107, count=med, caps=(True, True))
                rod(mesh, (diskx,peak+.018,diskz), (diskx,peak+.031,diskz), .0076, "chrome", count=6, caps=(True, True))
                rod(mesh, (diskx-.013,peak+.024,diskz), (diskx+.013,peak+.024,diskz), .0035, "chrome", count=4, caps=(True, True))


def stool(mesh, inventory=False):
    s = DATA["throne"]
    x, y, z, r = s["x"], s["y"], s["z"], s["radius"]
    med = 6 if inventory else 8
    tripod(mesh, x, z, s["spread"], 90, .215, inventory=inventory)
    rod(mesh, (x,.085,z), (x,.367,z), .0161, "chrome", count=med, caps=(True, False))
    rod(mesh, (x,.345,z), (x,y-.057,z), .0125, "chrome", count=med, caps=(False, False))
    collar(mesh, x, .352, z, .0235, inventory=inventory)

    # Revolved seat cushion with quad-decomposed outer caps only (no hidden internal cap faces).
    segs = 16 if inventory else 24
    if inventory:
        profile = (
            (y-.066, r-.009, "rubber"),
            (y-.050, r, "rubber"),
            (y-.014, r, "throne"),
            (y, r-.019, "throne"),
        )
    else:
        profile = (
            (y-.066, r-.009, "rubber"),
            (y-.050, r, "rubber"),
            (y-.036, r, "throne"),
            (y-.032, r+.0011, "seat_seam"),
            (y-.014, r, "throne"),
            (y, r-.019, "throne"),
        )
    rings = []
    for h, rad, _ in profile:
        rings.append([(x + rad * math.cos(TAU * i / segs), h, z + rad * math.sin(TAU * i / segs)) for i in range(segs)])
    for idx, (_, _, material) in enumerate(profile[1:]):
        r0, r1 = rings[idx], rings[idx + 1]
        for i in range(segs):
            j = (i + 1) % segs
            mesh.face(material, (r0[i], r1[i], r1[j], r0[j]),
                      ((i/segs,.92), (i/segs,.08), ((i+1)/segs,.08), ((i+1)/segs,.92)))
    poly_cap(mesh, "rubber", rings[0])
    poly_cap(mesh, "throne", rings[-1][::-1])


def footboard(mesh, x, heel_y, heel_z, toe_y, toe_z, heel_half, toe_half):
    top = ((x-heel_half,heel_y,heel_z),(x+heel_half,heel_y,heel_z),
           (x+toe_half,toe_y,toe_z),(x-toe_half,toe_y,toe_z))
    bottom = tuple(add(point,(0,-.008,0)) for point in top)
    mesh.face("footboard",top,((0,1),(1,1),(1,0),(0,0)))
    mesh.face("hardware",bottom,reverse=True)
    for i in range(4):
        j = (i+1)%4
        mesh.face("chrome",(top[j],top[i],bottom[i],bottom[j]))


def pedals(mesh, kick, hat, beater, inventory=False):
    thin = 4 if inventory else 6
    med = 5 if inventory else 8
    x, y, z = DATA["kickHinge"]
    toe = .267
    footboard(kick, x, y+.009, z, .071, toe, .028, .036)
    plate(mesh, (x-.046,.007,.233), (x+.046,.017,z+.022), "hardware")
    plate(mesh, (x-.048,.012,z-.041), (x+.048,y+.013,z+.017), "chrome")
    for side in (-1,1):
        a = x+side*.039
        rod(mesh, (a,.023,.294), (a,.117,.271), .0075, "chrome", count=thin, caps=(False, True))
    ax, ay, az = DATA["beaterAxle"]
    rod(mesh, (ax-.048,ay,az), (ax+.049,ay,az), .0105, "chrome", count=med, caps=(True, True))
    rod(mesh, (ax,.056,.268), (ax,ay,.272), .0031, "hardware", count=4, caps=(False, False))
    if not inventory:
        for link in range(5):
            cy = .070+link*.010
            rod(mesh, (ax-.0042,cy,.270), (ax+.0042,cy,.270), .0018, "chrome", count=4, caps=(False, False))
        rod(mesh, (ax+.051,.044,.291), (ax+.051,.120,.272), .0046, "chrome", count=4, caps=(True, True))
    rod(beater, (ax,ay,az), (ax,.312,.334), .0047, "chrome", count=thin, caps=(False, False))
    rod(beater, (ax,.310,.314), (ax,.310,.341), .0164, "felt", .0180, count=8 if inventory else 10, caps=(True, False))
    rod(beater, (ax,.310,.337), (ax,.310,.348), .0132, "hardware", .0113, count=6 if inventory else 8, caps=(False, True))

    x, y, z = DATA["hatHinge"]
    footboard(hat, x, y+.010, z, .078, .427, .0275, .036)
    plate(mesh, (x-.047,.007,.386), (x+.047,.018,z+.015), "hardware")
    plate(mesh, (x-.043,.010,z-.034), (x+.043,y+.012,z+.018), "chrome")
    rod(mesh, (x-.048,.023,.425), (x-.037,.112,.425), .0057, "chrome", count=thin, caps=(False, True))
    rod(mesh, (x+.048,.023,.425), (x+.037,.112,.425), .0057, "chrome", count=thin, caps=(False, True))
    rod(mesh, (x,.049,.425), (x,.135,.425), .0081, "hardware", count=med, caps=(False, False))
    if not inventory:
        for link in range(6):
            yy = .058+link*.009
            rod(mesh, (x-.0045,yy,.421), (x+.0045,yy,.421), .0019, "chrome", count=4, caps=(False, False))


def preview_plate(mesh, disk, tile, offset=0, bowl=1, segments=16, radii=INVENTORY_RADII):
    r = disk["diameter"]*.0127
    t = math.radians(disk["tilt"])

    def vertex(radius, segment):
        theta = TAU*segment/segments
        x, z = radius*r*math.cos(theta), radius*r*math.sin(theta)
        bell = math.cos(math.pi/2 * min(radius*r/disk["bellRadius"],1))**2
        y = offset + bowl*(disk["bowRise"]*(1-radius**2)+disk["bellRise"]*bell)
        world = (disk["x"]+x, disk["y"]+y*math.cos(t)-z*math.sin(t), disk["z"]+y*math.sin(t)+z*math.cos(t))
        uv = ((tile%2)*.5+.25+x/r*.246, (tile//2)*.5+.25+z/r*.246)
        return world, uv

    for inside, outside in zip(radii, radii[1:]):
        for segment in range(segments):
            points = [vertex(inside,segment+1), vertex(outside,segment+1), vertex(outside,segment), vertex(inside,segment)]
            coordinates, uv = zip(*points)
            mesh.face("cymbal_bronze", coordinates, uv)
            mesh.face("cymbal_bronze", coordinates, uv, reverse=True)


def main(meshes_only=False):
    if not meshes_only:
        finish_textures()
    hardware, hat, kick, beater, clutch = Mesh(), Mesh(), Mesh(), Mesh(), Mesh()
    feet_and_stands(hardware, clutch, inventory=False)
    stool(hardware, inventory=False)
    pedals(hardware, kick, hat, beater, inventory=False)
    parts = {"complete_hardware":hardware, "kick_beater":beater, "kick_footboard":kick, "hat_footboard":hat, "hat_clutch":clutch}
    for name, mesh in parts.items():
        mesh.write(MESHES/(name+".obj"), (.5,0,.5), materials=MTL, source=SCRIPT, name=KIT)
        write_json(MESHES/(name+".json"), model_json(name))

    inventory = Mesh()
    feet_and_stands(inventory, inventory, inventory=True)
    stool(inventory, inventory=True)
    pedals(inventory, inventory, inventory, inventory, inventory=True)
    for tile, disk in enumerate(DATA["plates"].values()):
        preview_plate(inventory, disk, tile)
        if tile == 0:
            preview_plate(inventory, disk, 3, -.00145, -1)
    all_meshes = list(parts.values()) + [inventory]
    material = sorted({name for geom in all_meshes for name, _, _ in geom.faces})
    (MESHES/MTL).write_text("\n\n".join(
        f"newmtl {name}\nKd 1.0 1.0 1.0\nmap_Kd {MODELS+name}" for name in material
    )+"\n", encoding="ascii")
    inventory.write(MESHES/"complete_inventory.obj", (.643,.112,.366), .66, materials=MTL, source=SCRIPT, name=KIT)
    name = ASSETS/"models/item"/(ID+".json")
    write_json(name,{
        "loader":"neoforge:composite",
        "parent":"minecraft:block/block",
        "textures":{"particle":MODELS+"dus"},
        "children":{
            "drums":{"parent":NS+"item/"+SHELL_ID},
            "hardware": model_json("complete_inventory")
        },
        "display":{
            "gui":{"rotation":[23,146,0],"translation":[0,1.2,0],"scale":[.83,.83,.83]},
            "ground":{"translation":[0,2,0],"scale":[.50,.50,.50]},
            "fixed":{"rotation":[5,180,0],"translation":[0,1,0],"scale":[.8,.8,.8]},
            "firstperson_righthand":{"rotation":[0,135,0],"translation":[3,0,0],"scale":[.45,.45,.45]},
            "thirdperson_righthand":{"rotation":[64,0,0],"translation":[0,1.8,-1],"scale":[.36,.36,.36]}
        }
    })
    write_json(ASSETS/"blockstates"/(ID+".json"),{"variants":{"":{"model":MODELS+"empty"}}})


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--meshes-only", action="store_true", help="Regenerate OBJ/MTL/JSON meshes without rewriting PNG textures.")
    main(meshes_only=parser.parse_args().meshes_only)
