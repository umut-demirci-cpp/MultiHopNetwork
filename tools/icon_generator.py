"""
Hoppidik uygulama ikonunun üreteci.

Android'in VectorDrawable biçimi kesikli çizgiyi desteklemediği için
zıplama izindeki noktalar eğri üzerinde hesaplanıp tek tek çizilir.

Kullanım (proje kökünden):
    python3 tools/icon_generator.py app/src/main/res/drawable

Üretilen dosyalar: ic_launcher_foreground.xml, ic_launcher_background.xml,
ic_launcher_monochrome.xml. Renk veya şekil değişikliği bu dosyada yapılır.
"""
import math, sys
out = sys.argv[1]

# Düğümler: kaynak, aktarıcı, hedef. Yükselen merdiven.
NODES = [((35, 68), 5.2), ((54, 56), 5.2), ((73, 44), 6.4)]
# Her zıplama: başlangıç, kontrol noktası, bitiş (ikinci derece Bezier).
HOPS = [((35, 68), (40, 45), (54, 56)), ((54, 56), (59, 33), (73, 44))]
DOT_R = 1.6
DOTS_PER_HOP = 4

def bez(p0, c, p1, t):
    return ((1-t)**2*p0[0] + 2*(1-t)*t*c[0] + t*t*p1[0], (1-t)**2*p0[1] + 2*(1-t)*t*c[1] + t*t*p1[1])

def trail(p0, c, p1, r0, r1):
    pts = [bez(p0, c, p1, i/400) for i in range(401)]
    acc, last, dots = 0.0, pts[0], []
    lengths = [0.0]
    for p in pts[1:]:
        acc += math.dist(last, p); lengths.append(acc); last = p
    total = acc
    start, end = r0 + 3.0, total - r1 - 3.0
    n = DOTS_PER_HOP - 1
    gap = (end - start) / n
    for k in range(n + 1):
        target = start + k * gap
        i = min(range(len(lengths)), key=lambda j: abs(lengths[j] - target))
        dots.append(pts[i])
    return dots

def circle(x, y, r):
    return f"M{x-r:.2f},{y:.2f}a{r:.2f},{r:.2f} 0,1 0,{2*r:.2f},0a{r:.2f},{r:.2f} 0,1 0,{-2*r:.2f},0Z"

dots = []
for (p0, c, p1), (_, r0), (_, r1) in zip(HOPS, NODES[:-1], NODES[1:]):
    dots += trail(p0, c, p1, r0, r1)

white = "".join(circle(x, y, DOT_R) for x, y in dots) + "".join(circle(x, y, r) for (x, y), r in NODES[:-1])
(tx, ty), tr = NODES[-1]
target = circle(tx, ty, tr)

def vector(paths):
    body = "\n".join(f'    <path\n        android:fillColor="{color}"\n        android:pathData="{d}" />' for color, d in paths)
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Hoppidik ikonu: noktadan noktaya zıplayarak hedefe (sarı) ulaşan mesaj.
     Bu dosya tools/icon_generator.py ile üretildi; elle düzenlemek yerine üreteci değiştirin. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{body}
</vector>
'''

def ring(r, w=1.5):
    return circle(54, 54, r + w/2) + circle(54, 54, r - w/2)

open(f"{out}/ic_launcher_foreground.xml", "w").write(vector([("#FFFFFFFF", white), ("#FFFFC857", target)]))
open(f"{out}/ic_launcher_monochrome.xml", "w").write(vector([("#FFFFFFFF", white + target)]))

bg = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Hoppidik ikonu arka planı: uygulama rengi ve radar halkaları.
     Bu dosya tools/icon_generator.py ile üretildi. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="@color/ic_launcher_background"
        android:pathData="M0,0h108v108h-108z" />
    <path
        android:fillColor="#1FFFFFFF"
        android:fillType="evenOdd"
        android:pathData="{ring(22)}" />
    <path
        android:fillColor="#17FFFFFF"
        android:fillType="evenOdd"
        android:pathData="{ring(34)}" />
    <path
        android:fillColor="#0FFFFFFF"
        android:fillType="evenOdd"
        android:pathData="{ring(46)}" />
</vector>
'''
open(f"{out}/ic_launcher_background.xml", "w").write(bg)

print(len(dots), "dots")
