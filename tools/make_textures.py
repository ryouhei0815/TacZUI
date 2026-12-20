"""TaCZ UI の画面用テクスチャ（assets/taczui/textures/gui/bench.png）を作る。

使い方:  python tools/make_textures.py
必要なもの: Pillow

画像の中の置き場所は client/Ui.java と対になっている。場所を変えるときは両方を直すこと。
色や模様だけなら、ここを変えるか、出来た PNG を直接描き直せばよい。
"""
import random
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/taczui/textures/gui/bench.png"
SIZE = 256


def rgb(text, alpha=255):
    return tuple(int(text[i:i + 2], 16) for i in (0, 2, 4)) + (alpha,)


def shade(color, amount):
    """明るく（正）または暗く（負）する"""
    target = 255 if amount > 0 else 0
    return tuple(round(c + (target - c) * abs(amount)) for c in color[:3]) + (color[3],)


INK = rgb("14120F")        # 輪郭
MAT = rgb("2E4639")        # 整備マット
MAT_LINE = rgb("375343")   # マットの方眼
FOAM = rgb("8C977F")       # 物を置くスポンジ。黒い銃が見えるように明るくする
WALNUT = rgb("5B3A24")     # 見出しの帯
STEEL = rgb("50565C")      # 普通のボタン
BRASS = rgb("C89B45")      # 主役のボタン
RUST = rgb("9C3F2E")       # 外す・削除
PAPER = rgb("EAE3CE")      # 文字とアイコン

atlas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
draw = ImageDraw.Draw(atlas)
rnd = random.Random(1911)


def rect(x, y, w, h, color):
    draw.rectangle((x, y, x + w - 1, y + h - 1), fill=color)


def speckle(x, y, w, h, amount, chance):
    """素材のざらつき。1 ドットずつ、ごくわずかに明るさを変える"""
    for py in range(y, y + h):
        for px in range(x, x + w):
            if rnd.random() < chance:
                atlas.putpixel((px, py), shade(atlas.getpixel((px, py)), rnd.choice((-amount, amount))))


def mat(x, y):
    """整備マット 48x48。外側 8 ドットが枠、内側 32x32 が繰り返す模様"""
    rect(x, y, 48, 48, INK)
    rect(x + 1, y + 1, 46, 46, shade(MAT, -0.30))
    rect(x + 2, y + 2, 44, 44, MAT)
    # 方眼。文字の邪魔をしないように、16 ドットごとのごく薄い線だけにする
    for i in (8, 24):
        for k in range(8, 40):
            atlas.putpixel((x + i, y + k), MAT_LINE)
            atlas.putpixel((x + k, y + i), MAT_LINE)
    # 枠に沿った印刷の線
    for k in range(4, 44):
        for a, b in ((k, 4), (k, 43), (4, k), (43, k)):
            atlas.putpixel((x + a, y + b), shade(MAT_LINE, 0.12))


def tray(x, y):
    """説明などを置く、一段くぼんだ所 48x48。文字が主役なので模様は入れない"""
    rect(x, y, 48, 48, INK)
    rect(x + 1, y + 1, 46, 46, shade(MAT, -0.62))
    rect(x + 1, y + 46, 46, 1, shade(MAT, -0.35))
    rect(x + 46, y + 1, 1, 46, shade(MAT, -0.35))


def walnut(x, y):
    """見出しの帯 64x26。左右 8 ドットにねじ"""
    rect(x, y, 64, 26, WALNUT)
    for row in range(26):
        tone = rnd.choice((-0.10, -0.05, 0, 0, 0.04, 0.07))
        for px in range(64):
            atlas.putpixel((x + px, y + row), shade(WALNUT, tone))
    # 木目のとぎれ。繰り返しても継ぎ目が出ないように、内側 48 ドットの中で閉じる
    for _ in range(16):
        row, start, length = rnd.randrange(2, 23), rnd.randrange(8, 44), rnd.randrange(5, 12)
        for px in range(start, min(start + length, 56)):
            atlas.putpixel((x + px, y + row), shade(WALNUT, -0.22))
    rect(x, y, 64, 1, shade(WALNUT, 0.22))
    rect(x, y + 24, 64, 1, shade(WALNUT, -0.45))
    rect(x, y + 25, 64, 1, INK)
    for sx in (2, 59):
        rect(x + sx, y + 11, 3, 3, shade(STEEL, 0.25))
        atlas.putpixel((x + sx, y + 13), shade(STEEL, -0.2))
        atlas.putpixel((x + sx + 1, y + 12), shade(STEEL, -0.5))


