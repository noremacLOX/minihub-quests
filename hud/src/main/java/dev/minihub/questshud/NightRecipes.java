package dev.minihub.questshud;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;

/** Vanilla Java 26.3 recipes extracted at build preparation time. No recipe unlock is required. */
final class NightRecipes {
    private NightRecipes() {}

    record Recipe(String kind, int count, List<List<String>> slots, String effect) {
        String station() {
            return switch (kind) {
                case "smelting" -> "Печь";
                case "smoking" -> "Коптильня";
                case "blasting" -> "Плавильная печь";
                case "campfire_cooking" -> "Костёр";
                case "stonecutting" -> "Камнерез";
                case "smithing_transform" -> "Кузнечный стол";
                case "brewing" -> "Зельеварка";
                default -> "Верстак";
            };
        }

        String stationItem() {
            return "minecraft:" + switch (kind) {
                case "smelting" -> "furnace";
                case "smoking" -> "smoker";
                case "blasting" -> "blast_furnace";
                case "campfire_cooking" -> "campfire";
                case "stonecutting" -> "stonecutter";
                case "smithing_transform" -> "smithing_table";
                case "brewing" -> "brewing_stand";
                default -> "crafting_table";
            };
        }

        String instruction() {
            return switch (kind) {
                case "crafting_shaped", "crafting_decorated_pot" -> "Разложи по схеме. Если не помещается в сетку 2×2, используй верстак.";
                case "smelting", "smoking", "blasting" -> "Положи предмет в верхнюю ячейку, топливо в нижнюю.";
                case "campfire_cooking" -> "Положи предмет на зажжённый костёр.";
                case "stonecutting" -> "Положи блок в камнерез и выбери нужный результат.";
                case "smithing_transform" -> "Слева направо · шаблон, снаряжение, материал.";
                case "brewing" -> "Бутылка внизу, реагент сверху. Топливо · огненный порошок.";
                default -> "Положи ингредиенты в сетку крафта в любом порядке.";
            };
        }
    }

    private static class Data {
        static final Map<String, List<Recipe>> INDEX = load();
        static final Map<String, List<String>> USES = usesIndex(INDEX);
    }

    static List<String> uses(String id) { return Data.USES.getOrDefault(id, List.of()); }

    private static Map<String, List<String>> usesIndex(Map<String, List<Recipe>> recipes) {
        var index = new HashMap<String, Set<String>>();
        recipes.forEach((result, list) -> {
            for (var recipe : list) for (var slot : recipe.slots()) for (String ingredient : slot) {
                String id = id(ingredient);
                if (!id.equals(result)) index.computeIfAbsent(id, key -> new LinkedHashSet<>()).add(result);
            }
        });
        var out = new HashMap<String, List<String>>();
        index.forEach((id, uses) -> out.put(id, List.copyOf(uses)));
        return Map.copyOf(out);
    }

    static List<Recipe> recipes(String id) { return Data.INDEX.getOrDefault(id, List.of()); }

    static String id(String entry) {
        int suffix = entry.indexOf('@');
        return suffix < 0 ? entry : entry.substring(0, suffix);
    }

    static String name(String entry) {
        String id = id(entry);
        var stack = EngineSnapshot.stack(id);
        if (stack == null) return id;
        if (entry.length() == id.length()) return stack.getHoverName().getString();
        String effect = entry.substring(id.length() + 1);
        String base = effect.replaceFirst("^(long_|strong_)", "");
        String modifier = effect.startsWith("long_") ? " · дольше" : effect.startsWith("strong_") ? " II" : "";
        return Component.translatable(stack.getItem().getDescriptionId() + ".effect." + base).getString() + modifier;
    }

    private static Map<String, List<Recipe>> load() {
        try (var stream = NightRecipes.class.getResourceAsStream("/assets/minihub_quests_hud/bingo/guide_recipes.json")) {
            if (stream == null) return Map.of();
            var data = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var tags = data.getAsJsonObject("tags");
            var out = new HashMap<String, List<Recipe>>();
            data.getAsJsonObject("recipes").entrySet().forEach(entry -> {
                var list = new ArrayList<Recipe>();
                for (var value : entry.getValue().getAsJsonArray()) {
                    JsonArray row = value.getAsJsonArray();
                    var slots = new ArrayList<List<String>>();
                    for (var raw : row.get(2).getAsJsonArray()) {
                        var choices = new LinkedHashSet<String>();
                        for (String id : raw.getAsString().split("\\|")) expand(id, tags, choices, new LinkedHashSet<>());
                        slots.add(List.copyOf(choices));
                    }
                    list.add(new Recipe(row.get(0).getAsString(), row.get(1).getAsInt(), List.copyOf(slots),
                        row.size() > 3 ? row.get(3).getAsString() : ""));
                }
                list.sort(java.util.Comparator.comparing(Recipe::effect).thenComparing(Recipe::station));
                out.put(entry.getKey(), List.copyOf(list));
            });
            return Map.copyOf(out);
        } catch (Exception ex) {
            LogUtils.getLogger().warn("Could not load Bingo Night recipe guide", ex);
            return Map.of();
        }
    }

    private static void expand(String key, JsonObject tags, Set<String> choices, Set<String> visiting) {
        if (key.isEmpty()) return;
        if (!key.startsWith("#")) {
            choices.add(key);
            return;
        }
        if (!tags.has(key) || !visiting.add(key)) return;
        for (var option : tags.getAsJsonArray(key)) {
            if (option.isJsonPrimitive()) expand(option.getAsString(), tags, choices, visiting);
            else expand(option.getAsJsonObject().get("id").getAsString(), tags, choices, visiting);
        }
        visiting.remove(key);
    }
}
