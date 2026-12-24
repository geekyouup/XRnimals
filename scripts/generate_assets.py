#!/usr/bin/env python3
"""
AuraWild XR Asset Generator
Downloads Khronos glTF 2.0 Fox & Duck models, procedurally generates 4 multi-node
animated PBR .glb animals (Elephant, Parrot, Turtle, Bunny) + 3D Surface Reticle,
and synthesizes 7 16-bit mono PCM .wav spatial sound effects.
"""

import json
import math
import os
import struct
import sys
import urllib.request
import wave
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
MODELS_DIR = ROOT_DIR / "app" / "src" / "main" / "assets" / "models"
SOUNDS_DIR = ROOT_DIR / "app" / "src" / "main" / "assets" / "sounds"

KHRONOS_MODELS = {
    "fox.glb": "https://raw.githubusercontent.com/KhronosGroup/glTF-Sample-Assets/main/Models/Fox/glTF-Binary/Fox.glb",
    "duck.glb": "https://raw.githubusercontent.com/KhronosGroup/glTF-Sample-Assets/main/Models/Duck/glTF-Binary/Duck.glb",
}


# ---------------------------------------------------------------------------
# Quaternion & Vector math utilities (glTF uses [x, y, z, w], Y-up right-handed)
# ---------------------------------------------------------------------------
def quat_from_euler(rx_deg: float, ry_deg: float, rz_deg: float):
    rx = math.radians(rx_deg) * 0.5
    ry = math.radians(ry_deg) * 0.5
    rz = math.radians(rz_deg) * 0.5
    cx, sx = math.cos(rx), math.sin(rx)
    cy, sy = math.cos(ry), math.sin(ry)
    cz, sz = math.cos(rz), math.sin(rz)
    # ZYX intrinsic / XYZ extrinsic -> qy * qx * qz or qx * qy * qz
    # Compute q_y * q_x * q_z for predictable yaw-pitch-roll
    w = cy * cx * cz + sy * sx * sz
    x = cy * sx * cz + sy * cx * sz
    y = sy * cx * cz - cy * sx * sz
    z = cy * cx * sz - sy * sx * cz
    n = math.sqrt(x * x + y * y + z * z + w * w)
    return [x / n, y / n, z / n, w / n]


def v_norm(x, y, z):
    n = math.sqrt(x * x + y * y + z * z)
    if n < 1e-8:
        return (0.0, 1.0, 0.0)
    return (x / n, y / n, z / n)


# ---------------------------------------------------------------------------
# Procedural Mesh Primitives
# ---------------------------------------------------------------------------
class MeshPart:
    def __init__(self, material_idx: int):
        self.material_idx = material_idx
        self.positions = []
        self.normals = []
        self.indices = []

    def add_transformed_grid(self, ring_verts, closed_caps=True):
        """ring_verts is a list of rings; each ring is list of ((px,py,pz),(nx,ny,nz))."""
        rings = len(ring_verts)
        cols = len(ring_verts[0])
        base = len(self.positions)
        for r in range(rings):
            for c in range(cols):
                p, n = ring_verts[r][c]
                self.positions.append(p)
                self.normals.append(v_norm(*n))
        for r in range(rings - 1):
            for c in range(cols):
                c_next = (c + 1) % cols
                i0 = base + r * cols + c
                i1 = base + r * cols + c_next
                i2 = base + (r + 1) * cols + c
                i3 = base + (r + 1) * cols + c_next
                self.indices.extend([i0, i2, i1])
                self.indices.extend([i1, i2, i3])


def build_ellipsoid(
    mat_idx: int,
    rx: float,
    ry: float,
    rz: float,
    cx: float = 0.0,
    cy: float = 0.0,
    cz: float = 0.0,
    stacks: int = 12,
    slices: int = 16,
) -> MeshPart:
    part = MeshPart(mat_idx)
    base = 0
    for i in range(stacks + 1):
        phi = math.pi * i / stacks
        sp, cp = math.sin(phi), math.cos(phi)
        for j in range(slices + 1):
            theta = 2.0 * math.pi * j / slices
            st, ct = math.sin(theta), math.cos(theta)
            lx = sp * ct
            ly = cp
            lz = sp * st
            px = cx + rx * lx
            py = cy + ry * ly
            pz = cz + rz * lz
            nx, ny, nz = v_norm(lx / max(rx, 1e-4), ly / max(ry, 1e-4), lz / max(rz, 1e-4))
            part.positions.append((px, py, pz))
            part.normals.append((nx, ny, nz))
    stride = slices + 1
    for i in range(stacks):
        for j in range(slices):
            i0 = base + i * stride + j
            i1 = i0 + 1
            i2 = i0 + stride
            i3 = i2 + 1
            if i != 0:
                part.indices.extend([i0, i1, i2])
            if i != stacks - 1:
                part.indices.extend([i1, i3, i2])
    return part


def build_oriented_ellipsoid(
    mat_idx: int,
    center: tuple[float, float, float],
    axis_u: tuple[float, float, float],
    axis_v: tuple[float, float, float],
    axis_n: tuple[float, float, float],
    ru: float,
    rv: float,
    rn: float,
    stacks: int = 10,
    slices: int = 16,
) -> MeshPart:
    """Builds an ellipsoid aligned to a right-handed orthonormal frame (axis_u x axis_v = +axis_n)."""
    part = MeshPart(mat_idx)
    cx, cy, cz = center
    ux, uy, uz = axis_u
    vx, vy, vz = axis_v
    nx0, ny0, nz0 = axis_n
    base = 0
    for i in range(stacks + 1):
        phi = math.pi * i / stacks
        sp, cp = math.sin(phi), math.cos(phi)
        for j in range(slices + 1):
            theta = 2.0 * math.pi * j / slices
            st, ct = math.sin(theta), math.cos(theta)
            lu = sp * ct
            lv = cp
            ln = sp * st
            su, sv, sn = ru * lu, rv * lv, rn * ln
            px = cx + su * ux + sv * vx + sn * nx0
            py = cy + su * uy + sv * vy + sn * ny0
            pz = cz + su * uz + sv * vz + sn * nz0
            nu, nv, nn = lu / max(ru, 1e-4), lv / max(rv, 1e-4), ln / max(rn, 1e-4)
            nx, ny, nz = v_norm(
                nu * ux + nv * vx + nn * nx0,
                nu * uy + nv * vy + nn * ny0,
                nu * uz + nv * vz + nn * nz0,
            )
            part.positions.append((px, py, pz))
            part.normals.append((nx, ny, nz))
    stride = slices + 1
    for i in range(stacks):
        for j in range(slices):
            i0 = base + i * stride + j
            i1 = i0 + 1
            i2 = i0 + stride
            i3 = i2 + 1
            if i != 0:
                part.indices.extend([i0, i1, i2])
            if i != stacks - 1:
                part.indices.extend([i1, i3, i2])
    return part


def build_tapered_limb(
    mat_idx: int,
    p0,
    p1,
    r0: float,
    r1: float,
    slices: int = 12,
    cap_end: bool = True,
) -> MeshPart:
    """Builds a smooth tapered cylinder/capsule segment from p0 to p1."""
    part = MeshPart(mat_idx)
    dx, dy, dz = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
    length = math.sqrt(dx * dx + dy * dy + dz * dz)
    if length < 1e-6:
        return part
    ax, ay, az = dx / length, dy / length, dz / length
    up = (0.0, 1.0, 0.0) if abs(ay) < 0.9 else (1.0, 0.0, 0.0)
    # t = cross(up, axis)
    tx = up[1] * az - up[2] * ay
    ty = up[2] * ax - up[0] * az
    tz = up[0] * ay - up[1] * ax
    tx, ty, tz = v_norm(tx, ty, tz)
    # b = cross(axis, t)
    bx = ay * tz - az * ty
    by = az * tx - ax * tz
    bz = ax * ty - ay * tx

    steps = 5
    rings = []
    for s in range(steps + 1):
        t = s / steps
        px_c = p0[0] + dx * t
        py_c = p0[1] + dy * t
        pz_c = p0[2] + dz * t
        rad = r0 * (1.0 - t) + r1 * t
        ring = []
        for j in range(slices):
            ang = 2.0 * math.pi * j / slices
            ca, sa = math.cos(ang), math.sin(ang)
            nx = tx * ca + bx * sa
            ny = ty * ca + by * sa
            nz = tz * ca + bz * sa
            ring.append(((px_c + rad * nx, py_c + rad * ny, pz_c + rad * nz), (nx, ny, nz)))
        rings.append(ring)
    part.add_transformed_grid(rings)

    if cap_end:
        # Cap p0
        c0_idx = len(part.positions)
        part.positions.append(p0)
        part.normals.append((-ax, -ay, -az))
        ring0_base = len(part.positions)
        for j in range(slices):
            ang = 2.0 * math.pi * j / slices
            ca, sa = math.cos(ang), math.sin(ang)
            nx = tx * ca + bx * sa
            ny = ty * ca + by * sa
            nz = tz * ca + bz * sa
            part.positions.append((p0[0] + r0 * nx, p0[1] + r0 * ny, p0[2] + r0 * nz))
            part.normals.append((-ax, -ay, -az))
        for j in range(slices):
            part.indices.extend([c0_idx, ring0_base + j, ring0_base + (j + 1) % slices])

        # Cap p1
        c1_idx = len(part.positions)
        part.positions.append(p1)
        part.normals.append((ax, ay, az))
        ring1_base = len(part.positions)
        for j in range(slices):
            ang = 2.0 * math.pi * j / slices
            ca, sa = math.cos(ang), math.sin(ang)
            nx = tx * ca + bx * sa
            ny = ty * ca + by * sa
            nz = tz * ca + bz * sa
            part.positions.append((p1[0] + r1 * nx, p1[1] + r1 * ny, p1[2] + r1 * nz))
            part.normals.append((ax, ay, az))
        for j in range(slices):
            part.indices.extend([c1_idx, ring1_base + (j + 1) % slices, ring1_base + j])

    return part


def build_flat_ring(
    mat_idx: int,
    inner_r: float,
    outer_r: float,
    y_bottom: float,
    y_top: float,
    segments: int = 48,
    arc_start_deg: float = 0.0,
    arc_end_deg: float = 360.0,
) -> MeshPart:
    part = MeshPart(mat_idx)
    is_full = abs((arc_end_deg - arc_start_deg) - 360.0) < 1e-3
    count = segments if is_full else segments + 1
    # Top face + Bottom face + Inner wall + Outer wall
    # Top face
    top_base = len(part.positions)
    for i in range(count):
        ang = math.radians(arc_start_deg + (arc_end_deg - arc_start_deg) * (i / segments))
        ca, sa = math.cos(ang), math.sin(ang)
        part.positions.append((inner_r * ca, y_top, inner_r * sa))
        part.normals.append((0.0, 1.0, 0.0))
        part.positions.append((outer_r * ca, y_top, outer_r * sa))
        part.normals.append((0.0, 1.0, 0.0))
    for i in range(segments):
        i0 = top_base + i * 2
        i1 = top_base + ((i + 1) % count) * 2
        part.indices.extend([i0, i1 + 1, i0 + 1])
        part.indices.extend([i0, i1, i1 + 1])
    # Bottom face
    bot_base = len(part.positions)
    for i in range(count):
        ang = math.radians(arc_start_deg + (arc_end_deg - arc_start_deg) * (i / segments))
        ca, sa = math.cos(ang), math.sin(ang)
        part.positions.append((inner_r * ca, y_bottom, inner_r * sa))
        part.normals.append((0.0, -1.0, 0.0))
        part.positions.append((outer_r * ca, y_bottom, outer_r * sa))
        part.normals.append((0.0, -1.0, 0.0))
    for i in range(segments):
        i0 = bot_base + i * 2
        i1 = bot_base + ((i + 1) % count) * 2
        part.indices.extend([i0, i0 + 1, i1 + 1])
        part.indices.extend([i0, i1 + 1, i1])
    return part


def build_lathe_profile(
    mat_idx: int,
    profile_ry: list[tuple[float, float]],
    cx: float = 0.0,
    cz: float = 0.0,
    slices: int = 28,
    cap_bottom: bool = True,
    cap_top: bool = True,
) -> MeshPart:
    """Revolves a bottom-to-top (radius, y) profile around the Y axis with smooth outward normals."""
    part = MeshPart(mat_idx)
    if len(profile_ry) < 2:
        return part

    rings = []
    n_pts = len(profile_ry)
    for i, (r, y) in enumerate(profile_ry):
        prev_r, prev_y = profile_ry[max(0, i - 1)]
        next_r, next_y = profile_ry[min(n_pts - 1, i + 1)]
        dr = next_r - prev_r
        dy = next_y - prev_y
        nr, ny = dy, -dr
        nlen = math.sqrt(nr * nr + ny * ny)
        if nlen < 1e-8:
            nr, ny = 1.0, 0.0
        else:
            nr /= nlen
            ny /= nlen

        ring = []
        for j in range(slices):
            ang = 2.0 * math.pi * j / slices
            ca, sa = math.cos(ang), math.sin(ang)
            pos = (cx + r * ca, y, cz + r * sa)
            norm = (nr * ca, ny, nr * sa)
            ring.append((pos, norm))
        rings.append(ring)

    part.add_transformed_grid(rings, closed_caps=False)

    if cap_bottom and profile_ry[0][0] > 1e-5:
        r0, y0 = profile_ry[0]
        c_idx = len(part.positions)
        part.positions.append((cx, y0, cz))
        part.normals.append((0.0, -1.0, 0.0))
        ring_base = len(part.positions)
        for j in range(slices):
            ang = 2.0 * math.pi * j / slices
            part.positions.append((cx + r0 * math.cos(ang), y0, cz + r0 * math.sin(ang)))
            part.normals.append((0.0, -1.0, 0.0))
        for j in range(slices):
            part.indices.extend([c_idx, ring_base + j, ring_base + (j + 1) % slices])

    if cap_top and profile_ry[-1][0] > 1e-5:
        rt, yt = profile_ry[-1]
        c_idx = len(part.positions)
        part.positions.append((cx, yt, cz))
        part.normals.append((0.0, 1.0, 0.0))
        ring_base = len(part.positions)
        for j in range(slices):
            ang = 2.0 * math.pi * j / slices
            part.positions.append((cx + rt * math.cos(ang), yt, cz + rt * math.sin(ang)))
            part.normals.append((0.0, 1.0, 0.0))
        for j in range(slices):
            part.indices.extend([c_idx, ring_base + (j + 1) % slices, ring_base + j])

    return part


