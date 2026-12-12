package dev.minihub.quests;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

final class TeleportCountdown {
    private static final List<Pending> pending = new ArrayList<>();

    private record Pending(long due, List<ServerPlayer> players, String title,
                           BooleanSupplier active, Runnable execute, Runnable cancel) {}

    static void start(List<ServerPlayer> players, String title, int seconds,
            BooleanSupplier active, Runnable execute, Runnable cancel) {
        if (seconds == 0) {
            if (active.getAsBoolean()) execute.run();
            else cancel.run();
            return;
        }
        long tick = Integer.toUnsignedLong(players.getFirst().level().getServer().getTickCount());
        var task = new Pending(tick + seconds * 20L, List.copyOf(players), title, active, execute, cancel);
        pending.add(task);
        for (var player : players) player.sendSystemMessage(warning(title, seconds));
    }

    static void tick(long tick) {
        for (var task : List.copyOf(pending)) {
            if (!task.active.getAsBoolean()) {
                pending.remove(task);
                task.cancel.run();
            } else if (tick >= task.due) {
                pending.remove(task);
                task.execute.run();
            } else if ((task.due - tick) % 20 == 0) {
                int seconds = (int) ((task.due - tick) / 20);
                for (var player : task.players) player.sendOverlayMessage(warning(task.title, seconds));
            }
        }
    }

    static void clear() { pending.clear(); }

    /** True while a pending teleport shows its countdown in this player's action bar. */
    static boolean showing(ServerPlayer player) {
        for (var task : pending) {
            for (var target : task.players) if (target.getUUID().equals(player.getUUID())) return true;
        }
        return false;
    }

    private static Component warning(String title, int seconds) {
        return Component.literal(title + " · телепортация через " + seconds + " с").withStyle(ChatFormatting.GOLD);
    }

    private TeleportCountdown() {}
}
