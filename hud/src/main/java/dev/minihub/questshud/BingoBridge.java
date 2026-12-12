package dev.minihub.questshud;

import dev.minihub.questshud.BingoData.Feed;
import dev.minihub.questshud.BingoData.Over;
import dev.minihub.questshud.BingoData.Phase;
import dev.minihub.questshud.BingoData.Ready;
import dev.minihub.questshud.BingoData.Score;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questshud.BingoData.Tile;
import dev.minihub.questshud.BingoData.Vote;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reflection-only bridge to the Bingo mod (me.jfenn.bingo): reads the client state, sends votes, opens JEI recipes and
 * Bingo's own screens. No compile dependency. On any failure the bridge marks itself broken, logs once and every caller
 * falls back to Bingo's own screen. When the server runs our own engine ({@link EngineClient}) the snapshot comes from
 * its State instead and every reflective call below is a harmless no-op, whether the Bingo mod is installed or not.
 */
final class BingoBridge {
    private BingoBridge() {}

    static final String MOD_ID = "yet-another-minecraft-bingo";
    static final long NONE = Long.MIN_VALUE;
    private static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests HUD/Bingo");
    private static final ClassLoader LOADER = BingoBridge.class.getClassLoader();
    private static final Map<String, Method> GETTERS = new ConcurrentHashMap<>();
    private static final Method[] NO_METHOD = new Method[0];

    private static boolean broken;
    private static boolean engineWarned;
    private static boolean tried;
    private static Object koin;
    private static Method koinGet;
    private static Method kotlinClass;
    private static Object state;
    private static Snapshot cached;
    private static long cachedAt;
    private static String lastError = "";

    /** The Bingo mod is installed on this client. */
    static boolean modLoaded() { return FabricLoader.getInstance().isModLoaded(MOD_ID); }

    /** The server runs our own engine. */
    static boolean engine() { return EngineClient.active(); }

    /** Bingo data is available: from the own engine or from the Bingo mod. */
    static boolean present() { return engine() || modLoaded(); }

    /** The Bingo mod is installed and the server uses it (not the own engine): the only case that reflects into it. */
    static boolean thirdParty() { return !engine() && modLoaded(); }

    /** True when the own engine runs, or Bingo is loaded and the reflective bridge initialised and has not failed so far. */
    static boolean healthy() { return engine() || live(); }

    private static boolean live() {
        if (engine() || broken || !modLoaded()) return false;
        if (state == null) init();
        return !broken && state != null;
    }

    static String lastError() { return lastError; }

    static void markBroken(Throwable e, String where) {
        if (engine()) {
            if (!engineWarned) LOG.warn("Bingo window error ({}): {}", where, String.valueOf(e));
            engineWarned = true;
            return;
        }
        if (!broken) LOG.warn("Bingo bridge disabled ({}): {}", where, String.valueOf(e));
        broken = true;
        lastError = where + ": " + e;
        cached = null;
    }

    /** Test hook: allow retrying after a failure. */
    static void resetForTests() { broken = false; tried = false; state = null; koin = null; cached = null; GETTERS.clear(); }

    private static synchronized void init() {
        if (tried && state == null) {
            // Koin may not be ready the very first frames; retry a few times before giving up.
            if (broken) return;
        }
        try {
            Class<?> bk = Class.forName("me.jfenn.bingo.platform.scope.BingoKoin", false, LOADER);
            Object holder = bk.getField("INSTANCE").get(null);
            Object app;
            try {
                app = bk.getMethod("getKoinApp").invoke(holder);
            } catch (ReflectiveOperationException e) {
                // lateinit koinApp not assigned yet: Bingo client init has not run
                tried = true;
                return;
            }
            if (app == null) { tried = true; return; }
            koin = call(app, "getKoin");
            Class<?> kc = Class.forName("kotlin.jvm.internal.Reflection", false, LOADER);
            kotlinClass = kc.getMethod("getOrCreateKotlinClass", Class.class);
            for (Method m : koin.getClass().getMethods()) {
                if (m.getName().equals("get") && m.getParameterCount() == 3 && m.getParameterTypes()[0].getName().equals("kotlin.reflect.KClass")) koinGet = m;
            }
            if (koinGet == null) throw new NoSuchMethodException("Koin.get(KClass, Qualifier, Function0)");
            state = koinInstance("me.jfenn.bingo.client.common.state.BingoHudState");
            if (state == null) throw new IllegalStateException("BingoHudState not found");
            // fail fast if the API shape changed
            call(state, "getCards");
            call(state, "getGameOver");
            call(state, "getReady");
            tried = true;
        } catch (Throwable e) {
            markBroken(e, "init");
        }
    }

