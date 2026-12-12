package dev.minihub.quests;

import dev.minihub.questwire.AdminWire;
import dev.minihub.questwire.SabotageStatus;
import dev.minihub.questwire.SabotageRules;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class ShopRestrictions {
    private static final int MAX_TICKS = AdminWire.MAX_SHOP_DURATION * 20;
    private static final Duration MAX_DURATION = Duration.ofSeconds(AdminWire.MAX_SHOP_DURATION);
    private static final Map<ShopService, Restriction> restrictions = new EnumMap<>(ShopService.class);
    private static final Map<UUID, Long> lastCraftNotice = new HashMap<>();
    private static long ticksUntilCutoff = MAX_TICKS;

    private record Restriction(String round, long ends) {}

    static boolean active(ServerPlayer player, ShopService service) {
        return remaining(player.level(), service) > 0;
    }

    static void tick(long tick, Duration matchTimeLeft) {
        restrictions.values().removeIf(restriction -> restriction.ends() <= tick);
        Duration usable = matchTimeLeft == null ? MAX_DURATION : matchTimeLeft.minus(SabotageRules.EFFECT_CUTOFF);
        ticksUntilCutoff = usable.compareTo(MAX_DURATION) >= 0 ? MAX_TICKS : Math.max(0, (usable.toMillis() + 49) / 50);
    }

    static void push(ServerPlayer player, QuestsMod.Session session) {
        SabotageStatus next = SabotageStatus.HIDDEN;
        if (player.isAlive() && QuestsMod.canProgress(player) && !restrictions.isEmpty()) {
            var level = player.level();
            next = new SabotageStatus(seconds(remaining(level, ShopService.CRAFT_LOCK)),
                seconds(remaining(level, ShopService.FURNACE_LOCK)));
        }
        if (!next.equals(session.sabotageStatus) && ServerPlayNetworking.canSend(player, SabotageStatus.TYPE)) {
            ServerPlayNetworking.send(player, next);
            session.sabotageStatus = next;
        }
    }

    private static int seconds(long ticks) {
        return (int) ((Math.max(0, ticks) + 19) / 20);
    }

    static int start(ServerPlayer buyer, ShopService service) {
        long durationTicks = QuestAdmin.shopSettings(service).durationSeconds() * 20L;
        restrictions.put(service, new Restriction(QuestsMod.ROUNDS.current().id(), ticks(buyer.level()) + durationTicks));
        if (service == ShopService.CRAFT_LOCK) lastCraftNotice.clear();
        return seconds(remaining(buyer.level(), service));
    }

    static void reset() {
        restrictions.clear();
        lastCraftNotice.clear();
        ticksUntilCutoff = MAX_TICKS;
    }

    public static boolean denyCrafting(ServerPlayer player) {
        long eventTime = QuestsMod.canProgress(player)
            ? BingoMatchEvents.restrictionTicks(player.level(), AdminWire.Effect.CRAFT_LOCK) : 0;
        long time = Math.max(remaining(player.level(), ShopService.CRAFT_LOCK), eventTime);
        if (time <= 0) return false;
        long now = ticks(player.level());
        if (now >= lastCraftNotice.getOrDefault(player.getUUID(), 0L)) {
            lastCraftNotice.put(player.getUUID(), now + 20);
            player.sendOverlayMessage(Component.literal("Крафт заблокирован ещё " + seconds(time) + " с"));
        }
        return true;
    }

    public static boolean furnacePaused(ServerLevel level) {
        return remaining(level, ShopService.FURNACE_LOCK) > 0
            || BingoMatchEvents.restrictionTicks(level, AdminWire.Effect.FURNACE_LOCK) > 0;
    }

    private static long remaining(ServerLevel level, ShopService service) {
        var restriction = restrictions.get(service);
        if (restriction == null || !QuestsMod.ROUNDS.playing() || !QuestsMod.isBingoGameWorld(level.dimension())
                || !restriction.round().equals(QuestsMod.ROUNDS.current().id())) return 0;
        return Math.min(restriction.ends() - ticks(level), ticksUntilCutoff);
    }

    private static long ticks(ServerLevel level) {
        return Integer.toUnsignedLong(level.getServer().getTickCount());
    }

    private ShopRestrictions() {}
}
