"""Genera los assets del logo de PKG BRIDGE desde la imagen fuente.

Uso:
    python tools/prepare_logo.py "C:/ruta/logo nuevo de .png"

Salidas (app/src/main/res):
    drawable-nodpi/ic_launcher_fg.png   capa foreground del icono adaptativo (432x432)
    drawable-nodpi/ic_brand.png         marca para la cabecera del home (256x256, esquinas redondeadas)
    drawable-nodpi/ic_splash_logo.png   lockup completo para el splash y Ajustes (640x640)
"""

import sys
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"


def rounded(img: Image.Image, size: int, radius_ratio: float = 0.22) -> Image.Image:
    """Redimensiona y redondea las esquinas sobre fondo transparente."""
    art = img.convert("RGBA").resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        (0, 0, size - 1, size - 1), radius=int(size * radius_ratio), fill=255
    )
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(art, (0, 0), mask)
    return out


def centered(img: Image.Image, canvas: int, content: int) -> Image.Image:
    """Coloca la marca centrada dentro de un lienzo transparente."""
    out = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    art = rounded(img, content)
    offset = (canvas - content) // 2
    out.paste(art, (offset, offset), art)
    return out


def main() -> None:
    source = Path(sys.argv[1] if len(sys.argv) > 1 else r"C:\Users\Admin\Desktop\logo nuevo de .png")
    if not source.exists():
        raise SystemExit(f"No existe la imagen fuente: {source}")

    art = Image.open(source).convert("RGBA")
    RES.mkdir(parents=True, exist_ok=True)

    # Icono adaptativo: el arte completo dentro de la zona segura (66 % del lienzo).
    centered(art, 432, 288).save(RES / "ic_launcher_fg.png")

    # Marca de cabecera y pantalla de Ajustes.
    rounded(art, 256).save(RES / "ic_brand.png")

    # Lockup para splash.
    rounded(art, 640).save(RES / "ic_splash_logo.png")

    for name in ("ic_launcher_fg.png", "ic_brand.png", "ic_splash_logo.png"):
        target = RES / name
        print(f"{name}: {target.stat().st_size} bytes")


if __name__ == "__main__":
    main()