    static Object koinInstance(String className) throws ReflectiveOperationException {
        Class<?> c = Class.forName(className, false, LOADER);
        Object k = kotlinClass.invoke(null, c);
        return koinGet.invoke(koin, k, null, null);
    }

    // ---- reflection helpers ----

    private static Method findGetter(Class<?> c, String name) {
        for (Method m : c.getMethods()) {
            if (m.getParameterCount() == 0 && !m.isBridge() && !m.isSynthetic()
                    && (m.getName().equals(name) || m.getName().startsWith(name + "-"))) return m;
        }
        return null;
    }

    /** Calls a no-arg getter (name or Kotlin-mangled name-hash variant); null target gives null. */
    static Object call(Object target, String name) throws ReflectiveOperationException {
        if (target == null) return null;
        String key = target.getClass().getName() + "#" + name;
        Method m = GETTERS.get(key);
        if (m == null) {
            m = findGetter(target.getClass(), name);
            if (m == null) throw new NoSuchMethodException(target.getClass().getName() + "." + name);
            try { m.setAccessible(true); } catch (RuntimeException ignored) { /* public anyway */ }
            GETTERS.put(key, m);
        }
        return m.invoke(target);
    }

    /** Like call() but missing getter or failure yields null (optional data). */
    private static Object opt(Object target, String name) {
        try { return call(target, name); } catch (Throwable e) { return null; }
    }

    private static String str(Object value) {
        if (value == null) return "";
        if (value instanceof String s) return s;
        try {
            Object inner = opt(value, "unbox-impl");
            if (inner instanceof String s) return s;
            inner = opt(value, "getId");
            if (inner instanceof String s) return s;
        } catch (Throwable ignored) { /* fall through */ }
        return String.valueOf(value);
    }

    private static Component text(Object iText) {
        Object v = opt(iText, "getValue");
        return v instanceof Component c ? c : Component.empty();
    }

    private static long secs(Object duration) {
        return duration instanceof Duration d ? d.toSeconds() : NONE;
    }

    private static boolean bool(Object o, String name) { return opt(o, name) instanceof Boolean b && b; }

    private static int integer(Object o, String name) { return opt(o, name) instanceof Number n ? n.intValue() : 0; }

    private static long lng(Object o, String name) { return opt(o, name) instanceof Number n ? n.longValue() : NONE; }

    // ---- snapshot ----

    /** Current Bingo state as plain data, refreshed at most every 80 ms; null when the bridge is unavailable. */
    /** Test hook (dev checks only): when set, snapshot() returns it instead of reading Bingo. */
    static Snapshot testOverride;

    static Snapshot snapshot() {
        if (testOverride != null) return testOverride;
        if (engine()) return EngineClient.snapshot();
        if (!live()) return null;
        long now = System.nanoTime();
        if (cached != null && now - cachedAt < 80_000_000L) return cached;
        try {
            cached = build();
            cachedAt = now;
        } catch (Throwable e) {
            markBroken(e, "snapshot");
            return null;
        }
        return cached;
    }

