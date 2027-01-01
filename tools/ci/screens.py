"""Puts the screens that changed side by side, before on the left and after on the right, on a few sheets."""
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw

before, after, out = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
WIDE, PER_SHEET, SHEETS = 300, 6, 4
out.mkdir(parents=True, exist_ok=True)


def changed(a, b):
    """The share of pixels that differ enough to see."""
    if a.size != b.size:
        return 1.0
    red, green, blue = ImageChops.difference(a, b).split()
    # The strongest channel counts, or a change that is only blue would go unseen.
    diff = ImageChops.lighter(ImageChops.lighter(red, green), blue).point(lambda v: 255 if v > 24 else 0)
    return diff.histogram()[255] / (a.width * a.height)


def small(picture):
    return picture.resize((WIDE, max(1, round(picture.height * WIDE / picture.width))))


old = {p.name: p for p in before.glob("*.png")} if before.exists() else {}
new = {p.name: p for p in after.glob("*.png")}
if not new:
    print("No screenshots were made.")
    sys.exit()
if not old:
    # Nothing to compare with, so everything on a few sheets instead.
    names = [name for name in sorted(new) if Image.open(new[name]).height > Image.open(new[name]).width]
    for sheet in range(-(-len(names) // 21)):
        some = [(name, Image.open(new[name]).convert("RGB")) for name in names[sheet * 21:(sheet + 1) * 21]]
        some = [(name, one.resize((230, round(one.height * 230 / one.width)))) for name, one in some]
        high = max(one.height for _, one in some) + 18
        page = Image.new("RGB", (234 * 7, high * -(-len(some) // 7)), (40, 42, 48))
        for i, (name, one) in enumerate(some):
            page.paste(one, (i % 7 * 234, i // 7 * high + 16))
            ImageDraw.Draw(page).text((i % 7 * 234 + 2, i // 7 * high + 2), name.removesuffix(".png"), fill="white")
        page.save(out / f"all-{sheet + 1:02}.jpg", quality=78)
    print(f"{len(new)} screenshots, and none from main yet to compare them with.")
    sys.exit()

pairs = []
for name in sorted(old.keys() & new.keys()):
    a, b = (Image.open(p).convert("RGB") for p in (old[name], new[name]))
    share = changed(a, b)
    if share > 0.002:
        pairs.append((share, name, small(a), small(b)))
pairs.sort(key=lambda one: -one[0])
fresh = sorted(new.keys() - old.keys())
gone = sorted(old.keys() - new.keys())

for sheet in range(min(SHEETS, -(-len(pairs) // PER_SHEET))):
    some = pairs[sheet * PER_SHEET:(sheet + 1) * PER_SHEET]
    high = max(max(a.height, b.height) for _, _, a, b in some) + 26
    rows = -(-len(some) // 3)
    page = Image.new("RGB", ((WIDE * 2 + 28) * 3, high * rows), (40, 42, 48))
    draw = ImageDraw.Draw(page)
    for i, (share, name, a, b) in enumerate(some):
        x, y = i % 3 * (WIDE * 2 + 28), i // 3 * high
        draw.text((x + 4, y + 6), f"{name.removesuffix('.png')}  {share:.0%}", fill="white")
        page.paste(a, (x, y + 24))
        page.paste(b, (x + WIDE + 4, y + 24))
    page.save(out / f"changed-{sheet + 1}.jpg", quality=80)

print(f"{len(pairs)} of {len(new)} screens changed, {len(fresh)} new, {len(gone)} gone.")
for share, name, _, _ in pairs:
    print(f"- {name.removesuffix('.png')} {share:.1%}")
for title, names in (("New", fresh), ("Gone", gone)):
    if names:
        print(f"{title}: " + ", ".join(name.removesuffix(".png") for name in names))