def button(x, y, color, state):
    """16x16、枠 4 ドット。state: normal / hover / disabled"""
    if state == "disabled":
        color = tuple(round(c * 0.35 + m * 0.35) for c, m in zip(color[:3], shade(MAT, -0.4)[:3])) + (255,)
    elif state == "hover":
        color = shade(color, 0.16)
    rect(x, y, 16, 16, PAPER if state == "hover" else INK)
    rect(x + 1, y + 1, 14, 14, color)
    if state != "disabled":
        rect(x + 1, y + 1, 14, 1, shade(color, 0.35))
        rect(x + 1, y + 1, 1, 14, shade(color, 0.16))
        rect(x + 1, y + 13, 14, 2, shade(color, -0.32))
        rect(x + 14, y + 2, 1, 11, shade(color, -0.16))


def tab(x, y, state):
    """編集画面のタブ 16x16。選んでいるものはマットとつながって見える"""
    if state == "selected":
        rect(x, y, 16, 16, INK)
        rect(x + 1, y + 1, 14, 15, MAT)
        rect(x + 1, y + 1, 14, 2, BRASS)
    else:
        rect(x, y + 1, 16, 15, INK)
        color = shade(MAT, -0.30 if state == "hover" else -0.50)
        rect(x + 1, y + 2, 14, 13, color)
        rect(x + 1, y + 2, 14, 1, shade(color, 0.14))


def field(x, y, edge):
    """入力欄 16x16、枠 3 ドット"""
    rect(x, y, 16, 16, edge)
    rect(x + 1, y + 1, 14, 14, rgb("151A16"))
    rect(x + 1, y + 1, 14, 1, rgb("0B0E0C"))


def card(x, y, state):
    """一覧の 1 枚 16x16、枠 3 ドット"""
    rect(x, y, 16, 16, {"normal": INK, "hover": PAPER, "marked": BRASS}[state])
    base = shade(MAT, {"normal": -0.42, "hover": -0.16, "marked": -0.30}[state])
    rect(x + 1, y + 1, 14, 14, base)
    rect(x + 1, y + 1, 14, 1, shade(base, 0.12))


def slot(x, y, state):
    """アイテムの置き場所 18x18。マットをくりぬいて、スポンジを敷いた形"""
    base = {"normal": FOAM, "added": BRASS, "removed": shade(RUST, -0.15)}[state]
    rect(x, y, 18, 18, base)
    speckle(x + 1, y + 1, 16, 16, 0.05, 0.3)
    rect(x, y, 18, 1, shade(base, -0.5))
    rect(x, y, 1, 18, shade(base, -0.5))
    rect(x + 1, y + 17, 17, 1, shade(base, 0.30))
    rect(x + 17, y + 1, 1, 17, shade(base, 0.30))


def switch(x, y, on):
    """オン・オフのレバー 24x12"""
    groove = shade(BRASS, -0.30) if on else rgb("151A16")
    rect(x, y + 1, 24, 10, INK)
    rect(x + 1, y + 2, 22, 8, groove)
    knob = x + 13 if on else x
    color = shade(BRASS, 0.18) if on else shade(STEEL, 0.15)
    rect(knob, y, 11, 12, INK)
    rect(knob + 1, y + 1, 9, 10, color)
    rect(knob + 1, y + 1, 9, 1, shade(color, 0.4))
    rect(knob + 1, y + 9, 9, 2, shade(color, -0.3))
    for grip in (4, 6):
        rect(knob + grip, y + 4, 1, 4, shade(color, -0.45))


def list_tab(x, y, selected):
    """一覧のタブ 26x32。下の 4 ドットはマットに重なる"""
    top = 0 if selected else 3
    height = 32 - top if selected else 26
    rect(x, y + top, 26, height, INK)
    base = MAT if selected else shade(MAT, -0.48)
    rect(x + 1, y + top + 1, 24, height - 1, base)
    rect(x + 1, y + top + 1, 24, 2 if selected else 1, BRASS if selected else shade(base, 0.14))
    # 絵の下に敷くスポンジ
    foam = FOAM if selected else shade(FOAM, -0.28)
    rect(x + 4, y + 8, 18, 18, shade(foam, -0.45))
    rect(x + 5, y + 9, 17, 17, foam)