def build_capsule_y(
    mat_idx: int,
    cx: float,
    y_bottom: float,
    y_top: float,
    cz: float,
    radius: float,
    hemi_steps: int = 6,
    slices: int = 18,
) -> MeshPart:
    """Builds a smooth vertical pill capsule spanning [y_bottom, y_top]."""
    yc_bot = y_bottom + radius
    yc_top = y_top - radius
    if yc_top < yc_bot:
        mid = 0.5 * (y_bottom + y_top)
        yc_bot = mid
        yc_top = mid
    profile: list[tuple[float, float]] = []
    for s in range(hemi_steps + 1):
        ang = -0.5 * math.pi + (0.5 * math.pi) * (s / hemi_steps)
        r = max(0.0005, radius * math.cos(ang))
        y = yc_bot + radius * math.sin(ang)
        profile.append((r, y))
    for s in range(hemi_steps + 1):
        ang = (0.5 * math.pi) * (s / hemi_steps)
        r = max(0.0005, radius * math.cos(ang))
        y = yc_top + radius * math.sin(ang)
        if not profile or abs(y - profile[-1][1]) > 1e-6 or abs(r - profile[-1][0]) > 1e-6:
            profile.append((r, y))
    return build_lathe_profile(
        mat_idx=mat_idx,
        profile_ry=profile,
        cx=cx,
        cz=cz,
        slices=slices,
        cap_bottom=False,
        cap_top=False,
    )


def combine_parts(parts: list[MeshPart]) -> list[MeshPart]:
    """Merges parts sharing the same material_idx so each mesh has compact primitives."""
    by_mat: dict[int, MeshPart] = {}
    for p in parts:
        if not p.positions or not p.indices:
            continue
        dst = by_mat.get(p.material_idx)
        if dst is None:
            dst = MeshPart(p.material_idx)
            by_mat[p.material_idx] = dst
        offset = len(dst.positions)
        dst.positions.extend(p.positions)
        dst.normals.extend(p.normals)
        dst.indices.extend(idx + offset for idx in p.indices)
    return list(by_mat.values())


# ---------------------------------------------------------------------------
# glTF 2.0 GLB Builder
# ---------------------------------------------------------------------------
class GlbBuilder:
    def __init__(self):
        self.materials = []
        self.meshes = []
        self.nodes = []
        self.animations = []
        self.accessors = []
        self.buffer_views = []
        self.bin = bytearray()

    def add_material(
        self,
        name: str,
        base_color: list[float],
        metallic: float = 0.05,
        roughness: float = 0.65,
        emissive: list[float] | None = None,
        double_sided: bool = False,
    ) -> int:
        mat = {
            "name": name,
            "pbrMetallicRoughness": {
                "baseColorFactor": base_color,
                "metallicFactor": metallic,
                "roughnessFactor": roughness,
            },
        }
        if emissive is not None:
            mat["emissiveFactor"] = emissive
        if double_sided:
            mat["doubleSided"] = True
        idx = len(self.materials)
        self.materials.append(mat)
        return idx

    def _append_bytes(self, raw: bytes, target: int | None = None) -> tuple[int, int]:
        while len(self.bin) % 4 != 0:
            self.bin.append(0)
        offset = len(self.bin)
        self.bin.extend(raw)
        bv = {"buffer": 0, "byteOffset": offset, "byteLength": len(raw)}
        if target is not None:
            bv["target"] = target
        bv_idx = len(self.buffer_views)
        self.buffer_views.append(bv)
        return bv_idx, len(raw)

    def _add_vec3_accessor(self, vectors, target: int | None = 34962, with_minmax: bool = True) -> int:
        raw = b"".join(struct.pack("<3f", *v) for v in vectors)
        bv_idx, _ = self._append_bytes(raw, target=target)
        acc = {
            "bufferView": bv_idx,
            "componentType": 5126,  # FLOAT
            "count": len(vectors),
            "type": "VEC3",
        }
        if with_minmax and vectors:
            xs = [v[0] for v in vectors]
            ys = [v[1] for v in vectors]
            zs = [v[2] for v in vectors]
            acc["min"] = [min(xs), min(ys), min(zs)]
            acc["max"] = [max(xs), max(ys), max(zs)]
        idx = len(self.accessors)
        self.accessors.append(acc)
        return idx

    def _add_vec4_accessor(self, vectors) -> int:
        raw = b"".join(struct.pack("<4f", *v) for v in vectors)
        bv_idx, _ = self._append_bytes(raw, target=None)
        acc = {
            "bufferView": bv_idx,
            "componentType": 5126,
            "count": len(vectors),
            "type": "VEC4",
        }
        idx = len(self.accessors)
        self.accessors.append(acc)
        return idx

    def _add_scalar_float_accessor(self, values, with_minmax: bool = True) -> int:
        raw = b"".join(struct.pack("<f", v) for v in values)
        bv_idx, _ = self._append_bytes(raw, target=None)
        acc = {
            "bufferView": bv_idx,
            "componentType": 5126,
            "count": len(values),
            "type": "SCALAR",
        }
        if with_minmax and values:
            acc["min"] = [min(values)]
            acc["max"] = [max(values)]
        idx = len(self.accessors)
        self.accessors.append(acc)
        return idx

    def _add_indices_accessor(self, indices) -> int:
        raw = b"".join(struct.pack("<H", i) for i in indices)
        bv_idx, _ = self._append_bytes(raw, target=34963)
        acc = {
            "bufferView": bv_idx,
            "componentType": 5123,  # UNSIGNED_SHORT
            "count": len(indices),
            "type": "SCALAR",
        }
        idx = len(self.accessors)
        self.accessors.append(acc)
        return idx

    def add_mesh(self, name: str, parts: list[MeshPart]) -> int:
        merged = combine_parts(parts)
        primitives = []
        for part in merged:
            pos_acc = self._add_vec3_accessor(part.positions, target=34962, with_minmax=True)
            norm_acc = self._add_vec3_accessor(part.normals, target=34962, with_minmax=False)
            idx_acc = self._add_indices_accessor(part.indices)
            primitives.append(
                {
                    "attributes": {"POSITION": pos_acc, "NORMAL": norm_acc},
                    "indices": idx_acc,
                    "material": part.material_idx,
                }
            )
        idx = len(self.meshes)
        self.meshes.append({"name": name, "primitives": primitives})
        return idx

    def add_node(
        self,
        name: str,
        mesh_idx: int | None = None,
        translation: list[float] | None = None,
        rotation: list[float] | None = None,
        scale: list[float] | None = None,
        children: list[int] | None = None,
    ) -> int:
        node: dict = {"name": name}
        if mesh_idx is not None:
            node["mesh"] = mesh_idx
        if translation is not None:
            node["translation"] = translation
        if rotation is not None:
            node["rotation"] = rotation
        if scale is not None:
            node["scale"] = scale
        if children:
            node["children"] = children
        idx = len(self.nodes)
        self.nodes.append(node)
        return idx

    def add_child(self, parent_idx: int, child_idx: int):
        self.nodes[parent_idx].setdefault("children", []).append(child_idx)

    def add_animation(self, name: str, tracks: list[tuple[int, str, list[float], list]]):
        """
        tracks: list of (node_idx, path ['rotation'|'translation'|'scale'], times, values)
        """
        samplers = []
        channels = []
        for node_idx, path, times, values in tracks:
            in_acc = self._add_scalar_float_accessor(times, with_minmax=True)
            if path == "rotation":
                out_acc = self._add_vec4_accessor(values)
            else:
                out_acc = self._add_vec3_accessor(values, target=None, with_minmax=False)
            sampler_idx = len(samplers)
            samplers.append({"input": in_acc, "interpolation": "LINEAR", "output": out_acc})
            channels.append({"sampler": sampler_idx, "target": {"node": node_idx, "path": path}})
        self.animations.append({"name": name, "samplers": samplers, "channels": channels})

    def write_glb(self, path: Path, root_node_idx: int = 0):
        while len(self.bin) % 4 != 0:
            self.bin.append(0)
        gltf = {
            "asset": {"version": "2.0", "generator": "AuraWildXR Procedural Studio"},
            "scene": 0,
            "scenes": [{"nodes": [root_node_idx]}],
            "nodes": self.nodes,
            "meshes": self.meshes,
            "materials": self.materials,
            "accessors": self.accessors,
            "bufferViews": self.buffer_views,
            "buffers": [{"byteLength": len(self.bin)}],
        }
        if self.animations:
            gltf["animations"] = self.animations

        json_bytes = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
        while len(json_bytes) % 4 != 0:
            json_bytes += b" "

        total_len = 12 + 8 + len(json_bytes) + 8 + len(self.bin)
        header = struct.pack("<III", 0x46546C67, 2, total_len)
        json_chunk = struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes
        bin_chunk = struct.pack("<II", len(self.bin), 0x004E4942) + bytes(self.bin)

        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(header + json_chunk + bin_chunk)


