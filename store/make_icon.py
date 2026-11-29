"""Raíces's mark: a tree whose three branches end in round nodes (relatives), over its roots. White strokes on the
launcher's green, inside the 66 dp safe zone (21..87). Writes the launcher foreground, the themed (monochrome) icon
and the status-bar icon from the same paths. Run: python store/make_icon.py, then python store/make_graphics.py."""
from pathlib import Path

RES = Path(__file__).parent.parent / "app/android/src/main/res/drawable"


def circle(cx, cy, r):
    return f"M{cx - r},{cy} A{r},{r} 0 1,0 {cx + r},{cy} A{r},{r} 0 1,0 {cx - r},{cy}"


PATHS = [
    "M54,72 L54,37",                      # trunk
    "M54,62 C46,60 40,55 38,47",          # left branch
    "M54,56 C62,54 68,51 70,47",          # right branch
    circle(54, 31, 5.5),                  # top node
    circle(37, 41, 5.5),                  # left node
    circle(71, 41, 5.5),                  # right node
    "M54,72 C50,77 44,79 37,80",          # roots
    "M54,72 C58,77 64,79 71,80",
    "M54,72 L54,83",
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
(RES / "ic_launcher_foreground.xml").write_text(vector("Raíces: a tree with three round nodes over its roots (white on green), inside the 66 dp safe zone (21..87). Made by store/make_icon.py.", 108, 108, body), encoding="utf-8")
(RES / "ic_launcher_monochrome.xml").write_text(vector("Raíces: the tree (the themed-icon shape), inside the 66 dp safe zone (21..87). Made by store/make_icon.py.", 108, 108, body), encoding="utf-8")
group = '    <group android:translateX="-24" android:translateY="-27">\n' + "\n".join(stroke(d, "        ") for d in PATHS) + "\n    </group>"
(RES / "ic_notify.xml").write_text(vector("The app's mark for the status bar (Sobres U-S24): the launcher's tree, cropped to the 24 dp icon box. Made by store/make_icon.py.", 24, 60, group), encoding="utf-8")
print("ok")

# The Windows installer's icon (U-R5): the store icon at the sizes Windows asks for.
try:
    from PIL import Image
    src = Path(__file__).with_name("icon-512.png")
    if src.exists():
        Image.open(src).convert("RGBA").save(src.with_name("icon.ico"), sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
        print("icon.ico")
except ImportError:
    print("no Pillow: icon.ico not made")
