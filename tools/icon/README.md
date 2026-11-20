# 简洛桌面图标（基于用户提供的设计稿处理）

设计稿：`src/source.png`（1536px 渲染图，带深色展示底与 3D 外阴影）。
内部画面完整保留：米白圆角底、深蓝色横条 + 两个圆形透镜（青色辉光）、
灰色屏幕（右下角青色辉光）。

## 处理内容

1. 按测量到的图标边界裁切，向内缩 12px，去掉渲染图自带的斜面/外阴影脏边。
2. 缩放到 1024，轻微 Unsharp Mask（1.1 / 35% / 3）找回清晰度。
3. 用 4 倍超采样的圆角矩形重建 alpha（半径 170），得到干净、一致的圆角轮廓。
4. 预乘 alpha 缩放到各密度，边缘不出现黑边/色晕。
5. 输出深/浅底预览与尺寸对照。

不改构图、不改配色、不改辉光位置；只做"从渲染稿到可发布图标"的清理。

## 生成

```bash
cd tools/icon
python process_icon.py --out out
```

依赖 Python 3 + numpy + Pillow。若以后换设计稿，改 `process_icon.py` 顶部的
`BBOX` / `INSET` / `RADIUS` 三个常量即可。

## 尺寸

| 目录 | 尺寸 |
| --- | --- |
| `mipmap-mdpi` | 48 |
| `mipmap-hdpi` | 72 |
| `mipmap-xhdpi` | 96 |
| `mipmap-xxhdpi` | 144 |
| `mipmap-xxxhdpi` | 192 |

`out/`：1024 主稿、各尺寸、深浅底预览、尺寸对照。