# ---------------------------------------------------------------------------
# Sculpted Animal Builders (Real-World Meter Units, resting at Y = 0)
# ---------------------------------------------------------------------------
def inject_fox_eyes(glb_path: Path):
    """Idempotently injects symmetric 3D multi-material eyes skinned to head joint 6 (b_Head_05)."""
    data = glb_path.read_bytes()
    magic, version, length = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67 and version == 2 and length == len(data), f"Invalid GLB header in {glb_path}"
    jlen, jtype = struct.unpack_from("<II", data, 12)
    assert jtype == 0x4E4F534A
    gltf = json.loads(data[20:20 + jlen].decode("utf-8"))
    blen, btype = struct.unpack_from("<II", data, 20 + jlen)
    assert btype == 0x004E4942
    bin_data = data[28 + jlen:28 + jlen + blen]

    # Idempotently strip any previously injected eye data back to base Khronos Fox counts
    has_existing_eyes = (
        len(gltf.get("meshes", [])) > 1
        or any(n.get("name") == "fox_eyes" for n in gltf.get("nodes", []))
    )
    if has_existing_eyes:
        gltf["nodes"] = gltf["nodes"][:26]
        gltf["meshes"] = gltf["meshes"][:1]
        gltf["materials"] = gltf["materials"][:1]
        gltf["accessors"] = gltf["accessors"][:71]
        gltf["bufferViews"] = gltf["bufferViews"][:8]
        gltf["scenes"][0]["nodes"] = [0, 1]
        bin_buf = bytearray(bin_data[:146668])
    else:
        bin_buf = bytearray(bin_data)

    # Add 3 PBR materials for expressive multi-layered fox eyes
    mat_sclera = len(gltf["materials"])
    gltf["materials"].append({
        "name": "FoxEyeSclera",
        "pbrMetallicRoughness": {
            "baseColorFactor": [0.97, 0.95, 0.91, 1.0],
            "metallicFactor": 0.02,
            "roughnessFactor": 0.42,
        },
    })
    mat_pupil = len(gltf["materials"])
    gltf["materials"].append({
        "name": "FoxEyePupil",
        "pbrMetallicRoughness": {
            "baseColorFactor": [0.04, 0.05, 0.07, 1.0],
            "metallicFactor": 0.18,
            "roughnessFactor": 0.12,
        },
    })
    mat_catchlight = len(gltf["materials"])
    gltf["materials"].append({
        "name": "FoxEyeCatchlight",
        "pbrMetallicRoughness": {
            "baseColorFactor": [0.99, 0.99, 1.0, 1.0],
            "metallicFactor": 0.0,
            "roughnessFactor": 0.08,
        },
        "emissiveFactor": [0.22, 0.22, 0.24],
    })

    # Build symmetric left (+X) and right (-X) eyes seated on the forward eye-socket triangles
    eye_parts: list[MeshPart] = []
    for side in (1.0, -1.0):
        v1 = (side * 5.35, 57.74, 58.44)
        v2 = (side * 9.53, 66.22, 48.92)
        v3 = (side * 2.45, 62.24, 57.67)
        cx = 0.35 * v1[0] + 0.25 * v2[0] + 0.40 * v3[0]
        cy = 0.35 * v1[1] + 0.25 * v2[1] + 0.40 * v3[1]
        cz = 0.35 * v1[2] + 0.25 * v2[2] + 0.40 * v3[2]

        n_axis = v_norm(side * 0.54, 0.34, 0.77)
        # U = cross((0, 1, 0), N) = (N_z, 0, -N_x); V = cross(N, U) => U x V == +N
        u_axis = v_norm(n_axis[2], 0.0, -n_axis[0])
        v_axis = v_norm(
            n_axis[1] * u_axis[2] - n_axis[2] * u_axis[1],
            n_axis[2] * u_axis[0] - n_axis[0] * u_axis[2],
            n_axis[0] * u_axis[1] - n_axis[1] * u_axis[0],
        )
        u_to_nose = -1.0 if (u_axis[0] * side) > 0.0 else 1.0

        def offset_pt(du: float, dv: float, dn: float) -> tuple[float, float, float]:
            return (
                cx + du * u_axis[0] + dv * v_axis[0] + dn * n_axis[0],
                cy + du * u_axis[1] + dv * v_axis[1] + dn * n_axis[1],
                cz + du * u_axis[2] + dv * v_axis[2] + dn * n_axis[2],
            )

        eye_parts.append(
            build_oriented_ellipsoid(
                mat_sclera, offset_pt(0.0, 0.0, 0.04), u_axis, v_axis, n_axis, 1.56, 1.18, 0.66
            )
        )
        eye_parts.append(
            build_oriented_ellipsoid(
                mat_pupil,
                offset_pt(0.14 * u_to_nose, 0.04, 0.22),
                u_axis,
                v_axis,
                n_axis,
                1.22,
                1.04,
                0.74,
            )
        )
        eye_parts.append(
            build_oriented_ellipsoid(
                mat_catchlight,
                offset_pt(0.42 * u_to_nose, 0.32, 0.84),
                u_axis,
                v_axis,
                n_axis,
                0.34,
                0.34,
                0.28,
            )
        )

    def append_bv(raw: bytes, target: int | None) -> int:
        while len(bin_buf) % 4 != 0:
            bin_buf.append(0)
        off = len(bin_buf)
        bin_buf.extend(raw)
        bv = {"buffer": 0, "byteOffset": off, "byteLength": len(raw)}
        if target is not None:
            bv["target"] = target
        idx = len(gltf["bufferViews"])
        gltf["bufferViews"].append(bv)
        return idx

    merged = combine_parts(eye_parts)
    primitives = []
    for part in merged:
        vcount = len(part.positions)
        assert vcount < 65535, f"Fox eye primitive vertex count too large: {vcount}"

        pos_bv = append_bv(b"".join(struct.pack("<3f", *v) for v in part.positions), 34962)
        xs = [v[0] for v in part.positions]
        ys = [v[1] for v in part.positions]
        zs = [v[2] for v in part.positions]
        pos_acc = len(gltf["accessors"])
        gltf["accessors"].append({
            "bufferView": pos_bv,
            "componentType": 5126,
            "count": vcount,
            "type": "VEC3",
            "min": [min(xs), min(ys), min(zs)],
            "max": [max(xs), max(ys), max(zs)],
        })

        norm_bv = append_bv(b"".join(struct.pack("<3f", *v) for v in part.normals), 34962)
        norm_acc = len(gltf["accessors"])
        gltf["accessors"].append({
            "bufferView": norm_bv,
            "componentType": 5126,
            "count": vcount,
            "type": "VEC3",
        })

        # Bind 100% to joint 6 (Node 8, b_Head_05), whose W * IBM is identity
        joints_bv = append_bv(struct.pack("<4H", 6, 0, 0, 0) * vcount, 34962)
        joints_acc = len(gltf["accessors"])
        gltf["accessors"].append({
            "bufferView": joints_bv,
            "componentType": 5123,
            "count": vcount,
            "type": "VEC4",
        })

        weights_bv = append_bv(struct.pack("<4f", 1.0, 0.0, 0.0, 0.0) * vcount, 34962)
        weights_acc = len(gltf["accessors"])
        gltf["accessors"].append({
            "bufferView": weights_bv,
            "componentType": 5126,
            "count": vcount,
            "type": "VEC4",
        })

        idx_bv = append_bv(b"".join(struct.pack("<H", i) for i in part.indices), 34963)
        idx_acc = len(gltf["accessors"])
        gltf["accessors"].append({
            "bufferView": idx_bv,
            "componentType": 5123,
            "count": len(part.indices),
            "type": "SCALAR",
        })

        primitives.append({
            "attributes": {
                "POSITION": pos_acc,
                "NORMAL": norm_acc,
                "JOINTS_0": joints_acc,
                "WEIGHTS_0": weights_acc,
            },
            "indices": idx_acc,
            "material": part.material_idx,
        })

    eye_mesh_idx = len(gltf["meshes"])
    gltf["meshes"].append({"name": "FoxEyesMesh", "primitives": primitives})
    eye_node_idx = len(gltf["nodes"])
    gltf["nodes"].append({"name": "fox_eyes", "mesh": eye_mesh_idx, "skin": 0})
    gltf["scenes"][0]["nodes"] = [0, 1, eye_node_idx]

    while len(bin_buf) % 4 != 0:
        bin_buf.append(0)
    gltf["buffers"][0]["byteLength"] = len(bin_buf)

    json_bytes = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4 != 0:
        json_bytes += b" "

    total_len = 12 + 8 + len(json_bytes) + 8 + len(bin_buf)
    header = struct.pack("<III", 0x46546C67, 2, total_len)
    json_chunk = struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes
    bin_chunk = struct.pack("<II", len(bin_buf), 0x004E4942) + bytes(bin_buf)
    glb_path.write_bytes(header + json_chunk + bin_chunk)


