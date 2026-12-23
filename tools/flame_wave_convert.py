#!/usr/bin/env python3
"""把烈焰冲击的场景网格与动画转成运行时网格（与 fx_mesh_convert.py 输出同构）。

用法：
    python tools/flame_wave_convert.py <flame_wave.mesh.json> <flame_wave_fx.animation.json> <out.mesh.json>

输入 mesh 为预烘焙格式：
    {"bones": {name: {"parent","pivot","rotation","meshes":[{"name","quads":[{"png","points","uv"}]}]}}}
动画为 1.8.0 数值轨（position 相对 Blockbench 取反 X，rotation 取反 X/Y），
这里还原成 Blockbench 本地变换后，再按 tick 写入运行时 clips。
"""
import json
import os
import sys

TEXTURE_SIZES = {
    "flame_wave.png": [256, 128],
    "spill.png": [32, 64],
    "vestment.png": [128, 64],
    "standin_preview.png": [64, 64],
}


def fix_vector(channel, value):
    x, y, z = float(value[0]), float(value[1]), float(value[2])
    if channel == "position":
        return [-x, y, z]
    if channel == "rotation":
        return [-x, -y, z]
    return [x, y, z]


def build(mesh_path, anim_path, out_path):
    source = json.load(open(mesh_path, encoding="utf-8"))
    animations = json.load(open(anim_path, encoding="utf-8"))["animations"]
    bones = []
    for name, bone in source["bones"].items():
        elements = []
        for mesh in bone.get("meshes", []):
            quads = []
            for quad in mesh.get("quads", []):
                png = quad["png"]
                size = TEXTURE_SIZES.get(png, [256, 128])
                quads.append({"p": quad["points"], "u": quad["uv"], "t": png, "s": size})
            elements.append({"r": [0, 0, 0], "o": [0, 0, 0], "q": quads})
        bones.append({
            "name": name,
            "parent": bone.get("parent"),
            "pivot": bone.get("pivot", [0, 0, 0]),
            "r": bone.get("rotation", [0, 0, 0]),
            "elements": elements,
        })

    clips = {}
    for clip, data in animations.items():
        tracks = {}
        for bone, channels in data["bones"].items():
            entry = {}
            for channel, key in (("rotation", "r"), ("position", "p"), ("scale", "s")):
                if channel not in channels:
                    continue
                value = channels[channel]
                if isinstance(value, dict):
                    keys = []
                    for t, v in sorted(value.items(), key=lambda kv: float(kv[0])):
                        vec = fix_vector(channel, v if isinstance(v, list) else [v, v, v])
                        keys.append([round(float(t) * 20, 2)] + vec)
                    entry[key] = keys
                elif isinstance(value, (int, float)):
                    vec = fix_vector(channel, [value, value, value])
                    entry[key] = [[0] + vec]
                elif isinstance(value, list):
                    vec = fix_vector(channel, value)
                    entry[key] = [[0] + vec]
            tracks[bone] = entry
        clips[clip] = tracks

    json.dump({"units": 16, "bones": bones, "clips": clips}, open(out_path, "w", encoding="utf-8"),
              ensure_ascii=False, separators=(",", ":"))
    quads = sum(len(e["q"]) for b in bones for e in b["elements"])
    print(f"{out_path}: bones={len(bones)} quads={quads} clips={len(clips)} size={os.path.getsize(out_path)//1024}KB")


if __name__ == "__main__":
    if len(sys.argv) < 4:
        print(__doc__)
        sys.exit(1)
    build(sys.argv[1], sys.argv[2], sys.argv[3])
