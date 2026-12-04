"""Generates the lunar surface of Electric Eel's Moon color scheme: an original, procedural texture (no photo).

Usage: python3 -I gen_moon.py <out.webp> [preview.png]
A height map of rolling terrain and craters (power-law sizes, bowls with raised rims, old ones worn down) lit from the
upper left as a hill shade, on a cool grey with darker maria. Seeded: the same image every run.
"""
import sys

import numpy as np
from PIL import Image

OUT_W, OUT_H = 1920, 1080
SS = 1.25  # rendered larger, then scaled down for smooth edges
W, H = int(OUT_W * SS), int(OUT_H * SS)
rng = np.random.default_rng(20261202)


def noise(cells_x, amplitude):
    """Smooth value noise: a random grid of cells_x across, scaled up bicubically."""
    cells_y = max(2, round(cells_x * H / W))
    grid = rng.random((cells_y + 3, cells_x + 3)).astype(np.float32)
    img = Image.fromarray(grid, mode="F").resize((W + 3 * W // cells_x, H + 3 * H // cells_y), Image.BICUBIC)
    a = np.asarray(img)[W // cells_x:W // cells_x + H, W // cells_x:W // cells_x + W]
    return (a - 0.5) * amplitude


def fbm(octaves):
    return sum(noise(c, a) for c, a in octaves)


# Terrain: broad swells and fine roughness, in pixels of height
height = fbm([(3, 90), (6, 50), (12, 26), (24, 12), (48, 5), (96, 2.0), (192, 0.9), (384, 0.4)]).astype(np.float32)
# Ridges: folds of old basins and lava flows
# A soft |n|: a hard one creases along the zero lines
ridged = sum(a * (1 - 2 * np.sqrt(noise(c, 1.0) ** 2 + 0.004)) for c, a in [(5, 22), (11, 12), (23, 6)])
height += ridged.astype(np.float32)


def crater(cx, cy, r, wear):
    """A bowl below the ground with a raised rim and ejecta fading outward; wear (0 fresh .. 1 old) softens it."""
    ext = int(r * 2.6) + 2
    x0, x1 = max(0, int(cx) - ext), min(W, int(cx) + ext)
    y0, y1 = max(0, int(cy) - ext), min(H, int(cy) + ext)
    if x0 >= x1 or y0 >= y1:
        return
    yy, xx = np.mgrid[y0:y1, x0:x1].astype(np.float32)
    # Slightly elliptical, at a random angle
    t = rng.uniform(0, np.pi)
    e = rng.uniform(0.9, 1.1)
    dx, dy = xx - cx, yy - cy
    u = (dx * np.cos(t) + dy * np.sin(t)) * e
    v = (-dx * np.sin(t) + dy * np.cos(t)) / e
    d = np.sqrt(u * u + v * v) / r

    depth = r * rng.uniform(0.32, 0.42) * (1 - 0.65 * wear)
    rim = r * 0.11 * (1 - 0.7 * wear)
    floor = 0.55 if r > 40 else 0.0  # big ones have flat floors
    inside = np.clip(d, floor, 1)
    bowl = ((inside - floor) / (1 - floor)) ** 2 - 1  # -1 at the floor, 0 at the rim
    h = np.where(d < 1, bowl * depth + rim, rim * np.exp(-(d - 1) * 3.2))
    # Worn ones: soft walls, a low wide rim
    if wear > 0.5:
        k = (wear - 0.5) * 2
        soft = np.where(d < 1.6, -depth * 0.8 * np.exp(-(d / 0.75) ** 2) + rim * 0.6 * np.exp(-((d - 1.05) / 0.35) ** 2), 0)
        h = h * (1 - k) + soft * k
    # Central peak in the biggest fresh ones
    if r > 55 and wear < 0.5:
        h = h + depth * 0.45 * np.exp(-(d / 0.16) ** 2)
    fade = np.clip((2.6 - d) / 0.6, 0, 1)  # no hard edge at the window
    height[y0:y1, x0:x1] += (h * fade).astype(np.float32)


# Power-law sizes: many small, few big. Older (earlier) ones are more worn; later ones land on top.
radii = []
for r_min, r_max, n in [(70, 160, 7), (32, 70, 30), (14, 32, 110), (6, 14, 520), (2.5, 6, 1500)]:
    radii += list(rng.uniform(r_min, r_max, n))
order = rng.permutation(len(radii))
for i, k in enumerate(order):
    r = radii[k] * SS
    age = 1 - i / len(order)
    crater(rng.uniform(-r, W + r), rng.uniform(-r, H + r), r, min(1, age * rng.uniform(0.5, 1.6)))

# Hill shade, lit from the upper left, low over the horizon
gy, gx = np.gradient(height)
az, alt = np.radians(315), np.radians(32)
lx, ly, lz = np.cos(alt) * np.cos(az), -np.cos(alt) * np.sin(az), np.sin(alt)
lx, ly = -abs(lx), -abs(ly)  # from the left and from above (screen y grows down)
nz = 1 / np.sqrt(gx * gx + gy * gy + 1)
shade = np.clip((-gx * lx - gy * ly + lz) * nz, 0, 1)

# Albedo: darker maria and soft brightness variation
albedo = 1 + fbm([(2, 0.35), (5, 0.22), (11, 0.12), (40, 0.06)])
albedo -= 0.22 * np.clip(noise(3, 3.0), 0, 1)

value = np.clip(shade * albedo * 1.08, 0, 1) ** 1.15
# Cool grey: dark slate to pale blue-white
dark = np.array([46, 49, 62], np.float32)
light = np.array([226, 229, 238], np.float32)
rgb = dark + (light - dark) * value[..., None]
img = Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8), "RGB").resize((OUT_W, OUT_H), Image.LANCZOS)
img.save(sys.argv[1], "WEBP", quality=82, method=6)
if len(sys.argv) > 2:
    img.save(sys.argv[2])