def build_elephant_glb(out_path: Path):
    b = GlbBuilder()
    mat_skin = b.add_material("ElephantSkin", [0.46, 0.53, 0.62, 1.0], metallic=0.05, roughness=0.72)
    mat_ear = b.add_material("ElephantInnerEar", [0.64, 0.54, 0.58, 1.0], metallic=0.02, roughness=0.78)
    mat_tusk = b.add_material("ElephantIvory", [0.97, 0.94, 0.84, 1.0], metallic=0.08, roughness=0.35)
    mat_eye = b.add_material("EyeDark", [0.06, 0.07, 0.09, 1.0], metallic=0.2, roughness=0.15)
    mat_nail = b.add_material("Toenail", [0.85, 0.84, 0.78, 1.0], metallic=0.05, roughness=0.55)

    root = b.add_node("ElephantRoot")

    # Cohesive barrel torso, lower belly, chest, hindquarters, neck bridge, and 4 shoulder/hip haunches
    body_mesh = b.add_mesh("BodyMesh", [
        build_ellipsoid(mat_skin, 0.150, 0.142, 0.195, 0.0, 0.252, -0.015, stacks=16, slices=22),
        build_ellipsoid(mat_skin, 0.128, 0.118, 0.112, 0.0, 0.258, 0.108, stacks=14, slices=18),
        build_ellipsoid(mat_skin, 0.132, 0.124, 0.108, 0.0, 0.254, -0.112, stacks=14, slices=18),
        build_ellipsoid(mat_skin, 0.096, 0.092, 0.088, 0.0, 0.306, 0.136),
        build_ellipsoid(mat_skin, 0.095, 0.098, 0.078, -0.056, 0.228, 0.096, stacks=14, slices=18),
        build_ellipsoid(mat_skin, 0.095, 0.098, 0.078, 0.056, 0.228, 0.096, stacks=14, slices=18),
        build_ellipsoid(mat_skin, 0.098, 0.102, 0.082, -0.058, 0.228, -0.112, stacks=14, slices=18),
        build_ellipsoid(mat_skin, 0.098, 0.102, 0.082, 0.058, 0.228, -0.112, stacks=14, slices=18),
    ])
    body_node = b.add_node("Body", mesh_idx=body_mesh)
    b.add_child(root, body_node)

    # 4 smooth revolved columnar elephant legs hinged deep inside the haunches at y=0.215 down to flat soles at Y=0.0
    leg_profile = [
        (0.047, -0.215),  # flat sole resting flush at Y = 0.000
        (0.055, -0.207),  # wide elephant foot pad flare
        (0.054, -0.194),  # upper foot pad
        (0.045, -0.172),  # sturdy ankle / wrist contour
        (0.044, -0.145),  # columnar lower leg
        (0.048, -0.112),  # subtle knee / foreleg contour
        (0.052, -0.072),  # mid upper leg
        (0.057, -0.025),  # broad upper thigh / shoulder exit
        (0.056, 0.005),   # pivot equator (deep inside haunch)
        (0.048, 0.024),   # rounded ball-joint dome (inside haunch)
        (0.032, 0.039),   # upper dome taper
        (0.010, 0.048),   # top ball-joint cap inside torso
    ]
    legs = []
    leg_coords = [
        ("LegFL", -0.070, 0.215, 0.096),
        ("LegFR", 0.070, 0.215, 0.096),
        ("LegBL", -0.072, 0.215, -0.112),
        ("LegBR", 0.072, 0.215, -0.112),
    ]
    for lname, lx, ly, lz in leg_coords:
        leg_parts = [
            build_lathe_profile(mat_skin, leg_profile, slices=20, cap_bottom=True, cap_top=True),
        ]
        for ang_deg in (-24.0, 0.0, 24.0):
            rad = math.radians(ang_deg)
            leg_parts.append(
                build_ellipsoid(
                    mat_nail,
                    0.0105,
                    0.0095,
                    0.0105,
                    0.051 * math.sin(rad),
                    -0.206,
                    0.051 * math.cos(rad),
                    stacks=8,
                    slices=12,
                )
            )
        lmesh = b.add_mesh(lname + "Mesh", leg_parts)
        lnode = b.add_node(lname, mesh_idx=lmesh, translation=[lx, ly, lz])
        b.add_child(body_node, lnode)
        legs.append(lnode)

    # Tail exiting cleanly from fuller hindquarters
    tail_mesh = b.add_mesh("TailMesh", [
        build_tapered_limb(mat_skin, (0, 0, 0), (0, -0.12, -0.04), 0.014, 0.008),
        build_ellipsoid(mat_eye, 0.016, 0.022, 0.014, 0.0, -0.128, -0.044),
    ])
    tail_node = b.add_node("Tail", mesh_idx=tail_mesh, translation=[0.0, 0.27, -0.20])
    b.add_child(body_node, tail_node)

    # Head pivoted at (0, 0.34, 0.16) with sculpted brow-to-snout nasal bridge & tusk cheek sockets
    head_mesh = b.add_mesh("HeadMesh", [
        build_ellipsoid(mat_skin, 0.105, 0.105, 0.105, 0.0, 0.02, 0.02),
        build_ellipsoid(mat_skin, 0.066, 0.068, 0.074, 0.0, 0.006, 0.076, stacks=14, slices=18),
        build_ellipsoid(mat_skin, 0.054, 0.054, 0.058, 0.0, -0.016, 0.092, stacks=12, slices=16),
        build_ellipsoid(mat_skin, 0.028, 0.028, 0.036, -0.038, -0.024, 0.082, stacks=10, slices=14),
        build_ellipsoid(mat_skin, 0.028, 0.028, 0.036, 0.038, -0.024, 0.082, stacks=10, slices=14),
        build_ellipsoid(mat_eye, 0.016, 0.018, 0.014, -0.068, 0.045, 0.088),
        build_ellipsoid(mat_eye, 0.016, 0.018, 0.014, 0.068, 0.045, 0.088),
        build_ellipsoid(mat_tusk, 0.005, 0.005, 0.005, -0.073, 0.050, 0.098, stacks=8, slices=10),
        build_ellipsoid(mat_tusk, 0.005, 0.005, 0.005, 0.073, 0.050, 0.098, stacks=8, slices=10),
        # Ivory tusks
        build_tapered_limb(mat_tusk, (-0.045, -0.035, 0.085), (-0.058, -0.01, 0.19), 0.015, 0.004),
        build_tapered_limb(mat_tusk, (0.045, -0.035, 0.085), (0.058, -0.01, 0.19), 0.015, 0.004),
    ])
    head_node = b.add_node("Head", mesh_idx=head_mesh, translation=[0.0, 0.34, 0.16])
    b.add_child(body_node, head_node)

    # Ears
    ear_l_mesh = b.add_mesh("LeftEarMesh", [
        build_ellipsoid(mat_skin, 0.095, 0.105, 0.020, -0.08, 0.0, -0.01),
        build_ellipsoid(mat_ear, 0.065, 0.075, 0.015, -0.08, -0.005, 0.002),
    ])
    ear_r_mesh = b.add_mesh("RightEarMesh", [
        build_ellipsoid(mat_skin, 0.095, 0.105, 0.020, 0.08, 0.0, -0.01),
        build_ellipsoid(mat_ear, 0.065, 0.075, 0.015, 0.08, -0.005, 0.002),
    ])
    ear_l = b.add_node("LeftEar", mesh_idx=ear_l_mesh, translation=[-0.08, 0.035, 0.01])
    ear_r = b.add_node("RightEar", mesh_idx=ear_r_mesh, translation=[0.08, 0.035, 0.01])
    b.add_child(head_node, ear_l)
    b.add_child(head_node, ear_r)

    # Seamlessly ball-jointed multi-segment articulated trunk
    trunk_base_mesh = b.add_mesh("TrunkBaseMesh", [
        build_ellipsoid(mat_skin, 0.044, 0.044, 0.044, 0.0, 0.0, 0.0, stacks=12, slices=16),
        build_ellipsoid(mat_skin, 0.042, 0.042, 0.042, 0.0, 0.010, -0.012, stacks=10, slices=14),
        build_tapered_limb(mat_skin, (0.0, 0.0, 0.0), (0.0, -0.036, 0.016), 0.043, 0.038, slices=18),
        build_ellipsoid(mat_skin, 0.038, 0.038, 0.038, 0.0, -0.036, 0.016, stacks=10, slices=16),
        build_tapered_limb(mat_skin, (0.0, -0.036, 0.016), (0.0, -0.072, 0.031), 0.038, 0.033, slices=18),
        build_ellipsoid(mat_skin, 0.033, 0.033, 0.033, 0.0, -0.072, 0.031, stacks=10, slices=16),
        build_tapered_limb(mat_skin, (0.0, -0.072, 0.031), (0.0, -0.106, 0.044), 0.033, 0.029, slices=18),
        build_ellipsoid(mat_skin, 0.029, 0.029, 0.029, 0.0, -0.106, 0.044, stacks=12, slices=16),
    ])
    trunk_tip_mesh = b.add_mesh("TrunkTipMesh", [
        build_ellipsoid(mat_skin, 0.029, 0.029, 0.029, 0.0, 0.0, 0.0, stacks=12, slices=16),
        build_tapered_limb(mat_skin, (0.0, 0.0, 0.0), (0.0, -0.046, 0.024), 0.029, 0.023, slices=18),
        build_ellipsoid(mat_skin, 0.023, 0.023, 0.023, 0.0, -0.046, 0.024, stacks=10, slices=16),
        build_tapered_limb(mat_skin, (0.0, -0.046, 0.024), (0.0, -0.086, 0.052), 0.023, 0.018, slices=18),
        build_ellipsoid(mat_skin, 0.021, 0.018, 0.022, 0.0, -0.088, 0.055, stacks=10, slices=16),
        build_ellipsoid(mat_ear, 0.011, 0.007, 0.009, 0.0, -0.091, 0.065, stacks=8, slices=12),
    ])
    trunk_base = b.add_node("TrunkBase", mesh_idx=trunk_base_mesh, translation=[0.0, -0.016, 0.094])
    trunk_tip = b.add_node("TrunkTip", mesh_idx=trunk_tip_mesh, translation=[0.0, -0.106, 0.044])
    b.add_child(head_node, trunk_base)
    b.add_child(trunk_base, trunk_tip)

    # Animations
    t_idle = [0.0, 1.2, 2.4]
    b.add_animation("Idle", [
        (ear_l, "rotation", t_idle, [quat_from_euler(0, 8, 0), quat_from_euler(0, -14, 0), quat_from_euler(0, 8, 0)]),
        (ear_r, "rotation", t_idle, [quat_from_euler(0, -8, 0), quat_from_euler(0, 14, 0), quat_from_euler(0, -8, 0)]),
        (trunk_base, "rotation", t_idle, [quat_from_euler(0, 0, -5), quat_from_euler(-8, 0, 5), quat_from_euler(0, 0, -5)]),
        (trunk_tip, "rotation", t_idle, [quat_from_euler(-6, 0, -4), quat_from_euler(-14, 0, 4), quat_from_euler(-6, 0, -4)]),
        (head_node, "rotation", t_idle, [quat_from_euler(0, 0, 0), quat_from_euler(4, 0, 0), quat_from_euler(0, 0, 0)]),
    ])

    t_act = [0.0, 0.4, 0.9, 1.4]
    b.add_animation("Interact", [
        (trunk_base, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(-58, 0, 0), quat_from_euler(-52, 0, 0), quat_from_euler(0, 0, 0)]),
        (trunk_tip, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(-45, 0, 0), quat_from_euler(-30, 0, 0), quat_from_euler(0, 0, 0)]),
        (ear_l, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(0, -32, 0), quat_from_euler(0, -25, 0), quat_from_euler(0, 0, 0)]),
        (ear_r, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(0, 32, 0), quat_from_euler(0, 25, 0), quat_from_euler(0, 0, 0)]),
        (head_node, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(-14, 0, 0), quat_from_euler(-10, 0, 0), quat_from_euler(0, 0, 0)]),
    ])

    t_roam = [0.0, 0.35, 0.7, 1.05, 1.4]
    b.add_animation("Roam", [
        (legs[0], "rotation", t_roam, [quat_from_euler(18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(-18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(18, 0, 0)]),
        (legs[3], "rotation", t_roam, [quat_from_euler(18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(-18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(18, 0, 0)]),
        (legs[1], "rotation", t_roam, [quat_from_euler(-18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(-18, 0, 0)]),
        (legs[2], "rotation", t_roam, [quat_from_euler(-18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(18, 0, 0), quat_from_euler(0, 0, 0), quat_from_euler(-18, 0, 0)]),
        (trunk_base, "rotation", t_roam, [quat_from_euler(0, -10, 0), quat_from_euler(-10, 0, 0), quat_from_euler(0, 10, 0), quat_from_euler(-10, 0, 0), quat_from_euler(0, -10, 0)]),
        (trunk_tip, "rotation", t_roam, [quat_from_euler(-8, -8, 0), quat_from_euler(-16, 0, 0), quat_from_euler(-8, 8, 0), quat_from_euler(-16, 8, 0), quat_from_euler(-8, -8, 0)]),
    ])

    b.write_glb(out_path, root)


def build_parrot_glb(out_path: Path):
    b = GlbBuilder()
    mat_scarlet = b.add_material("MacawScarlet", [0.92, 0.14, 0.16, 1.0], metallic=0.04, roughness=0.52)
    mat_gold = b.add_material("MacawGold", [0.98, 0.78, 0.12, 1.0], metallic=0.08, roughness=0.45)
    mat_cobalt = b.add_material("MacawCobalt", [0.10, 0.42, 0.92, 1.0], metallic=0.08, roughness=0.45)
    mat_cheek = b.add_material("MacawCheek", [0.97, 0.95, 0.91, 1.0], metallic=0.0, roughness=0.70)
    mat_beak = b.add_material("MacawBeak", [0.15, 0.14, 0.16, 1.0], metallic=0.15, roughness=0.35)
    mat_talon = b.add_material("MacawTalon", [0.85, 0.65, 0.25, 1.0], metallic=0.10, roughness=0.55)

    root = b.add_node("ParrotRoot")

    # Upright body perched on talons starting at y=0.0
    body_mesh = b.add_mesh("ParrotBodyMesh", [
        build_ellipsoid(mat_scarlet, 0.068, 0.095, 0.068, 0.0, 0.15, 0.0),
        build_ellipsoid(mat_scarlet, 0.056, 0.042, 0.052, 0.0, 0.20, 0.015),
        # Talons / feet resting on y=0.0
        build_tapered_limb(mat_talon, (-0.025, 0.065, 0.0), (-0.025, 0.010, 0.01), 0.011, 0.009),
        build_tapered_limb(mat_talon, (0.025, 0.065, 0.0), (0.025, 0.010, 0.01), 0.011, 0.009),
        build_ellipsoid(mat_talon, 0.020, 0.008, 0.028, -0.025, 0.008, 0.016),
        build_ellipsoid(mat_talon, 0.020, 0.008, 0.028, 0.025, 0.008, 0.016),
    ])
    body_node = b.add_node("Body", mesh_idx=body_mesh)
    b.add_child(root, body_node)

    # Head
    head_mesh = b.add_mesh("ParrotHeadMesh", [
        build_ellipsoid(mat_scarlet, 0.052, 0.052, 0.054, 0.0, 0.035, 0.008),
        build_ellipsoid(mat_gold, 0.018, 0.025, 0.028, 0.0, 0.082, -0.005),
        build_ellipsoid(mat_cheek, 0.016, 0.020, 0.024, -0.039, 0.038, 0.024),
        build_ellipsoid(mat_cheek, 0.016, 0.020, 0.024, 0.039, 0.038, 0.024),
        build_ellipsoid(mat_beak, 0.010, 0.011, 0.010, -0.045, 0.042, 0.030),
        build_ellipsoid(mat_beak, 0.010, 0.011, 0.010, 0.045, 0.042, 0.030),
        # Curved upper & lower beak
        build_tapered_limb(mat_talon, (0.0, 0.036, 0.052), (0.0, 0.020, 0.095), 0.024, 0.008),
        build_tapered_limb(mat_beak, (0.0, 0.020, 0.095), (0.0, -0.002, 0.088), 0.009, 0.003),
        build_tapered_limb(mat_beak, (0.0, 0.016, 0.048), (0.0, 0.010, 0.075), 0.016, 0.006),
    ])
    head_node = b.add_node("Head", mesh_idx=head_mesh, translation=[0.0, 0.228, 0.012])
    b.add_child(body_node, head_node)

    # Wings
    wing_l_mesh = b.add_mesh("LeftWingMesh", [
        build_ellipsoid(mat_scarlet, 0.018, 0.065, 0.042, -0.012, -0.055, -0.01),
        build_ellipsoid(mat_gold, 0.015, 0.050, 0.038, -0.015, -0.085, -0.025),
        build_ellipsoid(mat_cobalt, 0.012, 0.055, 0.030, -0.016, -0.115, -0.045),
    ])
    wing_r_mesh = b.add_mesh("RightWingMesh", [
        build_ellipsoid(mat_scarlet, 0.018, 0.065, 0.042, 0.012, -0.055, -0.01),
        build_ellipsoid(mat_gold, 0.015, 0.050, 0.038, 0.015, -0.085, -0.025),
        build_ellipsoid(mat_cobalt, 0.012, 0.055, 0.030, 0.016, -0.115, -0.045),
    ])
    wing_l = b.add_node("LeftWing", mesh_idx=wing_l_mesh, translation=[-0.060, 0.20, 0.0])
    wing_r = b.add_node("RightWing", mesh_idx=wing_r_mesh, translation=[0.060, 0.20, 0.0])
    b.add_child(body_node, wing_l)
    b.add_child(body_node, wing_r)

    # Fanned Tail Feathers
    tail_mesh = b.add_mesh("TailFeathersMesh", [
        build_tapered_limb(mat_cobalt, (0.0, 0.0, 0.0), (0.0, -0.07, -0.13), 0.024, 0.010),
        build_tapered_limb(mat_scarlet, (-0.016, 0.0, 0.0), (-0.032, -0.06, -0.115), 0.018, 0.008),
        build_tapered_limb(mat_scarlet, (0.016, 0.0, 0.0), (0.032, -0.06, -0.115), 0.018, 0.008),
    ])
    tail_node = b.add_node("TailFeathers", mesh_idx=tail_mesh, translation=[0.0, 0.085, -0.045])
    b.add_child(body_node, tail_node)

    # Animations
    t_idle = [0.0, 0.9, 1.8, 2.6]
    b.add_animation("Idle", [
        (head_node, "rotation", t_idle, [quat_from_euler(0, 0, 0), quat_from_euler(0, 22, 8), quat_from_euler(0, -18, -8), quat_from_euler(0, 0, 0)]),
        (tail_node, "rotation", t_idle, [quat_from_euler(0, 0, 0), quat_from_euler(8, 0, 0), quat_from_euler(-4, 0, 0), quat_from_euler(0, 0, 0)]),
    ])

    t_act = [0.0, 0.25, 0.5, 0.75, 1.0]
    b.add_animation("Interact", [
        (wing_l, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(0, 0, -68), quat_from_euler(0, 0, -12), quat_from_euler(0, 0, -68), quat_from_euler(0, 0, 0)]),
        (wing_r, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(0, 0, 68), quat_from_euler(0, 0, 12), quat_from_euler(0, 0, 68), quat_from_euler(0, 0, 0)]),
        (head_node, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(-18, 12, 0), quat_from_euler(8, -12, 0), quat_from_euler(-16, 0, 0), quat_from_euler(0, 0, 0)]),
        (tail_node, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(20, 0, 0), quat_from_euler(-8, 0, 0), quat_from_euler(18, 0, 0), quat_from_euler(0, 0, 0)]),
    ])

    t_roam = [0.0, 0.2, 0.4, 0.6, 0.8]
    b.add_animation("Roam", [
        (body_node, "translation", t_roam, [[0.0, 0.0, 0.0], [0.0, 0.035, 0.0], [0.0, 0.015, 0.0], [0.0, 0.035, 0.0], [0.0, 0.0, 0.0]]),
        (wing_l, "rotation", t_roam, [quat_from_euler(0, 0, -15), quat_from_euler(0, 0, -78), quat_from_euler(0, 0, -15), quat_from_euler(0, 0, -78), quat_from_euler(0, 0, -15)]),
        (wing_r, "rotation", t_roam, [quat_from_euler(0, 0, 15), quat_from_euler(0, 0, 78), quat_from_euler(0, 0, 15), quat_from_euler(0, 0, 78), quat_from_euler(0, 0, 15)]),
    ])

    b.write_glb(out_path, root)


def build_turtle_glb(out_path: Path):
    b = GlbBuilder()
    mat_shell = b.add_material("TurtleShellDeep", [0.06, 0.36, 0.27, 1.0], metallic=0.08, roughness=0.42)
    mat_scute = b.add_material("TurtleScuteJade", [0.11, 0.54, 0.39, 1.0], metallic=0.10, roughness=0.36)
    mat_rim = b.add_material("TurtleAmber", [0.85, 0.63, 0.22, 1.0], metallic=0.12, roughness=0.44)
    mat_skin = b.add_material("TurtleSkin", [0.23, 0.64, 0.44, 1.0], metallic=0.05, roughness=0.58)
    mat_scale = b.add_material("TurtleScaleDark", [0.11, 0.42, 0.30, 1.0], metallic=0.06, roughness=0.48)
    mat_belly = b.add_material("TurtleBelly", [0.92, 0.85, 0.63, 1.0], metallic=0.03, roughness=0.66)
    mat_eye_white = b.add_material("TurtleEyeSclera", [0.97, 0.95, 0.90, 1.0], metallic=0.02, roughness=0.35)
    mat_eye = b.add_material("EyeDark", [0.04, 0.05, 0.07, 1.0], metallic=0.20, roughness=0.12)

    root = b.add_node("TurtleRoot")

    def add_dome_scute(mat_idx: int, sx: float, sy: float, sz: float, ru: float, rv: float, rn: float) -> MeshPart:
        n_axis = v_norm(sx / (0.116 ** 2), (sy - 0.074) / (0.064 ** 2), (sz + 0.002) / (0.142 ** 2))
        ref = (0.0, 0.0, 1.0) if abs(n_axis[2]) < 0.9 else (1.0, 0.0, 0.0)
        # U = cross(ref, N), V = cross(N, U) => U x V == +N
        u_axis = v_norm(
            ref[1] * n_axis[2] - ref[2] * n_axis[1],
            ref[2] * n_axis[0] - ref[0] * n_axis[2],
            ref[0] * n_axis[1] - ref[1] * n_axis[0],
        )
        v_axis = v_norm(
            n_axis[1] * u_axis[2] - n_axis[2] * u_axis[1],
            n_axis[2] * u_axis[0] - n_axis[0] * u_axis[2],
            n_axis[0] * u_axis[1] - n_axis[1] * u_axis[0],
        )
        return build_oriented_ellipsoid(mat_idx, (sx, sy, sz), u_axis, v_axis, n_axis, ru, rv, rn, stacks=10, slices=16)

    # Fleshy inner torso, 5 integrated limb/neck sockets, carapace, marginal rim, plastron & scute mosaic
    shell_parts = [
        build_ellipsoid(mat_skin, 0.106, 0.038, 0.134, 0.0, 0.042, 0.0, stacks=14, slices=20),
        build_ellipsoid(mat_skin, 0.042, 0.028, 0.042, -0.076, 0.036, 0.072, stacks=12, slices=16),
        build_ellipsoid(mat_skin, 0.042, 0.028, 0.042, 0.076, 0.036, 0.072, stacks=12, slices=16),
        build_ellipsoid(mat_skin, 0.040, 0.026, 0.040, -0.068, 0.034, -0.080, stacks=12, slices=16),
        build_ellipsoid(mat_skin, 0.040, 0.026, 0.040, 0.068, 0.034, -0.080, stacks=12, slices=16),
        build_ellipsoid(mat_skin, 0.038, 0.028, 0.038, 0.0, 0.046, 0.116, stacks=12, slices=16),
        # Sculpted tail with root ball
        build_ellipsoid(mat_skin, 0.022, 0.018, 0.024, 0.0, 0.038, -0.126, stacks=10, slices=14),
        build_tapered_limb(mat_skin, (0.0, 0.038, -0.126), (0.0, 0.020, -0.180), 0.019, 0.005, slices=14),
        # Carapace dome, golden marginal rim, and raised cream plastron belly plate
        build_ellipsoid(mat_shell, 0.116, 0.064, 0.142, 0.0, 0.074, -0.002, stacks=16, slices=24),
        build_ellipsoid(mat_rim, 0.126, 0.017, 0.152, 0.0, 0.052, -0.002, stacks=12, slices=24),
        build_ellipsoid(mat_belly, 0.098, 0.017, 0.124, 0.0, 0.032, 0.0, stacks=12, slices=20),
        # 3 vertebral spine scutes aligned to carapace surface normal
        add_dome_scute(mat_scute, 0.0, 0.126, 0.064, 0.036, 0.040, 0.012),
        add_dome_scute(mat_scute, 0.0, 0.136, -0.002, 0.042, 0.046, 0.013),
        add_dome_scute(mat_scute, 0.0, 0.124, -0.070, 0.036, 0.040, 0.012),
        # Subtle amber crest centers along spine scutes
        add_dome_scute(mat_rim, 0.0, 0.134, 0.066, 0.014, 0.016, 0.006),
        add_dome_scute(mat_rim, 0.0, 0.145, -0.002, 0.016, 0.018, 0.006),
        add_dome_scute(mat_rim, 0.0, 0.132, -0.072, 0.014, 0.016, 0.006),
    ]
    for side in (-1.0, 1.0):
        # 6 lateral costal scutes
        shell_parts.append(add_dome_scute(mat_scute, side * 0.062, 0.108, 0.052, 0.034, 0.036, 0.012))
        shell_parts.append(add_dome_scute(mat_scute, side * 0.072, 0.112, -0.004, 0.038, 0.038, 0.012))
        shell_parts.append(add_dome_scute(mat_scute, side * 0.060, 0.104, -0.060, 0.033, 0.035, 0.012))

    shell_mesh = b.add_mesh("ShellMesh", shell_parts)
    shell_node = b.add_node("Shell", mesh_idx=shell_mesh)
    b.add_child(root, shell_node)

    # S-curved neck, sculpted beak/jaw head, crown scale, and 3-layer expressive eyes
    head_mesh = b.add_mesh("TurtleHeadMesh", [
        build_ellipsoid(mat_skin, 0.024, 0.024, 0.024, 0.0, 0.0, 0.0, stacks=10, slices=14),
        build_tapered_limb(mat_skin, (0.0, 0.0, 0.0), (0.0, 0.010, 0.030), 0.024, 0.021, slices=16),
        build_ellipsoid(mat_skin, 0.021, 0.021, 0.021, 0.0, 0.010, 0.030, stacks=10, slices=14),
        build_tapered_limb(mat_skin, (0.0, 0.010, 0.030), (0.0, 0.026, 0.058), 0.021, 0.020, slices=16),
        build_ellipsoid(mat_skin, 0.035, 0.030, 0.041, 0.0, 0.032, 0.076, stacks=14, slices=18),
        build_ellipsoid(mat_skin, 0.024, 0.018, 0.026, 0.0, 0.025, 0.098, stacks=10, slices=14),
        build_ellipsoid(mat_belly, 0.021, 0.011, 0.024, 0.0, 0.014, 0.090, stacks=10, slices=14),
        build_ellipsoid(mat_scale, 0.020, 0.007, 0.024, 0.0, 0.059, 0.074, stacks=8, slices=14),
        # Expressive 3-layer eyes
        build_ellipsoid(mat_eye_white, 0.010, 0.011, 0.010, -0.027, 0.039, 0.092, stacks=10, slices=12),
        build_ellipsoid(mat_eye_white, 0.010, 0.011, 0.010, 0.027, 0.039, 0.092, stacks=10, slices=12),
        build_ellipsoid(mat_eye, 0.0085, 0.0095, 0.0085, -0.030, 0.040, 0.096, stacks=10, slices=12),
        build_ellipsoid(mat_eye, 0.0085, 0.0095, 0.0085, 0.030, 0.040, 0.096, stacks=10, slices=12),
        build_ellipsoid(mat_eye_white, 0.0032, 0.0032, 0.0032, -0.032, 0.044, 0.102, stacks=6, slices=8),
        build_ellipsoid(mat_eye_white, 0.0032, 0.0032, 0.0032, 0.032, 0.044, 0.102, stacks=6, slices=8),
    ])
    head_node = b.add_node("Head", mesh_idx=head_mesh, translation=[0.0, 0.046, 0.116])
    b.add_child(shell_node, head_node)

    def build_front_limb_parts(side: float) -> list[MeshPart]:
        parts = [
            build_ellipsoid(mat_skin, 0.023, 0.022, 0.023, 0.0, 0.0, 0.0, stacks=10, slices=14),
            build_tapered_limb(mat_skin, (0.0, 0.0, 0.0), (side * 0.034, -0.017, 0.012), 0.022, 0.018, slices=14),
            build_ellipsoid(mat_skin, 0.019, 0.017, 0.019, side * 0.034, -0.017, 0.012, stacks=10, slices=14),
            build_tapered_limb(mat_skin, (side * 0.034, -0.017, 0.012), (side * 0.064, -0.026, 0.008), 0.018, 0.015, slices=14),
            # Grounded front paddle-foot (bottom at y_local = -0.036 => world Y = 0.000)
            build_ellipsoid(mat_skin, 0.040, 0.010, 0.026, side * 0.066, -0.026, 0.006, stacks=10, slices=16),
            # Dorsal olive scale accents
            build_ellipsoid(mat_scale, 0.015, 0.005, 0.012, side * 0.052, -0.016, 0.012, stacks=8, slices=12),
            build_ellipsoid(mat_scale, 0.018, 0.005, 0.013, side * 0.074, -0.017, 0.008, stacks=8, slices=12),
        ]
        for cx, cz in ((0.058, 0.028), (0.074, 0.022), (0.090, 0.013)):
            parts.append(build_ellipsoid(mat_rim, 0.006, 0.005, 0.009, side * cx, -0.029, cz, stacks=6, slices=10))
        return parts

    def build_rear_limb_parts(side: float) -> list[MeshPart]:
        parts = [
            build_ellipsoid(mat_skin, 0.021, 0.020, 0.021, 0.0, 0.0, 0.0, stacks=10, slices=14),
            build_tapered_limb(mat_skin, (0.0, 0.0, 0.0), (side * 0.028, -0.016, -0.012), 0.020, 0.016, slices=14),
            build_ellipsoid(mat_skin, 0.017, 0.015, 0.017, side * 0.028, -0.016, -0.012, stacks=10, slices=14),
            build_tapered_limb(mat_skin, (side * 0.028, -0.016, -0.012), (side * 0.050, -0.025, -0.020), 0.016, 0.013, slices=14),
            # Grounded rear paddle-foot (bottom at y_local = -0.034 => world Y = 0.000)
            build_ellipsoid(mat_skin, 0.032, 0.009, 0.023, side * 0.052, -0.025, -0.022, stacks=10, slices=16),
            # Dorsal scale accent
            build_ellipsoid(mat_scale, 0.015, 0.005, 0.012, side * 0.050, -0.016, -0.020, stacks=8, slices=12),
        ]
        for cx, cz in ((0.044, -0.002), (0.058, -0.008), (0.070, -0.016)):
            parts.append(build_ellipsoid(mat_rim, 0.0055, 0.0045, 0.008, side * cx, -0.028, cz, stacks=6, slices=10))
        return parts

    fl_mesh = b.add_mesh("FrontLeftFlipperMesh", build_front_limb_parts(-1.0))
    fr_mesh = b.add_mesh("FrontRightFlipperMesh", build_front_limb_parts(1.0))
    bl_mesh = b.add_mesh("RearLeftFlipperMesh", build_rear_limb_parts(-1.0))
    br_mesh = b.add_mesh("RearRightFlipperMesh", build_rear_limb_parts(1.0))

    fl = b.add_node("FrontLeftFlipper", mesh_idx=fl_mesh, translation=[-0.076, 0.036, 0.072])
    fr = b.add_node("FrontRightFlipper", mesh_idx=fr_mesh, translation=[0.076, 0.036, 0.072])
    bl = b.add_node("RearLeftFlipper", mesh_idx=bl_mesh, translation=[-0.068, 0.034, -0.080])
    br = b.add_node("RearRightFlipper", mesh_idx=br_mesh, translation=[0.068, 0.034, -0.080])
    for f in (fl, fr, bl, br):
        b.add_child(shell_node, f)

    t_idle = [0.0, 1.3, 2.6]
    b.add_animation("Idle", [
        (head_node, "rotation", t_idle, [quat_from_euler(0, 0, 0), quat_from_euler(-10, 10, 0), quat_from_euler(0, 0, 0)]),
        (fl, "rotation", t_idle, [quat_from_euler(0, 0, 0), quat_from_euler(0, 8, -3), quat_from_euler(0, 0, 0)]),
        (fr, "rotation", t_idle, [quat_from_euler(0, 0, 0), quat_from_euler(0, -8, 3), quat_from_euler(0, 0, 0)]),
    ])

    t_act = [0.0, 0.35, 0.7, 1.05, 1.4]
    b.add_animation("Interact", [
        (fl, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(0, -22, -14), quat_from_euler(0, 18, 6), quat_from_euler(0, -22, -14), quat_from_euler(0, 0, 0)]),
        (fr, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(0, 22, 14), quat_from_euler(0, -18, -6), quat_from_euler(0, 22, 14), quat_from_euler(0, 0, 0)]),
        (head_node, "rotation", t_act, [quat_from_euler(0, 0, 0), quat_from_euler(-20, 0, 0), quat_from_euler(4, 0, 0), quat_from_euler(-16, 0, 0), quat_from_euler(0, 0, 0)]),
    ])

    t_roam = [0.0, 0.4, 0.8, 1.2]
    b.add_animation("Roam", [
        (fl, "rotation", t_roam, [quat_from_euler(0, -18, -5), quat_from_euler(0, 20, 4), quat_from_euler(0, 8, 2), quat_from_euler(0, -18, -5)]),
        (fr, "rotation", t_roam, [quat_from_euler(0, 18, 5), quat_from_euler(0, -20, -4), quat_from_euler(0, -8, -2), quat_from_euler(0, 18, 5)]),
        (bl, "rotation", t_roam, [quat_from_euler(0, 12, 0), quat_from_euler(0, -15, 0), quat_from_euler(0, 0, 0), quat_from_euler(0, 12, 0)]),
        (br, "rotation", t_roam, [quat_from_euler(0, -12, 0), quat_from_euler(0, 15, 0), quat_from_euler(0, 0, 0), quat_from_euler(0, -12, 0)]),
    ])

    b.write_glb(out_path, root)