mat(0, 0)
tray(48, 0)
walnut(96, 0)
for i, color in enumerate((STEEL, BRASS, RUST)):
    for k, state in enumerate(("normal", "hover", "disabled")):
        button(i * 48 + k * 16, 48, color, state)
for k, state in enumerate(("normal", "hover", "selected")):
    tab(144 + k * 16, 48, state)
for k, edge in enumerate((shade(MAT, -0.75), BRASS, shade(RUST, 0.25))):
    field(k * 16, 64, edge)
for k, state in enumerate(("normal", "hover", "marked")):
    card(48 + k * 16, 64, state)
rect(96, 64, 6, 16, shade(MAT, -0.70))                       # スクロールバーの溝
rect(104, 64, 6, 16, INK)                                    # つまみ
rect(105, 65, 4, 14, shade(STEEL, 0.25))
rect(105, 65, 4, 1, shade(STEEL, 0.55))
switch(128, 64, True)
switch(152, 64, False)
for k, state in enumerate(("normal", "added", "removed")):
    slot(k * 18, 80, state)
list_tab(64, 80, False)
list_tab(90, 80, True)

# アイコン 10x10。# が線。白で描き、色はゲーム側で付ける
ICONS = {
    "back": ["    #     ", "   ##     ", "  ###     ", " #########", "##########", " #########", "  ###     ", "   ##     ", "    #     ", "          "],
    "undo": ["   #      ", "  ##      ", " ######   ", "########  ", " ##   ### ", "  #    ## ", "       ## ", "      ### ", "  #####   ", "          "],
    "redo": ["      #   ", "      ##  ", "   ###### ", "  ########", " ###   ## ", " ##    #  ", " ##       ", " ###      ", "   #####  ", "          "],
    "copy": ["######    ", "#    #    ", "#  ###### ", "#  #    # ", "#  # ## # ", "####    # ", "   # ## # ", "   #    # ", "   ###### ", "          "],
    "paste": ["   ###    ", " ## # ##  ", " #  #  #  ", " #     #  ", " # ######  ", " # #    # ", " # # ## # ", " ###    # ", "   ###### ", "          "],
    "link": [" ###      ", "#   #     ", "#  ###    ", "#  #  #   ", " ## ## #  ", "  # ## ## ", "   #  #  #", "    ###  #", "     #   #", "      ### "],
    "check": ["          ", "        ##", "       ###", "      ### ", "##   ###  ", "### ###   ", " #####    ", "  ###     ", "   #      ", "          "],
    "reset": ["   ####  #", "  #    ###", " #     ###", " #    ####", " #        ", " #      # ", " #      # ", "  #    #  ", "   ####   ", "          "],
    "export": ["    ##    ", "   ####   ", "  ######  ", "    ##    ", "    ##    ", "    ##    ", "#        #", "#        #", "##########", "          "],
    "preset": ["######### ", "#  ###  ##", "#  ###   #", "#  ###   #", "#        #", "# ###### #", "# #    # #", "# #    # #", "##########", "          "],
    "list": ["## #######", "##        ", "          ", "## #######", "##        ", "          ", "## #######", "##        ", "          ", "          "],
    "close": ["##     ## ", "###   ### ", " ### ###  ", "  #####   ", "   ###    ", "  #####   ", " ### ###  ", "###   ### ", "##     ## ", "          "],
    "plus": ["   ###    ", "   ###    ", "   ###    ", "######### ", "######### ", "######### ", "   ###    ", "   ###    ", "   ###    ", "          "],
    "trash": ["   ###    ", "######### ", "          ", " #######  ", " # # # #  ", " # # # #  ", " # # # #  ", " # # # #  ", " #######  ", "          "],
    "search": ["  ####    ", " #    #   ", "#      #  ", "#      #  ", "#      #  ", " #    ##  ", "  #### ## ", "       ###", "        ##", "          "],
}
for index, (name, rows) in enumerate(ICONS.items()):
    ox, oy = index % 16 * 12, 128 + index // 16 * 12
    for py, row in enumerate(rows):
        for px, mark in enumerate(row[:10]):
            if mark == "#":
                atlas.putpixel((ox + px, oy + py), (255, 255, 255, 255))

OUT.parent.mkdir(parents=True, exist_ok=True)
atlas.save(OUT, optimize=True)
print("icons:", ", ".join(ICONS))
print("wrote", OUT)
