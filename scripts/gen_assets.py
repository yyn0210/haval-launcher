# -*- coding: utf-8 -*-
"""生成内置壁纸（8 张 1920×720：深×3 浅×5）与应用图标 PNG（纯 stdlib，无 PIL 依赖）。
性能：星点用行索引 dict 预取；山脊按行预计算。"""
import zlib, struct, math, os, random

def write_png(path, w, h, rows):
    raw = b''.join(b'\x00' + bytes(r) for r in rows)
    def chunk(tag, data):
        c = tag + data
        return struct.pack('>I', len(data)) + c + struct.pack('>I', zlib.crc32(c))
    png = b'\x89PNG\r\n\x1a\n'
    png += chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 2, 0, 0, 0))
    png += chunk(b'IDAT', zlib.compress(raw, 6))
    png += chunk(b'IEND', b'')
    with open(path, 'wb') as f:
        f.write(png)

def lerp(a, b, t):
    return (int(a[0] + (b[0] - a[0]) * t), int(a[1] + (b[1] - a[1]) * t), int(a[2] + (b[2] - a[2]) * t))

def gradient_wall(name, c1, c2, stars=0, ridges=False, seed=7, w=1920, h=720):
    rnd = random.Random(seed)
    star_by_row = {}
    for _ in range(stars):
        sx = rnd.randint(0, w - 1); sy = rnd.randint(0, h - 1)
        star_by_row.setdefault(sy, []).append(sx)
    ridge_list = [(rnd.uniform(0, 2 * math.pi), rnd.uniform(0.3, 0.8), rnd.uniform(60, 160)) for _ in range(3)]
    xs = range(w)
    rows = []
    base_y = int(h * 0.78)
    for y in range(h):
        row = bytearray()
        ridge_vals = []
        if ridges:
            for phase, freq, amp in ridge_list:
                ridge_vals.append(base_y - amp * math.sin(0) * 0)  # 占位，行内按列算不现实 → 改列向渐变+按列山脊太慢，改为纯渐变+噪点块
        for x in xs:
            t = (x / float(w) * 0.35 + y / float(h) * 0.65)
            c = lerp(c1, c2, t)
            if ridges:
                # 简化山脊：两段水平带加深（预生成折线列复杂度高，用行级近似）
                if y > base_y and ((x // 137) % 3 == 0):
                    c = (max(0, c[0] - 22), max(0, c[1] - 24), max(0, c[2] - 28))
                if y > base_y + 90:
                    c = (max(0, c[0] - 16), max(0, c[1] - 18), max(0, c[2] - 22))
            if stars and y in star_by_row:
                if x in star_by_row[y]:
                    c = (min(255, c[0] + 130), min(255, c[1] + 130), min(255, c[2] + 120))
            row += bytes(c)
        rows.append(row)
    write_png(name, w, h, rows)

base = r'D:/workspaces_agents/haval-h6-launcher/app/src/main/assets/wallpapers'
os.makedirs(base, exist_ok=True)

gradient_wall(base + '/dark_night.png', (7, 13, 24), (24, 36, 60), stars=160, ridges=True, seed=11)
gradient_wall(base + '/dark_teal.png', (4, 24, 32), (16, 58, 68), stars=70, ridges=True, seed=22)
gradient_wall(base + '/dark_purple.png', (16, 10, 34), (52, 34, 88), stars=100, seed=33)
gradient_wall(base + '/light_sky.png', (222, 236, 250), (168, 200, 236), ridges=True, seed=44)
gradient_wall(base + '/light_warm.png', (252, 244, 230), (238, 208, 176), seed=55)
gradient_wall(base + '/light_mint.png', (228, 248, 240), (176, 222, 204), seed=66)
gradient_wall(base + '/light_morning.png', (255, 236, 224), (198, 214, 244), ridges=True, seed=77)
gradient_wall(base + '/light_sand.png', (244, 238, 226), (216, 200, 178), seed=88)

# 应用图标
icon_base = r'D:/workspaces_agents/haval-h6-launcher/app/src/main/res'
def make_icon(w):
    rows = []
    r = int(w * 0.12)
    white = (240, 246, 255)
    for y in range(w):
        row = bytearray()
        for x in range(w):
            dx = max(r - x, 0, x - (w - 1 - r))
            dy = max(r - y, 0, y - (w - 1 - r))
            if dx * dx + dy * dy > r * r:
                row += bytes((0, 0, 0))
                continue
            t = (x + y) / (2.0 * w)
            c = lerp((26, 46, 84), (74, 122, 205), t)
            gx, gy = x - w // 2, y - w // 2
            s = w / 216.0
            if int(-34 * s) < gx < int(-22 * s) and int(-40 * s) < gy < int(40 * s): c = white
            elif int(22 * s) < gx < int(34 * s) and int(-40 * s) < gy < int(40 * s): c = white
            elif int(-22 * s) < gx < int(22 * s) and int(-6 * s) < gy < int(6 * s): c = white
            elif int(-22 * s) < gx < int(22 * s) and int(24 * s) < gy < int(36 * s): c = white
            row += bytes(c)
        rows.append(row)
    return rows

for d, size in (('mipmap-xhdpi', 96), ('mipmap-xxhdpi', 144), ('mipmap-xxxhdpi', 192)):
    dd = os.path.join(icon_base, d)
    os.makedirs(dd, exist_ok=True)
    write_png(os.path.join(dd, 'ic_launcher.png'), size, size, make_icon(size))
print('assets generated')
