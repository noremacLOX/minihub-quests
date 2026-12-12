package dev.minihub.questshud;

import dev.minihub.questshud.BingoData.Tile;
import java.io.IOException;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The one place that decides what kind of objective a Bingo cell is, and so whether the tooltip may show "Где взять" and
 * the JEI recipe. Item cells and item collections get the hint; tasks (stats, never_*, nbt_*, advancements) never do.
 */
final class BingoClassify {
    private BingoClassify() {}

    private static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests HUD/Bingo");

    enum Kind {
        /** Tile id is the item's registry id: "get this item". */
        PLAIN_ITEM,
        /** challenge/many_*, all_*, one_of*, simplified/one_of_*: a collection of items, the hint goes on the items. */
        COLLECTION,
        /** stat_*, never_*, nbt_*, advancements and anything else: only Bingo's own objective text. */
        TASK
    }

    static Kind classify(Tile t) { return classify(t.id(), t.itemId()); }

    static Kind classify(String id, String itemId) {
        if (id == null) return Kind.TASK;
        if (id.startsWith("engine:")) return id.startsWith(EngineSnapshot.ANY_PREFIX) ? Kind.COLLECTION : Kind.TASK; // own engine cells
        if (itemId != null && !itemId.isEmpty() && id.equals(itemId)) return Kind.PLAIN_ITEM;
        int colon = id.indexOf(':');
        String path = colon < 0 ? id : id.substring(colon + 1);
        if (path.startsWith("challenge/")) {
            String name = path.substring("challenge/".length());
            return name.startsWith("many_") || name.startsWith("all_") || name.startsWith("one_of") ? Kind.COLLECTION : Kind.TASK;
        }
        if (path.startsWith("simplified/one_of")) return Kind.COLLECTION;
        return Kind.TASK;
    }

    /** Hint and recipe allowed for this cell. */
    static boolean showsHint(Tile t) { return classify(t) != Kind.TASK; }

    /**
     * Self-check over every objective id found in Bingo's jar (data/.../objectives/**): stat_, never_, nbt_ must be TASK,
     * many_, all_, one_of must be COLLECTION. Logs the count per kind at debug; returns the number of violations.
     */
    static int selfCheck() {
        int bad = 0;
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        try {
            var container = FabricLoader.getInstance().getModContainer(BingoBridge.MOD_ID);
            if (container.isEmpty()) return 0;
            var root = container.get().findPath("data/yet-another-minecraft-bingo/yet-another-minecraft-bingo/objectives");
            if (root.isEmpty()) return 0;
            try (Stream<java.nio.file.Path> walk = Files.walk(root.get())) {
                for (var file : (Iterable<java.nio.file.Path>) walk.filter(f -> f.toString().endsWith(".json"))::iterator) {
                    String rel = root.get().relativize(file).toString().replace('\\', '/');
                    String path = rel.substring(0, rel.length() - 5);
                    Kind k = classify("yet-another-minecraft-bingo:" + path, "");
                    counts.merge(k, 1, Integer::sum);
                    String name = path.substring(path.indexOf('/') + 1);
                    boolean expectCollection = path.startsWith("challenge/") && (name.startsWith("many_") || name.startsWith("all_") || name.startsWith("one_of"))
                        || path.startsWith("simplified/one_of");
                    boolean expectTask = name.startsWith("stat_") || name.startsWith("never_") || name.startsWith("nbt_");
                    if (expectCollection && k != Kind.COLLECTION || expectTask && k != Kind.TASK) {
                        bad++;
                        LOG.warn("Bingo objective {} classified as {}", path, k);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.debug("Objective self-check skipped: {}", e.toString());
        }
        LOG.debug("Bingo objective classes: {} (violations {})", counts, bad);
        return bad;
    }
}
