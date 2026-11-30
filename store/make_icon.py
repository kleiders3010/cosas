"""Cosas's mark: an open cardboard box with its two flaps up and a label on its front (one written line). White strokes
on the launcher's teal, inside the 66 dp safe zone (21..87). Writes the launcher foreground, the themed (monochrome)
icon, the status-bar icon, the background colour, and the desktop tray painter's paths and colour (Main.kt TrayIcon,
checked by TrayIconTest) from the same paths. Run: python store/make_icon.py, then python store/make_graphics.py."""
import re
from pathlib import Path

ROOT = Path(__file__).parent.parent
RES = ROOT / "app/android/src/main/res/drawable"
BG = "#2F6F8A"

PATHS = [
    "M30,50 L78,50 L78,82 L30,82 Z",      # the box
    "M30,50 L23,38 L47,38 L54,50",        # left flap, open
    "M78,50 L85,38 L61,38 L54,50",        # right flap, open
    "M40,59 L68,59 L68,75 L40,75 Z",      # the label
    "M47,67 L61,67",                      # a line written on it
]


def stroke(d, indent="    "):
    return (f'{indent}<path android:strokeColor="#FFFFFF" android:strokeWidth="5" android:strokeLineCap="round" '
            f'android:strokeLineJoin="round"\n{indent}    android:pathData="{d}" />')


def vector(comment, size, viewport, body):
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- {comment} -->\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size}dp" android:height="{size}dp"\n'
            f'    android:viewportWidth="{viewport}" android:viewportHeight="{viewport}">\n{body}\n</vector>\n')


body = "\n".join(stroke(d) for d in PATHS)
(RES / "ic_launcher_foreground.xml").write_text(vector("Cosas: an open box with a label (white on teal), inside the 66 dp safe zone (21..87). Made by store/make_icon.py.", 108, 108, body), encoding="utf-8")
(RES / "ic_launcher_monochrome.xml").write_text(vector("Cosas: the box (the themed-icon shape), inside the 66 dp safe zone (21..87). Made by store/make_icon.py.", 108, 108, body), encoding="utf-8")
group = '    <group android:translateX="-24" android:translateY="-30">\n' + "\n".join(stroke(d, "        ") for d in PATHS) + "\n    </group>"
(RES / "ic_notify.xml").write_text(vector("The app's mark for the status bar (Sobres U-S24): the launcher's box, cropped to the 24 dp icon box. Made by store/make_icon.py.", 24, 60, group), encoding="utf-8")

colors = ROOT / "app/android/src/main/res/values/colors.xml"
c = colors.read_text(encoding="utf-8")
colors.write_text(re.sub(r'(name="ic_launcher_background">)[^<]+(<)', rf"\g<1>{BG}\g<2>", c), encoding="utf-8")

# the desktop tray and window icon draws these same paths (TrayIconTest compares them)
main = ROOT / "app/desktop/src/main/kotlin/com/jurisgames/cosas/desktop/Main.kt"
m = main.read_text(encoding="utf-8")
m = re.sub(r"(    val PATHS = listOf\(\n).*?(\n    \))", lambda x: x.group(1) + "\n".join(f'        "{d}",' for d in PATHS) + x.group(2), m, count=1, flags=re.S)
m = re.sub(r"drawCircle\(Color\(0xFF[0-9A-Fa-f]{6}\)\)", f"drawCircle(Color(0xFF{BG[1:]}))", m, count=1)
m = m.replace(" * The tray and window icon: the launcher icon's tree (stem, two branches, three round nodes, roots), white on the\n * same green,",
              " * The tray and window icon: the launcher icon's open box with a label, white on the\n * same teal,")
main.write_text(m, encoding="utf-8", newline="")
print("ok")

# The Windows installer's icon (U-R5): the store icon at the sizes Windows asks for (run make_graphics.py first).
try:
    from PIL import Image
    src = Path(__file__).with_name("icon-512.png")
    if src.exists():
        Image.open(src).convert("RGBA").save(src.with_name("icon.ico"), sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
        print("icon.ico")
except ImportError:
    print("no Pillow: icon.ico not made")
