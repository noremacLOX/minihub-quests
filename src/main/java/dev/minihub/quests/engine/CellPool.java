package dev.minihub.quests.engine;

import dev.minihub.questwire.CardMix;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.stats.StatType;

/**
 * The cell pool of the own engine. Sources, in order: the bundled /bingo_night/cells.json, then the optional
 * config/minihub-quests/cells.json, whose entries are added or replace a bundled entry with the same id.
 *
 * <p>File format: a JSON array of cell objects (or an object with such an array in "cells"). Fields of one cell:
 * <pre>
 * id          unique id, required ("diamond", "kill_zombies")
 * tier        "S" (hardest), "A", "B", "C" or "D" (easiest), required
 * kind        "item" | "any_of" | "stat" | "advancement" | "scoreboard", default "item"
 * item        item id for kind item ("minecraft:diamond")
 * items       item ids for kind any_of: any ONE of them, held in the amount of count
 * count       items needed for item / any_of, default 1
 * statType    stat type for kind stat ("minecraft:custom", "minecraft:killed", "minecraft:mined", ...)
 * statName    stat entry in that type's registry ("minecraft:jump", "minecraft:zombie")
 * min         threshold for stat (counted from the match start) and scoreboard, default 1
 * objective   scoreboard objective for kind scoreboard (the mh_* objectives are filled by the quest mod)
 * advancement advancement id for kind advancement (revoked for everybody at the start of a match with this cell)
 * name        Russian display name; may be omitted for item cells (the item's own name is used)
 * lore        optional Russian hint
 * group       cells of one group never share a card, default the id
 * icon        item id of the icon for non-item cells, default minecraft:book
 * </pre>
 * Entries with unknown ids (item, stat, advancement) are skipped with one warning each; a broken file is skipped.
 */
public final class CellPool {
    public enum Tier { S, A, B, C, D }

    public enum Kind {
        ITEM(0), ANY_OF(1), STAT(2), ADVANCEMENT(2), SCOREBOARD(2);

        /** EngineWire.KIND_* */
        public final int wire;

        Kind(int wire) { this.wire = wire; }

        public boolean task() { return wire == 2; }
    }

    public record Def(String id, Tier tier, Kind kind, String item, List<String> items, int count, String statType,
                      String statName, String objective, String advancement, int min, String name, String lore,
                      String group, String icon) {
        /** Icon item id. */
        public String iconId() {
            return switch (kind) {
                case ITEM -> item;
                case ANY_OF -> items.getFirst();
                default -> icon;
            };
        }
    }

    static final int CARD = CardMix.SIZE;
    private static final String BUNDLED = "/bingo_night/cells.json";

    private final Map<String, Def> byId;

    private CellPool(Map<String, Def> byId) { this.byId = byId; }

    public Def get(String id) { return byId.get(id); }

    public int size() { return byId.size(); }

    static CellPool load(MinecraftServer server) {
        var raw = new LinkedHashMap<String, JsonObject>();
        try (InputStream in = CellPool.class.getResourceAsStream(BUNDLED)) {
            if (in == null) Engine.LOG.warn("The bundled cell pool {} is missing", BUNDLED);
            else read(new InputStreamReader(in, StandardCharsets.UTF_8), BUNDLED, raw);
        } catch (Exception failure) {
            Engine.LOG.warn("Could not read the bundled cell pool", failure);
        }
        Path extra = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/cells.json");
        if (Files.exists(extra)) {
            try (Reader reader = Files.newBufferedReader(extra, StandardCharsets.UTF_8)) {
                read(reader, extra.toString(), raw);
            } catch (Exception failure) {
                Engine.LOG.warn("Could not read {}, it is skipped", extra, failure);
            }
        }
        var valid = new LinkedHashMap<String, Def>();
        for (var entry : raw.entrySet()) {
            try {
                Def def = parse(entry.getKey(), entry.getValue(), server);
                if (def != null) valid.put(def.id(), def);
            } catch (RuntimeException broken) {
                Engine.LOG.warn("Cell '{}' is broken and skipped: {}", entry.getKey(), broken.getMessage());
            }
        }
        Engine.LOG.info("Bingo Night cell pool: {} cells", valid.size());
        return new CellPool(valid);
    }

