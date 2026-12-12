package dev.minihub.questshud;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.minihub.questshud.BingoData.Tile;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * "How to do it" texts from assets/minihub_quests_hud/bingo/howto_ru.json, keyed by advancement id, challenge id,
 * one_of group id or item id: {"id": {"goal": "...", "ways": [{"title": "...", "text": "..."}], "tip": "..."}}.
 * Optional: a missing or half-written file just means no entries.
 */
final class BingoHowto {
    private BingoHowto() {}

    record Way(String title, String text) {}

    record Entry(String goal, List<Way> ways, String tip) {}

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("MiniHub Quests HUD/Bingo");
    private static final String PATH = "/assets/minihub_quests_hud/bingo/howto_ru.json";
    private static Map<String, Entry> data;
    /** Dev hook: replaces the file contents. */
    static Map<String, Entry> testData;

    private static synchronized Map<String, Entry> data() {
        if (testData != null) return testData;
        if (data == null) {
            data = Map.of();
            try (var in = BingoHowto.class.getResourceAsStream(PATH)) {
                if (in != null) {
                    Map<String, Entry> read = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, Entry>>() {}.getType());
                    if (read != null) data = read;
                }
            } catch (Exception e) {
                LOG.warn("howto_ru.json is unreadable, no how-to hints: {}", e.toString());
            }
        }
        return data;
    }

    /** True when this entry has anything to show. */
    static boolean usable(Entry e) {
        return e != null && (notBlank(e.goal()) || (e.ways() != null && !e.ways().isEmpty()) || notBlank(e.tip()));
    }

    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }

    /** Read-only view of every id in the file (as written: with or without the namespace). */
    static java.util.Set<String> ids() {
        return java.util.Collections.unmodifiableSet(data().keySet());
    }

    /** Usable entry stored under this id (also tried without / with the "minecraft:" namespace), else null. */
    static Entry byId(String id) {
        if (id == null || id.isEmpty()) return null;
        var map = data();
        Entry e = map.get(id);
        if (!usable(e) && id.startsWith("minecraft:")) e = map.get(id.substring(10));
        if (!usable(e) && !id.contains(":")) e = map.get("minecraft:" + id);
        return usable(e) ? e : null;
    }

    /**
     * Entry for a cell: its own id first (task / advancement / challenge / group id, also without the namespace), then the item id
     * for item cells and collections. Task cells never fall back to the item's entry.
     */
    static Entry get(Tile t) {
        var map = data();
        if (map.isEmpty()) return null;
        String id = t.id();
        Entry e = map.get(id);
        if (!usable(e) && id.contains(":")) e = map.get(id.substring(id.indexOf(':') + 1));
        if (!usable(e) && BingoClassify.classify(t) != BingoClassify.Kind.TASK && !t.itemId().isEmpty()) {
            e = map.get(t.itemId());
            if (!usable(e) && t.itemId().startsWith("minecraft:")) e = map.get(t.itemId().substring(10));
        }
        return usable(e) ? e : null;
    }
}
