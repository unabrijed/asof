"""Copy the Android bank icons into the iPhone asset catalog. Run after changing BankLogos.kt: python3 ios/bank-icons.py"""
import json, pathlib, re, shutil, unicodedata

root = pathlib.Path(__file__).resolve().parents[1]
drawables = root / "android/connect/src/main/res/drawable-nodpi"
assets = root / "ios/AsOf/Assets.xcassets"

def fold(text):
    # Directory.fold in Journal.swift: letters and digits, without accents, in lower case.
    kept = (c for c in unicodedata.normalize("NFD", text) if unicodedata.category(c) in ("Lu", "Ll", "Lt", "Lm", "Lo", "Nd"))
    return "".join(kept).lower()

for old in assets.glob("bank_*.imageset"):
    shutil.rmtree(old)
logos = (root / "android/connect/src/main/kotlin/proof/connect/BankLogos.kt").read_text(encoding="utf-8")
pairs = re.findall(r'"([A-Z]{2})/(.+)" -> R\.drawable\.(bank_\w+)', logos)
for region, name, drawable in pairs:
    source, = drawables.glob(drawable + ".*")
    # Directory.icon in Journal.swift builds the same ASCII name. mkdir fails if two banks would share one.
    key = "bank_" + region.lower() + "_" + fold(name).encode("ascii", "ignore").decode()
    target = assets / (key + ".imageset")
    target.mkdir()
    shutil.copy(source, target / source.name)
    contents = {"images": [{"idiom": "universal", "filename": source.name}], "info": {"author": "xcode", "version": 1}}
    (target / "Contents.json").write_text(json.dumps(contents, indent=2) + "\n")
print(len(pairs), "icons")
