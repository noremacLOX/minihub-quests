package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.CatalogDisplay;
import dev.minihub.questwire.CosmeticStyle;
import dev.minihub.questwire.JournalState;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import dev.minihub.questwire.QuestRewardSound;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

public final class QuestHud implements ClientModInitializer {
    private static final String NAMESPACE = "minihub_quests_hud";
    private static final String COMMAND = "minihubquests";
    private static final SoundEvent REWARD =
        SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(NAMESPACE, "quest_stamp"));
    private static JournalOptions sharedOptions;
    private static String[] pendingResults;
    private static long pendingSince;
    /** Open packet whose match is still loading: shown only if that match finished in the last 2 minutes. */
    private static String[] awaiting;
    private static long awaitingSince;
    private static final long FRESH_MS = 120_000L;
    private KeyMapping open;
    private static KeyMapping openKey;
    /** Opens the Bingo window; only without the Bingo mod, whose own key (K) would collide. */
    private static KeyMapping bingoKey;
    private long cardPressed;
    private static boolean peeking;
    static boolean peeking() { return peeking; }

    static String menuKeys() {
        var keys = new java.util.LinkedHashSet<String>();
        for (var mapping : new KeyMapping[] {bingoKey, openKey}) {
            if (mapping != null && !mapping.isUnbound()) keys.add(mapping.getTranslatedKeyMessage().getString());
        }
        return keys.isEmpty() ? "не назначена" : String.join(" / ", keys);
    }
    private CatalogDisplay catalog = CatalogDisplay.EMPTY;

    /** Window options shared with other screens (null before the client is initialised). */
    static JournalOptions options() { return sharedOptions; }

    @Override
    public void onInitializeClient() {
        var options = new JournalOptions(FabricLoader.getInstance().getConfigDir().resolve("minihub-quests-hud.json"));
        sharedOptions = options;
        Updater.init();
        JournalState.registerPayloads();
        dev.minihub.questwire.ItogiWire.register();
        ItogiStore.register();
        ItogiStore.onOpen = QuestHud::resultsReady;
        CatalogDisplay.register();
        CosmeticStyle.register();
        EffectClient.register();
        ClientPlayNetworking.registerGlobalReceiver(CosmeticStyle.State.TYPE, (state, context) -> {
            if (context.client().gui.screen() instanceof JournalScreen journal) journal.acceptCosmeticStyle(state);
        });
        ClientPlayNetworking.registerGlobalReceiver(CosmeticStyle.StateV2.TYPE, (packet, context) -> {
            if (context.client().gui.screen() instanceof JournalScreen journal) journal.acceptCosmeticStyle(packet.state());
        });
        ClientPlayNetworking.registerGlobalReceiver(CatalogDisplay.TYPE, (display, context) -> catalog = display);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { catalog = CatalogDisplay.EMPTY; pendingResults = null; awaiting = null; });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> { pendingResults = null; awaiting = null; });
        AdminPanel.register(options);
        MatchEventHud.register(options);
        MatchPanelsHud.register(options);
        PlacementPage.register(options);
        PersonaClient.register();
        EngineClient.register();
        EngineCardHud.register(options);
        MomentsHud.register(options);
        TeammateMarkerHud.register(options);
        BingoHub.register(); // BINGO-K
        ScanMarkerHud.register(options);
        ClientPlayNetworking.registerGlobalReceiver(QuestRewardSound.TYPE, (sound, context) ->
            context.client().getSoundManager().play(SimpleSoundInstance.forUI(REWARD, 1.0f, 0.8f)));
        ClientPlayNetworking.registerGlobalReceiver(JournalState.TYPE, (snapshot, context) -> {
            Minecraft client = context.client();
            if (snapshot.open() && (snapshot.settingsView() || snapshot.questsAvailable() || !snapshot.offers().isEmpty())) {
                client.gui.setScreen(new JournalScreen(snapshot, options,
                    catalog.view() == snapshot.view() ? catalog : CatalogDisplay.EMPTY));
                catalog = CatalogDisplay.EMPTY;
            } else if (client.gui.screen() instanceof JournalScreen journal && snapshot.view() == journal.view()) {
                journal.update(snapshot);
            }
        });
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(NAMESPACE, "controls"));
        open = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minihub_quests_hud.open",
            InputConstants.KEY_K, category));
        openKey = open;
        if (!FabricLoader.getInstance().isModLoaded(BingoBridge.MOD_ID)) {
            bingoKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minihub_quests_hud.open_bingo", InputConstants.KEY_B, category));
        }
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            NightCelebration.tick(client);
            // own engine: the Bingo window on its own key (nothing happens while the server has no engine)
            while (bingoKey != null && bingoKey.consumeClick()) {
                if (client.gui.screen() == null && BingoBridge.engine()) {
                    if (options.theme().night() && BingoHub.matchRunning() && client.player != null) {
                        if (cardPressed == 0) cardPressed = System.nanoTime();
                    } else BingoHub.openWindow(client);
                }
            }
            if (cardPressed != 0) {
                boolean cancelled = client.gui.screen() != null || client.player == null || !BingoBridge.engine()
                    || !BingoHub.matchRunning() || !client.isWindowActive();
                if (cancelled || !bingoKey.isDown()) {
                    if (!cancelled && !peeking) BingoHub.openWindow(client);
                    cardPressed = 0;
                    peeking = false;
                } else peeking = System.nanoTime() - cardPressed >= 230_000_000L;
            }
            while (open.consumeClick()) {
                if (client.gui.screen() == null) {
                    // BINGO-K: the results get K only for the 120 s after a match end, never once a new match runs
                    if (pendingResults != null && BingoHub.matchRunning()) pendingResults = null;
                    if (options.theme().night() && BingoBridge.engine() && EngineClient.phase(dev.minihub.questwire.EngineWire.PHASE_LOBBY)) BingoHub.openWindow(client);
                    else if (pendingResults != null) openResults(client);
                    else if (BingoHub.takeover()) BingoHub.openWindow(client); // BINGO-K: K opens the Bingo window
                    else openMenu(client);
                }
            }
            if (pendingResults != null && System.nanoTime() - pendingSince > 120_000_000_000L) pendingResults = null;
            checkAwaiting(client);
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath(NAMESPACE, "quests"), (graphics, time) -> {
                Minecraft client = Minecraft.getInstance();
                float hintScale = options.hint().scale;
                if (client.gui.screen() == null && pendingResults != null && System.nanoTime() - pendingSince < 5_000_000_000L) {
                    String key = open.isUnbound() ? "" : "  [" + open.getTranslatedKeyMessage().getString() + "]";
                    String text = "Итоги матча готовы" + key;
                    int tw = client.font.width(text) + 13;
                    int tx = (client.getWindow().getGuiScaledWidth() - tw) / 2;
                    graphics.fill(tx, 24, tx + tw, 41, 0xE51A2330);
                    graphics.fill(tx, 24, tx + 2, 41, 0xFFFFC15A);
                    graphics.text(client.font, text, tx + 7, 29, 0xFFFFEAAD);
                }
                if (client.gui.screen() != null || hintScale == 0) return;
                String entry = availableEntry(client);
                if (entry == null) return;
                int x = 6;
                int y = Math.min(hudY(client, client.getWindow().getGuiScaledHeight()),
                    Math.max(0, client.getWindow().getGuiScaledHeight() - 24));
                String name = switch (entry) {
                    case "journal" -> "Квесты";
                    case "shop" -> "Магазин";
                    default -> "Настройки";
                };
                String label = open.isUnbound() ? name : name + "  [" + open.getTranslatedKeyMessage().getString() + "]";
                int w = client.font.width(label) + 13;
                graphics.pose().pushMatrix();
                graphics.pose().translate(x, y).scale(hintScale);
                graphics.fill(0, 0, w, 17, 0xE51A2330);
                graphics.fill(0, 0, 2, 17, 0xFFFFC15A);
                graphics.text(client.font, label, 7, 4, 0xFFFFEAAD);
                graphics.pose().popMatrix();
            });
    }

    private static void resultsReady(String matchId, String tab) {
        // a new round invalidates older prompts; the new one waits for its data to prove it is fresh
        pendingResults = null;
        awaiting = new String[] {matchId, tab};
        awaitingSince = System.nanoTime();
    }

    private static void checkAwaiting(Minecraft client) {
        if (awaiting == null) return;
        var m = ItogiStore.match(awaiting[0]);
        if (m == null) {
            if (!ItogiStore.error(dev.minihub.questwire.ItogiWire.Kind.MATCH, awaiting[0]).isEmpty()
                    || System.nanoTime() - awaitingSince > 15_000_000_000L) awaiting = null;
            return;
        }
        long end = m.startedAt() + m.durationSec() * 1000L;
        long age = System.currentTimeMillis() - end;
        var ready = awaiting;
        awaiting = null;
        if (age < -60_000L || age > FRESH_MS) return;
        showResults(ready[0], ready[1]);
    }

    private static void showResults(String matchId, String tab) {
        Minecraft client = Minecraft.getInstance();
        var screen = client.gui.screen();
        // BINGO-K: in Bingo mode the window is already open (or Bingo's screen is about to be replaced): keep the tab, load the match
        if (screen instanceof ItogiScreen window && window.bingoMode()) {
            pendingResults = null;
            window.showMatch(matchId);
        } else if (screen == null || screen instanceof net.minecraft.client.gui.screens.ChatScreen || screen instanceof ItogiScreen) {
            pendingResults = null;
            openResultsWindow(client, matchId, tab);
        } else {
            pendingResults = new String[] {matchId, tab};
            pendingSince = System.nanoTime();
        }
    }

    private static void openResults(Minecraft client) {
        var results = pendingResults;
        pendingResults = null;
        if (results != null) openResultsWindow(client, results[0], results[1]);
    }

    /** BINGO-K: with Bingo over, the results open on Очки in the Bingo window; otherwise the old itogi tab. */
    private static void openResultsWindow(Minecraft client, String matchId, String tab) {
        var snap = BingoHub.takeover() ? BingoBridge.snapshot() : null;
        if (snap != null && snap.phase() == BingoData.Phase.OVER) ItogiScreen.openBingo(client, matchId, BingoHub.defaultTab(snap));
        else ItogiScreen.open(client, matchId, tab);
    }

    /** BINGO-K: true when the key event is MiniHub's open key or Bingo's "view card" key (both default to K). */
    static boolean matchesOpenKey(net.minecraft.client.input.KeyEvent event) {
        if (openKey != null && openKey.matches(event)) return true;
        if (bingoKey != null && bingoKey.matches(event)) return true;
        var bingo = KeyMapping.get("bingo.keybind.open_card");
        return bingo != null && bingo.matches(event);
    }

    /** BINGO-K: true when the server offers /minihubquests <entry> (journal, shop, settings). */
    static boolean hasEntry(Minecraft client, String entry) {
        ClientPacketListener connection = client == null ? null : client.getConnection();
        if (connection == null || client.player == null) return false;
        var root = connection.getCommands().getRoot().getChild(COMMAND);
        return root != null && root.getChild(entry) != null;
    }

    /** BINGO-K: runs /minihubquests <entry>; the server answers by opening the journal screen. */
    static void openEntry(Minecraft client, String entry) {
        ClientPacketListener connection = client.getConnection();
        if (hasEntry(client, entry) && connection != null) connection.sendCommand(COMMAND + " " + entry);
    }

    private static int hudY(Minecraft client, int height) {
        // MiniHub hides the Bingo card in the hub. Leave room for the card elsewhere (ours is drawn while the match runs).
        if (client.level != null && !client.level.dimension().identifier().toString().equals("minihub:hub")
                && (BingoBridge.thirdParty() || sharedOptions != null && EngineCardHud.shown(sharedOptions))) {
            return Math.min(140, Math.max(6, height - 55));
        }
        return 6;
    }

    private static String availableEntry(Minecraft client) {
        ClientPacketListener connection = client.getConnection();
        if (connection == null || client.player == null) return null;
        var root = connection.getCommands().getRoot().getChild(COMMAND);
        if (root == null) return null;
        if (root.getChild("journal") != null) return "journal";
        if (root.getChild("shop") != null) return "shop";
        return root.getChild("settings") == null ? null : "settings";
    }

    private static void openMenu(Minecraft client) {
        String entry = availableEntry(client);
        ClientPacketListener connection = client.getConnection();
        if (entry != null && connection != null) connection.sendCommand(COMMAND + " " + entry);
    }
}
