package dev.minihub.questshud;

import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.network.chat.Component;

final class NightWorldData {
    private static final String ROOT = "/assets/minihub_quests_hud/bingo/";
    private NightWorldData() {}

    record Stack(String id, Integer count, String effect) {
        int amount() { return count == null ? 1 : count; }
        String name() { return NightRecipes.name(effect == null ? id : id + "@" + effect); }
    }
    record Trade(List<Stack> takes, Stack gives, int uses, List<String> regions, List<String> flags,
                 String effect, boolean variable, boolean doublePrice) {}
    record Pool(String level, int draws, List<Trade> trades) {}
    record Loot(String id, int min, int max, List<String> notes) {}
    record Container(String id, String label) {}
    record Structure(String id, String name, List<String> variants, List<String> biomes,
                     String location, String route, List<Container> containers) {}
    record Biome(String id, String region, String terrain, String route) {
        String name() { return biomeName(id); }
    }
    record Index(Map<String, List<Pool>> trades, Map<String, List<Loot>> loot, List<String> biomes,
                 Map<String, List<String>> structures) {}
    record Data(Index index, List<Structure> structures, List<Biome> biomes) {}

    private static class Loader {
        static final Data DATA = load();
    }

    static Data data() { return Loader.DATA; }

    static String biomeName(String id) { return Component.translatable("biome.minecraft." + id).getString(); }

    static String merchantName(String id) {
        if (id.equals("wandering_trader")) return "Странствующий торговец";
        if (id.equals("none")) return "Безработный";
        if (id.equals("nitwit")) return "Деревенский простак";
        return Component.translatable("entity.minecraft.villager." + id).getString();
    }

    static String variantName(String id) {
        return switch (id) {
            case "desert" -> "пустыня";
            case "jungle" -> "джунгли";
            case "plains" -> "равнина";
            case "savanna" -> "саванна";
            case "snow" -> "снежный";
            case "swamp" -> "болото";
            case "taiga" -> "тайга";
            default -> id;
        };
    }

    static String station(String id) {
        return switch (id) {
            case "armorer" -> "blast_furnace";
            case "butcher" -> "smoker";
            case "cartographer" -> "cartography_table";
            case "cleric" -> "brewing_stand";
            case "farmer" -> "composter";
            case "fisherman" -> "barrel";
            case "fletcher" -> "fletching_table";
            case "leatherworker" -> "cauldron";
            case "librarian" -> "lectern";
            case "mason" -> "stonecutter";
            case "shepherd" -> "loom";
            case "toolsmith" -> "smithing_table";
            case "weaponsmith" -> "grindstone";
            default -> "";
        };
    }

    static String poolName(String level) {
        return switch (level) {
            case "level_1" -> "Новичок";
            case "level_2" -> "Подмастерье";
            case "level_3" -> "Ремесленник";
            case "level_4" -> "Эксперт";
            case "level_5" -> "Мастер";
            case "buying" -> "Покупает у игрока";
            case "common" -> "Обычные товары";
            case "uncommon" -> "Редкие товары";
            default -> level;
        };
    }

    private static BufferedReader open(String path) throws IOException {
        var stream = NightWorldData.class.getResourceAsStream(ROOT + path);
        if (stream == null) throw new IOException("Missing " + path);
        return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    private static List<String[]> rows(String path) throws IOException {
        try (var reader = open(path)) {
            return reader.lines().filter(line -> !line.isBlank() && !line.startsWith("#"))
                .map(line -> line.split("\t", -1)).toList();
        }
    }

    private static Data load() {
        try (var reader = open("guide_world.json")) {
            Index index = new Gson().fromJson(reader, Index.class);
            var structures = new ArrayList<Structure>();
            for (var r : rows("guide_structures_ru.tsv")) {
                var variants = index.structures().keySet().stream()
                    .filter(id -> !r[2].isEmpty() && (id.equals(r[2]) || id.startsWith(r[2])))
                    .sorted().toList();
                var biomes = new TreeSet<String>();
                for (String id : variants) biomes.addAll(index.structures().get(id));
                var containers = new ArrayList<Container>();
                if (!r[5].isBlank()) for (String pair : r[5].split("\\|")) {
                    int eq = pair.indexOf('=');
                    containers.add(new Container(pair.substring(0, eq), pair.substring(eq + 1)));
                }
                structures.add(new Structure(r[0], r[1], variants, List.copyOf(biomes), r[3], r[4], List.copyOf(containers)));
            }
            var biomes = new ArrayList<Biome>();
            for (var r : rows("guide_biomes_ru.tsv")) biomes.add(new Biome(r[0], r[1], r[2], r[3]));
            return new Data(index, List.copyOf(structures), List.copyOf(biomes));
        } catch (Exception ex) {
            LogUtils.getLogger().error("Could not load Bingo Night world reference", ex);
            return new Data(new Index(Map.of(), Map.of(), List.of(), Map.of()), List.of(), List.of());
        }
    }
}
