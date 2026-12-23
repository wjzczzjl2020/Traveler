#!/usr/bin/env python3
"""把 Blockbench 导出的 *fx.asset.json + *fx.animation.json 转成运行时网格。

用法：
    python tools/fx_mesh_convert.py <asset.json> <animation.json> <out.mesh.json> [clip ...]

输出结构：
    {"units":16,
     "bones":[{"name","parent","pivot","elements":[{"r","o","q":[{"p","u","t","s"}]}]}],
     "clips":{clip:{bone:{"r":[[tick,x,y,z]...],"p":...,"s":...}}}}

运行时由 TravelerFxMesh 读取：按骨骼层级与动画轨道变换顶点，每面使用自己的贴图。
"""
import json
import os
import sys


def build(asset_path, anim_path, out_path, wanted):
    asset = json.load(open(asset_path, encoding="utf-8"))
    animations = json.load(open(anim_path, encoding="utf-8"))["animations"]
    groups = {g["uuid"]: g for g in asset["groups"]}
    elements = {e["uuid"]: e for e in asset["elements"]}
    resources = asset.get("resources") or asset.get("textures")
    textures = {r.get("id", i): (r["name"], r.get("bitmap") or r.get("uv")) for i, r in enumerate(resources)}

    parent = {}
    by_group = {}

    def walk(node, pid=None):
        if isinstance(node, str):
            parent[node] = pid
            return
        uid = node.get("uuid")
        parent[uid] = pid
        for child in node.get("children", []):
            walk(child, uid)

    for node in asset["outliner"]:
        walk(node)
    for uid, element in elements.items():
        by_group.setdefault(parent.get(uid), []).append(uid)

    bones = []
    for uid, group in groups.items():
        converted = []
        for element_id in by_group.get(uid, []):
            element = elements[element_id]
            quads = []
            for face in element["faces"].values():
                indices = face["vertices"]
                uv = face["uv"]
                texture, size = textures[face.get("texture")]
                quads.append({
                    "p": [element["vertices"][v] for v in indices],
                    "u": [uv[v] for v in indices],
                    "t": texture,
                    "s": size,
                })
            converted.append({"r": element.get("rotation", [0, 0, 0]),
                              "o": element.get("origin", [0, 0, 0]), "q": quads})
        group_parent = parent.get(uid)
        bones.append({
            "name": group["name"],
            "parent": groups[group_parent]["name"] if group_parent in groups else None,
            "pivot": group.get("origin", [0, 0, 0]),
            "r": group.get("rotation", [0, 0, 0]),
            "elements": converted,
        })

    clips = {}
    for name in wanted:
        tracks = {}
        for bone, data in animations[name]["bones"].items():
            entry = {}
            for channel, key in (("rotation", "r"), ("position", "p"), ("scale", "s")):
                if channel not in data:
                    continue
                value = data[channel]
                if isinstance(value, dict):
                    entry[key] = [[round(float(t) * 20, 2)] + list(v)
                                  for t, v in sorted(value.items(), key=lambda kv: float(kv[0]))]
                elif isinstance(value, (int, float)):
                    # Blockbench 允许把整条通道写成标量（目前导出里都是 scale 的简写）：
                    # 等价于 0 时刻的恒定值，scale/position 三个轴相同，rotation 只取 Z。
                    vec = [0, 0, float(value)] if channel == "rotation" else [float(value)] * 3
                    entry[key] = [[0] + vec]
                elif isinstance(value, list):
                    vec = [float(x) for x in (value + [0, 0, 0])[:3]]
                    entry[key] = [[0] + vec]
            tracks[bone] = entry
        clips[name] = tracks

    json.dump({"units": 16, "bones": bones, "clips": clips}, open(out_path, "w", encoding="utf-8"),
              ensure_ascii=False, separators=(",", ":"))
    quads = sum(len(e["q"]) for b in bones for e in b["elements"])
    print(f"{out_path}: bones={len(bones)} quads={quads} clips={len(clips)} size={os.path.getsize(out_path)//1024}KB")


if __name__ == "__main__":
    if len(sys.argv) < 4:
        print(__doc__)
        sys.exit(1)
    build(sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4:])
