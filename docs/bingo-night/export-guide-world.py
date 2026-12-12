"""Export vanilla merchant pools, structure loot and biome associations from a Minecraft Java jar."""
from collections import defaultdict
import json
from pathlib import Path
import sys
import zipfile


def export(jar, target):
    namespace = "data/minecraft/"
    files = set(jar.namelist())

    def read(kind, id):
        return json.loads(jar.read(namespace + kind + "/" + short(id) + ".json"))

    def ids(kind):
        prefix = namespace + kind + "/"
        return sorted(name[len(prefix):-5] for name in files if name.startswith(prefix) and name.endswith(".json"))

    def resolve(kind, value):
        if isinstance(value, dict):
            return resolve(kind, value["id"])
        if isinstance(value, list):
            return list(dict.fromkeys(item for v in value for item in resolve(kind, v)))
        if value.startswith("#"):
            return resolve(kind, read("tags/" + kind, value[1:])["values"])
        return [short(value)]

    def stack(details):
        data = {"id": details["id"], "count": details.get("count", 1)}
        potion = details.get("components", {}).get("minecraft:potion_contents", {}).get("potion")
        if potion:
            data["effect"] = short(potion)
        return data

    sets = defaultdict(list)
    for id in ids("trade_set"):
        who, level = id.split("/")
        pool = read("trade_set", id)
        trades = []
        for offer_id in resolve("villager_trade", pool["trades"]):
            t = read("villager_trade", offer_id)
            modifiers = t.get("given_item_modifier", [])
            if isinstance(modifiers, dict):
                modifiers = [modifiers]
            flags = [short(m["type"]) for m in modifiers if m["type"] not in ("minecraft:filtered",)]
            region = t.get("merchant_predicate", {}).get("predicate", {}).get("minecraft:predicates", {}).get("minecraft:villager/variant", [])
            if isinstance(region, str):
                region = [region]
            effect = next((short(m["id"]) for m in modifiers if m["type"] == "minecraft:set_potion"), "")
            takes = [t["wants"]] + ([t["additional_wants"]] if "additional_wants" in t else [])
            trades.append({
                "takes": [stack(take) for take in takes], "gives": stack(t["gives"]), "uses": t.get("max_uses", 0),
                "regions": [short(x) for x in region], "flags": flags, "effect": effect,
                "variable": any(m.get("include_additional_cost_component") for m in modifiers),
                "doublePrice": "double_trade_price_enchantments" in t,
            })
        sets[who].append({"level": level, "draws": pool["amount"], "trades": trades})

    def loot(id):
        def entries(values, conditional):
            for e in values:
                kind = short(e["type"])
                limited = conditional or bool(e.get("condition") or e.get("conditions"))
                if kind == "loot_table":
                    for row in loot(short(e["value"])):
                        if limited and "conditional" not in row["notes"]:
                            row["notes"].append("conditional")
                        yield row
                elif kind == "item":
                    modifiers = e.get("functions", e.get("modifier", []))
                    if isinstance(modifiers, dict):
                        modifiers = [modifiers]
                    minimum = maximum = 1
                    notes = ["conditional"] if limited else []
                    for m in modifiers:
                        mod = short(m.get("function", m.get("type", "")))
                        if mod == "set_count":
                            count = m["count"]
                            if isinstance(count, dict):
                                minimum = int(count.get("min", 1))
                                maximum = int(count.get("max", minimum))
                            else:
                                minimum = maximum = int(count)
                        elif mod == "enchanted_count_increase":
                            notes.append("looting_count")
                        elif mod == "set_potion":
                            notes.append("@" + short(m["id"]))
                        elif mod == "set_ominous_bottle_amplifier":
                            amp = m["amplifier"]
                            notes.append("bottle:" + str(amp))
                        else:
                            notes.append(mod)
                    yield {"id": e["name"], "min": minimum, "max": maximum, "notes": notes}
                elif "children" in e:
                    yield from entries(e["children"], limited)
        table = read("loot_table", id)
        return unique(row for pool in table.get("pools", [])
                      for row in entries(pool["entries"], bool(pool.get("condition") or pool.get("conditions"))))

    tables = {}
    prefixes = ("chests/", "archaeology/", "spawners/", "dispensers/", "pots/", "barrels/")
    mobs = ("guardian", "elder_guardian", "blaze", "wither_skeleton", "witch", "evoker", "shulker", "breeze",
            "ravager", "skeleton", "zombie", "spider", "cave_spider", "pillager", "drowned", "vindicator")
    for id in ids("loot_table"):
        if id.startswith(prefixes) or id.removeprefix("entities/") in mobs:
            tables[id] = loot(id)

    structures = defaultdict(set)
    for id in ids("worldgen/structure"):
        structures[id].update(resolve("worldgen/biome", read("worldgen/structure", id)["biomes"]))
    result = {
        "trades": sets, "loot": tables, "biomes": ids("worldgen/biome"),
        "structures": {id: sorted(biomes) for id, biomes in structures.items()}
    }
    target.write_text(json.dumps(result, ensure_ascii=False, separators=(",", ":"), sort_keys=True) + "\n",
                      encoding="utf-8", newline="\n")
    print(f"{len(sets)} merchants, {sum(len(p['trades']) for s in sets.values() for p in s)} offers, "
          f"{len(tables)} loot tables, {len(structures)} structure variants, {len(result['biomes'])} biomes")


def short(id):
    return id.removeprefix("minecraft:")


def unique(rows):
    indexed = {json.dumps(row, sort_keys=True): row for row in rows}
    return list(indexed.values())


if __name__ == "__main__":
    with zipfile.ZipFile(sys.argv[1]) as source:
        export(source, Path(sys.argv[2]))