    static Snapshot build() throws ReflectiveOperationException {
        Object overState = call(state, "getGameOver");
        Object overPacket = overState == null ? null : call(overState, "getPacket");
        Object readyPacket = call(state, "getReady");
        Object statusPacket = call(state, "getGameStatus");
        Map<?, ?> cardMap = (Map<?, ?>) call(state, "getCards");

        Map<String, Feed> feedByKey = new LinkedHashMap<>();
        List<Feed> feed = new ArrayList<>();
        Object past = call(state, "getPastMessages");
        if (past instanceof Collection<?> list) {
            for (Object sm : new ArrayList<>(list)) {
                Object p = opt(sm, "getPacket");
                if (p == null) continue;
                Object img = opt(p, "getImage");
                Object item = opt(img, "getItem");
                String itemId = item == null ? "" : String.valueOf(opt(item, "getIdentifier"));
                Object type = opt(p, "getMessageType");
                feed.add(new Feed(secs(opt(p, "getTimeElapsed")), str(opt(p, "getTeam")), text(opt(p, "getMessage")),
                    type == null ? "" : type.toString(), itemId));
            }
            feed.sort((a, b) -> Long.compare(a.seconds(), b.seconds()));
        }

        // team cards: live cards, or the final cards when the game is over
        List<Object> cardObjects = new ArrayList<>();
        if (overState != null && opt(overState, "getCards") instanceof Collection<?> c && !c.isEmpty()) cardObjects.addAll(c);
        List<Team> liveTeams = new ArrayList<>();
        for (Object card : cardMap.values()) liveTeams.add(team(card));
        List<Team> overTeams = new ArrayList<>();
        for (Object card : cardObjects) overTeams.add(team(card));

        String status = "";
        Object st = opt(readyPacket, "getState");
        Object stStatus = opt(st, "getStatus");
        if (stStatus != null) status = stStatus.toString();
        boolean running = readyPacket != null && bool(readyPacket, "isRunning");
        // the status packet exists in the lobby too (null durations); a running game has an in-game duration
        boolean statusLive = statusPacket != null && opt(statusPacket, "getIngameDuration") instanceof Duration;
        Phase phase = overPacket != null ? Phase.OVER : "PLAYING".equals(status) || statusLive ? Phase.LIVE : Phase.LOBBY;
        Ready ready = null;
        if (readyPacket != null) {
            List<Vote> votes = new ArrayList<>();
            if (opt(readyPacket, "getVoteOptions") instanceof Collection<?> vo) {
                for (Object v : vo) {
                    votes.add(new Vote((UUID) opt(v, "getId"), text(opt(v, "getTitle")), integer(v, "getVotes"),
                        bool(v, "isSelected") || bool(v, "getClientSelected")));
                }
            }
            ready = new Ready(status, secs(opt(readyPacket, "getRemainingDuration")), integer(readyPacket, "getReadyPlayers"),
                integer(readyPacket, "getTotalPlayers"), text(opt(readyPacket, "getTitle")), text(opt(readyPacket, "getSubtitle")),
                bool(readyPacket, "getCanSendReady"), bool(readyPacket, "isReady"), running, votes);
        }

        Over over = null;
        if (overPacket != null) {
            Object textProvider = null;
            try { textProvider = koinInstance("me.jfenn.bingo.common.text.TextProvider"); } catch (Throwable ignored) { /* optional */ }
            List<Score> scores = new ArrayList<>();
            if (opt(overPacket, "getScores") instanceof Collection<?> sc) {
                for (Object s : sc) {
                    Object ts = opt(s, "getScore");
                    Component scoreText = Component.empty();
                    if (ts != null && textProvider != null) {
                        try {
                            for (Method m : ts.getClass().getMethods()) {
                                if (m.getName().equals("formatText") && m.getParameterCount() == 1) {
                                    scoreText = text(m.invoke(ts, textProvider));
                                    break;
                                }
                            }
                        } catch (Throwable ignored) { /* numbers shown instead */ }
                    }
                    Object dur = opt(s, "getDuration");
                    scores.add(new Score(integer(s, "getIndex"), str(opt(s, "getKey")), text(opt(s, "getName")),
                        integer(ts, "getItems"), integer(ts, "getLines"), integer(ts, "getCards"), scoreText,
                        dur == null ? -1 : secs(dur)));
                }
            }
            over = new Over(overPacket, text(opt(overPacket, "getTitle")), text(opt(overPacket, "getSubtitle")),
                str(opt(overPacket, "getWinner")), secs(opt(overPacket, "getDuration")), bool(overPacket, "isWinner"),
                lng(overPacket, "getWinStreak"), lng(overPacket, "getBestWinStreak"), bool(overPacket, "isBestWinStreak"),
                integer(overPacket, "getCapturedItems"), integer(overPacket, "getBestCapturedItems"),
                bool(overPacket, "isBestCapturedItems"), bool(overPacket, "isBestTime"), secs(opt(overPacket, "getPrevBestTime")),
                lng(overPacket, "getSeed"), scores, bool(overPacket, "isReadyVoteAvailable"), overTeams);
        }

        String mine = "";
        UUID me = Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
        for (var t : phase == Phase.OVER && !overTeams.isEmpty() ? overTeams : liveTeams) {
            if (me != null && t.playerIds().contains(me)) mine = t.key();
        }
        if (mine.isEmpty()) mine = str(opt(state, "getSelectedTeam"));
        long ingame = statusPacket == null ? NONE : secs(opt(statusPacket, "getIngameDuration"));
        long remaining = statusPacket == null ? NONE : secs(opt(statusPacket, "getRemainingDuration"));
        return new Snapshot(phase, liveTeams, mine, ingame, remaining, feed, ready, over);
    }

