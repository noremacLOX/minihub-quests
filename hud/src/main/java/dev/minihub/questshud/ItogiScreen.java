package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.MenuTheme.Tone;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import dev.minihub.questwire.JournalState;
import dev.minihub.questshud.BingoData.Phase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;

/**
 * Post-match results screen: window frame like the journal, pull-out tabs under the window, panels inside.
 * Owner: task B. Panels of other tasks plug in through {@link ItogiPanel}.
 */
public final class ItogiScreen extends Screen implements ItogiView {
    private static final String[] TAB_IDS = {"map", "stats", "nominations", "race", "chaos", "history", "cells", "chronicle", "summary"};
    /** The first LEGACY tabs are the normal results strip; "chronicle" and "summary" exist only on a history match page. */
    private static final int LEGACY = 7;
    private static final String[] HISTORY_IDS = {"map", "stats", "nominations", "race", "chaos", "chronicle", "summary"};
    private static final int HEADER = 43; // same title bar as the journal
    // BINGO-K: tab ids of the Bingo-mode window (see BingoTabs); "quests" / "shop" are actions that open the journal screens
    static final String TAB_CARD = "b-card", TAB_TEAMS = "b-teams", TAB_FEED = "b-feed", TAB_SCORES = "b-scores",
        TAB_CARDS = "b-cards", TAB_QUESTS = "quests", TAB_SHOP = "shop";

    /** Opens the post-match screen. matchId "" = last match. tab: "map", "stats", ... */
    public static void open(Minecraft minecraft, String matchId, String tab) {
        minecraft.gui.setScreen(new ItogiScreen(matchId == null ? "" : matchId, tab == null ? "map" : tab, false));
    }

    /** BINGO-K: opens the window in Bingo mode (tab set follows the Bingo game phase); tab null = phase default. */
    static ItogiScreen openBingo(Minecraft minecraft, String matchId, String tab) {
        var screen = new ItogiScreen(matchId == null ? "" : matchId, tab == null ? TAB_CARD : tab, true);
        minecraft.gui.setScreen(screen);
        return screen;
    }

    private final ItogiPanel[] panels = {new MapPanel(), new StatsPanel(), new NominationsPanel(), new RacePanel(),
        new ChaosPanel(), new HistoryPanel(), new CellsPanel(), new ChroniclePanel(), new SummaryPanel()};
    // BINGO-K
    private final boolean bingoMode;
    private final Map<String, ItogiPanel> bingoPanels = new LinkedHashMap<>();
    private String activeId;
    /** Always the live option: re-read at the start of every frame and input event, never kept from construction. */
    private MenuTheme theme;
    private String matchId;
    private ItogiData.Match match;
    private boolean teamMode;
    private UUID selectedPlayer;
    private String selectedTeam = "";
    private String pendingTooltip;
    private String exportMessage = "";
    private long exportUntil;
    /** Overrides the local player when there is no client (offline renders). */
    UUID viewer;
    private int winX, winY, winW, winH;
    private boolean backToHistory;
    /** A stored match opened from the История list: own tab strip, title with the date, back arrow to the list. */
    private boolean historyMode;
    private long historyStartedAt;
    /** A panel opened from another one that is not on the strip (coin ledger in LIVE, Клетки Бинго from Статистика); back returns. */
    private String extraId;
    private String extraBack;
    private boolean pendingCoins;
    private double fScale = 1, fx, fy; // BINGO-K frame transform (screen = fx + logical * fScale)
    private java.util.List<Component> pendingLines;
    private int pendingLineX, pendingLineY;
    private int bodyX, bodyY, bodyW, bodyH;
    // night theme sections (NightSections): the selected section, an old panel opened over it, the tab asked for at open
    private String nightId;
    private String nightExtra;
    private String nightTab;
    /** The selected section is not on the rail (opened by a page through Host.open). */
    private boolean nightOffRail;
    private final java.util.Set<String> brokenPages = new java.util.HashSet<>();
    private final NightHost nightHost = new NightHost();
    private static final org.slf4j.Logger NIGHT_LOG = org.slf4j.LoggerFactory.getLogger("MiniHub Quests HUD/Night");
    // drill-down rail: the section shown before the drilled one (its back row returns there) and "back row used, stay"
    private String nightPrev;
    private boolean nightDrillOff;
    /** Id prefix of sub-sections in the drilled rail. */
    private static final String SUB = "sub:";
    // the section the window showed when Задания / Магазин sent the player to the journal: the drilled shop's back row
    private static String nightReturn;
    private static long nightReturnAt;

    ItogiScreen(String matchId, String tabId, boolean bingoMode) {
        super(Component.literal("Окно матча"));
        this.matchId = matchId;
        this.bingoMode = bingoMode;
        this.nightTab = tabId;
        this.theme = liveTheme();
        this.activeId = TAB_IDS[0];
        for (String id : TAB_IDS) if (id.equals(tabId)) activeId = id;
        if (bingoMode) {
            bingoPanels.put(TAB_CARD, new BingoCardPanel());
            bingoPanels.put(TAB_TEAMS, new BingoTeamsPanel());
            bingoPanels.put(TAB_FEED, new BingoFeedPanel());
            bingoPanels.put(TAB_SCORES, new BingoScoresPanel());
            bingoPanels.put(TAB_CARDS, new BingoCardsPanel());
            activeId = tabId == null ? TAB_CARD : tabId;
        }
    }

    // ---- BINGO-K: tab model (legacy mode = the 7 itogi panels as before) ----

    boolean bingoMode() { return bingoMode; }

    private record Entry(String id, ItogiPanel panel, String icon, String name) {}

    private ItogiPanel legacyPanel(String id) {
        for (int i = 0; i < TAB_IDS.length; i++) if (TAB_IDS[i].equals(id)) return panels[i];
        return null;
    }

    private ItogiPanel panelFor(String id) {
        var bingo = bingoPanels.get(id);
        return bingo != null ? bingo : legacyPanel(id);
    }

    private List<Entry> entries() {
        var list = new ArrayList<Entry>();
        if (historyMode) {
            for (String id : HISTORY_IDS) { var p = legacyPanel(id); list.add(new Entry(id, p, p.icon(), p.title())); }
            return list;
        }
        if (!bingoMode) {
            for (int i = 0; i < LEGACY; i++) list.add(new Entry(TAB_IDS[i], panels[i], panels[i].icon(), panels[i].title()));
            return list;
        }
        var snap = BingoBridge.snapshot();
        Phase phase = snap == null ? Phase.LOBBY : snap.phase();
        for (String id : BingoTabs.ids(phase)) {
            switch (id) {
                case TAB_QUESTS -> { if (QuestHud.hasEntry(minecraft, "journal")) list.add(new Entry(id, null, BingoTabs.ICON_QUESTS, "Квесты")); }
                case TAB_SHOP -> { if (QuestHud.hasEntry(minecraft, "shop")) list.add(new Entry(id, null, BingoTabs.ICON_SHOP, "Магазин")); }
                default -> { var p = panelFor(id); if (p != null) list.add(new Entry(id, p, p.icon(), p.title())); }
            }
        }
        return list;
    }

