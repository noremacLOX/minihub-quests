package dev.minihub.questshud;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** "Where to get" hints per item id from assets/minihub_quests_hud/bingo/where_ru.json (item id -> Russian text); optional. */
final class BingoWhere {
    private BingoWhere() {}

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("MiniHub Quests HUD/Bingo");
    private static final String PATH = "/assets/minihub_quests_hud/bingo/where_ru.json";
    private static Map<String, String> map;

    static synchronized String get(String itemId) {
        if (itemId == null || itemId.isEmpty()) return null;
        if (map == null) load();
        String v = map.get(itemId);
        if (v == null && itemId.startsWith("minecraft:")) v = map.get(itemId.substring(10));
        return v == null || v.isBlank() ? null : v;
    }

    private static void load() {
        map = Map.of();
        try (var in = BingoWhere.class.getResourceAsStream(PATH)) {
            if (in == null) return;
            Map<String, String> read = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
                new TypeToken<Map<String, String>>() {}.getType());
            if (read != null) map = read;
        } catch (Exception e) {
            LOG.warn("where_ru.json is unreadable, no 'where to get' hints: {}", e.toString());
        }
    }
}
