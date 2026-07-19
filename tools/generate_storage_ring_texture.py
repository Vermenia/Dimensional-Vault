"""Generate the Storage Ring's 16x16 Minecraft item texture."""

from __future__ import annotations

import binascii
import struct
import zlib
from pathlib import Path


WIDTH = 16
HEIGHT = 16
OUTPUT = Path(__file__).parents[1] / "src/main/resources/assets/dimensionalvault/textures/item/storage_ring.png"


def chunk(kind: bytes, payload: bytes) -> bytes:
    body = kind + payload
    return struct.pack(">I", len(payload)) + body + struct.pack(">I", binascii.crc32(body) & 0xFFFFFFFF)


def write_png(path: Path, pixels: list[list[tuple[int, int, int, int]]]) -> None:
    scanlines = b"".join(b"\x00" + b"".join(bytes(pixel) for pixel in row) for row in pixels)
    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", WIDTH, HEIGHT, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(scanlines, 9))
        + chunk(b"IEND", b"")
    )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)


def main() -> None:
    transparent = (0, 0, 0, 0)
    pixels = [[transparent for _ in range(WIDTH)] for _ in range(HEIGHT)]

    outline = (43, 25, 62, 255)
    shadow = (116, 63, 35, 255)
    gold = (220, 152, 48, 255)
    highlight = (255, 220, 104, 255)
    violet = (107, 55, 184, 255)
    bright_violet = (185, 105, 255, 255)
    dimensional = (93, 228, 255, 255)
    shine = (224, 255, 255, 255)

    def paint(color: tuple[int, int, int, int], coordinates: set[tuple[int, int]]) -> None:
        for x, y in coordinates:
            pixels[y][x] = color

    # Dark silhouette keeps the icon readable against both light and dark GUIs.
    paint(outline, {
        (6, 1), (7, 1), (8, 1), (9, 1),
        (5, 2), (10, 2), (4, 3), (11, 3),
        (3, 4), (12, 4), (2, 5), (13, 5),
        (2, 6), (13, 6), (2, 7), (13, 7),
        (2, 8), (13, 8), (2, 9), (13, 9),
        (3, 10), (12, 10), (3, 11), (12, 11),
        (4, 12), (11, 12), (5, 13), (6, 13),
        (7, 14), (8, 14), (9, 13), (10, 13),
    })

    # Gold ring body and socket.
    paint(shadow, {
        (4, 4), (11, 4), (3, 5), (12, 5), (3, 6), (12, 6),
        (3, 7), (12, 7), (3, 8), (12, 8), (3, 9), (12, 9),
        (4, 10), (11, 10), (4, 11), (11, 11), (5, 12),
        (6, 12), (9, 12), (10, 12), (7, 13), (8, 13),
    })
    paint(gold, {
        (5, 3), (10, 3), (4, 5), (11, 5), (4, 6), (11, 6),
        (4, 7), (11, 7), (4, 8), (11, 8), (4, 9), (11, 9),
        (5, 10), (10, 10), (5, 11), (10, 11), (6, 12),
        (7, 12), (8, 12), (9, 12),
    })
    paint(highlight, {
        (5, 4), (4, 6), (4, 7), (5, 10), (6, 11), (7, 12),
    })

    # Faceted dimensional gem.
    paint(violet, {
        (6, 2), (7, 2), (8, 2), (9, 2),
        (5, 3), (6, 3), (7, 3), (8, 3), (9, 3), (10, 3),
        (6, 4), (7, 4), (8, 4), (9, 4),
        (7, 5), (8, 5),
    })
    paint(bright_violet, {(6, 2), (6, 3), (7, 3), (7, 4)})
    paint(dimensional, {(8, 2), (9, 2), (8, 3), (9, 3), (8, 4)})
    paint(shine, {(7, 2), (8, 2)})

    write_png(OUTPUT, pixels)
    print(f"Generated {OUTPUT}")


if __name__ == "__main__":
    main()
