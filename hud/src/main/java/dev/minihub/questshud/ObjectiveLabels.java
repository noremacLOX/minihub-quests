package dev.minihub.questshud;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.minihub.questwire.ItogiData;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * How the results windows show a Bingo card objective. Matches archive Bingo's own display (name component, icon) with
 * every cell; this class remembers it by cell id and falls back for older archives: item names, advancement titles,
 * Bingo's language keys, and finally a readable tail of the id. It never returns a raw namespaced id.
 */
final class ObjectiveLabels {
    private static final Map<String, ItogiData.Label> LABELS = new HashMap<>();
    private static final Map<String, String> NAMES = new HashMap<>();
    private static final Map<String, String> ICONS = new HashMap<>();
    private static final String[] ADVANCEMENT_TABS = {"story", "nether", "end", "adventure", "husbandry"};

    private ObjectiveLabels() {}

    static synchronized void learn(ItogiData.Match match) {
        if (match == null || match.cells() == null) return;
        for (var cell : match.cells()) if (cell != null && cell.label() != null) LABELS.put(cell.item(), cell.label());
        NAMES.clear();
        ICONS.clear();
    }

    static synchronized void learn(ItogiData.CellStats stats) {
        if (stats == null) return;
        for (var cell : stats.cells()) if (cell.label() != null) LABELS.put(cell.item(), cell.label());
        NAMES.clear();
        ICONS.clear();
    }

    private static boolean item(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key);
    }

    /** The text to show for a cell id. */
    static synchronized String name(String id) {
        return NAMES.computeIfAbsent(id, ObjectiveLabels::resolveName);
    }

    /** An item registry id to draw as the icon of a cell id. */
    static synchronized String icon(String id) {
        return ICONS.computeIfAbsent(id, ObjectiveLabels::resolveIcon);
    }

    private static String resolveName(String id) {
        var label = LABELS.get(id);
        if (label != null && label.name() != null) {
            try {
                var parsed = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(label.name())).result();
                if (parsed.isPresent()) {
                    String text = parsed.get().getString();
                    if (!text.isBlank()) return text;
                }
            } catch (RuntimeException broken) {
                // fall through to the guesses
            }
        }
        if (item(id)) {
            var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id)));
            return stack.getHoverName().getString();
        }
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        String namespace = id.contains(":") ? id.substring(0, id.indexOf(':')) : "minecraft";
        String advancement = "advancements." + (namespace.equals("minecraft") ? "" : namespace + ".") + path.replace('/', '.') + ".title";
        String translated = translate(advancement);
        if (translated != null) return translated;
        translated = translate("bingo.objective." + path.replace('/', '.'));
        if (translated != null) return translated;
        String tail = path.substring(path.lastIndexOf('/') + 1).replace('_', ' ').strip();
        return tail.isEmpty() ? id : Character.toUpperCase(tail.charAt(0)) + tail.substring(1);
    }

    private static String translate(String key) {
        String text = Component.translatable(key, "…").getString();
        return text.equals(key) ? null : text;
    }

    private static String resolveIcon(String id) {
        var label = LABELS.get(id);
        if (label != null && label.icon() != null && item(label.icon())) return label.icon();
        if (item(id)) return id;
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        for (String tab : ADVANCEMENT_TABS) if (path.startsWith(tab + "/")) return "minecraft:knowledge_book";
        return "minecraft:paper";
    }
}