    private static void read(Reader reader, String source, Map<String, JsonObject> raw) {
        JsonElement root = JsonParser.parseReader(reader);
        JsonArray cells = root.isJsonArray() ? root.getAsJsonArray()
            : root.isJsonObject() && root.getAsJsonObject().has("cells") ? root.getAsJsonObject().getAsJsonArray("cells") : null;
        if (cells == null) {
            Engine.LOG.warn("{} holds no cell list", source);
            return;
        }
        for (JsonElement element : cells) {
            if (!element.isJsonObject()) continue;
            var object = element.getAsJsonObject();
            String id = string(object, "id", "");
            if (id.isBlank()) {
                Engine.LOG.warn("A cell without id in {} is skipped", source);
                continue;
            }
            raw.put(id, object);
        }
    }

    private static Def parse(String id, JsonObject json, MinecraftServer server) {
        Tier tier;
        Kind kind;
        try {
            tier = Tier.valueOf(string(json, "tier", "").toUpperCase(Locale.ROOT));
            kind = Kind.valueOf(string(json, "kind", "item").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            Engine.LOG.warn("Cell '{}': unknown tier or kind, skipped", id);
            return null;
        }
        String item = string(json, "item", "");
        var items = new ArrayList<String>();
        if (json.has("items") && json.get("items").isJsonArray()) {
            for (var element : json.getAsJsonArray("items")) items.add(element.getAsString());
        }
        int count = Math.clamp(integer(json, "count", 1), 1, 2304);
        int min = Math.max(1, integer(json, "min", 1));
        String statType = string(json, "statType", ""), statName = string(json, "statName", "");
        String objective = string(json, "objective", ""), advancement = string(json, "advancement", "");
        String name = string(json, "name", ""), lore = string(json, "lore", "");
        String group = string(json, "group", id);
        String icon = string(json, "icon", "");
        if (!icon.isEmpty() && !isItem(icon)) {
            Engine.LOG.warn("Cell '{}': unknown icon {}, the book is used", id, icon);
            icon = "";
        }
        if (icon.isEmpty()) icon = "minecraft:book";
        String problem = switch (kind) {
            case ITEM -> isItem(item) ? null : "unknown item " + item;
            case ANY_OF -> items.isEmpty() ? "no items" : items.stream().filter(entry -> !isItem(entry)).findFirst()
                .map(entry -> "unknown item " + entry).orElse(null);
            case STAT -> statExists(statType, statName) ? null : "unknown stat " + statType + " / " + statName;
            case ADVANCEMENT -> {
                var key = Identifier.tryParse(advancement);
                yield key != null && server.getAdvancements().get(key) != null ? null : "unknown advancement " + advancement;
            }
            case SCOREBOARD -> objective.isBlank() ? "no objective" : null;
        };
        if (problem != null) {
            Engine.LOG.warn("Cell '{}' skipped: {}", id, problem);
            return null;
        }
        if (kind == Kind.ITEM) item = Identifier.parse(item).toString();
        items.replaceAll(entry -> Identifier.parse(entry).toString());
        return new Def(id, tier, kind, item, List.copyOf(items), count, statType, statName, objective, advancement, min,
            name, lore, group.isBlank() ? id : group, icon);
    }

    static boolean isItem(String id) {
        var key = Identifier.tryParse(id);
        return key != null && !key.getPath().equals("air") && BuiltInRegistries.ITEM.containsKey(key);
    }

    private static boolean statExists(String type, String name) {
        var typeKey = Identifier.tryParse(type);
        var nameKey = Identifier.tryParse(name);
        if (typeKey == null || nameKey == null || !BuiltInRegistries.STAT_TYPE.containsKey(typeKey)) return false;
        StatType<?> statType = BuiltInRegistries.STAT_TYPE.getValue(typeKey);
        return statType != null && statType.getRegistry().containsKey(nameKey);
    }

    private static String string(JsonObject json, String key, String fallback) {
        var value = json.get(key);
        return value == null || !value.isJsonPrimitive() ? fallback : value.getAsString().trim();
    }

    private static int integer(JsonObject json, String key, int fallback) {
        var value = json.get(key);
        try {
            return value == null || !value.isJsonPrimitive() ? fallback : value.getAsInt();
        } catch (NumberFormatException wrong) {
            return fallback;
        }
    }

    /**
     * 25 cells for a card in random order, or null when the pool cannot fill one. Tier counts come from the difficulty;
     * missing cells of a tier come from the nearest tiers (easier first). Never two cells of one group, at most maxTasks
     * non-item cells; both rules are relaxed only when the pool is too small otherwise.
     */
    List<Def> deal(Random random, String difficulty, CardMix mix, int maxTasks, java.util.Map<String, Integer> startingItems) {
        int[] want = CardMix.preset(difficulty);
        var tiers = new EnumMap<Tier, List<Def>>(Tier.class);
        for (Tier tier : Tier.values()) tiers.put(tier, new ArrayList<>());
        for (Def def : byId.values()) {
            if (def.kind() == Kind.ITEM && startingItems.getOrDefault(def.item(), 0) >= def.count()) continue;
            if (def.kind() == Kind.ANY_OF && def.items().stream().anyMatch(id -> startingItems.getOrDefault(id, 0) >= def.count())) continue;
            tiers.get(def.tier()).add(def);
        }
        for (var list : tiers.values()) Collections.shuffle(list, random);
        if (mix != null) {
            var candidates = new ArrayList<Def>();
            for (var list : tiers.values()) for (Def def : list) {
                if (mix.filter() == CardMix.Filter.ITEMS && def.kind().task()) continue;
                if (mix.filter() == CardMix.Filter.TASKS && !def.kind().task()) continue;
                candidates.add(def);
            }
            var chosen = ExactCardDeal.pick(candidates, mix.counts(), mix.filter() == CardMix.Filter.TASKS ? CARD : maxTasks, random);
            return chosen;
        }
        var deal = new Deal(maxTasks);
        Tier[] all = Tier.values();
        for (int t = 0; t < all.length; t++) want[t] -= deal.take(tiers.get(all[t]), want[t], false, false);
        for (int t = 0; t < all.length; t++) {
            for (int distance = 1; distance < all.length && want[t] > 0; distance++) {
                if (t + distance < all.length) want[t] -= deal.take(tiers.get(all[t + distance]), want[t], false, false);
                if (t - distance >= 0 && want[t] > 0) want[t] -= deal.take(tiers.get(all[t - distance]), want[t], false, false);
            }
        }
        for (int relax = 1; relax <= 2 && deal.picked.size() < CARD; relax++) {
            for (int t = all.length - 1; t >= 0 && deal.picked.size() < CARD; t--) {
                deal.take(tiers.get(all[t]), CARD - deal.picked.size(), true, relax == 2);
            }
        }
        if (deal.picked.size() < CARD) return null;
        Collections.shuffle(deal.picked, random);
        return List.copyOf(deal.picked);
    }

    private static final class Deal {
        final List<Def> picked = new ArrayList<>();
        final Set<String> groups = new HashSet<>();
        final int maxTasks;
        int tasks;

        Deal(int maxTasks) { this.maxTasks = maxTasks; }

        int take(List<Def> from, int wanted, boolean ignoreTasks, boolean ignoreGroups) {
            int taken = 0;
            for (var it = from.iterator(); it.hasNext() && taken < wanted && picked.size() < CARD; ) {
                Def def = it.next();
                if (!ignoreGroups && groups.contains(def.group())) continue;
                if (!ignoreTasks && def.kind().task() && tasks >= maxTasks) continue;
                it.remove();
                picked.add(def);
                groups.add(def.group());
                if (def.kind().task()) tasks++;
                taken++;
            }
            return taken;
        }
    }
}
