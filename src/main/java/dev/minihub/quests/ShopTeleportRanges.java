package dev.minihub.quests;

import dev.minihub.questwire.AdminWire;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

final class ShopTeleportRanges {
    record Range(long min, long max) {}

    private record Settings(Map<String, Range> overrides) {}
    private static Map<String, Range> overrides = Map.of();

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/teleports.json");
    }

    static void load() {
        overrides = Map.of();
        try {
            var saved = QuestAccounts.readJson(file(), Settings.class);
            if (saved != null && saved.overrides != null) {
                var valid = new HashMap<String, Range>();
                saved.overrides.forEach((id, range) -> {
                    if (supported(ShopService.byId(id)) && range != null && AdminWire.Event.validDistance(range.min, range.max)) {
                        valid.put(id, range);
                    }
                });
                overrides = Map.copyOf(valid);
            }
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.error("Could not read shop teleport ranges", failure);
        }
    }

    static Range override(ShopService service) { return overrides.get(service.id); }

    static boolean supported(ShopService service) {
        return service == ShopService.SCATTER || service == ShopService.SCATTER_SHORT || service == ShopService.GATHER;
    }

    private ShopTeleportRanges() {}
}