    private ItogiPanel activePanel() {
        return bingoMode && !bingoPanels.containsKey(activeId) && legacyPanel(activeId) == null ? null : panelFor(activeId);
    }

    /** Active tab id, corrected to the first tab when the phase changed and the tab no longer exists. */
    private String active(List<Entry> entries) {
        if (activeId.equals(extraId)) return activeId;
        for (var e : entries) if (e.id().equals(activeId)) return activeId;
        if (!entries.isEmpty()) {
            activeId = entries.get(0).id();
            var p = panelFor(activeId);
            if (p != null) p.reset(this);
        }
        return activeId;
    }

    private void switchTo(String id) {
        var snap = bingoMode ? BingoBridge.snapshot() : null;
        if (id.equals(TAB_QUESTS) || id.equals(TAB_SHOP)) {
            QuestHud.openEntry(minecraft, id.equals(TAB_QUESTS) ? "journal" : "shop");
            return;
        }
        openTab(id);
        if (snap != null && !historyMode) BingoHub.remember(snap.phase(), id);
    }

    // ---- ItogiView ----

    @Override public ItogiData.Match match() { return match; }
    @Override public String matchId() { return matchId; }

    @Override
    public void showMatch(String id) {
        if ("history".equals(activeId) && id != null && !id.isEmpty()) backToHistory = true; // a match opened from the list: back arrow
        matchId = id == null ? "" : id;
        match = null;
        selectedPlayer = null;
        selectedTeam = "";
    }

    @Override
    public void openHistoryMatch(String id) {
        historyMode = true;
        backToHistory = true;
        historyStartedAt = 0;
        var index = ItogiStore.index();
        if (index != null) for (var h : index.matches()) if (h.id().equals(id)) historyStartedAt = h.startedAt();
        showMatch(id);
        if (nightMode()) {
            // night: the stored match opens on Итоги with the after-match rail
            nightExtra = null;
            nightOffRail = false;
            var entries = nightEntries();
            if (!entries.isEmpty()) nightSelect(entries.get(0));
            return;
        }
        openTab("map");
    }

    @Override public boolean teamMode() { return teamMode; }
    @Override public void setTeamMode(boolean teams) { teamMode = teams; }
    @Override public UUID selectedPlayer() { return selectedPlayer; }
    @Override public void selectPlayer(UUID id) { selectedPlayer = id; }
    @Override public String selectedTeam() { return selectedTeam; }
    @Override public void selectTeam(String id) { selectedTeam = id == null ? "" : id; }

    @Override
    public void openTab(String id) {
        if (id != null && nightMode()) {
            nightOpenTab(id);
            return;
        }
        var p = panelFor(id);
        if (p != null) {
            String previous = activeId;
            boolean onStrip = !bingoMode || entries().stream().anyMatch(e -> e.id().equals(id));
            extraBack = !onStrip && !id.equals(previous) ? (previous.equals(extraId) ? extraBack : previous) : null;
            extraId = onStrip ? null : id;
            activeId = id;
            p.reset(this);
        }
    }

    /** Lobby statistics: Bingo mode, LOBBY phase, not a history page. */
    boolean lobbyStats() {
        if (!bingoMode || historyMode) return false;
        var snap = BingoBridge.snapshot();
        return snap != null && snap.phase() == Phase.LOBBY;
    }

    boolean cellsLinkAllowed() {
        if (!bingoMode) return true;
        var snap = BingoBridge.snapshot();
        return snap != null && snap.phase() == Phase.LOBBY;
    }

    /** Opens Статистика on the coin ledger of the local player in the same window (also from the journal's coin box). */
    static void openCoins(Minecraft minecraft) {
        ItogiScreen screen = BingoHub.takeover() ? new ItogiScreen("", "stats", true) : new ItogiScreen("", "stats", false);
        screen.pendingCoins = true;
        minecraft.gui.setScreen(screen);
        screen.openTab("stats");
    }

    @Override
    public void onClose() {
        if (bingoMode) BingoHub.noteClosed(); // BINGO-K: user closed the window (Esc, K, close tab)
        super.onClose();
    }

    @Override
    protected void init() {
        super.init();
        minecraft.textInputManager().startTextInput(this); // 26.3: no chars reach the screen without it
    }

    @Override
    public void removed() {
        for (var panel : panels) if (panel instanceof MapPanel map) map.dispose();
        minecraft.textInputManager().stopTextInput(this);
        super.removed();
    }

    @Override
    public void openMapAt(int t) {
        if (nightMode()) {
            var entry = nightFind(nightEntries(), NightSections.MAP);
            if (entry != null) nightSelect(entry);
            else openLegacy("map");
            if (legacyPanel("map") instanceof MapPanel map) map.jumpTo(t);
            return;
        }
        openTab("map");
        if (legacyPanel("map") instanceof MapPanel map) map.jumpTo(t);
    }

    @Override
    public void openProfile(UUID player) {
        if (nightMode()) {
            openLegacy("stats");
            if (legacyPanel("stats") instanceof StatsPanel stats) stats.showProfile(player);
            return;
        }
        openTab("stats");
        if (legacyPanel("stats") instanceof StatsPanel stats) stats.showProfile(player);
    }

    @Override public Font font() { return font; }
    private static MenuTheme liveTheme() { return QuestHud.options() == null ? MenuTheme.DARK : QuestHud.options().theme(); }

    @Override public MenuTheme theme() { theme = liveTheme(); return theme; }
    @Override public int ink() { return theme.shade(0xFF31261B, Tone.TEXT); }
    @Override public int muted() { return theme.shade(0xFF66523B, Tone.MUTED); }
    @Override public int accent() { return theme.shade(0xFF455C2B, Tone.EMPHASIS); }
    @Override public int card() { return theme.shade(0xFFFCEDCE, Tone.CARD); }
    @Override public int line() { return theme.shade(0xFFC2AB7E, Tone.LINE); }
    @Override public int paper() { return theme.shade(0xFFF4E5C6, Tone.PAPER); }

