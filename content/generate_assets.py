#!/usr/bin/env python3
"""Genera iconos y banner de TV PNG sin dependencias externas."""

from __future__ import annotations

import struct
import zlib
from pathlib import Path

RES = Path(__file__).resolve().parents[1] / "android" / "app" / "src" / "main" / "res"

BG = (15, 23, 42, 255)      # #0F172A
ACCENT = (56, 189, 248, 255)  # #38BDF8
WHITE = (248, 250, 252, 255)


def png_bytes(width: int, height: int, pixel_fn) -> bytes:
    rows = bytearray()
    for y in range(height):
        rows.append(0)  # filtro None
        for x in range(width):
            rows.extend(pixel_fn(x, y, width, height))
    chunk = lambda tag, data: (
        struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    )
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(rows), 9)) + chunk(b"IEND", b"")


def icon_pixel(x: int, y: int, w: int, h: int) -> tuple[int, int, int, int]:
    # Margen transparente para cumplir la guia de iconos adaptativos de Android
    nx, ny = x / w, y / h
    if not (0.10 <= nx <= 0.90 and 0.10 <= ny <= 0.90):
        return (0, 0, 0, 0)
    # Triangulo de play centrado
    if 0.34 <= nx <= 0.72 and abs(ny - 0.5) <= (nx - 0.34) * 0.60:
        return WHITE
    # Barra inferior de acento
    if 0.75 <= ny <= 0.81 and 0.22 <= nx <= 0.78:
        return ACCENT
    return BG


def banner_pixel(x: int, y: int, w: int, h: int) -> tuple[int, int, int, int]:
    nx, ny = x / w, y / h
    # Play a la izquierda
    cx, cy = 0.24, 0.5
    dx, dy = nx - cx, ny - cy
    if 0.0 <= dx <= 0.13 and abs(dy) <= (0.13 - dx) * 0.62:
        return WHITE
    # Tres barras a la derecha (simulo "TV")
    for i, length in enumerate((0.34, 0.26, 0.30)):
        by = 0.36 + i * 0.12
        if by <= ny <= by + 0.055 and 0.46 <= nx <= 0.46 + length:
            return ACCENT if i == 1 else WHITE
    return BG


def main() -> int:
    targets = [
        (RES / "drawable-nodpi" / "tv_banner.png", 320, 180, banner_pixel),
        (RES / "mipmap-mdpi" / "ic_launcher.png", 48, 48, icon_pixel),
        (RES / "mipmap-hdpi" / "ic_launcher.png", 72, 72, icon_pixel),
        (RES / "mipmap-xhdpi" / "ic_launcher.png", 96, 96, icon_pixel),
        (RES / "mipmap-xxhdpi" / "ic_launcher.png", 144, 144, icon_pixel),
    ]
    for path, w, h, fn in targets:
        path.parent.mkdir(parents=True, exist_ok=True)
        data = png_bytes(w, h, fn)
        path.write_bytes(data)
        assert data[:8] == b"\x89PNG\r\n\x1a\n"
        assert struct.unpack(">II", data[16:24]) == (w, h)
        print(f"OK {path.relative_to(RES.parents[2])} ({w}x{h})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
