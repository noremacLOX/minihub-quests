package dev.minihub.quests;

import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** The few package-private helpers of the quest mod that the own Bingo engine (dev.minihub.quests.engine) needs. */
public final class EngineBridge {
    private EngineBridge() {}

    public static String defaultQuestMode() { return QuestsMod.ROUNDS.nextMode().name().toLowerCase(java.util.Locale.ROOT); }

    public static String workshopEventTemplate() { return BingoMatchEvents.activeTemplate(); }

    public static String eventTemplateTitle(String id) { return BingoMatchEvents.templateTitle(id); }

    public static <T> T readJson(Path path, Class<T> type) throws IOException {
        return QuestAccounts.readJson(path, type);
    }

    public static void writeJson(Path path, Object value) throws IOException {
        QuestAccounts.writeJson(path, value);
    }

    public static int coins(ServerPlayer player) {
        var account = QuestsMod.session(player).account;
        return account == null ? -1 : account.coins();
    }

    public static boolean canConfigure(CommandSourceStack source) {
        return QuestsMod.canConfigure(source);
    }

    /** True while TeleportCountdown shows its countdown in the player's action bar (do not overwrite it). */
    public static boolean teleportCountdown(ServerPlayer player) {
        return TeleportCountdown.showing(player);
    }

    /** Solid footing, two free blocks, no fluid or harmful blocks (the shop teleport rule). */
    public static boolean safe(ServerLevel level, BlockPos pos) {
        return QuestShop.safe(level, pos);
    }
}