    @Override
    public void button(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean selected, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h;
        if (theme.night()) {
            // prototype .btn: raised dark box, gold when selected, the big mint one for the match start
            var style = "Старт".equals(label) ? NightShell.Style.START : selected ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN;
            String key = MapIcons.keyFor(label);
            NightShell.button(g, font, x, y, w, h, key != null ? "" : label, style, true, hover);
            if (key != null) MapIcons.draw(g, key, x + (w - MapIcons.SIZE) / 2, y + (h - MapIcons.SIZE) / 2, 1, selected ? NightShell.ON_GOLD : ink());
            return;
        }
        int top = selected ? theme.shade(0xFF5C7535, Tone.ACTION)
            : hover ? theme.shade(0xFFF7E9CA, Tone.CARD) : theme.shade(0xFFE3D1AC, Tone.CARD);
        int bottom = selected ? theme.shade(0xFF30461F, Tone.ACTION) : theme.shade(0xFFCEB88D, Tone.CARD);
        frame(g, x, y, w, h, selected ? theme.night() ? 0xFF000000 : accent() : theme.shade(0xFFB49D76, Tone.LINE), top, bottom);
        String key = MapIcons.keyFor(label);
        int color = selected ? theme.shade(0xFFFFF1D4, Tone.ON_ACTION) : ink();
        if (key != null) MapIcons.draw(g, key, x + (w - MapIcons.SIZE) / 2, y + (h - MapIcons.SIZE) / 2, 1, color);
        else g.text(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, color, false);
    }

    @Override
    public void head(GuiGraphicsExtractor g, UUID player, int x, int y, int size) {
        if (minecraft == null || MapPanel.headless) {
            int color = 0xFF808080;
            if (match != null) for (var p : match.players()) if (p.id().equals(player)) color = 0xFF000000 | p.color();
            g.fill(x, y, x + size, y + size, color);
            return;
        }
        var skin = DefaultPlayerSkin.get(player);
        var connection = minecraft == null ? null : minecraft.getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(player);
        if (info != null) skin = info.getSkin();
        PlayerFaceExtractor.extractRenderState(g, skin, x, y, size, 0xFFFFFFFF);
    }

    @Override public void tooltip(String text) { pendingTooltip = text; }