    private static Team team(Object card) throws ReflectiveOperationException {
        Object view = call(card, "getView");
        Object display = call(view, "getDisplay");
        String key = str(call(view, "getTeamKey"));
        int color = 0xFFFFFF;
        Object fmt = opt(display, "getTeamColor");
        if (opt(fmt, "getColorValue") instanceof Integer c) color = c;
        Component name = text(opt(display, "getClientTeamName"));
        if (BingoDraw.plain(name).isEmpty()) name = text(opt(display, "getTeamName"));
        List<UUID> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (opt(display, "getPlayers") instanceof Collection<?> ps) {
            for (Object p : ps) {
                if (opt(p, "getUuid") instanceof UUID id) ids.add(id);
                names.add(String.valueOf(opt(p, "getName")));
            }
        }
        List<Tile> tiles = new ArrayList<>();
        if (call(view, "getTiles") instanceof Collection<?> ts) for (Object t : ts) tiles.add(tile(t));
        int size = (int) Math.round(Math.sqrt(Math.max(1, tiles.size())));
        if (size * size != tiles.size()) size = Math.max(1, (int) Math.ceil(Math.sqrt(tiles.size())));
        int items = 0;
        for (var t : tiles) if (t.achieved() || t.captured().contains(key)) items++;
        int lines = countLines(tiles, size, key);
        return new Team(key, color, name, BingoDraw.plain(name), ids, names, size, tiles, items, lines);
    }

    private static boolean own(Tile t, String key) { return t.achieved() || t.captured().contains(key); }

    static int countLines(List<Tile> tiles, int n, String key) {
        if (tiles.size() < n * n) return 0;
        int lines = 0;
        boolean d1 = true, d2 = true;
        for (int i = 0; i < n; i++) {
            boolean row = true, col = true;
            for (int j = 0; j < n; j++) {
                row &= own(tiles.get(i * n + j), key);
                col &= own(tiles.get(j * n + i), key);
            }
            if (row) lines++;
            if (col) lines++;
            d1 &= own(tiles.get(i * n + i), key);
            d2 &= own(tiles.get(i * n + (n - 1 - i)), key);
        }
        return lines + (d1 ? 1 : 0) + (d2 ? 1 : 0);
    }

    private static ItemStack unknown;

    /** Placeholder icon for cells without an item; created lazily (item components are not bound during mod init). */
    private static ItemStack unknown() {
        if (unknown == null) unknown = new ItemStack(Items.BOOK);
        return unknown;
    }

    private static Tile tile(Object t) {
        Object image = opt(t, "getImage");
        Object action = opt(t, "getAction");
        Object itemHandle = opt(image, "getItem");
        String advancement = "";
        if (action != null && action.getClass().getSimpleName().equals("Advancement")) advancement = str(opt(action, "getId"));
        if (action != null && action.getClass().getSimpleName().equals("Item") && opt(action, "getItem") != null) itemHandle = opt(action, "getItem");
        ItemStack stack = stackOf(itemHandle);
        String itemId = itemHandle == null ? "" : String.valueOf(opt(itemHandle, "getIdentifier"));
        List<ItemStack> cycle = new ArrayList<>();
        if (opt(t, "getImageList") instanceof Collection<?> imgs) {
            for (Object i : imgs) {
                ItemStack s = stackOf(opt(i, "getItem"));
                if (s != null) cycle.add(s);
            }
        }
        List<Component> lore = new ArrayList<>();
        if (opt(t, "getLore") instanceof Collection<?> ls) for (Object l : ls) lore.add(text(l));
        List<String> captured = new ArrayList<>();
        if (opt(t, "getTeamKeys") instanceof Collection<?> ks) for (Object k : ks) captured.add(str(k));
        Object upd = opt(t, "getUpdatedAt");
        long updated = upd instanceof Instant i ? i.toEpochMilli() : 0;
        Object prog = opt(t, "getProgress");
        return new Tile(str(opt(t, "getId")), stack == null ? unknown() : stack, cycle, itemHandle, itemId, advancement,
            text(opt(t, "getName")), lore, bool(t, "isHidden"), bool(t, "isLocked"), prog instanceof Number n ? n.floatValue() : 0f,
            captured, updated, bool(image, "isAchieved"),
            action != null && action.getClass().getSimpleName().equals("Item"));
    }

