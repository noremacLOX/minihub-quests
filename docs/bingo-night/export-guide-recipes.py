"""Usage: python export-guide-recipes.py <Minecraft 26.3 jar> <guide_recipes.json>."""
from collections import defaultdict
import json
from pathlib import Path
import sys
import zipfile


def export(jar, target):
    recipes = defaultdict(list)
    tags = {}
    prefix = "data/minecraft/tags/item/"

    def read(name):
        return json.loads(jar.read(name))

    for name in sorted(jar.namelist()):
        if name.startswith(prefix) and name.endswith(".json"):
            tags["#minecraft:" + name[len(prefix):-5]] = read(name)["values"]

    def ingredient(raw):
        if isinstance(raw, list):
            return "|".join(ingredient(option) for option in raw)
        if isinstance(raw, str):
            return raw
        raise ValueError(f"Unknown ingredient {raw}")

    def potion(item, effect):
        return item + "@" + effect.removeprefix("minecraft:")

    for name in sorted(jar.namelist()):
        if not name.startswith("data/minecraft/recipe/") or not name.endswith(".json"):
            continue
        data = read(name)
        kind = data["type"].removeprefix("minecraft:")
        result = data.get("result")
        out_effect = ""
        if kind == "brewing":
            source, reagent, result = (data[key] for key in ("input", "reagent", "output"))
            out_effect = result["components"]["minecraft:potion_contents"]["potion"].removeprefix("minecraft:")
            slots = [potion(source["item"], source["potion_contents"]["potions"]), ingredient(reagent["item"])]
        elif kind == "crafting_shaped":
            slots = [ingredient(data["key"][slot]) if slot != " " else ""
                     for row in data["pattern"] for slot in row.ljust(3)]
        elif kind == "crafting_shapeless":
            slots = [ingredient(value) for value in data["ingredients"]]
        elif kind in ("stonecutting", "smelting", "blasting", "smoking", "campfire_cooking"):
            slots = [ingredient(data["ingredient"])]
        elif kind == "smithing_transform":
            slots = [ingredient(data[key]) for key in ("template", "base", "addition")]
        elif kind in ("crafting_transmute", "crafting_dye", "crafting_imbue"):
            fields = {
                "crafting_transmute": ("input", "material"),
                "crafting_dye": ("target", "dye"),
                "crafting_imbue": ("source", "material"),
            }
            slots = [ingredient(data[key]) for key in fields[kind]]
        elif kind == "crafting_decorated_pot":
            slots = ["", ingredient(data["back"]), "", ingredient(data["left"]), "",
                     ingredient(data["right"]), "", ingredient(data["front"]), ""]
        else:
            continue
        if not result or "id" not in result:
            continue
        recipe = [kind, result.get("count", 1), slots]
        if out_effect:
            recipe.append(out_effect)
        if recipe not in recipes[result["id"]]:
            recipes[result["id"]].append(recipe)

    target.write_text(json.dumps({"recipes": recipes, "tags": tags}, ensure_ascii=False,
                                 separators=(",", ":"), sort_keys=True) + "\n", encoding="utf-8", newline="\n")
    print(f"{sum(map(len, recipes.values()))} recipes, {len(recipes)} outputs")


if __name__ == "__main__":
    with zipfile.ZipFile(sys.argv[1]) as source:
        export(source, Path(sys.argv[2]))
