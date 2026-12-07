#!/usr/bin/env python3
"""
Builds the BodycamFX v2.0 Resource Pack assets (Minecraft 26.3 / Sodium 0.9.2+mc26.3 compatible):
- assets/bodycamfx/textures/misc/bodycam_lens.png (512x512 crisp wide-angle corner housing & optics)
- assets/bodycamfx/textures/font/hud_icons.png (64x32 bitmap atlas)
- dist/BodycamFX-RP.zip + SHA-1 digest.
"""

import hashlib
import os
import zipfile

import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
PACK_DIR = os.path.join(ROOT, "pack")
TEX_MISC = os.path.join(PACK_DIR, "assets", "bodycamfx", "textures", "misc")
TEX_FONT = os.path.join(PACK_DIR, "assets", "bodycamfx", "textures", "font")
DIST_ZIP = os.path.join(ROOT, "dist", "BodycamFX-RP.zip")


def smoothstep(edge0, edge1, x):
    t = np.clip((x - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def generate_lens_overlay():
    os.makedirs(TEX_MISC, exist_ok=True)
    w, h = 512, 512

    # Normalized [-1, 1] coordinates: edge midpoints r = 1.0, corners r = sqrt(2) ~= 1.414
    lin_x = np.linspace(-1.0, 1.0, w, dtype=np.float64)
    lin_y = np.linspace(-1.0, 1.0, h, dtype=np.float64)
    nx, ny = np.meshgrid(lin_x, lin_y)
    r = np.sqrt(nx * nx + ny * ny)
    angle = np.arctan2(ny, nx)

    arr = np.zeros((h, w, 4), dtype=np.float64)

    # 1. Outer lens perimeter tint (strictly zero for r < 0.84)
    perim_t = smoothstep(0.84, 1.08, r)
    perim_alpha = perim_t * 48.0
    arr[..., 0] = 10.0
    arr[..., 1] = 14.0
    arr[..., 2] = 20.0
    arr[..., 3] = perim_alpha

    # 2. Delicate frosted glass rim glint (0.88 <= r <= 1.08, stronger on diagonal arcs)
    rim_band = np.exp(-((r - 0.985) / 0.042) ** 2)
    glint_mod = 0.35 + 0.65 * np.maximum(0.0, np.cos(angle * 2.0 - 0.85))
    glint_alpha = rim_band * glint_mod * 36.0
    arr[..., 0] = np.where(glint_alpha > 0.5, arr[..., 0] * 0.4 + 170.0 * 0.6, arr[..., 0])
    arr[..., 1] = np.where(glint_alpha > 0.5, arr[..., 1] * 0.4 + 204.0 * 0.6, arr[..., 1])
    arr[..., 2] = np.where(glint_alpha > 0.5, arr[..., 2] * 0.4 + 235.0 * 0.6, arr[..., 2])
    arr[..., 3] = np.maximum(arr[..., 3], glint_alpha)

    # Sparse subtle micro-dust on outer glass rim only (r >= 0.88)
    rng = np.random.default_rng(26302)
    dust_mask = (r >= 0.88) & (r <= 1.08) & (rng.random((h, w)) < 0.0035)
    arr[dust_mask, 0] = 145.0
    arr[dust_mask, 1] = 165.0
    arr[dust_mask, 2] = 185.0
    arr[dust_mask, 3] = np.maximum(arr[dust_mask, 3], 24.0)

    # 3. 2.8mm wide-angle corner housing bevel (r > 1.08)
    bevel_t = smoothstep(1.08, 1.24, r)
    chamfer = np.exp(-((r - 1.095) / 0.014) ** 2)
    housing_alpha = np.where(r > 1.08, 52.0 + bevel_t * 172.0, 0.0)
    housing_r = np.where(r > 1.08, 8.0 + chamfer * 58.0, arr[..., 0])
    housing_g = np.where(r > 1.08, 10.0 + chamfer * 66.0, arr[..., 1])
    housing_b = np.where(r > 1.08, 13.0 + chamfer * 78.0, arr[..., 2])

    arr[..., 0] = np.where(r > 1.08, housing_r, arr[..., 0])
    arr[..., 1] = np.where(r > 1.08, housing_g, arr[..., 1])
    arr[..., 2] = np.where(r > 1.08, housing_b, arr[..., 2])
    arr[..., 3] = np.where(r > 1.08, np.maximum(arr[..., 3], housing_alpha), arr[..., 3])

    # 4. Corner Axon framing ticks (strictly in outer zone r >= 0.84)
    # Corner L-brackets at |nx|, |ny| in [0.64..0.78] => min r at (0.64, 0.77) is ~1.00 >= 0.84
    ax = np.abs(nx)
    ay = np.abs(ny)
    thickness = 0.008  # ~2px
    horiz_tick = (ax >= 0.635) & (ax <= 0.785) & (np.abs(ay - 0.775) <= thickness)
    vert_tick = (ay >= 0.635) & (ay <= 0.785) & (np.abs(ax - 0.775) <= thickness)
    tick_mask = (horiz_tick | vert_tick) & (r >= 0.84)
    apex_mask = tick_mask & (ax >= 0.745) & (ay >= 0.745)

    arr[tick_mask, 0] = 228.0
    arr[tick_mask, 1] = 236.0
    arr[tick_mask, 2] = 244.0
    arr[tick_mask, 3] = 135.0

    # Subtle Axon amber accent on corner bracket apexes
    arr[apex_mask, 0] = 255.0
    arr[apex_mask, 1] = 198.0
    arr[apex_mask, 2] = 56.0
    arr[apex_mask, 3] = 165.0

    # 5. Tiny top-right REC indicator dot at (nx = +0.76, ny = -0.68), r ~= 1.02 >= 0.84
    dot_dx = nx - 0.76
    dot_dy = ny - (-0.68)
    dot_dist = np.sqrt(dot_dx * dot_dx + dot_dy * dot_dy)

    halo_mask = (dot_dist <= 0.044) & (r >= 0.84)
    halo_strength = np.clip(1.0 - dot_dist / 0.044, 0.0, 1.0) ** 2
    arr[halo_mask, 0] = np.maximum(arr[halo_mask, 0], 235.0)
    arr[halo_mask, 1] = np.where(dot_dist[halo_mask] > 0.022, 34.0, arr[halo_mask, 1])
    arr[halo_mask, 2] = np.where(dot_dist[halo_mask] > 0.022, 34.0, arr[halo_mask, 2])
    arr[halo_mask, 3] = np.maximum(arr[halo_mask, 3], halo_strength[halo_mask] * 78.0)

    core_mask = (dot_dist <= 0.022) & (r >= 0.84)
    core_edge = 1.0 - smoothstep(0.015, 0.022, dot_dist)
    arr[core_mask, 0] = 248.0
    arr[core_mask, 1] = 44.0 + 70.0 * np.clip(1.0 - dot_dist[core_mask] / 0.014, 0.0, 1.0)
    arr[core_mask, 2] = 44.0 + 60.0 * np.clip(1.0 - dot_dist[core_mask] / 0.014, 0.0, 1.0)
    arr[core_mask, 3] = np.maximum(arr[core_mask, 3], core_edge[core_mask] * 230.0)

    # Strictly enforce 100% transparent center (r < 0.84)
    arr[r < 0.84] = [0.0, 0.0, 0.0, 0.0]

    out_rgba = np.clip(np.rint(arr), 0, 255).astype(np.uint8)
    assert np.all(out_rgba[r < 0.84, 3] == 0), "Center r < 0.84 must remain strictly alpha = 0"

    Image.fromarray(out_rgba, mode="RGBA").save(os.path.join(TEX_MISC, "bodycam_lens.png"))


def draw_icon(canvas, col, row, pixels):
    ox, oy = col * 8, row * 8
    for py, line in enumerate(pixels):
        for px, ch in enumerate(line):
            if ch != ".":
                canvas[oy + py, ox + px] = PALETTE[ch]


PALETTE = {
    "R": [235, 42, 42, 255],
    "r": [140, 24, 24, 255],
    "D": [95, 102, 110, 255],
    "W": [240, 244, 248, 255],
    "A": [255, 200, 48, 255],
    "G": [76, 225, 115, 255],
    "Y": [245, 210, 62, 255],
    "B": [62, 178, 255, 255],
    "K": [35, 39, 46, 230],
}


def generate_hud_icons():
    os.makedirs(TEX_FONT, exist_ok=True)
    canvas = np.zeros((32, 64, 4), dtype=np.uint8)

    draw_icon(canvas, 1, 0, [
        "........",
        "..RRRR..",
        ".RRRRRR.",
        ".RRRRRR.",
        ".RRRRRR.",
        ".RRRRRR.",
        "..RRRR..",
        "........",
    ])
    draw_icon(canvas, 2, 0, [
        "........",
        "..DDDD..",
        ".D....D.",
        ".D....D.",
        ".D....D.",
        ".D....D.",
        "..DDDD..",
        "........",
    ])
    draw_icon(canvas, 3, 0, [
        ".AAAAAA.",
        "AKKKKKKA",
        "AKWWWWKA",
        "AKWAAWKA",
        "AKWWWWKA",
        ".AKWWKA.",
        "..AAAA..",
        "........",
    ])

    draw_icon(canvas, 0, 1, ["..WWWW..", ".GGGGGG.", ".GGGGGG.", ".GGGGGG.", ".GGGGGG.", ".GGGGGG.", ".WWWWWW.", "........"])
    draw_icon(canvas, 1, 1, ["..WWWW..", ".WKKKKW.", ".GGGGGG.", ".GGGGGG.", ".GGGGGG.", ".GGGGGG.", ".WWWWWW.", "........"])
    draw_icon(canvas, 2, 1, ["..WWWW..", ".WKKKKW.", ".WKKKKW.", ".YYYYYY.", ".YYYYYY.", ".YYYYYY.", ".WWWWWW.", "........"])
    draw_icon(canvas, 3, 1, ["..WWWW..", ".WKKKKW.", ".WKKKKW.", ".WKKKKW.", ".YYYYYY.", ".YYYYYY.", ".WWWWWW.", "........"])
    draw_icon(canvas, 4, 1, ["..WWWW..", ".WKKKKW.", ".WKKKKW.", ".WKKKKW.", ".WKKKKW.", ".RRRRRR.", ".WWWWWW.", "........"])

    draw_icon(canvas, 0, 2, ["........", "........", "........", "........", "........", ".R......", ".R......", "........"])
    draw_icon(canvas, 1, 2, ["........", "........", "........", "........", "...Y....", ".Y.Y....", ".Y.Y....", "........"])
    draw_icon(canvas, 2, 2, ["........", "........", ".....G..", ".....G..", "...G.G..", ".G.G.G..", ".G.G.G..", "........"])
    draw_icon(canvas, 3, 2, [".......B", ".......B", ".....B.B", ".....B.B", "...B.B.B", ".B.B.B.B", ".B.B.B.B", "........"])
    draw_icon(canvas, 7, 2, ["R......R", ".R....R.", "..R..R..", "...RR...", "...RR...", "..R..R..", ".R....R.", "R......R"])

    for idx in range(8):
        rows = []
        active_h = idx + 1
        for y in range(8):
            dist_from_bottom = 7 - y
            ch = ("R" if idx >= 6 else ("Y" if idx >= 4 else "B")) if dist_from_bottom < active_h else "."
            rows.append(f".{ch}{ch}.{ch}{ch}.")
        draw_icon(canvas, idx, 3, rows)

    Image.fromarray(canvas, mode="RGBA").save(os.path.join(TEX_FONT, "hud_icons.png"))


def build_zip():
    os.makedirs(os.path.dirname(DIST_ZIP), exist_ok=True)
    with zipfile.ZipFile(DIST_ZIP, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for base, _, files in os.walk(PACK_DIR):
            for fn in sorted(files):
                full = os.path.join(base, fn)
                rel = os.path.relpath(full, PACK_DIR)
                zf.write(full, rel)
    with open(DIST_ZIP, "rb") as f:
        sha1 = hashlib.sha1(f.read()).hexdigest()
    print(f"Built {DIST_ZIP} ({os.path.getsize(DIST_ZIP)} bytes), sha1={sha1}")


if __name__ == "__main__":
    generate_lens_overlay()
    generate_hud_icons()
    build_zip()