    private static ItemStack stackOf(Object iItemStack) {
        if (iItemStack == null) return null;
        Object s = opt(iItemStack, "getStack");
        return s instanceof ItemStack is && !is.isEmpty() ? is : null;
    }

    // ---- actions ----

    /** Marks the vote as selected locally and sends it like BingoHudScreen.sendReady; vote = null for the lobby "ready". */
    static boolean sendReady(boolean ready, UUID vote) {
        if (engine() && vote == null) {
            EngineClient.ready(ready);
            return EngineClient.readySupported();
        }
        if (!live()) return false;
        try {
            Class<?> pk = Class.forName("me.jfenn.bingo.common.ready.SetReadyPacket", false, LOADER);
            Constructor<?> ctor = pk.getConstructor(boolean.class, UUID.class);
            Object packet = ctor.newInstance(ready, vote);
            Object events = koinInstance("me.jfenn.bingo.client.common.packet.ClientPacketEvents");
            boolean sent = false;
            for (String getter : new String[] {"getReadySetV2", "getReadySetV1"}) {
                Object handler = call(events, getter);
                Method send = null;
                for (Method m : handler.getClass().getMethods()) if (m.getName().equals("send") && m.getParameterCount() == 1) send = m;
                if (send != null && Boolean.TRUE.equals(send.invoke(handler, packet))) { sent = true; break; }
            }
            if (sent && vote != null) markVoteLocally(vote);
            return sent;
        } catch (Throwable e) {
            markBroken(e, "sendReady");
            return false;
        }
    }

    private static void markVoteLocally(UUID vote) {
        try {
            Object readyPacket = call(state, "getReady");
            if (readyPacket != null && opt(readyPacket, "getVoteOptions") instanceof Collection<?> vo) {
                for (Object v : vo) {
                    Method set = null;
                    for (Method m : v.getClass().getMethods()) if (m.getName().equals("setClientSelected")) set = m;
                    if (set != null) set.invoke(v, vote.equals(opt(v, "getId")));
                }
            }
            cached = null;
        } catch (Throwable ignored) { /* cosmetic */ }
    }

    /** True when a JEI API object exists in Bingo; actual opening may still be refused by JEI. */
    static boolean jeiLoaded() { return thirdParty() && FabricLoader.getInstance().isModLoaded("jei"); }

    static boolean openRecipe(Object itemHandle) {
        if (itemHandle == null || !live() || !jeiLoaded()) return false;
        try {
            Object jei = koinInstance("me.jfenn.bingo.client.integrations.jei.IJeiApi");
            for (Method m : jei.getClass().getMethods()) {
                if (m.getName().equals("openItemRecipe") && m.getParameterCount() == 1) return Boolean.TRUE.equals(m.invoke(jei, itemHandle));
            }
        } catch (Throwable e) {
            LOG.debug("JEI recipe failed: {}", e.toString());
        }
        return false;
    }

    /** True for the screen Bingo opens on K / card click / game over (ScreenImpl wrapping BingoHudScreen); also when the own engine runs. */
    static boolean isBingoHudScreen(Screen screen) {
        if (screen == null || !modLoaded()) return false;
        String n = screen.getClass().getName();
        if (!n.equals("me.jfenn.bingo.client.impl.screen.ScreenImpl")) return false;
        try {
            Object impl = call(screen, "getImpl");
            return impl != null && impl.getClass().getName().equals("me.jfenn.bingo.client.common.hud.screen.BingoHudScreen");
        } catch (Throwable e) {
            return false;
        }
    }

    /** Bingo's card placement editor, or null. result callback is a Kotlin Function1; returning to parent on close. */
    static Screen placementScreen(Screen parent) {
        if (!live()) return null;
        try {
            Object factory = koinInstance("me.jfenn.bingo.client.common.hud.screen.BingoCardPlacementScreen$Factory");
            Class<?> fn = Class.forName("kotlin.jvm.functions.Function1", false, LOADER);
            Class<?> unit = Class.forName("kotlin.Unit", false, LOADER);
            Object unitValue = unit.getField("INSTANCE").get(null);
            Object callback = java.lang.reflect.Proxy.newProxyInstance(LOADER, new Class<?>[] {fn}, (proxy, method, args) -> {
                if (method.getName().equals("invoke")) {
                    Minecraft mc = Minecraft.getInstance();
                    mc.execute(() -> mc.gui.setScreen(parent));
                    return unitValue;
                }
                return method.getName().equals("toString") ? "BingoPlacementCallback" : null;
            });
            for (Method m : factory.getClass().getMethods()) {
                if (m.getName().equals("create") && m.getParameterCount() == 1) {
                    return (Screen) m.invoke(factory, callback);
                }
            }
        } catch (Throwable e) {
            LOG.debug("Placement screen unavailable: {}", e.toString());
        }
        return null;
    }

