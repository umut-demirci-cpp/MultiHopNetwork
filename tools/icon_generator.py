"""
Hoppidik uygulama ikonunun üreteci.

Logo: solda dikey çubuk, ondan çıkıp sağa dönen ok başlı yay (zıplama),
ortada halka ve nokta (hedef), halkanın sapı ile birlikte "hp".

Ölçüler, 1024x1024'lük logo çiziminden alınmıştır; ikon için Android'in
108x108'lik uyarlanabilir ikon alanına ölçeklenir. Logo, maskelenince
kesilmesin diye ortadaki 66 birimlik güvenli dairenin içinde kalır.

Şimdilik siyah-beyaz: beyaz zemin üzerinde siyah logo.

Kullanım (proje kökünden):
    python3 tools/icon_generator.py app/src/main/res/drawable [önizleme.svg]

Üretilen dosyalar: ic_launcher_foreground.xml, ic_launcher_background.xml,
ic_launcher_monochrome.xml ve başlıktaki ic_logo.xml. Renk veya şekil değişikliği bu dosyada yapılır.
"""
import math, sys

out = sys.argv[1]
preview = sys.argv[2] if len(sys.argv) > 2 else None

LOGO_COLOR = "#FF000000"
BACKGROUND = "#FFFFFFFF"

# --- Logo ölçüleri (1024'lük çizimde) ---
W = 87                     # bütün çizgilerin kalınlığı
CENTER = (515, 580)        # halkanın ve yayın merkezi
ARC_R = 338.5              # yayın orta çizgisinin yarıçapı
ARC_END_DEG = 35.5         # yay, yatayın bu kadar üstünde biter (ok başında)
RING_R = 173.5             # halkanın orta çizgisinin yarıçapı
DOT_R = 62                 # ortadaki nokta
BAR_X, BAR_TOP, BAR_BOTTOM = 176.5, 168, 855     # soldaki çubuk
STEM_X, STEM_TOP = 341.5, 580                    # halkanın sapı
ARROW = [(690, 453), (890, 312), (865, 490)]     # ok başı üçgeni

# --- 1024'lük çizimden 108'lik ikon alanına ---
LOGO_MID = (511.5, 511.5)
# En uzak noktalar soldaki çubuğun yuvarlak uçları: merkezden 523,5 birim.
SCALE = 33 / 523.5

def p(x, y):
    return (54 + (x - LOGO_MID[0]) * SCALE, 54 + (y - LOGO_MID[1]) * SCALE)

def s(v):
    return v * SCALE

def f(v):
    return f"{v:.3f}".rstrip("0").rstrip(".")

def pt(x, y):
    a, b = p(x, y)
    return f"{f(a)},{f(b)}"

# Çizgi (stroke) olarak çizilen parçalar: (yol, uç biçimi)
strokes = []
# Soldaki çubuk.
strokes.append((f"M{pt(BAR_X, BAR_TOP)} L{pt(BAR_X, BAR_BOTTOM)}", "round"))
# Halkanın sapı.
strokes.append((f"M{pt(STEM_X, STEM_TOP)} L{pt(STEM_X, BAR_BOTTOM)}", "round"))
# Yay: soldan başlar, üstten geçer, sağ üstte ok başında biter.
cx, cy = CENTER
a = math.radians(ARC_END_DEG)
end = (cx + ARC_R * math.cos(a), cy - ARC_R * math.sin(a))
r = f(s(ARC_R))
strokes.append((f"M{pt(cx - ARC_R, cy)} A{r},{r} 0 0,1 {pt(*end)}", "butt"))
# Halka.
rr = f(s(RING_R))
strokes.append((
    f"M{pt(cx - RING_R, cy)} A{rr},{rr} 0 1,1 {pt(cx + RING_R, cy)} "
    f"A{rr},{rr} 0 1,1 {pt(cx - RING_R, cy)} Z", "butt"))

# Dolu parçalar.
dr = f(s(DOT_R))
fills = [
    f"M{pt(cx - DOT_R, cy)} A{dr},{dr} 0 1,1 {pt(cx + DOT_R, cy)} "
    f"A{dr},{dr} 0 1,1 {pt(cx - DOT_R, cy)} Z",
    "M" + " L".join(pt(*q) for q in ARROW) + " Z",
]

def vector(color, crop=None):
    """crop: (x0, y0, x1, y1) verilirse çizim yalnız logonun çevresine kırpılır."""
    if crop:
        x0, y0, x1, y1 = crop
        w, h = x1 - x0, y1 - y0
        size = (f"{f(w * 24 / h)}dp", "24dp", f(w), f(h))
    else:
        size = ("108dp", "108dp", "108", "108")
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- tools/icon_generator.py tarafından üretildi; elle düzenlemeyin. -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        f'    android:width="{size[0]}"',
        f'    android:height="{size[1]}"',
        f'    android:viewportWidth="{size[2]}"',
        f'    android:viewportHeight="{size[3]}">',
    ]
    if crop:
        lines.append(f'    <group android:translateX="{f(-crop[0])}" android:translateY="{f(-crop[1])}">')
    for d, cap in strokes:
        lines += [
            "    <path",
            f'        android:pathData="{d}"',
            f'        android:strokeColor="{color}"',
            f'        android:strokeWidth="{f(s(W))}"',
            f'        android:strokeLineCap="{cap}" />',
        ]
    for d in fills:
        lines += [
            "    <path",
            f'        android:pathData="{d}"',
            f'        android:fillColor="{color}" />',
        ]
    if crop:
        lines.append("    </group>")
    lines.append("</vector>")
    return "\n".join(lines) + "\n"

open(f"{out}/ic_launcher_foreground.xml", "w").write(vector(LOGO_COLOR))
# Tema ikonları (Android 13+): sistem bu şekli kendi rengiyle boyar.
open(f"{out}/ic_launcher_monochrome.xml", "w").write(vector(LOGO_COLOR))

# Uygulama içindeki başlık için kenar boşluğu olmayan logo.
# Compose'da tint ile boyanır, koyu temada da görünür.
LOGO_BOX = (133, 125, 890, 898)        # 1024'lük çizimde logonun sınırları
x0, y0 = p(LOGO_BOX[0], LOGO_BOX[1])
x1, y1 = p(LOGO_BOX[2], LOGO_BOX[3])
open(f"{out}/ic_logo.xml", "w").write(vector(LOGO_COLOR, (x0, y0, x1, y1)))

background = f"""<?xml version="1.0" encoding="utf-8"?>
<!-- tools/icon_generator.py tarafından üretildi; elle düzenlemeyin. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:pathData="M0,0h108v108h-108z"
        android:fillColor="{BACKGROUND}" />
</vector>
"""
open(f"{out}/ic_launcher_background.xml", "w").write(background)

# İsteğe bağlı: tarayıcıda/ImageMagick'te bakmak için SVG önizleme.
if preview:
    svg = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="864" height="864">',
           '<rect width="108" height="108" fill="#fff"/>']
    for d, cap in strokes:
        svg.append(f'<path d="{d}" fill="none" stroke="#000" stroke-width="{f(s(W))}" stroke-linecap="{cap}"/>')
    for d in fills:
        svg.append(f'<path d="{d}" fill="#000"/>')
    svg.append('<circle cx="54" cy="54" r="33" fill="none" stroke="#f00" stroke-width="0.3"/>')
    svg.append("</svg>")
    open(preview, "w").write("\n".join(svg))