def build_bunny_glb(out_path: Path):
    b = GlbBuilder()
    mat_fur = b.add_material("BunnyCream", [0.96, 0.92, 0.86, 1.0], metallic=0.02, roughness=0.82)
    mat_ear_tip = b.add_material("BunnyCinnamon", [0.76, 0.56, 0.44, 1.0], metallic=0.02, roughness=0.80)
    mat_nose = b.add_material("BunnyPink", [0.96, 0.58, 0.68, 1.0], metallic=0.05, roughness=0.45)
    mat_eye = b.add_material("EyeDark", [0.07, 0.05, 0.06, 1.0], metallic=0.2, roughness=0.15)
    mat_tail = b.add_material("BunnyWhite", [0.99, 0.98, 0.97, 1.0], metallic=0.0, roughness=0.90)

    root = b.add_node("BunnyRoot")

    body_mesh = b.add_mesh("BunnyBodyMesh", [
        build_ellipsoid(mat_fur, 0.072, 0.074, 0.095, 0.0, 0.078, -0.01),
        build_ellipsoid(mat_tail, 0.028, 0.028, 0.028, 0.0, 0.058, -0.105),
        # Front paws
        build_tapered_limb(mat_fur, (-0.032, 0.052, 0.055), (-0.032, 0.012, 0.068), 0.018, 0.014),
        build_tapered_limb(mat_fur, (0.032, 0.052, 0.055), (0.032, 0.012, 0.068), 0.018, 0.014),
        build_ellipsoid(mat_fur, 0.017, 0.011, 0.024, -0.032, 0.011, 0.075),
        build_ellipsoid(mat_fur, 0.017, 0.011, 0.024, 0.032, 0.011, 0.075),
    ])
    body_node = b.add_node("Body", mesh_idx=body_mesh)
    b.add_child(root, body_node)

    # Hind feet
    hf_l_mesh = b.add_mesh("HindFootLMesh", [
        build_ellipsoid(mat_fur, 0.026, 0.028, 0.044, -0.048, 0.026, -0.035),
        build_ellipsoid(mat_fur, 0.020, 0.012, 0.038, -0.048, 0.012, 0.005),
    ])
    hf_r_mesh = b.add_mesh("HindFootRMesh", [
        build_ellipsoid(mat_fur, 0.026, 0.028, 0.044, 0.048, 0.026, -0.035),
        build_ellipsoid(mat_fur, 0.020, 0.012, 0.038, 0.048, 0.012, 0.005),
    ])
    hf_l = b.add_node("HindFootL", mesh_idx=hf_l_mesh)
    hf_r = b.add_node("HindFootR", mesh_idx=hf_r_mesh)
    b.add_child(body_node, hf_l)
    b.add_child(body_node, hf_r)

    # Head
    head_mesh = b.add_mesh("BunnyHeadMesh", [
        build_ellipsoid(mat_fur, 0.056, 0.054, 0.062, 0.0, 0.028, 0.018),
        build_ellipsoid(mat_fur, 0.034, 0.026, 0.030, 0.0, 0.012, 0.060),
        build_ellipsoid(mat_nose, 0.011, 0.009, 0.010, 0.0, 0.020, 0.086),
        build_ellipsoid(mat_eye, 0.010, 0.012, 0.010, -0.036, 0.036, 0.058),
        build_ellipsoid(mat_eye, 0.010, 0.012, 0.010, 0.036, 0.036, 0.058),
    ])
    head_node = b.add_node("Head", mesh_idx=head_mesh, translation=[0.0, 0.132, 0.056])
    b.add_child(body_node, head_node)

    # Long Articulated Ears
    ear_l_mesh = b.add_mesh("BunnyLeftEarMesh", [
        build_ellipsoid(mat_ear_tip, 0.018, 0.062, 0.013, -0.012, 0.052, -0.006),
        build_ellipsoid(mat_nose, 0.010, 0.044, 0.006, -0.012, 0.048, 0.002),
    ])
    ear_r_mesh = b.add_mesh("BunnyRightEarMesh", [
        build_ellipsoid(mat_ear_tip, 0.018, 0.062, 0.013, 0.012, 0.052, -0.006),
        build_ellipsoid(mat_nose, 0.010, 0.044, 0.006, 0.012, 0.048, 0.002),
    ])
    ear_l = b.add_node("LeftEar", mesh_idx=ear_l_mesh, translation=[-0.024, 0.068, 0.005])
    ear_r = b.add_node("RightEar", mesh_idx=ear_r_mesh, translation=[0.024, 0.068, 0.005])
    b.add_child(head_node, ear_l)
    b.add_child(head_node, ear_r)

    t_idle = [0.0, 0.8, 1.6, 2.4]
    b.add_animation("Idle", [
        (ear_l, "rotation", t_idle, [quat_from_euler(0, 0, 10), quat_from_euler(-8, 0, 22), quat_from_euler(4, 0, 8), quat_from_euler(0, 0, 10)]),
        (ear_r, "rotation", t_idle, [quat_from_euler(0, 0, -10), quat_from_euler(4, 0, -8), quat_from_euler(-10, 0, -24), quat_from_euler(0, 0, -10)]),
        (head_node, "rotation", t_idle, [quat_from_euler(0, 0, 0), quat_from_euler(8, 12, 0), quat_from_euler(8, -12, 0), quat_from_euler(0, 0, 0)]),
    ])

    t_act = [0.0, 0.25, 0.55, 0.85]
    b.add_animation("Interact", [
        (body_node, "translation", t_act, [[0.0, 0.0, 0.0], [0.0, 0.085, 0.0], [0.0, 0.025, 0.0], [0.0, 0.0, 0.0]]),
        (ear_l, "rotation", t_act, [quat_from_euler(0, 0, 10), quat_from_euler(-18, 0, 6), quat_from_euler(10, 0, 16), quat_from_euler(0, 0, 10)]),
        (ear_r, "rotation", t_act, [quat_from_euler(0, 0, -10), quat_from_euler(-18, 0, -6), quat_from_euler(10, 0, -16), quat_from_euler(0, 0, -10)]),
    ])

    t_roam = [0.0, 0.22, 0.44, 0.66]
    b.add_animation("Roam", [
        (body_node, "translation", t_roam, [[0.0, 0.0, 0.0], [0.0, 0.068, 0.0], [0.0, 0.015, 0.0], [0.0, 0.0, 0.0]]),
        (body_node, "rotation", t_roam, [quat_from_euler(0, 0, 0), quat_from_euler(-12, 0, 0), quat_from_euler(8, 0, 0), quat_from_euler(0, 0, 0)]),
        (ear_l, "rotation", t_roam, [quat_from_euler(0, 0, 10), quat_from_euler(20, 0, 15), quat_from_euler(-10, 0, 10), quat_from_euler(0, 0, 10)]),
        (ear_r, "rotation", t_roam, [quat_from_euler(0, 0, -10), quat_from_euler(20, 0, -15), quat_from_euler(-10, 0, -10), quat_from_euler(0, 0, -10)]),
    ])

    b.write_glb(out_path, root)


