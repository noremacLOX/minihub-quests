package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.*;

/** Dev-only remote control: reads commands appended to ctl.txt in the game dir, writes results to ctl.out. */
public final class DevCheck implements ClientModInitializer {
    private Path ctl, out, shots;
    private int cursor;
    private int wait;
    private final List<Runnable> later = new ArrayList<>();
    private final List<int[]> timers = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        Path dir = Path.of(System.getProperty("user.dir"));
        ctl = dir.resolve("ctl.txt");
        out = dir.resolve("ctl.out");
        shots = Path.of(System.getProperty("devcheck.shots", dir.resolve("shots").toString()));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((m, overlay) -> log("MSG " + m.getString()));
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.CHAT.register((m, sm, sender, params, ts) -> log("CHAT " + m.getString()));
        log("devcheck ready dir=" + dir);
    }

    private void log(String s) {
        try { Files.writeString(out, s + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (Exception ignored) {}
    }

    private void tick(Minecraft mc) {
        for (var it = timers.iterator(); it.hasNext(); ) { var t = it.next(); }
        if (!later.isEmpty()) { var l = new ArrayList<>(later); later.clear(); l.forEach(Runnable::run); }
        if (wait > 0) { wait--; return; }
        try {
            if (!Files.exists(ctl)) return;
            var lines = Files.readAllLines(ctl);
            while (cursor < lines.size()) {
                String line = lines.get(cursor++).trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                try { run(mc, line); } catch (Throwable e) { log("ERR " + line + " : " + e); e.printStackTrace(); }
                if (wait > 0) return;
            }
        } catch (Exception e) { log("ERR io " + e); }
    }

    private static int keyCode(String n) {
        return switch (n.toUpperCase()) {
            case "K" -> InputConstants.KEY_K; case "R" -> InputConstants.KEY_R; case "ENTER" -> InputConstants.KEY_RETURN; case "T" -> InputConstants.KEY_T;
            case "TAB" -> InputConstants.KEY_TAB; case "ESC" -> InputConstants.KEY_ESCAPE; case "LEFT" -> InputConstants.KEY_LEFT;
            case "RIGHT" -> InputConstants.KEY_RIGHT; case "LSHIFT" -> InputConstants.KEY_LSHIFT;
            default -> n.length() == 1 && Character.isDigit(n.charAt(0)) ? InputConstants.KEY_1 + (n.charAt(0) - 0x31) : n.charAt(0);
        };
    }

    private void run(Minecraft mc, String line) throws Exception {
        String[] p = line.split("\\s+", 2);
        String arg = p.length > 1 ? p[1] : "";
        switch (p[0]) {
            case "wait" -> wait = Integer.parseInt(arg);
            case "cmd" -> mc.getConnection().sendCommand(arg);
            case "chat" -> mc.getConnection().sendChat(arg);
            case "key" -> {
                int code = keyCode(arg.split(" ")[0]);
                int mods = arg.contains("shift") ? 1 : 0;
                long w = mc.getWindow().handle();
                mc.keyboardHandler.keyPress(w, 1, new KeyEvent(code, 0, mods));
                later.add(() -> mc.keyboardHandler.keyPress(w, 0, new KeyEvent(code, 0, mods)));
            }
            case "move" -> {
                String[] xy = arg.split(" ");
                double gx = Double.parseDouble(xy[0]), gy = Double.parseDouble(xy[1]);
                double sx = gx * mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth();
                double sy = gy * mc.getWindow().getScreenHeight() / mc.getWindow().getGuiScaledHeight();
                var f1 = mc.mouseHandler.getClass().getDeclaredField("xpos"); f1.setAccessible(true); f1.setDouble(mc.mouseHandler, sx);
                var f2 = mc.mouseHandler.getClass().getDeclaredField("ypos"); f2.setAccessible(true); f2.setDouble(mc.mouseHandler, sy);
            }
            case "click" -> {
                String[] xy = arg.split(" ");
                var s = mc.gui.screen();
                if (s != null) log("click -> " + s.mouseClicked(new MouseButtonEvent(Double.parseDouble(xy[0]), Double.parseDouble(xy[1]), new MouseButtonInfo(1, 0)), false));
            }
            case "scroll" -> { var s = mc.gui.screen(); if (s != null) s.mouseScrolled(mc.mouseHandler.xpos(), mc.mouseHandler.ypos(), 0, Double.parseDouble(arg)); }
            case "shot" -> {
                final String name = arg;
                wait = 6;
                later.add(() -> {});
                Screenshot.grab(mc, false);
                // copy newest screenshot after it is written
                var dir = Path.of(System.getProperty("user.dir"), "screenshots");
                var task = new Runnable[1];
                int[] left = {40};
                task[0] = () -> {
                    try {
                        File[] fs = dir.toFile().listFiles((d, n) -> n.endsWith(".png"));
                        if (fs != null && fs.length > 0) {
                            File newest = Arrays.stream(fs).max(Comparator.comparingLong(File::lastModified)).get();
                            if (System.currentTimeMillis() - newest.lastModified() < 5000) {
                                Files.createDirectories(shots);
                                Files.copy(newest.toPath(), shots.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
                                log("shot " + name + " ok");
                                return;
                            }
                        }
                    } catch (Exception e) { log("ERR shot " + e); }
                    if (--left[0] > 0) later.add(task[0]);
                };
                // run after some ticks
                int[] delay = {10};
                Runnable[] d = new Runnable[1];
                d[0] = () -> { if (--delay[0] > 0) later.add(d[0]); else task[0].run(); };
                later.add(d[0]);
            }
            case "state" -> {
                var s = BingoBridge.snapshot();
                var scr = mc.gui.screen();
                String act = ""; try { if (scr instanceof ItogiScreen is) { var f = ItogiScreen.class.getDeclaredField("activeId"); f.setAccessible(true); act = " tab=" + f.get(is); } } catch (Exception e) { act = " tab?" + e; }
                StringBuilder sb = new StringBuilder("state:" + act + " screen=" + (scr == null ? "null" : scr.getClass().getSimpleName()) + " healthy=" + BingoBridge.healthy() + " err=" + BingoBridge.lastError());
                if (s != null) {
                    sb.append(" phase=").append(s.phase()).append(" me=").append(s.myTeam()).append(" ingame=").append(s.ingameSec()).append(" rem=").append(s.remainingSec()).append(" feed=").append(s.feed().size());
                    for (var t : s.teams()) sb.append("\n  team ").append(t.key()).append(" ").append(t.plainName()).append(" items=").append(t.items()).append(" lines=").append(t.lines()).append(" tiles=").append(t.tiles().size()).append(" players=").append(t.playerNames());
                    if (!s.teams().isEmpty()) for (var t : s.mine().tiles()) sb.append("\n    tile id=").append(t.id()).append(" item=").append(t.itemId()).append(" itemAction=").append(t.itemAction()).append(" adv=").append(t.advancement()).append(" name=").append(t.name().getString()).append(" lore=").append(t.lore().stream().map(c -> c.getString()).toList()).append(" ach=").append(t.achieved());
                    sb.append("\n  ready=").append(s.ready());
                    sb.append("\n  over=").append(s.over());
                }
                log(sb.toString());
            }
            case "give" -> {
                var s = BingoBridge.snapshot();
                int n = Integer.parseInt(arg);
                if (s != null && s.mine() != null) {
                    int c = 0;
                    for (var t : s.mine().tiles()) { if (c >= n) break; if (!t.itemId().isEmpty()) { mc.getConnection().sendCommand("give Tester " + t.itemId()); c++; } }
                }
            }
            case "cmds" -> { var root = mc.getConnection().getCommands().getRoot(); var node = arg.isEmpty() ? root : root.getChild(arg); StringBuilder sb = new StringBuilder("cmds " + arg + ":"); if (node != null) for (var c : node.getChildren()) sb.append(" ").append(c.getName()); log(sb.toString()); }
            case "dbg" -> {
                try {
                    var f = BingoBridge.class.getDeclaredField("state"); f.setAccessible(true); Object st = f.get(null);
                    Object gs = BingoBridge.call(st, "getGameStatus");
                    log("dbg gameStatus=" + gs + " class=" + (gs == null ? null : gs.getClass()));
                    if (gs != null) for (String n : new String[]{"isDefaultInstance", "getIngameDuration", "getRemainingDuration"}) { try { log("dbg " + n + "=" + BingoBridge.call(gs, n)); } catch (Throwable e) { log("dbg " + n + " ERR " + e + " / " + e.getCause()); } }
                    log("dbg ready=" + BingoBridge.call(st, "getReady") + " over=" + BingoBridge.call(st, "getGameOver") + " cards=" + ((java.util.Map<?,?>) BingoBridge.call(st, "getCards")).size());
                } catch (Throwable e) { log("dbg ERR " + e); }
            }
            case "respawn" -> { if (mc.player != null) mc.player.respawn(); mc.gui.setScreen(null); }
            case "jei" -> {
                try {
                    var snap = BingoBridge.snapshot();
                    var tile = snap.mine().tiles().get(Integer.parseInt(arg));
                    Object jei = BingoBridge.koinInstance("me.jfenn.bingo.client.integrations.jei.IJeiApi");
                    log("jei api=" + jei + " handle=" + tile.itemHandle());
                    for (var m : jei.getClass().getMethods()) if (m.getName().equals("openItemRecipe")) log("jei result=" + m.invoke(jei, tile.itemHandle()));
                } catch (Throwable e) { log("jei ERR " + e + " / " + e.getCause()); if (e.getCause() != null) { var sw = new java.io.StringWriter(); e.getCause().printStackTrace(new java.io.PrintWriter(sw)); log(sw.toString().substring(0, Math.min(1500, sw.toString().length()))); } }
            }
            case "fake" -> fake(arg);
            case "ready" -> log("sendReady " + BingoBridge.sendReady(true, null));
            case "theme" -> { QuestHud.options().setTheme(MenuTheme.valueOf(arg.toUpperCase())); log("theme " + arg); }
            case "howto" -> {
                var m = new java.util.HashMap<String, BingoHowto.Entry>();
                m.put("minecraft:story/deflect_arrow", new BingoHowto.Entry("Отразить стрелу щитом, которую выпустил скелет или другой стрелок.", java.util.List.of(
                    new BingoHowto.Way("Подготовить щит", "Скрафтите щит: 1 железный слиток и 6 досок. Возьмите его в левую руку или держите в основной."),
                    new BingoHowto.Way("Поймать выстрел", "Подойдите к скелету или бродяге и встаньте боком, зажав правую кнопку мыши в момент выстрела."),
                    new BingoHowto.Way("Получить достижение", "Стрела должна попасть именно в поднятый щит. Достижение выдаётся сразу.")), "Скелеты в пещерах стреляют чаще в темноте."));
                m.put("minecraft:husbandry/allay_deliver_item_to_player", new BingoHowto.Entry("Заставить алле принести вам предмет.", java.util.List.of(
                    new BingoHowto.Way("Найти алле", "Алле живут в клетках в лесных особняках и в аванпостах разорителей."),
                    new BingoHowto.Way("Отдать предмет", "Дайте алле любой предмет, затем бросьте такой же рядом с нотным блоком."),
                    new BingoHowto.Way("Забрать", "Алле принесёт предмет вам; достижение засчитывается при получении.")), "Алле запоминает предмет, который ему дали, и ищет такие же."));
                m.put("minecraft:glow_ink_sac", new BingoHowto.Entry("Добыть светящийся чернильный мешок.", java.util.List.of(
                    new BingoHowto.Way("Светящийся кальмар", "Убейте светящегося кальмара в подземных водах пещер: он роняет 1-3 мешка."),
                    new BingoHowto.Way("Торговля", "Подземный странствующий торговец иногда продаёт мешки за изумруды.")), "Меч с добычей увеличивает количество мешков."));
                m.put("yet-another-minecraft-bingo:challenge/stat_custom_bell_ring", new BingoHowto.Entry("Позвонить в колокол 12 раз.", java.util.List.of(
                    new BingoHowto.Way("Найти колокол", "Колокола стоят в деревнях. Можно скрафтить свой: 2 золотых слитка и 1 железный."),
                    new BingoHowto.Way("Позвонить", "Нажмите правой кнопкой мыши на колокол или ударьте его снарядом. Каждый звон считается.")), "Нужен один и тот же колокол, считаются все звонки."));
                BingoHowto.testData = m;
                log("howto set " + m.size());
            }
            case "mclick" -> {
                String[] xy = arg.split(" ");
                double gx = Double.parseDouble(xy[0]), gy = Double.parseDouble(xy[1]);
                var f1 = mc.mouseHandler.getClass().getDeclaredField("xpos"); f1.setAccessible(true); f1.setDouble(mc.mouseHandler, gx * mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth());
                var f2 = mc.mouseHandler.getClass().getDeclaredField("ypos"); f2.setAccessible(true); f2.setDouble(mc.mouseHandler, gy * mc.getWindow().getScreenHeight() / mc.getWindow().getGuiScaledHeight());
                long w = mc.getWindow().handle();
                mc.mouseHandler.onButton(w, new MouseButtonInfo(1, 0), 1);
                later.add(() -> mc.mouseHandler.onButton(w, new MouseButtonInfo(1, 0), 0));
            }
            case "histmatch" -> { if (mc.gui.screen() instanceof ItogiScreen is) { is.openTab("history"); is.showMatch("demo"); is.openTab("stats"); } }
            case "press", "dragto", "release" -> {
                String[] xy = arg.split(" ");
                var s = mc.gui.screen();
                if (s != null) {
                    double x = Double.parseDouble(xy[0]), y = Double.parseDouble(xy[1]);
                    var ev = new MouseButtonEvent(x, y, new MouseButtonInfo(1, 0));
                    switch (p[0]) {
                        case "press" -> log("press -> " + s.mouseClicked(ev, false));
                        case "dragto" -> log("drag -> " + s.mouseDragged(ev, 0, 0));
                        default -> log("release -> " + s.mouseReleased(ev));
                    }
                }
            }
            case "match" -> {
                java.util.UUID me = mc.player.getUUID(), other = java.util.UUID.nameUUIDFromBytes("other".getBytes());
                var D = dev.minihub.questwire.ItogiData.class;
                var teams = java.util.List.of(new dev.minihub.questwire.ItogiData.Team("red", "Красная", 0xFF5555, 1, 7, java.util.List.of(me, other), new java.util.HashMap<>()),
                    new dev.minihub.questwire.ItogiData.Team("blue", "Синяя", 0x55AAFF, 2, 2, java.util.List.of(), new java.util.HashMap<>()));
                var stats = new java.util.HashMap<String, Long>();
                stats.put("walk", 1200L); stats.put("sprint", 800L); stats.put("distance", 2700L); stats.put("mob_kills", 22L); stats.put("cells", 4L); stats.put("chunks", 30L);
                var detail = new java.util.HashMap<String, java.util.Map<String, Long>>();
                detail.put("mob_kills", new java.util.HashMap<>(java.util.Map.of("minecraft:zombie", 12L, "minecraft:skeleton", 7L)));
                var players = java.util.List.of(new dev.minihub.questwire.ItogiData.Player(me, "Tester", 0xFF5555, "red", 1, 4, 0, 0, 0, stats, detail),
                    new dev.minihub.questwire.ItogiData.Player(other, "Tester2", 0x55AAFF, "red", 1, 3, 0, 0, 0, new java.util.HashMap<>(stats), new java.util.HashMap<>()));
                var ledger = java.util.List.of(
                    new dev.minihub.questwire.ItogiData.CoinGain(210, me, 8, "quest", "Сено", 208),
                    new dev.minihub.questwire.ItogiData.CoinGain(480, me, -25, "shop", "Рокировка", 183),
                    new dev.minihub.questwire.ItogiData.CoinGain(660, me, 12, "quest", "Белое молоко", 195),
                    new dev.minihub.questwire.ItogiData.CoinGain(900, me, -10, "shop", "Эффект: Скорость", 185),
                    new dev.minihub.questwire.ItogiData.CoinGain(1810, me, 150, "bingo", "1-е место", 335),
                    new dev.minihub.questwire.ItogiData.CoinGain(1810, me, 20, "bingo", "За участие", 355));
                var race = java.util.List.of(new dev.minihub.questwire.ItogiData.TeamPoint("red", 0, 0), new dev.minihub.questwire.ItogiData.TeamPoint("red", 400, 3));
                var match = new dev.minihub.questwire.ItogiData.Match("devmatch", System.currentTimeMillis(), 1800, "Карточка", "Общая гонка", true,
                    0, 0, teams, players, java.util.List.of(), java.util.List.of(), java.util.List.of(), race, java.util.List.of(), java.util.List.of(), ledger);
                var f = ItogiStore.class.getDeclaredField("MATCHES"); f.setAccessible(true);
                ((java.util.Map<String, dev.minihub.questwire.ItogiData.Match>) f.get(null)).put("", match);
                log("match injected");
            }
            case "closeall" -> mc.gui.setScreen(null);
            case "native" -> log("native " + BingoBridge.openNativeScreen());
            case "open" -> BingoHub.openWindow(mc);
            case "legacy" -> ItogiScreen.open(mc, "", "map");
            case "break" -> BingoBridge.markBroken(new RuntimeException("devcheck"), "devcheck");
            case "unbreak" -> BingoBridge.resetForTests();
            case "option" -> BingoHub.setOption(Boolean.parseBoolean(arg));
            case "gui" -> log("gui " + mc.getWindow().getGuiScaledWidth() + "x" + mc.getWindow().getGuiScaledHeight());
            case "log" -> log(arg);
            case "exit" -> mc.stop();
            default -> log("unknown " + line);
        }
    }

    // ---- fake multi-team snapshots built from the real card so item icons are real ----
    private static final int[][] CAPS = { {0, 2, 5, 6, 7, 12, 18, 19, 24}, {1, 3, 8, 13, 14, 20}, {4, 9, 10, 15}, {11, 16, 17, 21} };
    private static final String[] KEYS = {"bingo_aqua", "bingo_red", "bingo_yellow", "bingo_green"};
    private static final String[] NAMES = {"Водная", "Красная", "Жёлтая", "Зелёная"};
    private static final int[] COLORS = {0x55FFFF, 0xFF5555, 0xFFD84A, 0x55CC55};
    private static final String[][] PLAYERS = { {"Mur", "Lisa"}, {"Kot", "Rex"}, {"Sun"}, {"Bob", "Ann"} };

    private void fake(String arg) {
        if (arg.equals("off")) { BingoBridge.testOverride = null; log("fake off"); return; }
        BingoBridge.testOverride = null;
        var real = BingoBridge.snapshot();
        int n = arg.contains("two") ? 2 : arg.contains("six") ? 6 : 4;
        java.util.List<BingoData.Tile> base;
        if (real != null && real.mine() != null) base = real.mine().tiles();
        else {
            String[] ids = {"stone","coal","bell","painting","calcite","pink_dye","glass","polished_andesite","leather_boots","coal_block","lectern","clay_ball","string","white_wool","arrow","copper_axe","sugar_cane","lodestone","sweet_berries","campfire","cod_bucket","cooked_mutton","coarse_dirt","poppy","brush"};
            base = new java.util.ArrayList<>();
            for (String id : ids) {
                var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse("minecraft:" + id));
                var st = new net.minecraft.world.item.ItemStack(item);
                base.add(new BingoData.Tile("minecraft:" + id, st, java.util.List.of(), null, "minecraft:" + id, "", st.getHoverName(), java.util.List.of(net.minecraft.network.chat.Component.literal("D-tier • Items")), false, false, 0f, java.util.List.of(), 0, false, true));
            }
        }
        java.util.List<BingoData.Team> teams = new java.util.ArrayList<>();
        for (int t = 0; t < n; t++) {
            int[] caps = CAPS[t % 4];
            java.util.List<BingoData.Tile> tiles = new java.util.ArrayList<>();
            for (int i = 0; i < base.size(); i++) {
                var b = base.get(i);
                java.util.List<String> others = new java.util.ArrayList<>();
                for (int o = 0; o < n; o++) if (o != t) for (int c : CAPS[o % 4]) if (c == i) others.add(KEYS[o % 4] + (o >= 4 ? o : ""));
                boolean mine = false; for (int c : caps) if (c == i) mine = true;
                tiles.add(i == 10 ? new BingoData.Tile("minecraft:story/deflect_arrow", b.stack(), b.cycle(), b.itemHandle(), "minecraft:shield", "minecraft:story/deflect_arrow", net.minecraft.network.chat.Component.literal("Не дождётесь!"), java.util.List.of(net.minecraft.network.chat.Component.literal("Отразите попадание щитом")), false, false, 0f, others, 0, mine, false)
                    : i == 12 ? new BingoData.Tile("minecraft:husbandry/allay_deliver_item_to_player", b.stack(), b.cycle(), b.itemHandle(), "", "minecraft:husbandry/allay_deliver_item_to_player", net.minecraft.network.chat.Component.literal("Алле, принеси!"), java.util.List.of(net.minecraft.network.chat.Component.literal("Заставьте алле принести вам предмет")), false, false, 0f, others, 0, mine, false)
                    : i == 14 ? new BingoData.Tile("minecraft:glow_ink_sac", b.stack(), b.cycle(), b.itemHandle(), "minecraft:glow_ink_sac", "", net.minecraft.network.chat.Component.literal("Светящийся чернильный мешок"), java.util.List.of(net.minecraft.network.chat.Component.literal("D-тир • Предметы")), false, false, 0f, others, 0, mine, true)
                    : i == 8 ? new BingoData.Tile("yet-another-minecraft-bingo:challenge/stat_custom_bell_ring", b.stack(), b.cycle(), b.itemHandle(), b.itemId(), "", net.minecraft.network.chat.Component.literal("Звонков в колокол: 12"), java.util.List.of(net.minecraft.network.chat.Component.literal("D-tier • Challenge • i1")), false, false, 0f, others, 0, mine, false) : i == 6 ? new BingoData.Tile("yet-another-minecraft-bingo:challenge/stat_boat_one_cm", b.stack(), b.cycle(), b.itemHandle(), b.itemId(), "", net.minecraft.network.chat.Component.literal("Проплыть на лодке 4200 см"), java.util.List.of(net.minecraft.network.chat.Component.literal("D-tier • Challenge • g2")), false, false, 0f, others, 0, mine, false) : new BingoData.Tile(b.id(), b.stack(), b.cycle(), b.itemHandle(), b.itemId(), "", b.name(), b.lore(), t == 3 && i == 22, t == 1 && i == 23, i == 14 ? .4f : 0f, others, 0, mine, b.itemAction()));
            }
            String key = KEYS[t % 4] + (t >= 4 ? t : "");
            int items = caps.length;
            teams.add(new BingoData.Team(key, COLORS[t % 4], net.minecraft.network.chat.Component.literal(NAMES[t % 4] + (t >= 4 ? " " + (t - 3) : "")), NAMES[t % 4] + (t >= 4 ? " " + (t - 3) : ""), java.util.List.of(), java.util.List.of(PLAYERS[t % 4]), 5, tiles, items, t == 0 ? 1 : 0));
        }
        var feed = new java.util.ArrayList<BingoData.Feed>();
        String[] ft = {"ITEM_SCORED", "ITEM_SCORED", "LINE_SCORED", "ITEM_SCORED", "ITEM_SCORED", "LEADING_TEAM", "ITEM_SCORED", "ITEM_SCORED"};
        String[] msgs = {"Lisa достаёт предмет", "Kot достаёт предмет", "Mur замыкает линию по диагонали", "Sun достаёт предмет", "Bob достаёт предмет", "Водная выходит вперёд", "Rex достаёт предмет", "Lisa достаёт предмет"};
        for (int i = 0; i < 8; i++) feed.add(new BingoData.Feed(140 + i * 90, KEYS[i % 3], net.minecraft.network.chat.Component.literal(msgs[i]), ft[i], ""));
        BingoData.Phase phase = arg.startsWith("over") ? BingoData.Phase.OVER : arg.startsWith("lobby") ? BingoData.Phase.LOBBY : BingoData.Phase.LIVE;
        BingoData.Ready ready = null; BingoData.Over over = null;
        var C = (java.util.function.Function<String, net.minecraft.network.chat.Component>) net.minecraft.network.chat.Component::literal;
        if (phase == BingoData.Phase.LOBBY) ready = new BingoData.Ready("STARTING", 15, 3, 5, C.apply(""), C.apply("Ожидание старта..."), true, false, false, java.util.List.of());
        if (phase == BingoData.Phase.OVER) {
            ready = new BingoData.Ready("POSTGAME", 42, 3, 5, C.apply(""), C.apply(""), true, false, false, java.util.List.of(
                new BingoData.Vote(java.util.UUID.randomUUID(), C.apply("Следующий раунд"), 2, true), new BingoData.Vote(java.util.UUID.randomUUID(), C.apply("Продлить время на 10 мин"), 0, false),
                new BingoData.Vote(java.util.UUID.randomUUID(), C.apply("Продолжить играть"), 1, false), new BingoData.Vote(java.util.UUID.randomUUID(), C.apply("Возврат в лобби"), 0, false)));
            java.util.List<BingoData.Score> sc = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) sc.add(new BingoData.Score(i, teams.get(i).key(), teams.get(i).name(), teams.get(i).items(), teams.get(i).lines(), 0, C.apply((25 - i * 6) + ""), i == 0 ? 2832 : -1));
            over = new BingoData.Over(new Object(), C.apply("БИНГО!"), C.apply("Водная заполнили свою карту!"), KEYS[0], 2832, true, 3, 3, true, 9, 12, false, true, 2465, 4471, sc, true, teams);
        }
        BingoBridge.testOverride = new BingoData.Snapshot(phase, teams, KEYS[0], 1423, 2177, feed, ready, over);
        log("fake " + arg + " ok teams=" + n);
    }
}