    /** Bingo's own (YACL) config screen, or null when YACL or the integration is missing. */
    static Screen configScreen(Screen parent) {
        if (!thirdParty()) return null;
        try {
            Class<?> helper = Class.forName("me.jfenn.bingo.client.entrypoint.ModMenuEntrypointHelper", false, LOADER);
            Object inst = helper.getField("INSTANCE").get(null);
            Object yacl = call(inst, "getYaclIntegration");
            if (yacl == null || !bool(yacl, "isInstalled")) return null;
            for (Method m : yacl.getClass().getMethods()) {
                if (m.getName().equals("buildConfigScreen") && m.getParameterCount() == 1) return (Screen) m.invoke(yacl, parent);
            }
        } catch (Throwable e) {
            LOG.debug("Bingo config screen unavailable: {}", e.toString());
        }
        return null;
    }

    /** Opens Bingo's own card screen (BingoHudController.openCardScreen, private in Kotlin); false when impossible. */
    static boolean openNativeScreen() {
        if (!thirdParty()) return false;
        try {
            if (koin == null) init();
            if (koin == null || koinGet == null) return false;
            Object controller = koinInstance("me.jfenn.bingo.client.common.hud.BingoHudController");
            for (Method m : controller.getClass().getDeclaredMethods()) {
                if (m.getName().startsWith("openCardScreen") && m.getParameterCount() == 1) {
                    m.setAccessible(true);
                    m.invoke(controller, new Object[] {null});
                    return true;
                }
            }
        } catch (Throwable e) {
            LOG.debug("Native Bingo screen failed: {}", e.toString());
        }
        return false;
    }

    // ---- card HUD placement (Bingo's ClientConfig: alignment corner + offsets from that corner + scale) ----

    record CardPlacement(boolean right, boolean bottom, int offsetX, int offsetY, float scale) {}

    /** Size of the Bingo card on screen at scale 1 (BingoHudController.getCardPos uses 122 x 132). */
    static final int CARD_W = 122, CARD_H = 132;

    static CardPlacement cardPlacement() {
        if (!live()) return null;
        try {
            Object client = call(koinInstance("me.jfenn.bingo.common.config.BingoConfig"), "getClient");
            String align = String.valueOf(call(client, "getCardAlignment"));
            return new CardPlacement(align.endsWith("RIGHT"), align.startsWith("BOTTOM"), ((Number) call(client, "getCardOffsetX")).intValue(),
                ((Number) call(client, "getCardOffsetY")).intValue(), ((Number) call(client, "getCardScale")).floatValue());
        } catch (Throwable e) {
            LOG.debug("Card placement unavailable: {}", e.toString());
            return null;
        }
    }

    /** Writes the placement into Bingo's client config; save = also persist it to Bingo's config file. */
    static void setCardPlacement(CardPlacement p, boolean save) {
        if (!live()) return;
        try {
            Object config = koinInstance("me.jfenn.bingo.common.config.BingoConfig");
            Object client = call(config, "getClient");
            Class<?> alignClass = Class.forName("me.jfenn.bingo.common.config.CardAlignment", false, LOADER);
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object align = Enum.valueOf((Class) alignClass, (p.bottom() ? "BOTTOM_" : "TOP_") + (p.right() ? "RIGHT" : "LEFT"));
            for (Method m : client.getClass().getMethods()) {
                if (m.getParameterCount() != 1) continue;
                switch (m.getName()) {
                    case "setCardAlignment" -> m.invoke(client, align);
                    case "setCardOffsetX" -> m.invoke(client, p.offsetX());
                    case "setCardOffsetY" -> m.invoke(client, p.offsetY());
                    case "setCardScale" -> m.invoke(client, p.scale());
                    default -> { }
                }
            }
            if (save) {
                Object service = koinInstance("me.jfenn.bingo.common.config.ConfigService");
                for (Method m : service.getClass().getMethods()) {
                    if (m.getName().equals("writeConfig") && m.getParameterCount() == 1) { m.invoke(service, config); break; }
                }
            }
        } catch (Throwable e) {
            markBroken(e, "setCardPlacement");
        }
    }
}