def build_android_bot_glb(out_path: Path):
    """Articulated Google Android mascot (Bugdroid, #3DDC84) grounded at Y=0 facing +Z."""
    b = GlbBuilder()
    mat_green = b.add_material("AndroidGreen", [0.24, 0.86, 0.52, 1.0], metallic=0.06, roughness=0.36)
    mat_eye = b.add_material(
        "AndroidEyeWhite",
        [0.98, 0.99, 1.0, 1.0],
        metallic=0.02,
        roughness=0.14,
        emissive=[0.30, 0.36, 0.34],
    )
    mat_joint = b.add_material("AndroidJointDark", [0.12, 0.22, 0.17, 1.0], metallic=0.15, roughness=0.55)

    root = b.add_node("AndroidBotRoot")

    # Cylindrical torso with rounded lower bevel (y=0.072..0.216, r=0.088) + recessed dark neck
    torso_profile: list[tuple[float, float]] = []
    bevel_r = 0.020
    bevel_steps = 5
    for s in range(bevel_steps + 1):
        ang = -0.5 * math.pi + (0.5 * math.pi) * (s / bevel_steps)
        r = (0.088 - bevel_r) + bevel_r * math.cos(ang)
        y = (0.072 + bevel_r) + bevel_r * math.sin(ang)
        torso_profile.append((r, y))
    torso_profile.extend([
        (0.088, 0.214),
        (0.086, 0.216),
    ])
    neck_profile = [
        (0.044, 0.214),
        (0.044, 0.228),
    ]
    body_mesh = b.add_mesh("AndroidBodyMesh", [
        build_lathe_profile(mat_green, torso_profile, slices=28, cap_bottom=True, cap_top=True),
        build_lathe_profile(mat_joint, neck_profile, slices=20, cap_bottom=False, cap_top=True),
    ])
    body_node = b.add_node("Body", mesh_idx=body_mesh)
    b.add_child(root, body_node)

    # Legs pivoted at hip y=0.082 down to exact sole Y=0.000
    leg_mesh = b.add_mesh("AndroidLegMesh", [
        build_capsule_y(mat_green, 0.0, -0.082, 0.016, 0.0, radius=0.023, hemi_steps=6, slices=18),
    ])
    leg_l = b.add_node("LeftLeg", mesh_idx=leg_mesh, translation=[-0.042, 0.082, 0.0])
    leg_r = b.add_node("RightLeg", mesh_idx=leg_mesh, translation=[0.042, 0.082, 0.0])
    b.add_child(body_node, leg_l)
    b.add_child(body_node, leg_r)

    # Arms pivoted at shoulder y=0.196 with inner dark shoulder pins
    arm_l_mesh = b.add_mesh("AndroidLeftArmMesh", [
        build_capsule_y(mat_green, 0.0, -0.100, 0.018, 0.0, radius=0.021, hemi_steps=6, slices=18),
        build_tapered_limb(mat_joint, (0.010, 0.0, 0.0), (0.028, 0.0, 0.0), 0.011, 0.011, slices=12),
    ])
    arm_r_mesh = b.add_mesh("AndroidRightArmMesh", [
        build_capsule_y(mat_green, 0.0, -0.100, 0.018, 0.0, radius=0.021, hemi_steps=6, slices=18),
        build_tapered_limb(mat_joint, (-0.010, 0.0, 0.0), (-0.028, 0.0, 0.0), 0.011, 0.011, slices=12),
    ])
    arm_l = b.add_node("LeftArm", mesh_idx=arm_l_mesh, translation=[-0.112, 0.196, 0.0])
    arm_r = b.add_node("RightArm", mesh_idx=arm_r_mesh, translation=[0.112, 0.196, 0.0])
    b.add_child(body_node, arm_l)
    b.add_child(body_node, arm_r)

    # Dome head with iconic gap above torso + two luminous white eyes facing +Z
    head_profile: list[tuple[float, float]] = [(0.088, 0.000)]
    dome_steps = 10
    for s in range(1, dome_steps + 1):
        ang = (0.5 * math.pi) * (s / dome_steps)
        r = max(0.0005, 0.088 * math.cos(ang))
        y = 0.089 * math.sin(ang)
        head_profile.append((r, y))
    head_mesh = b.add_mesh("AndroidHeadMesh", [
        build_lathe_profile(mat_green, head_profile, slices=28, cap_bottom=True, cap_top=False),
        build_ellipsoid(mat_eye, 0.010, 0.0125, 0.008, -0.036, 0.036, 0.077, stacks=8, slices=12),
        build_ellipsoid(mat_eye, 0.010, 0.0125, 0.008, 0.036, 0.036, 0.077, stacks=8, slices=12),
    ])
    head_node = b.add_node("Head", mesh_idx=head_mesh, translation=[0.0, 0.226, 0.0])
    b.add_child(body_node, head_node)

    # Outward-angled antennae with rounded spherical tips
    ant_l_mesh = b.add_mesh("AndroidLeftAntennaMesh", [
        build_tapered_limb(mat_green, (0.0, -0.004, 0.0), (-0.024, 0.038, 0.0), 0.0056, 0.0056, slices=10),
        build_ellipsoid(mat_green, 0.0056, 0.0056, 0.0056, -0.024, 0.038, 0.0, stacks=6, slices=10),
    ])
    ant_r_mesh = b.add_mesh("AndroidRightAntennaMesh", [
        build_tapered_limb(mat_green, (0.0, -0.004, 0.0), (0.024, 0.038, 0.0), 0.0056, 0.0056, slices=10),
        build_ellipsoid(mat_green, 0.0056, 0.0056, 0.0056, 0.024, 0.038, 0.0, stacks=6, slices=10),
    ])
    ant_l = b.add_node("LeftAntenna", mesh_idx=ant_l_mesh, translation=[-0.042, 0.074, 0.0])
    ant_r = b.add_node("RightAntenna", mesh_idx=ant_r_mesh, translation=[0.042, 0.074, 0.0])
    b.add_child(head_node, ant_l)
    b.add_child(head_node, ant_r)

    # Idle: curious head look + subtle float bob + gentle arm sway
    t_idle = [0.0, 0.8, 1.2, 1.6, 2.4]
    b.add_animation("Idle", [
        (head_node, "rotation", t_idle, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 14, 4),
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, -14, -4),
            quat_from_euler(0, 0, 0),
        ]),
        (head_node, "translation", [0.0, 1.2, 2.4], [
            [0.0, 0.226, 0.0],
            [0.0, 0.231, 0.0],
            [0.0, 0.226, 0.0],
        ]),
        (arm_l, "rotation", t_idle, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, 5),
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, -5),
            quat_from_euler(0, 0, 0),
        ]),
        (arm_r, "rotation", t_idle, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, -5),
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, 5),
            quat_from_euler(0, 0, 0),
        ]),
    ])

    # Interact: enthusiastic right-arm overhead wave + cheerful head tilt + antenna wiggle
    t_act = [0.0, 0.22, 0.45, 0.68, 0.92, 1.2]
    b.add_animation("Interact", [
        (arm_r, "rotation", t_act, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(-145, 0, -16),
            quat_from_euler(-145, 0, 18),
            quat_from_euler(-145, 0, -18),
            quat_from_euler(-145, 0, 12),
            quat_from_euler(0, 0, 0),
        ]),
        (arm_l, "rotation", t_act, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(-24, 0, -10),
            quat_from_euler(-16, 0, -14),
            quat_from_euler(-24, 0, -10),
            quat_from_euler(-12, 0, -6),
            quat_from_euler(0, 0, 0),
        ]),
        (head_node, "rotation", t_act, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(-6, 8, 9),
            quat_from_euler(-4, -8, -7),
            quat_from_euler(-6, 8, 9),
            quat_from_euler(-2, 0, 4),
            quat_from_euler(0, 0, 0),
        ]),
        (ant_l, "rotation", t_act, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, 12),
            quat_from_euler(0, 0, -10),
            quat_from_euler(0, 0, 12),
            quat_from_euler(0, 0, -6),
            quat_from_euler(0, 0, 0),
        ]),
        (ant_r, "rotation", t_act, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, -12),
            quat_from_euler(0, 0, 10),
            quat_from_euler(0, 0, -12),
            quat_from_euler(0, 0, 6),
            quat_from_euler(0, 0, 0),
        ]),
    ])

    # Roam: alternating stride + opposite arm swing + playful waddle bob
    t_roam = [0.0, 0.2, 0.4, 0.6, 0.8]
    b.add_animation("Roam", [
        (leg_l, "rotation", t_roam, [
            quat_from_euler(26, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(-26, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(26, 0, 0),
        ]),
        (leg_r, "rotation", t_roam, [
            quat_from_euler(-26, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(26, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(-26, 0, 0),
        ]),
        (arm_l, "rotation", t_roam, [
            quat_from_euler(-24, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(24, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(-24, 0, 0),
        ]),
        (arm_r, "rotation", t_roam, [
            quat_from_euler(24, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(-24, 0, 0),
            quat_from_euler(0, 0, 0),
            quat_from_euler(24, 0, 0),
        ]),
        (body_node, "translation", t_roam, [
            [0.0, 0.0, 0.0],
            [0.0, 0.012, 0.0],
            [0.0, 0.0, 0.0],
            [0.0, 0.012, 0.0],
            [0.0, 0.0, 0.0],
        ]),
        (body_node, "rotation", t_roam, [
            quat_from_euler(0, 0, 3.5),
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, -3.5),
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 0, 3.5),
        ]),
    ])

    b.write_glb(out_path, root)


def build_reticle_glb(out_path: Path):
    """Luminous cyan-emerald 3D surface placement reticle optimized for XREAL AURA OST."""
    b = GlbBuilder()
    mat_cyan = b.add_material(
        "ReticleCyan",
        [0.20, 0.90, 1.0, 1.0],
        metallic=0.1,
        roughness=0.2,
        emissive=[0.18, 0.85, 0.98],
        double_sided=True,
    )
    mat_emerald = b.add_material(
        "ReticleEmerald",
        [0.20, 0.98, 0.68, 1.0],
        metallic=0.1,
        roughness=0.2,
        emissive=[0.15, 0.92, 0.62],
        double_sided=True,
    )

    root = b.add_node("ReticleRoot")
    parts = [
        # Outer 4 curved arcs
        build_flat_ring(mat_cyan, 0.112, 0.135, 0.002, 0.007, segments=12, arc_start_deg=12, arc_end_deg=78),
        build_flat_ring(mat_cyan, 0.112, 0.135, 0.002, 0.007, segments=12, arc_start_deg=102, arc_end_deg=168),
        build_flat_ring(mat_cyan, 0.112, 0.135, 0.002, 0.007, segments=12, arc_start_deg=192, arc_end_deg=258),
        build_flat_ring(mat_cyan, 0.112, 0.135, 0.002, 0.007, segments=12, arc_start_deg=282, arc_end_deg=348),
        # Inner emerald ring
        build_flat_ring(mat_emerald, 0.056, 0.070, 0.003, 0.007, segments=36),
        # Center bright dot
        build_ellipsoid(mat_emerald, 0.018, 0.005, 0.018, 0.0, 0.006, 0.0, stacks=6, slices=16),
    ]
    ring_mesh = b.add_mesh("ReticleMesh", parts)
    ring_node = b.add_node("ReticleRing", mesh_idx=ring_mesh)
    b.add_child(root, ring_node)

    t_spin = [0.0, 1.0, 2.0, 3.0, 4.0]
    b.add_animation("Pulse", [
        (ring_node, "rotation", t_spin, [
            quat_from_euler(0, 0, 0),
            quat_from_euler(0, 90, 0),
            quat_from_euler(0, 180, 0),
            quat_from_euler(0, 270, 0),
            quat_from_euler(0, 360, 0),
        ]),
    ])

    b.write_glb(out_path, root)


def build_pet_heart_glb(out_path: Path):
    """Lightweight emissive 3D heart (~5.5cm tall) with flanking golden sparkles."""
    b = GlbBuilder()
    mat_heart = b.add_material(
        "PetHeartPink",
        [1.0, 0.34, 0.56, 1.0],
        metallic=0.1,
        roughness=0.22,
        emissive=[0.95, 0.24, 0.48],
        double_sided=True,
    )
    mat_sparkle = b.add_material(
        "PetHeartGold",
        [1.0, 0.88, 0.38, 1.0],
        metallic=0.35,
        roughness=0.18,
        emissive=[0.98, 0.78, 0.25],
        double_sided=True,
    )

    root = b.add_node("PetHeartRoot")

    # Sculpted plump heart: two upper lobes + rounded tapered lower body
    heart_parts = [
        build_ellipsoid(mat_heart, 0.0155, 0.0155, 0.0105, -0.011, 0.012, 0.0, stacks=10, slices=14),
        build_ellipsoid(mat_heart, 0.0155, 0.0155, 0.0105, 0.011, 0.012, 0.0, stacks=10, slices=14),
        build_tapered_limb(mat_heart, (0.0, -0.025, 0.0), (-0.010, 0.008, 0.0), 0.004, 0.0145, slices=12),
        build_tapered_limb(mat_heart, (0.0, -0.025, 0.0), (0.010, 0.008, 0.0), 0.004, 0.0145, slices=12),
        build_ellipsoid(mat_heart, 0.019, 0.016, 0.011, 0.0, 0.001, 0.0, stacks=10, slices=14),
        # Tiny flanking golden sparkle orbs
        build_ellipsoid(mat_sparkle, 0.0048, 0.0048, 0.0048, -0.030, 0.018, 0.004, stacks=8, slices=10),
        build_ellipsoid(mat_sparkle, 0.0040, 0.0040, 0.0040, 0.028, 0.006, -0.003, stacks=8, slices=10),
    ]
    heart_mesh = b.add_mesh("PetHeartMesh", heart_parts)
    heart_node = b.add_node("PetHeartBody", mesh_idx=heart_mesh)
    b.add_child(root, heart_node)

    t_vals = [0.0, 0.5, 1.0]
    b.add_animation("Float", [
        (heart_node, "rotation", t_vals, [
            quat_from_euler(0, -10, 0),
            quat_from_euler(0, 10, 0),
            quat_from_euler(0, -10, 0),
        ]),
    ])

    b.write_glb(out_path, root)


def build_hand_touch_orb_glb(out_path: Path):
    """Subtle glowing touch aura (~2.2cm ring + soft core orb) for virtual hand contact."""
    b = GlbBuilder()
    mat_ring = b.add_material(
        "TouchOrbCyan",
        [0.32, 0.94, 1.0, 1.0],
        metallic=0.1,
        roughness=0.18,
        emissive=[0.24, 0.88, 0.98],
        double_sided=True,
    )
    mat_core = b.add_material(
        "TouchOrbGoldCore",
        [1.0, 0.90, 0.52, 1.0],
        metallic=0.15,
        roughness=0.15,
        emissive=[0.98, 0.82, 0.36],
        double_sided=True,
    )

    root = b.add_node("HandTouchOrbRoot")
    parts = [
        build_flat_ring(mat_ring, 0.0155, 0.022, -0.0018, 0.0018, segments=28),
        build_ellipsoid(mat_core, 0.0095, 0.0095, 0.0095, 0.0, 0.0, 0.0, stacks=10, slices=14),
    ]
    orb_mesh = b.add_mesh("HandTouchOrbMesh", parts)
    orb_node = b.add_node("HandTouchOrbNode", mesh_idx=orb_mesh)
    b.add_child(root, orb_node)

    b.write_glb(out_path, root)


def build_box(
    mat_idx: int,
    x0: float,
    y0: float,
    z0: float,
    x1: float,
    y1: float,
    z1: float,
) -> MeshPart:
    """Builds a 24-vertex flat-shaded axis-aligned box with outward CCW winding."""
    part = MeshPart(mat_idx)
    faces = [
        # +X (right)
        ([(x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1)], (1.0, 0.0, 0.0)),
        # -X (left)
        ([(x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)], (-1.0, 0.0, 0.0)),
        # +Y (top)
        ([(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)], (0.0, 1.0, 0.0)),
        # -Y (bottom)
        ([(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)], (0.0, -1.0, 0.0)),
        # +Z (front)
        ([(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)], (0.0, 0.0, 1.0)),
        # -Z (back)
        ([(x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)], (0.0, 0.0, -1.0)),
    ]
    for verts, normal in faces:
        base = len(part.positions)
        for v in verts:
            part.positions.append(v)
            part.normals.append(normal)
        part.indices.extend([base, base + 1, base + 2, base, base + 2, base + 3])
    return part


def build_shelf_plank_glb(out_path: Path):
    """Unified open-backed 2-tier 3D wooden display stand normalized to unit rack width 1.0."""
    b = GlbBuilder()
    mat_wood = b.add_material(
        "ShelfWalnut",
        [0.58, 0.38, 0.22, 1.0],
        metallic=0.05,
        roughness=0.58,
        emissive=[0.12, 0.07, 0.03],
    )
    mat_trim = b.add_material(
        "ShelfCyanTrim",
        [0.18, 0.88, 0.96, 1.0],
        metallic=0.25,
        roughness=0.22,
        emissive=[0.14, 0.72, 0.82],
    )
    mat_coaster_ring = b.add_material(
        "ShelfCoasterEmerald",
        [0.24, 0.92, 0.68, 1.0],
        metallic=0.20,
        roughness=0.24,
        emissive=[0.16, 0.72, 0.50],
        double_sided=True,
    )
    mat_coaster_gold = b.add_material(
        "ShelfCoasterGold",
        [0.92, 0.76, 0.38, 1.0],
        metallic=0.35,
        roughness=0.32,
        emissive=[0.18, 0.13, 0.05],
    )
    mat_bracket = b.add_material(
        "ShelfBronzeFrame",
        [0.44, 0.34, 0.26, 1.0],
        metallic=0.65,
        roughness=0.38,
        emissive=[0.07, 0.05, 0.03],
    )

    root = b.add_node("ShelfStandRoot")
    parts = [
        # Top walnut shelf plank (top surface at y = +0.040, generous centered depth z in [-0.180, +0.180])
        build_box(mat_wood, -0.485, 0.014, -0.180, 0.485, 0.040, 0.180),
        build_box(mat_trim, -0.485, 0.016, 0.175, 0.485, 0.038, 0.184),
        # Bottom walnut shelf plank (top surface at y = -0.340)
        build_box(mat_wood, -0.485, -0.366, -0.180, 0.485, -0.340, 0.180),
        build_box(mat_trim, -0.485, -0.364, 0.175, 0.485, -0.342, 0.184),
        # 4 slim brushed-bronze vertical corner posts (open-backed so real room shines through)
        build_box(mat_bracket, -0.492, -0.395, 0.135, -0.476, 0.105, 0.155),
        build_box(mat_bracket, -0.492, -0.395, -0.155, -0.476, 0.105, -0.135),
        build_box(mat_bracket, 0.476, -0.395, 0.135, 0.492, 0.105, 0.155),
        build_box(mat_bracket, 0.476, -0.395, -0.155, 0.492, 0.105, -0.135),
        # Slim side cross-ties connecting front & back posts at each shelf level
        build_box(mat_bracket, -0.492, 0.016, -0.135, -0.476, 0.036, 0.135),
        build_box(mat_bracket, 0.476, 0.016, -0.135, 0.492, 0.036, 0.135),
        build_box(mat_bracket, -0.492, -0.364, -0.135, -0.476, -0.344, 0.135),
        build_box(mat_bracket, 0.476, -0.364, -0.135, 0.492, -0.344, 0.135),
    ]

    # Flush circular emerald/gold coasters: 3 on top tier, 4 on bottom tier
    tier_layouts = [
        (0.040, (-0.32, 0.0, 0.32), 0.078, 0.092, 0.076),
        (-0.340, (-0.375, -0.125, 0.125, 0.375), 0.068, 0.080, 0.066),
    ]
    for top_y, coaster_xs, inner_r, outer_r, disc_r in tier_layouts:
        for cx in coaster_xs:
            cz = 0.0
            ring = build_flat_ring(mat_coaster_ring, inner_r, outer_r, top_y + 0.0005, top_y + 0.003, segments=32)
            ring.positions = [(p[0] + cx, p[1], p[2] + cz) for p in ring.positions]
            parts.append(ring)
            parts.append(
                build_ellipsoid(mat_coaster_gold, disc_r, 0.0013, disc_r, cx, top_y + 0.0016, cz, stacks=4, slices=24)
            )

    shelf_mesh = b.add_mesh("ShelfStandMesh", parts)
    shelf_node = b.add_node("ShelfStandNode", mesh_idx=shelf_mesh)
    b.add_child(root, shelf_node)

    b.write_glb(out_path, root)


# ---------------------------------------------------------------------------
# GLB Inspection Utility (for bounding box verification & self-test)
# ---------------------------------------------------------------------------
def inspect_glb(path: Path):
    data = path.read_bytes()
    magic, version, length = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67 and version == 2 and length == len(data), f"Invalid GLB header in {path}"
    jlen, jtype = struct.unpack_from("<II", data, 12)
    assert jtype == 0x4E4F534A
    gltf = json.loads(data[20:20 + jlen].decode("utf-8"))

    # Aggregate raw POSITION min/max across meshes for scale awareness
    mins = [1e9, 1e9, 1e9]
    maxs = [-1e9, -1e9, -1e9]
    for mesh in gltf.get("meshes", []):
        for prim in mesh.get("primitives", []):
            pos_acc = gltf["accessors"][prim["attributes"]["POSITION"]]
            if "min" in pos_acc and "max" in pos_acc:
                for k in range(3):
                    mins[k] = min(mins[k], pos_acc["min"][k])
                    maxs[k] = max(maxs[k], pos_acc["max"][k])
    ext = [round(maxs[k] - mins[k], 3) for k in range(3)]
    anims = [a.get("name", f"anim_{i}") for i, a in enumerate(gltf.get("animations", []))]
    print(f"  {path.name:14s} | {len(data):8d} bytes | meshes={len(gltf.get('meshes', []))} | nodes={len(gltf.get('nodes', []))} | bbox={ext} | anims={anims}")


# ---------------------------------------------------------------------------
# Mono 16-bit PCM .wav Synthesizer (22,050 Hz, 1 channel for SpatialSoundPool)
# ---------------------------------------------------------------------------
SAMPLE_RATE = 22050


def write_mono_wav(path: Path, samples: list[float]):
    path.parent.mkdir(parents=True, exist_ok=True)
    peak = max((abs(s) for s in samples), default=1.0)
    scale = 24000.0 / max(peak, 1e-5)
    pcm = bytearray()
    for s in samples:
        val = int(max(-32767, min(32767, s * scale)))
        pcm.extend(struct.pack("<h", val))
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SAMPLE_RATE)
        wf.writeframes(bytes(pcm))


def env_ad(t: float, dur: float, attack: float = 0.02, release: float = 0.06) -> float:
    if t < 0.0 or t > dur:
        return 0.0
    a = min(1.0, t / max(attack, 1e-4))
    r = min(1.0, (dur - t) / max(release, 1e-4))
    return a * r


def generate_sounds():
    # 1. fox_yip.wav: two bright playful rising yips
    n = int(SAMPLE_RATE * 0.52)
    fox = []
    for i in range(n):
        t = i / SAMPLE_RATE
        s = 0.0
        for start, dur, f0, f1 in [(0.02, 0.16, 620.0, 1280.0), (0.24, 0.22, 680.0, 1460.0)]:
            if start <= t <= start + dur:
                lt = t - start
                f = f0 + (f1 - f0) * (lt / dur)
                s += (math.sin(2 * math.pi * f * lt) + 0.35 * math.sin(4 * math.pi * f * lt)) * env_ad(lt, dur, 0.015, 0.06)
        fox.append(s)
    write_mono_wav(SOUNDS_DIR / "fox_yip.wav", fox)

    # 2. duck_quack.wav: cheerful double quack
    n = int(SAMPLE_RATE * 0.55)
    duck = []
    for i in range(n):
        t = i / SAMPLE_RATE
        s = 0.0
        for start, dur in [(0.02, 0.18), (0.26, 0.22)]:
            if start <= t <= start + dur:
                lt = t - start
                f0 = 330.0 - 70.0 * (lt / dur)
                # Nasal harmonic pulse
                wave_form = sum((1.0 / h) * math.sin(2 * math.pi * f0 * h * lt) for h in range(1, 7))
                s += wave_form * env_ad(lt, dur, 0.015, 0.07)
        duck.append(s)
    write_mono_wav(SOUNDS_DIR / "duck_quack.wav", duck)

    # 3. elephant_trumpet.wav: brassy majestic trumpet sweep
    n = int(SAMPLE_RATE * 0.85)
    ele = []
    phase = 0.0
    for i in range(n):
        t = i / SAMPLE_RATE
        p = t / 0.85
        f = 190.0 + 360.0 * math.sin(min(1.0, p * 1.4) * math.pi * 0.5) + 18.0 * math.sin(2 * math.pi * 9.0 * t)
        phase += 2 * math.pi * f / SAMPLE_RATE
        brass = math.sin(phase) + 0.6 * math.sin(2 * phase) + 0.35 * math.sin(3 * phase) + 0.2 * math.sin(4 * phase)
        ele.append(brass * env_ad(t, 0.85, 0.06, 0.20))
    write_mono_wav(SOUNDS_DIR / "elephant_trumpet.wav", ele)

    # 4. parrot_chirp.wav: vibrant tropical chirp + whistle trill
    n = int(SAMPLE_RATE * 0.62)
    par = []
    for i in range(n):
        t = i / SAMPLE_RATE
        s = 0.0
        for start, dur, f0, f1 in [(0.02, 0.12, 1450.0, 2350.0), (0.18, 0.12, 1750.0, 2700.0), (0.34, 0.24, 1950.0, 1450.0)]:
            if start <= t <= start + dur:
                lt = t - start
                vib = 90.0 * math.sin(2 * math.pi * 24.0 * lt)
                f = f0 + (f1 - f0) * (lt / dur) + vib
                s += (math.sin(2 * math.pi * f * lt) + 0.2 * math.sin(4 * math.pi * f * lt)) * env_ad(lt, dur, 0.012, 0.05)
        par.append(s)
    write_mono_wav(SOUNDS_DIR / "parrot_chirp.wav", par)

    # 5. turtle_splash.wav: gentle bubbling water drops
    n = int(SAMPLE_RATE * 0.60)
    tur = []
    for i in range(n):
        t = i / SAMPLE_RATE
        s = 0.0
        for start, dur, f0, f1 in [(0.02, 0.14, 420.0, 920.0), (0.16, 0.14, 580.0, 1180.0), (0.32, 0.18, 720.0, 1480.0)]:
            if start <= t <= start + dur:
                lt = t - start
                f = f0 + (f1 - f0) * (lt / dur) ** 1.6
                s += math.sin(2 * math.pi * f * lt) * env_ad(lt, dur, 0.008, 0.05)
        tur.append(s)
    write_mono_wav(SOUNDS_DIR / "turtle_splash.wav", tur)

    # 6. bunny_hop.wav: playful spring boing + squeak
    n = int(SAMPLE_RATE * 0.48)
    bun = []
    for i in range(n):
        t = i / SAMPLE_RATE
        s = 0.0
        if t < 0.25:
            f = 320.0 + 520.0 * (t / 0.25)
            s += math.sin(2 * math.pi * f * t) * env_ad(t, 0.25, 0.01, 0.08)
        if 0.22 <= t <= 0.44:
            lt = t - 0.22
            f = 980.0 + 480.0 * (lt / 0.22)
            s += math.sin(2 * math.pi * f * lt) * env_ad(lt, 0.22, 0.01, 0.08)
        bun.append(s)
    write_mono_wav(SOUNDS_DIR / "bunny_hop.wav", bun)

    # 7. place_pop.wav: crystalline spatial placement lock chime
    n = int(SAMPLE_RATE * 0.35)
    pop = []
    for i in range(n):
        t = i / SAMPLE_RATE
        thud = math.sin(2 * math.pi * 160.0 * t) * env_ad(t, 0.10, 0.004, 0.05)
        chime = (
            math.sin(2 * math.pi * 880.0 * t) * 0.6
            + math.sin(2 * math.pi * 1318.5 * t) * 0.45
        ) * env_ad(t, 0.34, 0.008, 0.18)
        pop.append(thud * 0.6 + chime)
    write_mono_wav(SOUNDS_DIR / "place_pop.wav", pop)


def generate_android_sound():
    """Friendly 4-note melodic droid chirp-boop (~0.48s, 22,050 Hz mono 16-bit PCM)."""
    n = int(SAMPLE_RATE * 0.48)
    samples = []
    # Cheerful rising-bouncing robotic melody
    notes = [
        (0.015, 0.085, 587.33, 659.25),   # D5 -> E5
        (0.115, 0.085, 783.99, 880.00),   # G5 -> A5
        (0.215, 0.095, 1046.50, 987.77),  # C6 -> B5
        (0.325, 0.140, 1174.66, 1567.98), # D6 -> G6 happy chirp
    ]
    for i in range(n):
        t = i / SAMPLE_RATE
        s = 0.0
        for start, dur, f0, f1 in notes:
            if start <= t <= start + dur:
                lt = t - start
                ratio = lt / dur
                f = f0 + (f1 - f0) * (ratio ** 1.15)
                tone = (
                    math.sin(2 * math.pi * f * lt) * 0.72
                    + math.sin(4 * math.pi * f * lt) * 0.20
                    + math.sin(6 * math.pi * f * lt) * 0.06
                )
                s += tone * env_ad(lt, dur, 0.008, dur * 0.42)
        samples.append(s)
    write_mono_wav(SOUNDS_DIR / "android_beep.wav", samples)


def generate_pet_chime_sound():
    """Gentle warm harp/chime harmonic (~0.35s) for affectionate stroking feedback."""
    n = int(SAMPLE_RATE * 0.35)
    chime = []
    notes = [(0.00, 0.24, 523.25), (0.06, 0.24, 659.25), (0.12, 0.22, 783.99)]
    for i in range(n):
        t = i / SAMPLE_RATE
        s = 0.0
        for start, dur, freq in notes:
            if start <= t <= start + dur:
                lt = t - start
                env = env_ad(lt, dur, 0.012, dur * 0.65)
                s += (
                    math.sin(2 * math.pi * freq * lt) * 0.72
                    + math.sin(4 * math.pi * freq * lt) * 0.20
                ) * env
        chime.append(s)
    write_mono_wav(SOUNDS_DIR / "pet_purr_chime.wav", chime)


def main():
    MODELS_DIR.mkdir(parents=True, exist_ok=True)
    SOUNDS_DIR.mkdir(parents=True, exist_ok=True)

    if "--elephant-and-turtle-only" in sys.argv[1:]:
        print("Rebuilding Elephant (seamless trunk) and Turtle models...")
        build_elephant_glb(MODELS_DIR / "elephant.glb")
        build_turtle_glb(MODELS_DIR / "turtle.glb")
        inspect_glb(MODELS_DIR / "elephant.glb")
        inspect_glb(MODELS_DIR / "turtle.glb")
        return

    if "--fox-and-elephant-only" in sys.argv[1:]:
        print("Updating Fox eyes and rebuilding Elephant model...")
        inject_fox_eyes(MODELS_DIR / "fox.glb")
        build_elephant_glb(MODELS_DIR / "elephant.glb")
        inspect_glb(MODELS_DIR / "fox.glb")
        inspect_glb(MODELS_DIR / "elephant.glb")
        return

    if "--android-and-shelf-only" in sys.argv[1:]:
        print("Generating Android Bot and 7-slot 3D display shelf assets...")
        build_android_bot_glb(MODELS_DIR / "android_bot.glb")
        build_shelf_plank_glb(MODELS_DIR / "shelf_plank.glb")
        inspect_glb(MODELS_DIR / "android_bot.glb")
        inspect_glb(MODELS_DIR / "shelf_plank.glb")
        print("Synthesizing android_beep.wav...")
        generate_android_sound()
        wav_path = SOUNDS_DIR / "android_beep.wav"
        with wave.open(str(wav_path), "rb") as wf:
            print(f"  {wav_path.name:22s} | ch={wf.getnchannels()} rate={wf.getframerate()} frames={wf.getnframes()}")
        return

    if "--shelf-assets-only" in sys.argv[1:]:
        print("Generating 3D display shelf asset...")
        build_shelf_plank_glb(MODELS_DIR / "shelf_plank.glb")
        inspect_glb(MODELS_DIR / "shelf_plank.glb")
        return

    if "--pet-assets-only" in sys.argv[1:]:
        print("Generating 3D petting feedback assets...")
        build_pet_heart_glb(MODELS_DIR / "pet_heart.glb")
        build_hand_touch_orb_glb(MODELS_DIR / "hand_touch_orb.glb")
        inspect_glb(MODELS_DIR / "pet_heart.glb")
        inspect_glb(MODELS_DIR / "hand_touch_orb.glb")
        print("Synthesizing pet_purr_chime.wav...")
        generate_pet_chime_sound()
        wav_path = SOUNDS_DIR / "pet_purr_chime.wav"
        with wave.open(str(wav_path), "rb") as wf:
            print(f"  {wav_path.name:22s} | ch={wf.getnchannels()} rate={wf.getframerate()} frames={wf.getnframes()}")
        return

    print("Downloading Khronos glTF 2.0 sample animals...")
    for filename, url in KHRONOS_MODELS.items():
        dst = MODELS_DIR / filename
        req = urllib.request.Request(url, headers={"User-Agent": "AuraWildXR-AssetBuilder/1.0"})
        with urllib.request.urlopen(req, timeout=30) as resp:
            dst.write_bytes(resp.read())
        print(f"  Downloaded {filename}")
    inject_fox_eyes(MODELS_DIR / "fox.glb")

    print("Generating articulated procedural PBR .glb models...")
    build_elephant_glb(MODELS_DIR / "elephant.glb")
    build_parrot_glb(MODELS_DIR / "parrot.glb")
    build_turtle_glb(MODELS_DIR / "turtle.glb")
    build_bunny_glb(MODELS_DIR / "bunny.glb")
    build_android_bot_glb(MODELS_DIR / "android_bot.glb")
    build_reticle_glb(MODELS_DIR / "reticle.glb")
    build_pet_heart_glb(MODELS_DIR / "pet_heart.glb")
    build_hand_touch_orb_glb(MODELS_DIR / "hand_touch_orb.glb")
    build_shelf_plank_glb(MODELS_DIR / "shelf_plank.glb")

    print("Validating all .glb assets:")
    for glb in sorted(MODELS_DIR.glob("*.glb")):
        inspect_glb(glb)

    print("Synthesizing 16-bit mono PCM .wav spatial sound effects...")
    generate_sounds()
    generate_android_sound()
    generate_pet_chime_sound()
    for wav in sorted(SOUNDS_DIR.glob("*.wav")):
        with wave.open(str(wav), "rb") as wf:
            print(f"  {wav.name:22s} | ch={wf.getnchannels()} rate={wf.getframerate()} frames={wf.getnframes()}")


if __name__ == "__main__":
    main()
