package dev.minihub.questshud;

import com.google.gson.Gson;
import dev.minihub.questshud.BingoData.Phase;
import dev.minihub.questshud.BingoData.Snapshot;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Glue between Bingo and the MiniHub results window: the "takeover" setting, the tab to open on, interception of Bingo's own
 * card screen and the settings page. Everything that touches Bingo goes through {@link BingoBridge}. Works for our own engine too
 * (no Bingo mod needed): the window then reads the engine State.
 */
final class BingoHub {
    private BingoHub() {}

    private static final Gson JSON = new Gson();
    private static final long REUSE_NANOS = 600_000_000L;

    private static final class Options { boolean takeover = true; }

    /** Team whose card the "Карточка" tab shows ("" = the player's own team). */
    static String viewTeam = "";

    /** Where Настройки was opened from, so its back arrow returns there: the results window tab, or the journal view (quests / shop + scroll). */
    record Origin(boolean results, String tab, boolean shop, int row, String settingsPage) {
        Origin(boolean results, String tab, boolean shop, int row) { this(results, tab, shop, row, ""); }
    }

    static Origin settingsOrigin;

    private static Options options = new Options();
    private static Path file;
    private static final Map<Phase, String> LAST_TAB = new EnumMap<>(Phase.class);
    private static Object seenOver;
    private static WeakReference<ItogiScreen> recent = new WeakReference<>(null);
    private static long recentAt;
    private static long closedTick = Long.MIN_VALUE / 2;

    private static long now() {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime();
    }

    /** Called once from QuestHud.onInitializeClient. */
    static void register() {
        try {
            registerInner();
        } catch (Throwable e) {
            BingoBridge.markBroken(e, "register");
        }
    }

    private static void registerInner() {
        file = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests-hud-bingo.json");
        try {
            if (Files.exists(file)) {
                var read = JSON.fromJson(Files.readString(file), Options.class);
                if (read != null) options = read;
            }
        } catch (IOException | RuntimeException ignored) {
            options = new Options();
        }
        ClientTickEvents.START_CLIENT_TICK.register(BingoHub::tick);
        ClientTickEvents.END_CLIENT_TICK.register(BingoHub::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { seenOver = null; LAST_TAB.clear(); recent.clear(); });
        if (BingoBridge.modLoaded()) BingoClassify.selfCheck();
        SettingsHooks.registerPage("bingo", "Бинго", "bingo", new BingoSettingsPage());
    }

    static boolean option() { return options.takeover; }

    static void setOption(boolean on) {
        options.takeover = on;
        if (file == null) return;
        try {
            Files.writeString(file, JSON.toJson(options));
        } catch (IOException ignored) {
            // setting stays in memory
        }
    }

    /** True when our window replaces Bingo's screen: setting on, Bingo loaded and the reflective bridge healthy. */
    /** True while a Bingo match is running (so a stale "results ready" must not steal K). */
    static boolean matchRunning() {
        if (!takeover()) return false;
        var s = BingoBridge.snapshot();
        return s != null && s.phase() == Phase.LIVE;
    }

    static boolean takeover() { return options.takeover && BingoBridge.healthy(); }

    // ---- intercepting Bingo's own screen ----

    private static void tick(Minecraft client) {
        if (client.player == null || !options.takeover) return;
        try {
            Screen screen = client.gui.screen();
            if (screen == null || !BingoBridge.isBingoHudScreen(screen) || !BingoBridge.healthy()) return;
            // our window was closed in this game tick or the previous one (K / Esc): do not bounce back, just drop Bingo's screen
            if (now() - closedTick <= 1) {
                client.gui.setScreen(null);
                return;
            }
            openWindow(client);
        } catch (Throwable e) {
            BingoBridge.markBroken(e, "tick");
        }
    }

    // ---- opening ----

    /** Called by ItogiScreen.removed(): remembers when the window closed so interception cannot reopen it at once. */
    static void noteClosed() { closedTick = now(); recent.clear(); }

    static void remember(Phase phase, String tab) { if (phase != null && tab != null) LAST_TAB.put(phase, tab); }

    /** Tab the window should show now: game state decides, "last used tab" applies in the lobby and after the score table. */
    static String defaultTab(Snapshot s) {
        if (s == null) return ItogiScreen.TAB_CARD;
        return switch (s.phase()) {
            case LIVE -> ItogiScreen.TAB_CARD;
            case OVER -> {
                boolean fresh = s.over() != null && s.over().identity() != seenOver;
                if (s.over() != null) seenOver = s.over().identity();
                yield fresh ? ItogiScreen.TAB_SCORES : LAST_TAB.getOrDefault(Phase.OVER, ItogiScreen.TAB_SCORES);
            }
            default -> LAST_TAB.getOrDefault(Phase.LOBBY, ItogiScreen.TAB_CARD);
        };
    }

    /** Opens (or re-uses, when one was opened a moment ago) the Bingo-mode window on the default tab. */
    static void openWindow(Minecraft client) {
        try {
            Snapshot s = BingoBridge.snapshot();
            if (s == null) return;
            boolean lobbyTable = QuestHud.options() != null && QuestHud.options().theme().night() && s.phase() == Phase.LOBBY;
            var again = lobbyTable ? null : recent.get();
            if (again != null && System.nanoTime() - recentAt < REUSE_NANOS) {
                client.gui.setScreen(again);
                return;
            }
            var screen = ItogiScreen.openBingo(client, "", lobbyTable ? NightSections.TABLE : defaultTab(s));
            recent = new WeakReference<>(screen);
            recentAt = System.nanoTime();
        } catch (Throwable e) {
            BingoBridge.markBroken(e, "openWindow");
            fallbackToNative(client);
        }
    }

    /** Called when the window finds the bridge broken: show Bingo's own screen instead (or just close). */
    static void fallbackToNative(Minecraft client) {
        client.gui.setScreen(null);
        if (!BingoBridge.openNativeScreen()) client.gui.setScreen(null);
    }
}