    // ---- Screen ----

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        WindowArt.backdrop(g, liveTheme(), width, height, 0x9D170F0A, 0xC20D0C09);
    }

    private void layout() {
        // BINGO-K: shared frame (WindowFrame): logical 568x324 window drawn under a translate + scale, like the journal
        var frame = WindowFrame.shell(width, height);
        fScale = frame.scale();
        fx = frame.x();
        fy = frame.y();
        WindowFrame.log("results", width, height, frame);
        winW = WindowFrame.W;
        winH = WindowFrame.H;
        winX = 0;
        winY = 0;
        bodyX = winX + 8;
        bodyY = winY + WindowArt.BODY_TOP;
        bodyW = winW - 16;
        bodyH = winH - WindowArt.BODY_TOP - 10;
    }

    private int titleColor() { return theme.shade(0xFFFFF1D4, Tone.TITLE); }

    private static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int border, int top, int bottom) {
        WindowArt.box(g, WindowArt.night(), x, y, w, h, border, top, bottom);
    }

    private void refreshMatch() {
        var fresh = ItogiStore.match(matchId);
        if (fresh != match) {
            match = fresh;
            if (fresh != null) {
                selectedPlayer = null;
                selectedTeam = "";
                for (var panel : panels) panel.reset(this);
                if (nightMode()) nightResetCurrent(); // the shown match changed
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        theme = liveTheme();
        layout();
        // BINGO-K: the bridge broke while the window is open -> hand over to Bingo's own screen
        if (bingoMode && !BingoBridge.healthy()) {
            BingoHub.fallbackToNative(minecraft);
            return;
        }
        if (theme.night() && (bingoMode || historyMode)) {
            extractNight(g, mouseX, mouseY, tick);
            return;
        }
        var entries = entries();
        String current = active(entries);
        var panel = panelFor(current);
        refreshMatch();
        pendingTooltip = null;
        pendingLines = null;
        int rawX = mouseX, rawY = mouseY;
        mouseX = (int) Math.floor((rawX - fx) / fScale);
        mouseY = (int) Math.floor((rawY - fy) / fScale);
        g.pose().pushMatrix();
        g.pose().translate((float) fx, (float) fy).scale((float) fScale);

        if (theme.night()) NightShell.window(g, font, winW, winH);
        else WindowArt.frame(g, theme, winH);
        drawTitle(g, mouseX, mouseY);

        if (panel instanceof BingoPanel) {
            try {
                panel.extract(g, this, bodyX + 2, bodyY + 2, bodyW - 4, bodyH - 4, mouseX, mouseY, tick);
            } catch (RuntimeException e) {
                BingoBridge.markBroken(e, "panel " + current); // next frame falls back to Bingo's own screen
            }
        }
        else if (match == null || panel == null) drawLoading(g);
        else {
            if (pendingCoins && panel instanceof StatsPanel stats) {
                pendingCoins = false;
                UUID me = viewer != null ? viewer : minecraft != null && minecraft.player != null ? minecraft.player.getUUID() : null;
                stats.showCoins(this, me);
            }
            panel.extract(g, this, bodyX + 2, bodyY + 2, bodyW - 4, bodyH - 4, mouseX, mouseY, tick);
        }

        drawTabs(g, entries, current, mouseX, mouseY);
        g.pose().popMatrix();
        // tooltips are placed in screen pixels, outside the scaled frame
        if (pendingLines != null) {
            g.setComponentTooltipForNextFrame(font, pendingLines, (int) (fx + pendingLineX * fScale), (int) (fy + pendingLineY * fScale));
        } else if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            g.setTooltipForNextFrame(font, Component.literal(pendingTooltip), rawX, rawY);
        }
    }

    private void drawTitle(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        long started = match != null ? match.startedAt() : historyStartedAt;
        if (theme.night()) {
            // night: state chip + page title in the top bar (the chip carries the stage the old title spelled out)
            var panel = activePanel();
            String page = historyMode ? "История" + (started > 0 ? " · " + StatsFormat.date(started) : "")
                : panel == null ? "" : panel.title();
            if (!bingoMode && teamMode && match != null) {
                var team = teamById(selectedTeam);
                if (team != null) page += " · " + team.name();
            }
            NightShell.header(g, font, winW, nightChip(), page, backVisible(activeId), winW - 34, mouseX, mouseY);
            return;
        }
        String title = historyMode ? "История" + (started > 0 ? " · " + StatsFormat.date(started) : "") : bingoMode ? bingoTitle() : "Матч закончен · " + (activePanel() == null ? "" : activePanel().title());
        if (!bingoMode && teamMode && match != null) {
            var team = teamById(selectedTeam);
            if (team != null) title += " · " + team.name();
        }
        WindowArt.title(g, font, theme, title, 12, winW - 12);
    }

    private NightShell.Chip nightChip() {
        if (historyMode) return new NightShell.Chip("ИСТОРИЯ", NightShell.SKY);
        if (!bingoMode) return NightShell.RESULTS;
        var snap = BingoBridge.snapshot();
        return NightShell.phaseChip(snap == null ? Phase.OVER : snap.phase());
    }

    private boolean backVisible(String current) {
        return extraBack != null || backToHistory && !"history".equals(current);
    }

    /** Rail items of the night theme: the strip tabs on top, export / admin / settings pinned to the bottom. */
    private List<NightShell.Item> railItems(List<Entry> entries, String current) {
        var list = new ArrayList<NightShell.Item>();
        for (var tab : tabs(entries, current)) {
            String label = tab.id().equals("export") ? "Картинка" : tab.name();
            list.add(new NightShell.Item(tab.id(), tab.icon(), label, tab.right()));
        }
        return list;
    }

    private String bingoTitle() {
        var snap = BingoBridge.snapshot();
        var panel = activePanel();
        return BingoTabs.stage(snap == null ? Phase.OVER : snap.phase()) + (panel == null ? "" : " · " + panel.title());
    }

    ItogiData.Team teamById(String id) {
        if (match == null || id == null || id.isEmpty()) return null;
        for (var team : match.teams()) if (team.id().equals(id)) return team;
        return null;
    }

    private void drawLoading(GuiGraphicsExtractor g) {
        String text;
        if (!ItogiStore.available()) text = "Итоги недоступны на этом сервере";
        else {
            String error = ItogiStore.error(ItogiWire.Kind.MATCH, matchId);
            text = error.isEmpty() ? "Загрузка итогов…" : error;
        }
        g.text(font, text, bodyX + (bodyW - font.width(text)) / 2, bodyY + bodyH / 2 - 4, muted(), false);
    }

    // ---- tabs ----

    /** BINGO-K: camera tab only after the game (OVER) or on a past-match tab with a loaded match; never on live tabs. */
    private boolean showExport(String current) {
        if (!bingoMode) return true;
        var snap = BingoBridge.snapshot();
        if (snap != null && snap.phase() == Phase.OVER) return true;
        return snap != null && snap.phase() == Phase.LOBBY && !(panelFor(current) instanceof BingoPanel) && match != null;
    }

    private List<PullTabs.Tab> tabs(List<Entry> entries, String current) {
        var list = new java.util.ArrayList<PullTabs.Tab>();
        for (var e : entries) list.add(new PullTabs.Tab(e.id(), e.icon(), e.name(), false));
        if (showExport(current)) list.add(new PullTabs.Tab("export", "camera", "Сохранить картинку", true));
        if (minecraft != null && AdminPanel.available(minecraft)) list.add(new PullTabs.Tab("admin", "admin", "Админ-панель", true));
        list.add(new PullTabs.Tab("settings", "settings", "Настройки", true));
        return list;
    }

    private void drawTabs(GuiGraphicsExtractor g, List<Entry> entries, String current, int mouseX, int mouseY) {
        if (theme.night()) {
            // an extra page opened from another one (not on the strip) keeps its parent highlighted
            String lit = current.equals(extraId) && extraBack != null ? extraBack : current;
            // key badges and the 1-9 hint like the journal and the Bingo window (keys: bingoKey via keyPressed)
            NightShell.rail(g, font, winH, railItems(entries, current), lit, mouseX, mouseY, true);
            String message = System.nanoTime() < exportUntil ? exportMessage : "";
            NightShell.footer(g, font, winW, winH, NightShell.closeHint(bingoMode) + " · 1-9: разделы", message);
            return;
        }
        PullTabs.drawTop(g, theme, winX, winY, winW, "close", mouseX, mouseY); // the one close cross, in the title bar corner
        if (extraBack != null || backToHistory && !"history".equals(current)) PullTabs.drawTopBack(g, theme, winX, winY, winW, mouseX, mouseY);
        String name = PullTabs.draw(g, font, theme, winX, winY, winW, winH, tabs(entries, current), current, mouseX, mouseY);
        if (name != null) tooltip(name);
        if (System.nanoTime() < exportUntil && !exportMessage.isEmpty()) {
            g.text(font, exportMessage, winX + winW - 12 - font.width(exportMessage), winY + winH + PullTabs.H + 6, accent(), false);
        }
    }

    // ---- input ----

    private double lx(double screenX) { return (screenX - fx) / fScale; }

    private double ly(double screenY) { return (screenY - fy) / fScale; }

    /** Tooltip lines at logical position (x, y); drawn after the frame in screen pixels. Used by the Bingo panels. */
    void componentTooltip(java.util.List<Component> lines, int logicalX, int logicalY) {
        pendingLines = lines;
        pendingLineX = logicalX;
        pendingLineY = logicalY;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubleClick) {
        theme = liveTheme();
        layout();
        double mx = lx(click.x());
        double my = ly(click.y());
        boolean night = theme.night();
        if (night && (bingoMode || historyMode)) return nightClick(mx, my, click.button()) || super.mouseClicked(click, doubleClick);
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT && night) {
            if (backVisible(activeId) && NightShell.backBox(font, nightChip()).contains(mx, my)) {
                goBack();
                return true;
            }
            if (NightShell.closeBox(winW).contains(mx, my)) {
                onClose();
                return true;
            }
            var entries = entries();
            String id = NightShell.hitRail(winH, railItems(entries, active(entries)), mx, my);
            if (id != null) {
                activate(id);
                return true;
            }
        }
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT && !night) {
            if (extraBack != null && PullTabs.hitTopBack(winX, winY, winW, mx, my)) {
                String back = extraBack;
                openTab(back);
                return true;
            }
            if (backToHistory && !"history".equals(activeId) && PullTabs.hitTopBack(winX, winY, winW, mx, my)) {
                backToHistory = false;
                historyMode = false;
                showMatch("");
                openTab("history");
                return true;
            }
            if (PullTabs.hitTop(winX, winY, winW, mx, my)) {
                onClose();
                return true;
            }
            String id = PullTabs.hit(winX, winY, winW, winH, tabs(entries(), active(entries())), mx, my);
            if (id != null) {
                activate(id);
                return true;
            }
        }
        var panel = activePanel();
        if (panel != null && (match != null || panel instanceof BingoPanel) && mx >= bodyX && my >= bodyY && mx < bodyX + bodyW
                && my < bodyY + bodyH && panel.click(this, mx, my, click.button())) return true;
        return super.mouseClicked(click, doubleClick);
    }

    /** Back arrow: from an extra page to its parent, from a stored match to the История list. */
    private void goBack() {
        if (extraBack != null) {
            openTab(extraBack);
            return;
        }
        backToHistory = false;
        historyMode = false;
        showMatch("");
        openTab("history");
    }

    /** A strip tab / rail item was clicked. */
    private void activate(String id) {
        switch (id) {
            case "export" -> {
                // BINGO-K: on the Bingo panels (Очки / Карточки) the camera saves a screenshot of the current view
                if (activePanel() instanceof BingoPanel) {
                    net.minecraft.client.Screenshot.grab(minecraft, false);
                    exportMessage = "Скриншот окна сохранён";
                } else exportMessage = match == null ? "Итоги ещё не загружены" : ItogiExport.save(minecraft, match);
                exportUntil = System.nanoTime() + 3_000_000_000L;
            }
            case "admin" -> AdminPanel.open(minecraft);
            case "settings" -> openSettings();
            case "close" -> onClose();
            default -> switchTo(id);
        }
    }

    private void openSettings() {
        String tab = nightMode() && nightId != null ? nightId : activeId;
        BingoHub.settingsOrigin = new BingoHub.Origin(true, tab, false, 0); // back from Настройки returns to this tab
        var connection = minecraft.getConnection();
        if (connection == null) return;
        var root = connection.getCommands().getRoot().getChild("minihubquests");
        if (root != null && root.getChild("settings") != null) connection.sendCommand("minihubquests settings");
        else if (root != null && root.getChild("journal") != null) connection.sendCommand("minihubquests journal");
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (nightMode()) {
            var page = nightPage();
            if (page != null) {
                if (nightCall(() -> page.drag(nightHost, lx(click.x()), ly(click.y()), dx / fScale, dy / fScale))) return true;
                return super.mouseDragged(click, dx, dy);
            }
            var legacy = nightLegacyPanel();
            if (legacy != null && (match != null || legacy instanceof BingoPanel)
                    && legacy.drag(this, lx(click.x()), ly(click.y()), dx / fScale, dy / fScale)) return true;
            return super.mouseDragged(click, dx, dy);
        }
        var panel = activePanel();
        if (panel != null && (match != null || panel instanceof BingoPanel) && panel.drag(this, lx(click.x()), ly(click.y()), dx / fScale, dy / fScale)) return true;
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (nightMode()) {
            var page = nightPage();
            if (page != null) {
                if (nightCall(() -> page.release(nightHost, lx(click.x()), ly(click.y())))) return true;
                return super.mouseReleased(click);
            }
            var legacy = nightLegacyPanel();
            if (legacy != null && (match != null || legacy instanceof BingoPanel) && legacy.release(this, lx(click.x()), ly(click.y()))) return true;
            return super.mouseReleased(click);
        }
        var panel = activePanel();
        if (panel != null && (match != null || panel instanceof BingoPanel) && panel.release(this, lx(click.x()), ly(click.y()))) return true;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (nightMode()) {
            if (vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
            var page = nightPage();
            if (page != null) {
                if (nightCall(() -> page.scroll(nightHost, lx(x), ly(y), vertical))) return true;
                return super.mouseScrolled(x, y, horizontal, vertical);
            }
            var legacy = nightLegacyPanel();
            if (legacy != null && (match != null || legacy instanceof BingoPanel) && legacy.scroll(this, lx(x), ly(y), vertical)) return true;
            return super.mouseScrolled(x, y, horizontal, vertical);
        }
        var panel = activePanel();
        if (panel != null && (match != null || panel instanceof BingoPanel) && vertical != 0 && panel.scroll(this, lx(x), ly(y), vertical)) return true;
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    /** BINGO-K: window keys: 1..9 jump to the Nth left tab, Tab / Shift+Tab step, our open key (K) closes. */
    private boolean bingoKey(KeyEvent event) {
        int key = event.key();
        if (bingoMode && QuestHud.matchesOpenKey(event)) { // the plain results window keeps its old keys: no open-key close
            onClose();
            return true;
        }
        var entries = entries();
        if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_9) {
            int index = key - InputConstants.KEY_1;
            if (index < entries.size()) { switchTo(entries.get(index).id()); return true; }
            return false;
        }
        if (key == InputConstants.KEY_TAB && !entries.isEmpty()) {
            String current = active(entries);
            int at = 0;
            for (int i = 0; i < entries.size(); i++) if (entries.get(i).id().equals(current)) at = i;
            int next = Math.floorMod(at + (event.hasShiftDown() ? -1 : 1), entries.size());
            // skip action tabs (quests / shop open another screen): Tab only cycles real panels
            for (int tries = 0; tries < entries.size() && entries.get(next).panel() == null; tries++) {
                next = Math.floorMod(next + (event.hasShiftDown() ? -1 : 1), entries.size());
            }
            if (entries.get(next).panel() != null) switchTo(entries.get(next).id());
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (nightMode()) {
            if (nightKey(event)) return true;
            var page = nightPage();
            if (page != null) {
                if (nightCall(() -> page.key(nightHost, event))) return true;
                if (event.key() == InputConstants.KEY_ESCAPE && nightDrill() != null) {
                    nightDrillBack(); // Esc leaves the drilled rail before it closes the window
                    return true;
                }
                return super.keyPressed(event);
            }
            var legacy = nightLegacyPanel();
            if (legacy != null && (match != null || legacy instanceof BingoPanel) && legacy.key(this, event)) return true;
            if (event.key() == InputConstants.KEY_ESCAPE && nightExtra != null) {
                nightBack(); // Esc on an extra page returns to its section like the back arrow
                return true;
            }
            return super.keyPressed(event);
        }
        if ((bingoMode || liveTheme().night()) && bingoKey(event)) return true; // night: the rail shows the 1-9 badges
        var panel = activePanel();
        if (panel != null && (match != null || panel instanceof BingoPanel) && panel.key(this, event)) return true;
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (nightMode()) {
            var page = nightPage();
            if (page != null) {
                if (nightCall(() -> page.chars(nightHost, event))) return true;
                return super.charTyped(event);
            }
            var legacy = nightLegacyPanel();
            if (legacy != null && match != null && legacy.chars(this, event)) return true;
            return super.charTyped(event);
        }
        var panel = activePanel();
        if (panel != null && match != null && panel.chars(this, event)) return true;
        return super.charTyped(event);
    }

    // ---- night theme: the prototype's sections (NightSections) in the Bingo window and on a stored match page ----

    /** One rail entry: page = the night page (null = old panel / action); legacy = old tab id or action. */
    private record NightEntry(String id, NightSections.Page page, String legacy, String icon, String label, boolean bottom) {
        boolean action() {
            return page == null && (legacy.equals(TAB_QUESTS) || legacy.equals(TAB_SHOP) || legacy.equals("settings")
                || legacy.equals("admin"));
        }
    }

    private boolean nightMode() { return liveTheme().night() && (bingoMode || historyMode); }

    private NightSections.Stage nightStage() { return historyMode ? NightSections.Stage.AFTER : NightSections.stage(); }

    private boolean nightIsHost() {
        return EngineClient.canStart() || minecraft != null && AdminPanel.available(minecraft);
    }

    private boolean hasEntry(String entry) { return minecraft != null && QuestHud.hasEntry(minecraft, entry); }

    private void nightFail(String id, RuntimeException e) {
        if (id == null) return;
        if (brokenPages.add(id)) NIGHT_LOG.warn("Night page {} failed, the old panel is used instead: {}", id, String.valueOf(e));
    }

    private boolean nightCall(java.util.function.BooleanSupplier call) {
        try {
            return call.getAsBoolean();
        } catch (RuntimeException e) {
            nightFail(nightId, e);
            return false;
        }
    }

    /** The section's page when it is registered, has not failed and is available here; else null. */
    private NightSections.Page nightUsable(String id) {
        if (id == null || brokenPages.contains(id)) return null;
        var page = NightSections.page(id);
        if (page == null) return null;
        try {
            return page.available(nightHost) ? page : null;
        } catch (RuntimeException e) {
            nightFail(id, e);
            return null;
        }
    }

    private static String nightIcon(NightSections.Page page, String id) {
        String icon = page == null ? null : page.icon();
        return icon == null || icon.isEmpty() ? BingoTabs.nightIcon(id) : icon;
    }

    private static String nightTitle(NightSections.Page page, String id) {
        String title = page == null ? null : page.title();
        return title == null || title.isEmpty() ? BingoTabs.nightLabel(id) : title;
    }

    private List<NightEntry> nightEntries() {
        var list = new ArrayList<NightEntry>();
        for (String id : NightSections.rail(nightStage(), historyMode)) nightAdd(list, id, false);
        if (historyMode) nightAdd(list, NightSections.SETTINGS, true);
        else for (String id : NightSections.bottom(nightIsHost())) nightAdd(list, id, true);
        return list;
    }

    private void nightAdd(List<NightEntry> list, String id, boolean bottom) {
        // Задания / Магазин live in the journal and Настройки is its own screen: always actions here
        boolean action = id.equals(NightSections.QUESTS) || id.equals(NightSections.SHOP) || id.equals(NightSections.SETTINGS);
        var page = nightUsable(id);
        if (page != null && !action) {
            list.add(new NightEntry(id, page, null, nightIcon(page, id), nightTitle(page, id), bottom));
            return;
        }
        String legacy = BingoTabs.nightLegacy(id, historyMode);
        if (legacy == null) return;
        boolean ok = switch (legacy) {
            case TAB_QUESTS -> hasEntry("journal");
            case TAB_SHOP -> hasEntry("shop");
            case "admin" -> minecraft != null && AdminPanel.available(minecraft);
            case "settings" -> true;
            default -> panelFor(legacy) != null;
        };
        if (ok) list.add(new NightEntry(id, null, legacy, nightIcon(page, id), nightTitle(page, id), bottom));
    }

    private static NightEntry nightFind(List<NightEntry> entries, String id) {
        if (id == null) return null;
        for (var e : entries) if (e.id().equals(id)) return e;
        return null;
    }

    private static NightEntry nightDefault(List<NightEntry> entries) {
        for (var e : entries) if (!e.bottom() && !e.action()) return e;
        for (var e : entries) if (!e.action()) return e;
        return null;
    }

    /** Current section entry; picks the asked-for or first section on the first call and after a stage change. */
    private NightEntry nightCurrent(List<NightEntry> entries) {
        if (nightId == null) {
            String tab = nightTab;
            nightTab = null;
            String want = BingoTabs.nightSectionFor(tab, nightStage());
            var pick = nightFind(entries, want);
            if (pick != null && pick.action()) pick = null;
            if (pick == null && want != null && tab != null && tab.startsWith("n:")) {
                var page = nightUsable(want);
                boolean action = want.equals(NightSections.QUESTS) || want.equals(NightSections.SHOP) || want.equals(NightSections.SETTINGS);
                if (page != null && !action) {
                    nightId = want;
                    nightOffRail = true;
                    nightReset(page, want);
                    return new NightEntry(want, page, null, nightIcon(page, want), nightTitle(page, want), false);
                }
            }
            // an old tab without a section (Статистика in the lobby, the coin ledger): an extra page over the first section
            if (pick == null && want == null && tab != null && nightExtra == null && panelFor(tab) != null) nightExtra = tab;
            if (pick == null) pick = nightDefault(entries);
            if (pick != null) {
                String keep = nightExtra;
                nightSelect(pick);
                nightExtra = keep;
            }
            return pick;
        }
        if (nightOffRail) {
            var page = nightUsable(nightId);
            if (page != null) return new NightEntry(nightId, page, null, nightIcon(page, nightId), nightTitle(page, nightId), false);
            nightOffRail = false;
        }
        var entry = nightFind(entries, nightId);
        if (entry == null || entry.action()) {
            entry = nightDefault(entries);
            if (entry != null) nightSelect(entry);
        }
        return entry;
    }

    private void nightReset(NightSections.Page page, String id) {
        if (page == null) return;
        try {
            page.reset(nightHost);
        } catch (RuntimeException e) {
            nightFail(id, e);
        }
    }

    private void nightResetCurrent() {
        if (nightId == null || nightExtra != null) return;
        var page = nightPage();
        if (page != null) nightReset(page, nightId);
    }

    /** Night section to return to from the journal opened a moment ago by Задания / Магазин; null when stale or none. */
    static synchronized String takeNightReturn() {
        String id = nightReturn;
        nightReturn = null;
        return id != null && System.nanoTime() - nightReturnAt < 10_000_000_000L ? id : null;
    }

    private void toJournal(String entry) {
        if (nightId != null && nightExtra == null) {
            synchronized (ItogiScreen.class) {
                nightReturn = nightId;
                nightReturnAt = System.nanoTime();
            }
        }
        QuestHud.openEntry(minecraft, entry);
    }

    /** Shows a section (page or old panel); closes an extra page. */
    private void nightSelect(NightEntry entry) {
        if (!entry.id().equals(nightId)) {
            nightPrev = nightOffRail ? null : nightId;
            nightDrillOff = false;
        }
        nightId = entry.id();
        nightExtra = null;
        nightOffRail = false;
        if (entry.page() != null) nightReset(entry.page(), entry.id());
        else if (!entry.action()) {
            activeId = entry.legacy();
            extraId = null;
            extraBack = null;
            var p = panelFor(activeId);
            if (p != null) p.reset(this);
        }
        if (bingoMode && !historyMode) {
            var snap = BingoBridge.snapshot();
            if (snap != null) BingoHub.remember(snap.phase(), entry.id());
        }
    }

    /** Rail item or key 1-9: section, or the action of an action entry. */
    private void nightActivate(String id) {
        switch (id) {
            case NightSections.SETTINGS -> {
                openSettings();
                return;
            }
            case NightSections.QUESTS -> {
                toJournal("journal");
                return;
            }
            case NightSections.SHOP -> {
                toJournal("shop");
                return;
            }
            default -> { }
        }
        var entry = nightFind(nightEntries(), id);
        if (entry == null) return;
        if (entry.action()) {
            switch (entry.legacy()) {
                case "admin" -> AdminPanel.open(minecraft);
                case TAB_SHOP -> toJournal("shop");
                case TAB_QUESTS -> toJournal("journal");
                default -> openSettings();
            }
            return;
        }
        if (id.equals(nightId) && !nightOffRail) {
            nightExtra = null; // the same section again: back from an extra page, the page keeps its state
            nightDrillOff = false; // and a section with sub-sections drills in again
            return;
        }
        nightSelect(entry);
    }

    /** Host.open: a section of the rail, a page off the rail, or the old panel of the section. */
    private void nightOpen(String id) {
        if (id == null) return;
        if (id.equals(NightSections.SETTINGS) || id.equals(NightSections.QUESTS) || id.equals(NightSections.SHOP)) {
            nightActivate(id);
            return;
        }
        if (!nightMode()) {
            String legacy = BingoTabs.nightLegacy(id, historyMode);
            if (legacy != null && panelFor(legacy) != null) openTab(legacy);
            return;
        }
        var entry = nightFind(nightEntries(), id);
        if (entry != null) {
            nightActivate(id);
            return;
        }
        var page = nightUsable(id);
        if (page != null) {
            if (!id.equals(nightId)) {
                nightPrev = nightOffRail ? null : nightId;
                nightDrillOff = false;
            }
            nightId = id;
            nightOffRail = true;
            nightExtra = null;
            nightReset(page, id);
            return;
        }
        if (id.equals(NightSections.HOST)) {
            if (minecraft != null && AdminPanel.available(minecraft)) AdminPanel.open(minecraft);
            return;
        }
        String legacy = BingoTabs.nightLegacy(id, historyMode);
        if (legacy != null && panelFor(legacy) != null) openLegacy(legacy);
    }

    /** ItogiView.openTab in the night window: a section that shows this tab, else the tab as an extra page. */
    private void nightOpenTab(String id) {
        if (id.startsWith("n:")) {
            nightOpen(id);
            return;
        }
        var entries = nightEntries();
        for (var e : entries) {
            if (!e.action() && e.page() == null && id.equals(e.legacy())) {
                nightSelect(e);
                return;
            }
        }
        var section = nightFind(entries, BingoTabs.nightSectionFor(id, nightStage()));
        if (section != null && !section.action()) {
            nightSelect(section);
            return;
        }
        openLegacy(id);
    }

    /** An old panel as an extra page over the current section (back arrow returns); outside night the normal tab. */
    void openLegacy(String panelId) {
        if (panelId == null) return;
        if (!nightMode()) {
            openTab(panelId);
            return;
        }
        var p = panelFor(panelId);
        if (p == null) return;
        nightExtra = panelId;
        p.reset(this);
    }

    private NightSections.Page nightPage() {
        if (nightExtra != null) return null;
        var entry = nightCurrent(nightEntries());
        return entry == null ? null : entry.page();
    }

    private ItogiPanel nightLegacyPanel() {
        if (nightExtra != null) return panelFor(nightExtra);
        var entry = nightCurrent(nightEntries());
        return entry == null || entry.page() != null || entry.action() ? null : panelFor(entry.legacy());
    }

    private boolean nightBackVisible() { return nightExtra != null || historyMode && backToHistory; }

    private void nightBack() {
        if (nightExtra != null) {
            nightExtra = null;
            return;
        }
        backToHistory = false;
        historyMode = false;
        showMatch("");
        if (nightMode()) nightOpen(NightSections.HISTORY);
        else openTab("history");
    }

    // ---- drill-down rail: a section with sub-sections replaces the rail with "‹ Section" and its sub-sections ----

    /** Sub-sections of the shown page for the rail, null = the main rail (no sub-sections, extra page, back row used). */
    private NightSections.Drill nightDrill() {
        if (!nightMode() || nightExtra != null || nightDrillOff) return null;
        var page = nightPage();
        return page == null || nightExtra != null ? null : NightSections.drill(page, nightHost);
    }

    /** Back row / Esc of a drilled rail: the section shown before (main rail), else the main rail over the same page. */
    private void nightDrillBack() {
        var page = nightPage();
        if (page != null && nightCall(() -> page.back(nightHost))) return; // the page steps back inside itself first
        String prev = nightPrev;
        nightPrev = null;
        var entry = prev == null || prev.equals(nightId) ? null : nightFind(nightEntries(), prev);
        if (entry != null && !entry.action()) {
            nightSelect(entry);
            nightPrev = null; // no back-and-forth between two sections
            return;
        }
        nightDrillOff = true;
    }

    private List<NightShell.Item> nightRailItems(List<NightEntry> entries, NightEntry current, NightSections.Drill drill) {
        var items = new ArrayList<NightShell.Item>();
        if (drill == null) {
            for (var e : entries) items.add(new NightShell.Item(e.id(), e.icon(), e.label(), e.bottom()));
            return items;
        }
        items.add(NightShell.back(current == null ? "" : current.label()));
        for (var s : drill.subs()) {
            String icon = PullTabs.hasIcon(s.icon()) ? s.icon() : current == null ? "bingo" : current.icon();
            items.add(new NightShell.Item(SUB + s.id(), icon, s.label(), false));
        }
        return items;
    }

    /** Rail click or key on the drilled rail; false = not a drill item. */
    private boolean nightDrillHit(String id, NightSections.Drill drill) {
        if (drill == null || id == null) return false;
        if (id.equals(NightShell.BACK)) nightDrillBack();
        else if (id.startsWith(SUB)) drill.open(id.substring(SUB.length()));
        else return false;
        return true;
    }

    private void extractNight(GuiGraphicsExtractor g, int rawX, int rawY, float tick) {
        refreshMatch();
        var entries = nightEntries();
        var entry = nightCurrent(entries);
        if (pendingCoins && nightExtra == null && entry != null && entry.page() != null && NightSections.STATS.equals(entry.id())) {
            pendingCoins = false; // the coin box: the native statistics page opens on its Монеты sub-section
            var statsPage = entry.page();
            nightCall(() -> { statsPage.openSub(nightHost, "coins"); return true; });
        }
        var drill = nightDrill();
        pendingTooltip = null;
        pendingLines = null;
        int mouseX = (int) Math.floor((rawX - fx) / fScale);
        int mouseY = (int) Math.floor((rawY - fy) / fScale);
        g.pose().pushMatrix();
        g.pose().translate((float) fx, (float) fy).scale((float) fScale);
        NightShell.window(g, font, winW, winH);
        String title = "";
        String hint = null;
        if (nightExtra != null) {
            var panel = panelFor(nightExtra);
            title = panel == null ? "" : panel.title();
            nightDrawLegacy(g, nightExtra, panel, mouseX, mouseY, tick);
        } else if (entry != null && entry.page() != null) {
            title = entry.label();
            var page = entry.page();
            try {
                page.extract(g, nightHost, mouseX, mouseY, tick);
                if (drill != null) {
                    // the sub-sections are in the rail now (the page skips its own chips): name the shown one
                    String sub = drill.label(drill.current());
                    if (!sub.isEmpty()) title += " · " + sub;
                }
                hint = page.hint(nightHost);
            } catch (RuntimeException e) {
                nightFail(entry.id(), e);
            }
        } else if (entry != null && !entry.action()) {
            title = entry.label();
            nightDrawLegacy(g, entry.legacy(), panelFor(entry.legacy()), mouseX, mouseY, tick);
        }
        if (historyMode) {
            long started = match != null ? match.startedAt() : historyStartedAt;
            if (started > 0) title += " · " + StatsFormat.date(started);
        }
        NightShell.header(g, font, winW, nightChip(), title, nightBackVisible(), winW - 34, mouseX, mouseY);
        var items = nightRailItems(entries, entry, drill);
        String lit = drill != null ? SUB + drill.current() : nightOffRail ? null : nightId;
        NightShell.rail(g, font, winH, items, lit, mouseX, mouseY, true);
        String close = drill != null || nightExtra != null ? "Esc: назад" : NightShell.closeHint(bingoMode);
        String foot = hint != null && !hint.isEmpty() ? hint + " · " + close
            : drill != null ? close + " · 1-9: подразделы" : close + " · 1-9: разделы";
        NightShell.footer(g, font, winW, winH, foot, System.nanoTime() < exportUntil ? exportMessage : "");
        g.pose().popMatrix();
        if (pendingLines != null) {
            g.setComponentTooltipForNextFrame(font, pendingLines, (int) (fx + pendingLineX * fScale), (int) (fy + pendingLineY * fScale));
        } else if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            g.setTooltipForNextFrame(font, Component.literal(pendingTooltip), rawX, rawY);
        }
    }

    private void nightDrawLegacy(GuiGraphicsExtractor g, String id, ItogiPanel panel, int mouseX, int mouseY, float tick) {
        if (panel instanceof BingoPanel) {
            try {
                panel.extract(g, this, bodyX + 2, bodyY + 2, bodyW - 4, bodyH - 4, mouseX, mouseY, tick);
            } catch (RuntimeException e) {
                BingoBridge.markBroken(e, "panel " + id);
            }
        } else if (match == null || panel == null) drawLoading(g);
        else {
            if (pendingCoins && panel instanceof StatsPanel stats) {
                pendingCoins = false;
                UUID me = viewer != null ? viewer : minecraft != null && minecraft.player != null ? minecraft.player.getUUID() : null;
                stats.showCoins(this, me);
            }
            panel.extract(g, this, bodyX + 2, bodyY + 2, bodyW - 4, bodyH - 4, mouseX, mouseY, tick);
        }
    }

    private boolean nightClick(double mx, double my, int button) {
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            if (nightBackVisible() && NightShell.backBox(font, nightChip()).contains(mx, my)) {
                nightBack();
                return true;
            }
            if (NightShell.closeBox(winW).contains(mx, my)) {
                onClose();
                return true;
            }
            var entries = nightEntries();
            var drill = nightDrill();
            String id = NightShell.hitRail(winH, nightRailItems(entries, nightCurrent(entries), drill), mx, my);
            if (id != null) {
                if (!nightDrillHit(id, drill)) nightActivate(id);
                return true;
            }
        }
        var page = nightPage();
        if (page != null) {
            return nightCall(() -> page.click(nightHost, mx, my, button));
        }
        var panel = nightLegacyPanel();
        return panel != null && (match != null || panel instanceof BingoPanel) && mx >= bodyX && my >= bodyY
            && mx < bodyX + bodyW && my < bodyY + bodyH && panel.click(this, mx, my, button);
    }

    /** Window keys of the night window: open key closes, 1-9 jump to the Nth top rail item, Tab / Shift+Tab step. */
    private boolean nightKey(KeyEvent event) {
        int key = event.key();
        if (bingoMode && QuestHud.matchesOpenKey(event)) {
            onClose();
            return true;
        }
        var drill = nightDrill();
        if (drill != null && (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_9 || key == InputConstants.KEY_TAB)) {
            // drilled rail: digits and Tab / Shift+Tab move between the sub-sections
            var subs = drill.subs();
            int at = 0;
            for (int i = 0; i < subs.size(); i++) if (subs.get(i).id().equals(drill.current())) at = i;
            int index = key == InputConstants.KEY_TAB ? Math.floorMod(at + (event.hasShiftDown() ? -1 : 1), subs.size())
                : key - InputConstants.KEY_1;
            if (index >= subs.size()) return false;
            drill.open(subs.get(index).id());
            return true;
        }
        var top = nightEntries().stream().filter(e -> !e.bottom()).toList();
        if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_9) {
            int index = key - InputConstants.KEY_1;
            if (index < top.size()) {
                nightActivate(top.get(index).id());
                return true;
            }
            return false;
        }
        if (key == InputConstants.KEY_TAB && !top.isEmpty()) {
            int at = 0;
            for (int i = 0; i < top.size(); i++) if (top.get(i).id().equals(nightId)) at = i;
            int dir = event.hasShiftDown() ? -1 : 1;
            int next = Math.floorMod(at + dir, top.size());
            for (int tries = 0; tries < top.size() && top.get(next).action(); tries++) next = Math.floorMod(next + dir, top.size());
            if (!top.get(next).action()) nightActivate(top.get(next).id());
            return true;
        }
        return false;
    }

    private final class NightHost implements NightSections.Host {
        @Override public Minecraft minecraft() { return minecraft != null ? minecraft : Minecraft.getInstance(); }
        @Override public Font font() { return font; }
        @Override public ItogiView view() { return ItogiScreen.this; }
        @Override public NightSections.JournalHost journal() { return null; }
        @Override public NightSections.Stage stage() { return nightStage(); }
        @Override public boolean host() { return nightIsHost(); }
        @Override public void open(String sectionId) { nightOpen(sectionId); }
        @Override public void openLegacy(String panelId) { ItogiScreen.this.openLegacy(panelId); }
        @Override public ItogiPanel legacy(String panelId) { return panelId == null ? null : panelFor(panelId); }

        @Override
        public void toast(String text) {
            exportMessage = text == null ? "" : text;
            exportUntil = System.nanoTime() + 3_000_000_000L;
        }

        @Override
        public void head(GuiGraphicsExtractor g, UUID player, int x, int y, int size) {
            if (player == null) g.fill(x, y, x + size, y + size, 0xFF808080);
            else ItogiScreen.this.head(g, player, x, y, size);
        }

        @Override public void tooltip(String text) { ItogiScreen.this.tooltip(text); }
        @Override public void tooltip(List<Component> lines, int x, int y) { componentTooltip(lines, x, y); }
        @Override public boolean drilled() {
            return nightMode() && nightExtra == null && !nightDrillOff;
        }
    }
}
