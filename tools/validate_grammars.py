import json
import glob
import os


def walk_includes(node, includes):
    if isinstance(node, dict):
        inc = node.get("include")
        if isinstance(inc, str) and not inc.startswith("#") and not inc.startswith("$"):
            includes.add(inc)
        for value in node.values():
            walk_includes(value, includes)
    elif isinstance(node, list):
        for value in node:
            walk_includes(value, includes)


for path in sorted(glob.glob("app/src/main/assets/textmate/*/syntaxes/*")):
    try:
        with open(path, encoding="utf-8") as handle:
            data = json.load(handle)
        includes = set()
        walk_includes(data, includes)
        external = sorted({i.split("#")[0] for i in includes if i.startswith(("source.", "text."))})
        print(f"{path.split('textmate/')[1]:55s} scope={data.get('scopeName', 'MISSING'):24s} external={external}")
    except Exception as error:  # noqa: BLE001 - validation script
        print(f"INVALID {path}: {error}")

print("\nthemes:")
for path in sorted(glob.glob("app/src/main/assets/textmate/*.json")):
    try:
        with open(path, encoding="utf-8") as handle:
            data = json.load(handle)
        print(f"{os.path.basename(path):22s} name={data.get('name')}")
    except Exception as error:  # noqa: BLE001 - validation script
        print(f"INVALID {path}: {error}")
