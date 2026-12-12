package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.CatalogDisplay;
import dev.minihub.questwire.CosmeticStyle;
import dev.minihub.questwire.CosmeticStyle.NoteColor;
import dev.minihub.questwire.CosmeticStyle.Parameter;
import dev.minihub.questwire.JournalAction;
import dev.minihub.questwire.JournalState;
import dev.minihub.questwire.SabotageRules;
import dev.minihub.questwire.ShopSection;
import dev.minihub.questshud.MenuTheme.Tone;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

final class JournalScreen extends Screen {
    private static final int W = 568;
    private static final int H = 324;
    private static final int COLUMNS = 3;
    private static final int VISIBLE_ROWS = 3;
    private static final int LEFT = 11;
    private static final int TOP = 60;
    private static final int STEP_X = 117;
    private static final int STEP_Y = 75;
    private static final int SHOP_TOP = 81;
    // shop: one big-tile format for every section (2 columns), pages instead of a scrollbar
    private static final int SHOP_COLS = 2, TILE_W = 170, TILE_H = 52, GAP_X = 7, GAP_Y = 4;
    private static final int SHOP_BOTTOM = 262, PAGER_H = 17, PAGER_W = 40, SHOP_WIDTH = 347;
    private static final int TARGET_ROW_H = 24, TARGET_ROW_STEP = 26, TARGET_ROWS = 4;
    private static final int RIGHT_X = 372;
    private static final int RIGHT_W = 184;
    private static final int INK = 0xFF31261B;
    private static final int FADED = 0xFF66523B;
    private static final int OLIVE = 0xFF455C2B;
    private static final int DARK_OLIVE = 0xFF30461F;
    private static final int PALE = 0xFFFFF1D4;
    private static final int RUST = 0xFF8B442E;

    /** Room under the window for the pull-out tabs and the name of the active one. */
    private static final int TAB_EXTRA = PullTabs.H + 24;
    private static final Rect COSMETIC_LIST = new Rect(12, 78, 190, 176);
    private static final Rect COSMETIC_PREVIOUS = new Rect(12, 260, 32, 19);
    private static final Rect COSMETIC_NEXT = new Rect(170, 260, 32, 19);
    private static final Rect COSMETIC_RESET = new Rect(12, H - 28, 104, 18);
    private static final Rect COSMETIC_SAVE = new Rect(355, H - 28, 112, 18);
    private static final int COSMETICS_PER_PAGE = 8;
    private static final List<Parameter> COSMETIC_PARAMETERS = List.of(Parameter.INTENSITY, Parameter.RADIUS,
        Parameter.HEIGHT, Parameter.SPEED, Parameter.INTERVAL, Parameter.SPREAD);
    private static final List<Parameter> NOTE_PARAMETERS = List.of(Parameter.NOTE_COUNT, Parameter.RADIUS,
        Parameter.HEIGHT, Parameter.SPEED, Parameter.INTERVAL, Parameter.SPREAD);
    private static final Rect WALLET = new Rect(W - 104, 10, 93, 22);
    // settings "Окно" group: label on the left, [<] value [>] controls on the right
    private static final Rect SETTINGS_GROUP = new Rect(25, 58, 518, 200);
    private static final int ROW_SIZE = 92, ROW_HINT = 124, ROW_TABS = 156, ROW_THEME = 188, ROW_UPDATE = 220;
    // night "Окно": shell grid (strip, content column with label + stepper rows, detail column), update row in a band
    private static final int N_CTRL_X = 139, N_CTRL_W = 104, N_ROW_SIZE = 100, N_ROW_HINT = 124, N_ROW_THEME = 170;
    private static final int N_BAND = 278, N_ROW_UPDATE = 290, N_UPDATE_DX = NightKit.CX - 45;
    private static final Rect MARKER_RESET = new Rect(12, H - 28, 170, 18);
    private static final Rect SHOP_ACTION = new Rect(RIGHT_X, 248, RIGHT_W, 24);
    private static final Rect TRY_ON = new Rect(RIGHT_X, 275, 90, 12);
    private static final Rect DRAW_OWN = new Rect(RIGHT_X + 94, 275, 90, 12);
    private static final Rect DRAW_OWN_WIDE = new Rect(RIGHT_X, 275, RIGHT_W, 12);
    private static final Rect BANNER = new Rect(RIGHT_X, TOP, RIGHT_W, 86);
    private static final Rect CARD_AREA = new Rect(LEFT, TOP, STEP_X * COLUMNS, STEP_Y * VISIBLE_ROWS);
    private static final Rect CANCEL = new Rect(RIGHT_X, 226, RIGHT_W, 20);
    private static final Identifier ART = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/icons.png");
    private static final Identifier ICE = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/ice.png");
    private static final Identifier SHOP_ART =
        Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/shop.png");
    private static final Identifier SERVICE_ART =
        Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/services.png");
    private static final Identifier CHAOS_ART =
        Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/chaos-services.png");
    private static final List<String> ART_IDS = List.of("pig_ride", "ice_boat", "waterfall", "slime_bounce",
        "biome_cart", "horse_bed", "villager_river", "strider_lava", "hay_landing");
    private static final List<String> SHOP_IDS = List.of("spark", "heart", "music", "snow", "flame", "stars");
    private static final List<String> SERVICE_IDS = List.of("biome", "structure", "rally", "scatter");
    private static final List<String> CHAOS_IDS =
        List.of("scatter_short", "swap_all", "gather", "craft_lock", "furnace_lock", "witches");

    private JournalState data;
    private final JournalOptions options;
    private boolean shop;
    private boolean settingsOpen;
    private final NightFolder nightFolder = new NightFolder();
    private String pendingSettingsPage;
    private final UpdateUi update = new UpdateUi();
    private boolean markerSettingsOpen;
    private boolean cosmeticSettingsOpen;
    private boolean effectsListOpen;
    private String pageId;
    private int cosmeticPage;
    private String cosmeticId = "";
    private CosmeticStyle cosmeticStyle;
    private String cosmeticNotice = "";
    private long cosmeticRequestAt;
    private record StoreTab(String id, String title) {}
    private StoreTab section;
    private final CatalogDisplay catalog;
    private int tabPage;
    private int targetOfferPage;
    private static final int TABS_PER_PAGE = 4;
    private static final Rect TAB_PREV = new Rect(LEFT, 51, 17, 24);
    private static final Rect TAB_NEXT = new Rect(LEFT + COLUMNS * STEP_X - 23, 51, 17, 24);
    private String quest;
    private String offer;
    private String target;
    private int targetPage;
    private boolean confirmChaos;
    private int firstRow;
    private double scale = 1;
    private double originX;
    private double originY;
    private long noticeUntil;
    private String notice = "";
    private long lastAction = System.nanoTime() - 300_000_000L;
    // night theme: Задания / Магазин drawn by a night page (NightSections) instead of drawQuests / drawShop
    private final JournalNight nightHost = new JournalNight();
    private final java.util.Set<String> brokenPages = new java.util.HashSet<>();
    private String pageKey;
    private boolean pageShown;
    private String pageHint;
    private String pendingTooltip;
    private List<Component> pendingLines;
    private int pendingLineX, pendingLineY;
    private static final org.slf4j.Logger NIGHT_LOG = org.slf4j.LoggerFactory.getLogger("MiniHub Quests HUD/Night");
    // Return target when the shop was opened from another section.
    private boolean shopFromQuests;
    private final String bingoReturn = ItogiScreen.takeNightReturn();

    JournalScreen(JournalState snapshot, JournalOptions options) {
        this(snapshot, options, CatalogDisplay.EMPTY);
    }

    JournalScreen(JournalState snapshot, JournalOptions options, CatalogDisplay catalog) {
        super(Component.literal("MiniHub"));
        this.options = options;
        this.catalog = catalog;
        var origin = BingoHub.settingsOrigin;
        pendingSettingsPage = origin == null ? "" : origin.settingsPage();
        settingsOpen = snapshot.settingsView() || !pendingSettingsPage.isEmpty();
        shop = snapshot.shop() || !snapshot.questsAvailable();
        update(snapshot);
    }

    long view() {
        return data.view();
    }

    void update(JournalState snapshot) {
        boolean changedRound = data == null || !data.round().equals(snapshot.round());
        data = snapshot;
        if (changedRound) confirmChaos = false;
        if (!data.settingsView() && !data.questsAvailable() && (!shop || data.offers().isEmpty())) {
            onClose();
            return;
        }
        if (shop && data.offers().isEmpty()) openTab(false);
        var tabs = sections();
        if (section == null || !tabs.contains(section)) {
            section = tabs.isEmpty() ? null : tabs.getFirst();
            tabPage = targetOfferPage = firstRow = 0;
            selectOffer(null);
        }
        if (changedRound || data.quests().stream().noneMatch(card -> card.id().equals(quest))) {
            var card = data.quests().stream().filter(entry -> !entry.done() && entry.winner().isEmpty()).findFirst()
                .orElse(data.quests().isEmpty() ? null : data.quests().getFirst());
            quest = card == null ? null : card.id();
            if (!shop) firstRow = 0;
        }
        if (selectedOffer() == null) selectOffer(offers().isEmpty() ? null : offers().getFirst().id());
        tabPage = Math.min(tabPage, lastTabPage(tabs));
        targetOfferPage = Math.min(targetOfferPage, lastOfferPage(offers()));
        firstRow = Math.min(firstRow, maxOffset());
        var choices = targets();
        if (choices.stream().noneMatch(entry -> entry.id().equals(target))) target = null;
        targetPage = Math.min(targetPage, lastTargetPage(choices));
        if (!snapshot.notice().isEmpty()) {
            notice = snapshot.notice();
            noticeUntil = System.nanoTime() + 3_500_000_000L;
        }
    }

    private boolean openingBindings;

    @Override
    protected void init() {
        openingBindings = false;
        if (night()) minecraft.textInputManager().startTextInput(this);
        var frame = WindowFrame.shell(width, height); // one shared frame for journal and results (admin: same unless night)
        WindowFrame.log("journal", width, height, frame);
        scale = frame.scale();
        originX = frame.x();
        originY = frame.y();
        if (pendingSettingsPage != null && !pendingSettingsPage.isEmpty()) {
            String page = pendingSettingsPage;
            pendingSettingsPage = "";
            selectSettingsPage(page);
        } else if (cosmeticSettingsOpen) initCosmeticControls();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        var page = journalPage();
        if (page != null && journalCall(() -> page.drag(nightHost, localX(event.x()), localY(event.y()), dx / scale, dy / scale))) {
            return true;
        }
        var hook = openPage();
        if (settingsOpen && hook != null && hook.page().drag(localX(event.x()), localY(event.y()), dx / scale, dy / scale)) {
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        var page = journalPage();
        if (page != null && journalCall(() -> page.release(nightHost, localX(event.x()), localY(event.y())))) return true;
        var hook = openPage();
        if (settingsOpen && hook != null && hook.page().release(localX(event.x()), localY(event.y()))) return true;
        return super.mouseReleased(event);
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        if (openingBindings) return;
        BingoHub.settingsOrigin = null;
        closePage();
        if (ClientPlayNetworking.canSend(JournalAction.TYPE)) {
            ClientPlayNetworking.send(new JournalAction(data.view(), JournalAction.Kind.CLOSE, "", ""));
        }
    }

    @Override
    public Component getNarrationMessage() {
        if (openPage() != null) return Component.literal("Настройки: " + openPage().label());
        if (markerSettingsOpen) return Component.literal("Настройки меток союзников");
        if (cosmeticSettingsOpen) return Component.literal("Настройки косметических эффектов");
        if (settingsOpen) return Component.literal("Настройки окна. " + options.sizePercent() + "%. Тема " + options.theme().label);
        JournalState.Card card = selectedQuest();
        JournalState.Offer item = selectedOffer();
        String detail = shop && item != null ? item.title() + ". " + money(item.price())
            : card != null ? card.title() + ". " + card.hint() : "";
        return Component.literal((shop ? "Магазин. " : "Журнал квестов. ") + detail);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tick) {
        WindowArt.backdrop(graphics, options.theme(), width, height, 0x9D170F0A, 0xC20D0C09);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        double x = localX(mouseX);
        double y = localY(mouseY);
        g.pose().pushMatrix();
        g.pose().translate((float) originX, (float) originY).scale((float) scale);

        nightTitle = "";
        if (night()) NightShell.window(g, font, W, H);
        else WindowArt.frame(g, options.theme(), H);
        drawWallet(g);
        if (settingsOpen) {
            if (openPage() != null) drawHookPage(g, x, y, tick);
            else if (markerSettingsOpen) drawMarkerSettings(g, x, y);
            else if (effectsListOpen) drawEffectsList(g, x, y);
            else if (cosmeticSettingsOpen) drawCosmeticSettings(g, x, y);
            else drawSettings(g, x, y);
            if (unified() && !night()) drawSettingsNav(g, x, y);
            drawTabs(g, x, y);
            if (openPage() == null && !markerSettingsOpen && !effectsListOpen && !cosmeticSettingsOpen) update.drawModal(g, font, options.theme(), x, y);
            g.pose().popMatrix();
            if (cosmeticSettingsOpen) super.extractRenderState(g, mouseX, mouseY, tick);
            return;
        }
        var nightPage = journalPage();
        pageShown = nightPage != null;
        pageHint = null;
        if (nightPage != null) {
            extractNightPage(g, nightPage, x, y, tick);
            drawTabs(g, x, y);
            g.pose().popMatrix();
            if (pendingLines != null) {
                g.setComponentTooltipForNextFrame(font, pendingLines, (int) (originX + pendingLineX * scale),
                    (int) (originY + pendingLineY * scale));
            } else if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
                g.setTooltipForNextFrame(font, Component.literal(pendingTooltip), mouseX, mouseY);
            }
            return;
        }
        title(g, shop ? "Магазин" : "Квесты");

        if (data.questsAvailable()) {
            long complete = data.quests().stream().filter(card -> card.done() || teamMode() && !card.winner().isEmpty()).count();
            int statusWidth = wallet().x - 374;
            String progress = complete + " / " + data.quests().size() + " выполнено";
            scaled(g, progress, 366, night() ? 13 : 17, Math.min(1f, statusWidth / (float) Math.max(1, font.width(progress))), themed(0xFFF5E9C9, Tone.TITLE));
        }

        g.fill(363, 51, 364, H - 38, themed(0xFFBCA278, Tone.LINE));
        g.fill(364, 51, 365, H - 38, themed(0xFFFCEFD1, Tone.LINE));
        if (shop) drawShop(g, x, y);
        else drawQuests(g, x, y);

        footLine(g);
        if (!shop && !data.playing()) wrapped(g, "Выполнение доступно во время матча Бинго",
            LEFT, H - 25, footerTextWidth(), 2, muted());
        else if (maxOffset() > 0) g.text(font, "Колесо мыши · прокрутка", LEFT, H - 23, muted(), false);
        drawTabs(g, x, y);
        g.pose().popMatrix();
    }

    private static final Rect PAGE_BODY = new Rect(12, 55, W - 24, H - 36 - 55 - 4);

    private void drawHookPage(GuiGraphicsExtractor g, double x, double y, float tick) {
        var entry = openPage();
        title(g, "Настройки");
        footLine(g);
        entry.page().extract(g, look, PAGE_BODY.x, PAGE_BODY.y, PAGE_BODY.w, PAGE_BODY.h, (int) x, (int) y, tick);
    }

    private final SettingsHooks.Look look = new SettingsHooks.Look() {
        @Override public net.minecraft.client.gui.Font font() { return font; }
        @Override public int ink() { return JournalScreen.this.ink(); }
        @Override public int muted() { return JournalScreen.this.muted(); }
        @Override public int accent() { return JournalScreen.this.accent(); }
        @Override public int card() { return themed(0xFFFCEDCE, Tone.CARD); }
        @Override public int line() { return themed(0xFFC4AC83, Tone.LINE); }
        @Override public int paper() { return themed(0xFFF4E5C6, Tone.PAPER); }

        @Override
        public void button(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean active,
                int mouseX, int mouseY) {
            if (night() && label.equals("Удалить")) {
                NightShell.button(g, font, x, y, w, h, label, NightShell.Style.DANGER, true, new Rect(x, y, w, h).contains(mouseX, mouseY));
            } else JournalScreen.this.button(g, new Rect(x, y, w, h), label, active, true, mouseX, mouseY);
        }

        @Override
        public void slider(GuiGraphicsExtractor g, int x, int y, int w, String label, double value01, String valueText,
                int mouseX, int mouseY) {
            g.text(font, label, x, y - 11, JournalScreen.this.ink(), false);
            g.text(font, valueText, x + w - font.width(valueText), y - 11, JournalScreen.this.muted(), false);
            double v = Math.clamp(value01, 0, 1);
            int knob = 8;
            if (night()) {
                nightSlider(g, x, y, w, 13, v, knob, 2);
                return;
            }
            g.fill(x, y, x + w, y + 13, themed(0xFFB49D76, Tone.LINE));
            g.fill(x + 1, y + 1, x + w - 1, y + 12, themed(0xFFF1DFB7, Tone.CARD));
            int position = x + (int) Math.round(v * (w - knob));
            g.fill(position, y, position + knob, y + 13, darkAccent());
            g.fill(position + 1, y + 1, position + knob - 1, y + 12, accent());
        }

        @Override
        public void toggle(GuiGraphicsExtractor g, int x, int y, String label, boolean on, int mouseX, int mouseY) {
            Rect box = new Rect(x, y, night() ? SWITCH_W : 13, 13);
            checkBox(g, box, on, mouseX, mouseY);
            g.text(font, label, x + box.w + 6, y + 3, JournalScreen.this.ink(), false);
        }
    };

    private record Entry(PullTabs.Tab tab, boolean active, Runnable action) {}

    private SettingsHooks.PageEntry openPage() {
        if (pageId == null) return null;
        for (var entry : SettingsHooks.pages()) if (entry.id().equals(pageId)) return entry;
        return null;
    }

    private void closePage() {
        var entry = openPage();
        pageId = null;
        if (entry != null) entry.page().closed();
    }

    private void showHookPage(String id) {
        effectsListOpen = false;
        if (cosmeticSettingsOpen) closeCosmeticSettings();
        markerSettingsOpen = false;
        closePage();
        pageId = id;
    }

    private void leaveSettings() {
        closePage();
        effectsListOpen = false;
        if (cosmeticSettingsOpen) closeCosmeticSettings();
        markerSettingsOpen = false;
        settingsOpen = false;
    }

    private void showSettingsPage(int page) {
        closePage();
        effectsListOpen = false;
        if (cosmeticSettingsOpen) closeCosmeticSettings();
        markerSettingsOpen = page == 2;
        if (page == 1) {
            if (ClientPlayNetworking.canSend(CosmeticStyle.Request.TYPE)) openCosmeticSettings();
            else effectsListOpen = true;
        }
    }

    /** Back arrow in the title bar: from a settings sub-page to the window page, from settings opened inside the journal to the journal. */
    private boolean subPageOpen() {
        return cosmeticSettingsOpen || effectsListOpen || markerSettingsOpen || pageId != null;
    }

    private boolean canGoBack() { return settingsOpen && BingoHub.settingsOrigin != null; }

    private void openSettings() {
        if (!settingsOpen) BingoHub.settingsOrigin = new BingoHub.Origin(false, "", shop, firstRow);
        settingsOpen = true;
    }

    /** Back from Настройки: restore exactly the screen and tab the user came from. */
    private void goBack() {
        var origin = BingoHub.settingsOrigin;
        BingoHub.settingsOrigin = null;
        if (origin == null) return;
        if (origin.results()) {
            if (BingoHub.takeover()) ItogiScreen.openBingo(minecraft, "", origin.tab());
            else ItogiScreen.open(minecraft, "", origin.tab());
            return;
        }
        leaveSettings();
        shop = origin.shop();
        firstRow = origin.row();
    }

    private void backFromSettings() {
        leaveSettings();
        if (data.settingsView()) onClose();
    }

    private static String iconOr(String key, String fallback) {
        return PullTabs.hasIcon(key) ? key : fallback;
    }

    /** One window: with Bingo present the journal shows the same pull-out tab strip as the results window (BingoTabs). */
    private boolean unified() { return BingoHub.takeover(); }

    private boolean lobbyShop() {
        if (!unified()) return false;
        var snap = BingoBridge.snapshot();
        return snap != null && snap.phase() == BingoData.Phase.LOBBY;
    }

    private List<Entry> unifiedTabs() {
        if (night()) return nightTabs();
        var snap = BingoBridge.snapshot();
        var phase = snap == null ? BingoData.Phase.LIVE : snap.phase();
        var list = new java.util.ArrayList<Entry>();
        for (String id : BingoTabs.ids(phase)) {
            if (id.equals(ItogiScreen.TAB_QUESTS)) {
                // same visibility rule as the results window: the strip never changes between screens
                if (data.questsAvailable() || QuestHud.hasEntry(minecraft, "journal")) list.add(new Entry(
                    new PullTabs.Tab(id, BingoTabs.icon(id), BingoTabs.label(id), false), !shop && !settingsOpen, () -> {
                        if (data.questsAvailable()) { leaveSettings(); openTab(false); } else QuestHud.openEntry(minecraft, "journal");
                    }));
            } else if (id.equals(ItogiScreen.TAB_SHOP)) {
                if (!shopOffers().isEmpty() || QuestHud.hasEntry(minecraft, "shop")) list.add(new Entry(
                    new PullTabs.Tab(id, BingoTabs.icon(id), BingoTabs.label(id), false), shop && !settingsOpen, () -> {
                        if (!shopOffers().isEmpty()) { leaveSettings(); openTab(true); } else QuestHud.openEntry(minecraft, "shop");
                    }));
            } else {
                list.add(new Entry(new PullTabs.Tab(id, BingoTabs.icon(id), BingoTabs.label(id), false), false,
                    () -> ItogiScreen.openBingo(minecraft, "", id)));
            }
        }
        if (AdminPanel.available(minecraft)) {
            list.add(new Entry(new PullTabs.Tab("admin", "admin", "Админ-панель", true), false, () -> AdminPanel.open(minecraft)));
        }
        list.add(new Entry(new PullTabs.Tab("settings", "settings", "Настройки", true), settingsOpen, this::openSettings));
        return list;
    }

    private boolean canReturnFromShop() {
        return night() && !settingsOpen && shop
            && (shopFromQuests && data.questsAvailable() || bingoReturn != null && unified() && minecraft != null);
    }

    private void shopBack() {
        if (shopFromQuests && data.questsAvailable()) openTab(false);
        else ItogiScreen.openBingo(minecraft, "", bingoReturn);
    }

    private void exitSettings() {
        if (update.modalOpen()) update.closeModal();
        if (canGoBack()) goBack();
        else backFromSettings();
    }

    private void selectSettingsPage(String id) {
        openSettings();
        for (var entry : settingsEntries()) if (entry.tab().id().equals(id)) {
            if (!entry.active()) entry.action().run();
            return;
        }
    }

    private boolean openNightFolder(String id, List<Entry> entries) {
        if (NightSections.SETTINGS.equals(id) || "settings".equals(id))
            return nightFolder.show(id, H, railItems(entries), NightFolder.settings(), this::selectSettingsPage);
        if (!NightSections.COLLECTION.equals(id)) return false;
        var page = NightSections.page(id);
        return safeAvailable(page, id)
            && nightFolder.show(id, H, railItems(entries), NightFolder.persona(page, nightHost),
                subsection -> ItogiScreen.openPersona(minecraft, subsection));
    }

    private List<Entry> settingsEntries() {
        var list = new java.util.ArrayList<Entry>();
        list.add(new Entry(new PullTabs.Tab("window", "window", "Окно", false),
            !cosmeticSettingsOpen && !effectsListOpen && !markerSettingsOpen && pageId == null,
            () -> showSettingsPage(0)));
        list.add(new Entry(new PullTabs.Tab("effects", "effects", "Эффекты", false),
            cosmeticSettingsOpen || effectsListOpen, () -> showSettingsPage(1)));
        list.add(new Entry(new PullTabs.Tab("markers", "markers", "Метки", false), markerSettingsOpen,
            () -> showSettingsPage(2)));
        for (var page : SettingsHooks.pages()) {
            if (page.id().equals("mapslot")) continue; // the pointer is placed and sized in Экран; its text options live there too
            String icon = PullTabs.hasIcon(page.iconKey()) ? page.iconKey() : "markers";
            list.add(new Entry(new PullTabs.Tab("page:" + page.id(), icon, page.label(), false),
                page.id().equals(pageId), () -> showHookPage(page.id())));
        }
        return list;
    }

    private record Nav(String label, boolean active, Runnable action) {}

    /** Settings sections as small buttons in the title bar (the bottom strip stays the phase strip). */
    private List<Nav> settingsNav() {
        var list = new java.util.ArrayList<Nav>();
        list.add(new Nav("Окно", !cosmeticSettingsOpen && !effectsListOpen && !markerSettingsOpen && pageId == null, () -> showSettingsPage(0)));
        list.add(new Nav("Эффекты", cosmeticSettingsOpen || effectsListOpen, () -> showSettingsPage(1)));
        list.add(new Nav("Метки", markerSettingsOpen, () -> showSettingsPage(2)));
        for (var page : SettingsHooks.pages()) {
            if (page.id().equals("mapslot")) continue; // the pointer is placed and sized in Экран; its text options live there too
            list.add(new Nav(page.label(), page.id().equals(pageId), () -> showHookPage(page.id())));
        }
        return list;
    }

    private Rect navRect(List<Nav> nav, int index) {
        int total = 0;
        for (var n : nav) total += font.width(n.label()) + 10;
        int x = wallet().x - 8 - total;
        for (int i = 0; i < index; i++) x += font.width(nav.get(i).label()) + 10;
        return new Rect(x, night() ? 9 : 13, font.width(nav.get(index).label()) + 8, 17);
    }

    private void drawSettingsNav(GuiGraphicsExtractor g, double x, double y) {
        var nav = settingsNav();
        for (int i = 0; i < nav.size(); i++) button(g, navRect(nav, i), nav.get(i).label(), nav.get(i).active(), true, x, y);
    }

    private boolean clickSettingsNav(double x, double y) {
        var nav = settingsNav();
        for (int i = 0; i < nav.size(); i++) {
            if (navRect(nav, i).contains(x, y)) {
                if (!nav.get(i).active()) nav.get(i).action().run();
                return true;
            }
        }
        return false;
    }

    private List<JournalState.Offer> shopOffers() {
        var all = data.offers();
        return lobbyShop() ? all.stream().filter(item -> item.section() == ShopSection.EFFECTS).toList() : all;
    }

    private List<Entry> tabs() {
        if (unified()) return unifiedTabs();
        var list = new java.util.ArrayList<Entry>();
        if (settingsOpen && !night()) return settingsEntries();
        if (data.questsAvailable()) {
            list.add(new Entry(new PullTabs.Tab("tasks", "tasks", "Задания", false), !shop && !settingsOpen, () -> {
                if (settingsOpen) leaveSettings();
                openTab(false);
            }));
        }
        if (!data.offers().isEmpty()) {
            list.add(new Entry(new PullTabs.Tab("shop", "shop", "Магазин", false), shop && !settingsOpen, () -> {
                if (settingsOpen) leaveSettings();
                openTab(true);
            }));
        }
        if (ItogiStore.available()) {
            list.add(new Entry(new PullTabs.Tab("history", "history", "История матчей", false), false,
                () -> ItogiScreen.open(minecraft, "", "history")));
        }
        if (AdminPanel.available(minecraft)) {
            list.add(new Entry(new PullTabs.Tab("admin", "admin", "Админ-панель", true), false,
                () -> AdminPanel.open(minecraft)));
        }
        list.add(new Entry(new PullTabs.Tab("settings", "settings", "Настройки", true), settingsOpen,
            this::openSettings));
        return list;
    }

    private boolean night() { return options.theme().night(); }

    /** Coin box in the title bar; in the night theme it moves left of the square close button. */
    private Rect wallet() { return night() ? new Rect(W - 126, 8, 93, 19) : WALLET; }

    /** Page title collected by {@link #title} for the night top bar, drawn with the chip in {@link #drawTabs}. */
    private String nightTitle = "";

    private NightShell.Chip nightChip() {
        var snap = unified() ? BingoBridge.snapshot() : null;
        if (snap != null) return NightShell.phaseChip(snap.phase());
        return new NightShell.Chip("ЖУРНАЛ", NightShell.GOLD); // neutral: the title already names the page
    }

    private List<NightShell.Item> railItems(List<Entry> entries) {
        return entries.stream().map(e -> new NightShell.Item(e.tab().id(), e.tab().icon(), e.tab().name(), e.tab().right())).toList();
    }

    private int titleRight() {
        return settingsOpen && unified() && !night() ? navRect(settingsNav(), 0).x
            : !settingsOpen && data.questsAvailable() && !pageShown ? 366 : wallet().x;
    }

    private NightSearch nightSearch() {
        var page = journalPage();
        return page == null ? null : page.search();
    }

    private void drawNightChrome(GuiGraphicsExtractor g, double x, double y) {
        var entries = tabs();
        boolean back = canGoBack() || canReturnFromShop();
        var search = nightSearch();
        int right = titleRight() - 8;
        String chromeTitle = settingsOpen
            ? "Настройки · " + settingsEntries().stream().filter(Entry::active).map(e -> e.tab().name()).findFirst().orElse("Окно")
            : nightTitle;
        NightShell.header(g, font, W, nightChip(), chromeTitle, back,
            search == null ? right : right - NightSearch.WIDTH - 6, (int) x, (int) y);
        if (search != null) search.draw(g, font, right, x, y);
        String active = entries.stream().filter(Entry::active).map(e -> e.tab().id()).findFirst().orElse("");
        NightShell.rail(g, font, H, railItems(entries), nightFolder.open() ? nightFolder.parent() : active, (int) x, (int) y, unified());
        if (!settingsOpen && pageShown) {
            String close = back ? "Esc: назад" : NightShell.closeHint(false);
            NightShell.footer(g, font, W, H, pageHint != null && !pageHint.isEmpty() ? pageHint + " · " + close : close,
                System.nanoTime() < noticeUntil ? notice : "");
            return;
        }
        NightShell.footer(g, font, W, H, settingsOpen && (canGoBack() || !data.settingsView()) ? "Esc: назад"
            : NightShell.closeHint(false), ""); // the journal has no open-key close, only Esc
    }

    private boolean clickNightChrome(double x, double y) {
        if ((canGoBack() || canReturnFromShop()) && NightShell.backBox(font, nightChip()).contains(x, y)) {
            if (canGoBack()) exitSettings();
            else shopBack();
            return true;
        }
        if (NightShell.closeBox(W).contains(x, y)) {
            onClose();
            return true;
        }
        var entries = tabs();
        String id = NightShell.hitRail(H, railItems(entries), x, y);
        if (id == null) return false;
        if (NightFolder.isFolder(id) && openNightFolder(id, entries)) return true;
        for (var entry : entries) {
            if (entry.tab().id().equals(id)) {
                if (nightRunnable(entry)) entry.action().run();
                break;
            }
        }
        return true;
    }

    /**
     * A lit rail item normally does nothing, except Персонализация while the lobby effects shop lights it:
     * then it still leads to the persona page (titles, nick colour), otherwise the player could not get back there.
     */
    private boolean nightRunnable(Entry entry) {
        if (!entry.active()) return true;
        String id = entry.tab().id();
        if (!id.equals(NightSections.COLLECTION)) return false;
        var page = NightSections.page(id);
        return safeAvailable(page, id);
    }

    private void drawTabs(GuiGraphicsExtractor g, double x, double y) {
        if (night()) {
            drawNightChrome(g, x, y);
            nightFolder.draw(g, font, x, y);
            return;
        }
        PullTabs.drawTop(g, options.theme(), 0, 0, W, "close", (int) x, (int) y);
        if (canGoBack()) PullTabs.drawTopBack(g, options.theme(), 0, 0, W, (int) x, (int) y);
        var entries = tabs();
        var list = entries.stream().map(Entry::tab).toList();
        String active = entries.stream().filter(Entry::active).map(e -> e.tab().id()).findFirst().orElse("");
        String hovered = PullTabs.draw(g, font, options.theme(), 0, 0, W, H, list, active, (int) x, (int) y);
        if (hovered != null && entries.stream().noneMatch(e -> e.active() && e.tab().name().equals(hovered))) {
            int width = font.width(hovered) + 8;
            int left = Math.clamp((int) x + 6, 2, W - 2 - width);
            int top = H + PullTabs.H + 8;
            panel(g, new Rect(left, top, width, 13), themed(0xFF68523E, Tone.LINE), themed(0xFF4E3C2D, Tone.HEADER),
                themed(0xFF372B22, Tone.HEADER));
            g.text(font, hovered, left + 4, top + 3, titleColor(), false);
        }
    }

    private boolean clickTabs(double x, double y) {
        if (night()) return clickNightChrome(x, y);
        if (canGoBack() && PullTabs.hitTopBack(0, 0, W, x, y)) {
            goBack();
            return true;
        }
        if (PullTabs.hitTop(0, 0, W, x, y)) {
            onClose();
            return true;
        }
        String id = PullTabs.hit(0, 0, W, H, tabs().stream().map(Entry::tab).toList(), x, y);
        if (id == null) return false;
        for (var entry : tabs()) {
            if (entry.tab().id().equals(id)) {
                if (!entry.active()) entry.action().run();
                break;
            }
        }
        return true;
    }

    private void drawWallet(GuiGraphicsExtractor g) {
        Rect wallet = wallet();
        int ty = wallet.y + (wallet.h - 8) / 2;
        if (night()) { // prototype .coins: no box, coin icon and bold gold digits, right-aligned before the close button
            Component coins = Component.literal(String.valueOf(data.coins())).withStyle(ChatFormatting.BOLD);
            String limit = " / " + JournalState.COIN_LIMIT;
            int right = wallet.x + wallet.w;
            int lx = right - font.width(limit);
            int cx = lx - font.width(coins);
            coin(g, cx - 13, ty);
            g.text(font, coins, cx, ty, NightShell.GOLD, false);
            g.text(font, limit, lx, ty, NightShell.MUTED, false);
            return;
        }
        panel(g, wallet, themed(0xFF72573C, Tone.LINE), themed(0xFF3D3024, Tone.HEADER), themed(0xFF32261C, Tone.HEADER));
        coin(g, wallet.x + 8, ty);
        g.text(font, data.coins() + " / " + JournalState.COIN_LIMIT, wallet.x + 22, ty, titleColor(), false);
    }

    /** Old frame's bottom separator above the hint line; the night shell has its own footer under H. */
    private void footLine(GuiGraphicsExtractor g) {
        if (!night()) g.fill(11, H - 36, W - 11, H - 35, themed(0xFFC4AC83, Tone.LINE));
    }

    /** Night column divider: 2 px black like NightKit.split (the old themes draw a 1 px line). */
    private static void columnLine(GuiGraphicsExtractor g, int x, int top, int bottom) {
        g.fill(x, top, x + 2, bottom, NightShell.BLACK);
    }

    /** Reset-style action: night = prototype .btn.bad (dark red), the old themes a plain button. */
    private void dangerButton(GuiGraphicsExtractor g, Rect rect, String label, boolean enabled, double x, double y) {
        if (!night()) {
            button(g, rect, label, false, enabled, x, y);
            return;
        }
        boolean hover = enabled && rect.contains(x, y);
        NightShell.button(g, font, rect.x, rect.y, rect.w, rect.h, label, NightShell.Style.DANGER, enabled, hover);
        if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
    }

    /**
     * Night slider (prototype range in the .sw style): 2 px black ring, night track filled with the line colour up to
     * a gold bevelled knob. t = ring thickness in the caller's pixels.
     */
    private static void nightSlider(GuiGraphicsExtractor g, int x, int y, int w, int h, double value01, int knob, int t) {
        if (w <= 2 * t || h <= 2 * t) return;
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        g.fill(x + t, y + t, x + w - t, y + h - t, NightShell.NIGHT_BG);
        int position = x + (int) Math.round(Math.clamp(value01, 0, 1) * (w - knob));
        if (position > x + t) g.fill(x + t, y + t, position, y + h - t, NightShell.LINE);
        g.fill(position, y, position + knob, y + h, NightShell.BLACK);
        g.fill(position + t, y + t, position + knob - t, y + h - t, NightShell.GOLD);
        if (knob - 2 * t >= 5 && h - 2 * t >= 5) WindowArt.bevel(g, position + t - 1, y + t - 1, knob - 2 * t + 2, h - 2 * t + 2);
        else g.fill(position + t, y + t, position + knob - t, y + t + 1, 0x40FFFFFF);
    }

    /** Stepper arrows of a settings row: legacy loose buttons right of the label, night arrows inside one well. */
    private Rect stepRect(int row, boolean larger) {
        if (!night()) return new Rect(larger ? 496 : 396, row, 26, 20);
        int ny = row == ROW_SIZE ? N_ROW_SIZE : row == ROW_HINT ? N_ROW_HINT : -1;
        if (ny < 0) return new Rect(0, 0, 0, 0); // no tab colour row in the night theme (it has no pull tabs)
        return new Rect(larger ? N_CTRL_X + N_CTRL_W - 20 : N_CTRL_X, ny, 20, 18);
    }

    private static Rect accentBox(JournalOptions.Accent value) {
        return new Rect(NightKit.CX + value.ordinal() * 85, 213, 80, NightShell.BTN_H);
    }

    private void drawNightSettings(GuiGraphicsExtractor g, double x, double y) {
        title(g, "Настройки");
        NightKit.strip(g, font, List.of(new NightKit.Kpi("Изменения", "применяются сразу", 0)));
        // content / detail split down to the update band, then the band's own 2 px line
        g.fill(NightKit.SPLIT + 2, NightKit.BODY_Y, 566, N_BAND, 0x33000000);
        g.fill(NightKit.SPLIT, NightKit.BODY_Y, NightKit.SPLIT + 2, N_BAND, NightShell.BLACK);
        g.fill(0, N_BAND, 566, N_BAND + 2, NightShell.BLACK);

        NightShell.heading(g, font, "Окно", NightKit.CX, NightKit.BODY_Y + 7, NightShell.MUTED);
        int max = WindowFrame.maxPercent(width, height);
        String about = null, aboutText = null;
        if (nightSettingRow(g, "Размер окна", ROW_SIZE, options.sizePercent() + "%",
                options.sizePercent() > JournalOptions.MIN_PERCENT, options.sizePercent() + 5 <= max, x, y)) {
            about = "Размер окна";
            aboutText = "Размер этого окна на экране, шаг 5%. Самый большой размер зависит от разрешения.";
        }
        String hintSize = options.hint().scale == 0 ? "скрыта" : Math.round(options.hint().scale * 100) + "%";
        if (nightSettingRow(g, "Подсказка о квестах", ROW_HINT, hintSize,
                options.canAdjustHintSize(-1), options.canAdjustHintSize(1), x, y)) {
            about = "Подсказка о квестах";
            aboutText = "Размер подсказки о квестах на экране во время матча. Самый маленький шаг её скрывает.";
        }
        NightShell.heading(g, font, "Цвет акцента", NightKit.CX, 200, NightShell.MUTED);
        for (var accent : JournalOptions.Accent.values()) {
            var box = accentBox(accent);
            boolean hover = box.contains(x, y);
            NightShell.button(g, font, box.x, box.y, box.w, box.h, "", NightShell.Style.PLAIN, true, hover);
            g.fill(box.x + 7, box.y + 5, box.x + 15, box.y + 13, accent.color);
            g.text(font, accent.label, box.x + 20, box.y + 5, NightShell.INK, false);
            if (options.accent() == accent) NightKit.ring(g, box.x, box.y, box.w, box.h, 2, accent.color);
            if (hover) {
                about = accent.label;
                aboutText = "Цвет выделения, кнопок и активного раздела в теме «Ночь».";
            }
        }
        var keys = QuestHud.menuKeys();
        NightKit.cut(g, font, "Клавиша меню · " + keys, NightKit.CX, 246, 190, NightShell.INK);
        NightShell.button(g, font, 213, 241, 130, 18, "Изменить", NightShell.Style.PLAIN, true,
            new Rect(213, 241, 130, 18).contains(x, y));
        MenuTheme hoverTheme = drawThemes(g, x, y);
        if (hoverTheme != null) {
            about = "Тема · " + hoverTheme.label;
            aboutText = hoverTheme.night() ? "Ночь и золото: тёмное окно с разделами слева, как сейчас."
                : "Прежний вид окна: светлая рамка и язычки разделов под окном.";
        }
        g.pose().pushMatrix();
        g.pose().translate(N_UPDATE_DX, 0); // UpdateUi lays the row out from x 45: start it at the content column
        update.drawRow(g, font, options.theme(), x - N_UPDATE_DX, y, N_ROW_UPDATE);
        g.pose().popMatrix();

        int w = NightKit.DR - NightKit.DX;
        NightKit.title(g, font, "Настройки", NightKit.DX, NightKit.BODY_Y + 7, w, NightShell.INK);
        int dy = NightKit.wrap(g, font, "Личные настройки окна. Кнопки «Сохранить» нет, всё применяется сразу.",
            NightKit.DX, NightKit.BODY_Y + 22, w, NightShell.MUTED, 0) + 10;
        if (about != null) {
            NightShell.heading(g, font, about, NightKit.DX, dy, NightShell.MUTED);
            NightKit.wrap(g, font, aboutText, NightKit.DX, dy + 13, w, NightShell.INK, 0);
        } else {
            NightKit.wrap(g, font, "Наведи на строку, чтобы узнать, что она меняет.", NightKit.DX, dy, w, NightShell.DIM, 0);
        }
    }

    /** Label in the content column and a dark stepper well with the arrows inside; true while the row is hovered. */
    private boolean nightSettingRow(GuiGraphicsExtractor g, String label, int row, String value, boolean canSmaller,
            boolean canLarger, double x, double y) {
        Rect smaller = stepRect(row, false), larger = stepRect(row, true);
        int wy = smaller.y;
        g.text(font, label, NightKit.CX, wy + 5, NightShell.INK, false);
        NightKit.well(g, N_CTRL_X, wy, N_CTRL_W, 18, false);
        stepArrow(g, smaller, "◀", canSmaller, x, y);
        stepArrow(g, larger, "▶", canLarger, x, y);
        g.fill(smaller.x + smaller.w - 2, wy + 2, smaller.x + smaller.w, wy + 16, NightShell.BLACK);
        g.fill(larger.x, wy + 2, larger.x + 2, wy + 16, NightShell.BLACK);
        int mid = (smaller.x + smaller.w + larger.x) / 2;
        g.text(font, value, mid - font.width(value) / 2, wy + 5, NightShell.INK, false);
        return x >= NightKit.CX && x < NightKit.CR && y >= wy - 3 && y < wy + 21;
    }

    private void stepArrow(GuiGraphicsExtractor g, Rect r, String glyph, boolean enabled, double x, double y) {
        boolean hover = enabled && r.contains(x, y);
        if (hover) {
            g.fill(r.x + 2, r.y + 2, r.x + r.w - 2, r.y + r.h - 2, NightShell.HOVER);
            g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
        }
        int cx = r.x + (r.w - font.width(glyph)) / 2;
        g.text(font, glyph, cx, r.y + 5, enabled ? hover ? NightShell.GOLD : NightShell.INK : NightShell.DIM, false);
    }

    private void drawSettings(GuiGraphicsExtractor g, double x, double y) {
        if (night()) {
            drawNightSettings(g, x, y);
            return;
        }
        title(g, "Настройки");
        panel(g, SETTINGS_GROUP, themed(0xFFB49D75, Tone.LINE), themed(0xFFEAD6AE, Tone.CARD), themed(0xFFD8BD88, Tone.CARD));
        scaled(g, "Окно", SETTINGS_GROUP.x + 14, SETTINGS_GROUP.y + 9, 1.15f, accent());
        g.fill(SETTINGS_GROUP.x + 12, SETTINGS_GROUP.y + 22, SETTINGS_GROUP.x + SETTINGS_GROUP.w - 12, SETTINGS_GROUP.y + 23, themed(0xFFC9B58B, Tone.LINE));
        int max = WindowFrame.maxPercent(width, height);
        settingRow(g, "Размер окна", ROW_SIZE, options.sizePercent() + "%",
            options.sizePercent() > JournalOptions.MIN_PERCENT, options.sizePercent() + 5 <= max, x, y);
        String hintSize = options.hint().scale == 0 ? "скрыта" : Math.round(options.hint().scale * 100) + "%";
        settingRow(g, "Подсказка о квестах", ROW_HINT, hintSize,
            options.canAdjustHintSize(-1), options.canAdjustHintSize(1), x, y);
        settingRow(g, "Цвет язычков", ROW_TABS, options.invertedTabs() ? "Инверсия" : "Обычный", true, true, x, y);
        drawThemes(g, x, y);
        update.drawRow(g, font, options.theme(), x, y, ROW_UPDATE);
        footLine(g);
    }

    private void settingRow(GuiGraphicsExtractor g, String label, int row, String value,
            boolean canSmaller, boolean canLarger, double x, double y) {
        Rect smaller = stepRect(row, false), larger = stepRect(row, true);
        scaled(g, label, 45, row + 6, 1.15f, ink());
        button(g, smaller, "◀", false, canSmaller, x, y);
        centerText(g, value, (smaller.x + smaller.w + larger.x) / 2, row + 6, ink());
        button(g, larger, "▶", false, canLarger, x, y);
    }

    private void adjustWindowSize(int step) {
        int max = Math.max(JournalOptions.MIN_PERCENT, WindowFrame.maxPercent(width, height));
        options.setSizePercent(Math.clamp(options.sizePercent() + step, JournalOptions.MIN_PERCENT, max));
        init();
    }

    private void drawEffectsList(GuiGraphicsExtractor g, double x, double y) {
        title(g, "Настройки");
        if (night()) NightShell.heading(g, font, "Купленные эффекты", 162, 61, NightShell.MUTED);
        else centerText(g, "Купленные эффекты", 284, 61, ink());
        if (data.ownedEffects().isEmpty()) centerText(g, "Купленных эффектов пока нет", 284, 85, muted());
        for (int i = 0; i < data.ownedEffects().size(); i++) {
            var effect = data.ownedEffects().get(i);
            // night: only the equipped effect is gold (gold = selection); the old themes keep every row as an action
            button(g, effectRow(i), effect.title() + (effect.active() ? "  ✓" : ""), !night() || effect.active(), true, x, y);
        }
        footLine(g);
    }

    private void openCosmeticSettings() {
        cosmeticSettingsOpen = true;
        var effects = data.ownedEffects();
        var selected = effects.stream().filter(JournalState.Offer::active).findFirst()
            .orElse(effects.isEmpty() ? null : effects.getFirst());
        cosmeticPage = selected == null ? 0 : effects.indexOf(selected) / COSMETICS_PER_PAGE;
        chooseCosmetic(selected == null ? "" : selected.id());
    }

    private void closeCosmeticSettings() {
        cosmeticSettingsOpen = false;
        cosmeticId = "";
        cosmeticStyle = null;
        cosmeticRequestAt = 0;
        clearWidgets();
        setFocused(null);
    }

    private void chooseCosmetic(String id) {
        cosmeticId = id;
        cosmeticStyle = null;
        cosmeticNotice = "";
        cosmeticRequestAt = 0;
        initCosmeticControls();
        if (!id.isEmpty() && !dev.minihub.questwire.EffectDef.customId(id)) requestCosmeticStyle(false);
    }

    private void requestCosmeticStyle(boolean save) {
        if (!ClientPlayNetworking.canSend(CosmeticStyle.Request.TYPE) || cosmeticPending()) return;
        cosmeticRequestAt = System.nanoTime();
        var request = new CosmeticStyle.Request(view(), cosmeticId, save, save ? cosmeticStyle : CosmeticStyle.DEFAULT);
        ClientPlayNetworking.send(noteControls() ? new CosmeticStyle.RequestV2(request) : request);
    }

    private boolean cosmeticPending() {
        return cosmeticRequestAt != 0 && System.nanoTime() - cosmeticRequestAt < 4_000_000_000L;
    }

    void acceptCosmeticStyle(CosmeticStyle.State state) {
        if (!cosmeticSettingsOpen || state.view() != view() || !state.id().equals(cosmeticId)) return;
        cosmeticRequestAt = 0;
        if (state.message().isEmpty() || state.message().equals("Эффект сохранён") || cosmeticStyle == null) {
            cosmeticStyle = state.style();
        }
        cosmeticNotice = state.message();
        initCosmeticControls();
    }

    private void initCosmeticControls() {
        clearWidgets();
        setFocused(null);
        if (cosmeticStyle == null) return;
        for (var parameter : cosmeticParameters()) {
            var row = cosmeticSlider(parameter);
            addRenderableWidget(new CosmeticSlider(row, parameter, cosmeticStyle.value(parameter)));
        }
    }

    private void drawCosmeticSettings(GuiGraphicsExtractor g, double x, double y) {
        title(g, "Настройки");
        if (night()) {
            NightShell.heading(g, font, "Купленные эффекты", 13, 59, NightShell.MUTED);
            columnLine(g, 210, 53, 282);
        } else {
            g.text(font, "Купленные эффекты", 13, 59, ink(), false);
            g.fill(210, 53, 211, 282, themed(0xFFC4AC83, Tone.LINE));
        }
        var effects = data.ownedEffects();
        int offset = cosmeticPage * COSMETICS_PER_PAGE;
        for (int i = offset; i < effects.size() && i < offset + COSMETICS_PER_PAGE; i++) {
            var effect = effects.get(i);
            var row = cosmeticRow(i - offset);
            cardSurface(g, row, effect.id().equals(cosmeticId), false, x, y);
            shopArt(g, effect, row.x + 3, row.y + 2, 16);
            g.text(font, effect.title(), row.x + 25, row.y + 6, ink(), false);
            Rect box = equipBox(row);
            checkBox(g, box, effect.active(), x, y);
        }
        if (lastCosmeticPage() > 0) {
            button(g, COSMETIC_PREVIOUS, "<", false, cosmeticPage > 0, x, y);
            button(g, COSMETIC_NEXT, ">", false, cosmeticPage < lastCosmeticPage(), x, y);
            centerText(g, (cosmeticPage + 1) + " / " + (lastCosmeticPage() + 1), 107, 266, ink());
        }
        if (cosmeticStyle != null) {
            for (var parameter : cosmeticParameters()) {
                var row = cosmeticSlider(parameter);
                g.text(font, parameter.title, row.x, row.y - 11, ink(), false);
                String number = cosmeticStyle.value(parameter) + parameter.unit;
                g.text(font, number, row.x + row.w - font.width(number), row.y - 11, muted(), false);
            }
            if (noteControls()) drawNotePalette(g, x, y);
            g.text(font, cosmeticPending() ? "Сохранение…" : cosmeticNotice, 126, 301, muted(), false);
            dangerButton(g, COSMETIC_RESET, "Сбросить", !cosmeticPending(), x, y);
            button(g, COSMETIC_SAVE, "Сохранить", true, !cosmeticPending(), x, y);
        } else if (effects.isEmpty()) {
            centerText(g, "Купленных эффектов пока нет", 387, 122, muted());
        } else if (cosmeticPending()) {
            centerText(g, "Загрузка настроек…", 387, 122, muted());
        } else {
            button(g, COSMETIC_SAVE, "Загрузить снова", false, true, x, y);
        }
        footLine(g);
    }

    private boolean clickCosmeticSettings(MouseButtonEvent click, boolean doubleClick, double x, double y) {
        if (COSMETIC_PREVIOUS.contains(x, y) || COSMETIC_NEXT.contains(x, y)) {
            turnCosmeticPage(COSMETIC_PREVIOUS.contains(x, y) ? -1 : 1);
            return true;
        }
        if (COSMETIC_LIST.contains(x, y)) {
            var effects = data.ownedEffects();
            for (int slot = 0; slot < COSMETICS_PER_PAGE; slot++) {
                int index = cosmeticPage * COSMETICS_PER_PAGE + slot;
                if (index >= effects.size()) break;
                if (equipBox(cosmeticRow(slot)).contains(x, y)) {
                    var effect = effects.get(index);
                    if (ClientPlayNetworking.canSend(JournalAction.TYPE)) {
                        var action = effect.active() ? JournalAction.Kind.UNEQUIP : JournalAction.Kind.EQUIP;
                        ClientPlayNetworking.send(new JournalAction(data.view(), action, effect.id(), ""));
                    }
                    break;
                }
                if (cosmeticRow(slot).contains(x, y)) {
                    var id = effects.get(index).id();
                    if (!id.equals(cosmeticId)) chooseCosmetic(id);
                    break;
                }
            }
            return true;
        }
        if (cosmeticStyle != null && noteControls() && !cosmeticPending()) {
            for (var color : NoteColor.values()) {
                if (!noteSwatch(color).contains(x, y)) continue;
                int colors = cosmeticStyle.noteColors() ^ color.bit();
                if (colors == 0) {
                    cosmeticNotice = "Оставь хотя бы один цвет.";
                } else {
                    cosmeticStyle = cosmeticStyle.withNotes(cosmeticStyle.noteCount(), colors);
                    cosmeticNotice = "";
                }
                return true;
            }
        }
        if (COSMETIC_RESET.contains(x, y) && cosmeticStyle != null && !cosmeticPending()) {
            cosmeticStyle = CosmeticStyle.DEFAULT;
            cosmeticNotice = "";
            initCosmeticControls();
            return true;
        }
        if (COSMETIC_SAVE.contains(x, y) && !cosmeticId.isEmpty()) {
            requestCosmeticStyle(cosmeticStyle != null);
            return true;
        }
        return super.mouseClicked(click, doubleClick);
    }

    private int lastCosmeticPage() {
        return Math.max(0, (data.ownedEffects().size() - 1) / COSMETICS_PER_PAGE);
    }

    private void turnCosmeticPage(int direction) {
        cosmeticPage = Math.clamp(cosmeticPage + direction, 0, lastCosmeticPage());
    }

    private Rect equipBox(Rect row) {
        return night() ? new Rect(row.x + row.w - SWITCH_W - 4, row.y + 3, SWITCH_W, 13) : new Rect(row.x + row.w - 17, row.y + 3, 13, 13);
    }

    private static Rect cosmeticRow(int index) {
        return new Rect(COSMETIC_LIST.x, COSMETIC_LIST.y + index * 22, COSMETIC_LIST.w, 20);
    }

    private static Rect cosmeticSlider(Parameter parameter) {
        int row = parameter == Parameter.NOTE_COUNT ? 0 : parameter.ordinal();
        return new Rect(226, 79 + row * 32, 321, 13);
    }

    private boolean noteControls() {
        return cosmeticId.equals("music") && ClientPlayNetworking.canSend(CosmeticStyle.RequestV2.TYPE);
    }

    private List<Parameter> cosmeticParameters() {
        return noteControls() ? NOTE_PARAMETERS : COSMETIC_PARAMETERS;
    }

    private static Rect noteSwatch(NoteColor color) {
        return new Rect(314 + color.ordinal() * 29, 260, 24, 21);
    }

    private void drawNotePalette(GuiGraphicsExtractor g, double x, double y) {
        String label = "Цвета нот";
        for (var color : NoteColor.values()) {
            var swatch = noteSwatch(color);
            boolean selected = (cosmeticStyle.noteColors() & color.bit()) != 0;
            boolean hover = swatch.contains(x, y);
            if (hover) label = color.title;
            cardSurface(g, swatch, selected, false, x, y);
            g.fill(swatch.x + 5, swatch.y + 4, swatch.x + 19, swatch.y + 16, color.rgb());
            if (selected) g.fill(swatch.x + 5, swatch.y + 17, swatch.x + 19, swatch.y + 19, accent());
        }
        g.text(font, label, 226, 267, ink(), false);
    }

    private final class CosmeticSlider extends AbstractSliderButton {
        private final Parameter parameter;

        CosmeticSlider(Rect rect, Parameter parameter, int current) {
            super((int) Math.round(originX + rect.x * scale), (int) Math.round(originY + rect.y * scale),
                (int) Math.round(rect.w * scale), Math.max(5, (int) Math.round(rect.h * scale)), Component.empty(),
                (current - parameter.min) / (double) (parameter.max - parameter.min));
            this.parameter = parameter;
            updateMessage();
        }

        private int currentValue() {
            return parameter.min + (int) Math.round(value * (parameter.max - parameter.min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(parameter.title + " " + currentValue() + parameter.unit));
        }

        @Override
        protected void applyValue() {
            if (!cosmeticPending()) {
                cosmeticStyle = cosmeticStyle.with(parameter, currentValue());
                cosmeticNotice = "";
            }
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
            active = !cosmeticPending();
            int x = getX();
            int y = getY();
            int width = getWidth();
            int height = getHeight();
            int knob = HANDLE_WIDTH;
            if (night()) { // screen pixels here: the 2 px ring follows the window scale
                nightSlider(g, x, y, width, height, value, knob, Math.clamp((int) Math.round(2 * scale), 1, 2));
                return;
            }
            int position = x + (int) Math.round(value * (width - knob));
            g.fill(x, y, x + width, y + height, themed(0xFFB49D76, Tone.LINE));
            g.fill(x + 1, y + 1, x + width - 1, y + height - 1, themed(0xFFF1DFB7, Tone.CARD));
            g.fill(position, y, position + knob, y + height, darkAccent());
            g.fill(position + 1, y + 1, position + knob - 1, y + height - 1, accent());
        }
    }

    private void drawMarkerSettings(GuiGraphicsExtractor g, double x, double y) {
        title(g, "Настройки");
        var markers = options.markers();
        for (var setting : MarkerSetting.values()) {
            int row = markerRow(setting);
            if (x >= 14 && x < 302 && y >= row && y < row + 21) {
                g.fill(14, row, 302, row + 21, themed(0xFFE7D4AE, Tone.CARD));
            }
            scaled(g, setting.label, 17, row + 7, Math.min(1f, 130f / font.width(setting.label)), ink());
            if (setting.adjustable()) {
                int value = setting.number(markers);
                button(g, markerStep(setting, -1), "−", false, value > setting.minimum(), x, y);
                centerText(g, setting.value(markers), 224, row + 7, ink());
                button(g, markerStep(setting, 1), "+", false, value < setting.maximum(), x, y);
            } else {
                button(g, markerValue(setting), setting.value(markers), false, true, x, y);
            }
        }
        if (night()) {
            columnLine(g, 315, 53, 282);
            NightShell.heading(g, font, "Предпросмотр", 326, 59, NightShell.MUTED);
        } else {
            g.fill(315, 56, 316, 280, themed(0xFFC4AC83, Tone.LINE));
            centerText(g, "Предпросмотр", 435, 59, ink());
        }
        drawMarkerPreview(g, markers, new Rect(326, 78, 225, 86), false);
        drawMarkerPreview(g, markers, new Rect(326, 175, 225, 96), true);
        footLine(g);
        dangerButton(g, MARKER_RESET, "Сбросить настройки", true, x, y);
        var hooks = SettingsHooks.entries();
        for (int i = 0; i < hooks.size(); i++) button(g, hookRect(i, hooks.size()), hooks.get(i).label(), false, true, x, y);
    }

    private void drawMarkerPreview(GuiGraphicsExtractor g, TeammateMarkerOptions markers, Rect area, boolean focused) {
        panel(g, area, themed(0xFF80684C, Tone.LINE), themed(0xFF493B2D, Tone.HEADER), themed(0xFF31281D, Tone.HEADER));
        centerText(g, focused ? "Прицел + Shift" : "Обычный вид", area.x + area.w / 2, area.y + 8, titleColor());
        if (!markers.enabled) {
            centerText(g, "Метки выключены", area.x + area.w / 2, area.y + area.h / 2, titleColor());
            return;
        }
        var player = minecraft.player;
        var skin = player == null ? net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin() : player.getSkin();
        int centerX = area.x + area.w / 2;
        int centerY = area.y + 43;
        TeammateMarkerHud.drawFace(g, skin, markers, centerX, centerY, focused, focused);
        if (focused && markers.tooltip.visible(true)) {
            TeammateMarkerHud.drawTooltip(g, minecraft, markers, "Yuki", 86, centerX, centerY,
                area.x + 4, area.y + 22, area.x + area.w - 4, area.y + area.h - 4);
        }
    }

    private boolean clickMarkerSettings(double x, double y) {
        var hooks = SettingsHooks.entries();
        for (int i = 0; i < hooks.size(); i++) {
            if (hookRect(i, hooks.size()).contains(x, y)) {
                hooks.get(i).open().accept(this);
                return true;
            }
        }
        if (MARKER_RESET.contains(x, y)) options.resetMarkers();
        else for (var setting : MarkerSetting.values()) {
            if (setting.adjustable()) {
                int step = markerStep(setting, -1).contains(x, y) ? -1 : markerStep(setting, 1).contains(x, y) ? 1 : 0;
                if (step != 0) {
                    int value = setting.number(options.markers());
                    int next = Math.clamp(value + step * setting.step(), setting.minimum(), setting.maximum());
                    if (next != value) options.updateMarkers(markers -> setting.changeNumber(markers, next));
                    break;
                }
            } else if (markerValue(setting).contains(x, y)) {
                options.updateMarkers(setting::cycle);
                break;
            }
        }
        return true;
    }

    private static Rect hookRect(int index, int count) {
        int gap = 6;
        int width = Math.min(170, (W - 12 - 190 - (count - 1) * gap) / count);
        return new Rect(190 + index * (width + gap), H - 28, width, 18);
    }

    private static int markerRow(MarkerSetting setting) { return 55 + setting.ordinal() * 25; }
    private static Rect markerValue(MarkerSetting setting) { return new Rect(155, markerRow(setting), 143, 21); }
    private static Rect markerStep(MarkerSetting setting, int direction) {
        return new Rect(direction < 0 ? 155 : 275, markerRow(setting), 23, 21);
    }

    private enum MarkerSetting {
        ENABLED("Видимость"), STYLE("Стиль"), OPACITY("Непрозрачность"),
        FOCUS_OPACITY("С Shift на метке"), SIZE("Размер головы"), ENLARGE("Увеличивать при наведении"),
        TOOLTIP("Показывать подсказку"), NAME("Имя в подсказке"), DISTANCE("Расстояние в подсказке");

        private final String label;

        MarkerSetting(String label) { this.label = label; }

        boolean adjustable() { return this == OPACITY || this == FOCUS_OPACITY || this == SIZE; }
        int minimum() { return this == SIZE ? TeammateMarkerOptions.MIN_SIZE : 0; }
        int maximum() { return this == SIZE ? TeammateMarkerOptions.MAX_SIZE : 100; }
        int step() { return this == SIZE ? 1 : 5; }

        int number(TeammateMarkerOptions value) {
            return switch (this) {
                case OPACITY -> value.opacity;
                case FOCUS_OPACITY -> value.focusOpacity;
                case SIZE -> value.size;
                default -> throw new IllegalStateException("Expected a numeric marker setting");
            };
        }

        void changeNumber(TeammateMarkerOptions value, int next) {
            switch (this) {
                case OPACITY -> value.opacity = next;
                case FOCUS_OPACITY -> value.focusOpacity = next;
                case SIZE -> value.size = next;
                default -> throw new IllegalStateException("Expected a numeric marker setting");
            }
        }

        private static String state(boolean value) { return value ? "Вкл." : "Выкл."; }

        String value(TeammateMarkerOptions value) {
            return switch (this) {
                case ENABLED -> state(value.enabled);
                case STYLE -> value.style.label;
                case SIZE -> value.size + " пкс.";
                case OPACITY, FOCUS_OPACITY -> number(value) + "%";
                case ENLARGE -> state(value.enlargeOnAim);
                case TOOLTIP -> value.tooltip.label;
                case NAME -> state(value.showName);
                case DISTANCE -> state(value.showDistance);
            };
        }

        void cycle(TeammateMarkerOptions value) {
            switch (this) {
                case ENABLED -> value.enabled = !value.enabled;
                case STYLE -> {
                    var styles = TeammateMarkerOptions.Style.values();
                    value.style = styles[(value.style.ordinal() + 1) % styles.length];
                }
                case ENLARGE -> value.enlargeOnAim = !value.enlargeOnAim;
                case TOOLTIP -> {
                    var modes = TeammateMarkerOptions.Tooltip.values();
                    value.tooltip = modes[(value.tooltip.ordinal() + 1) % modes.length];
                }
                case NAME -> value.showName = !value.showName;
                case DISTANCE -> value.showDistance = !value.showDistance;
                default -> throw new IllegalStateException("Expected a cycling marker setting");
            }
        }
    }

    private Rect effectRow(int index) {
        int top = 78;
        int step = Math.min(28, (242 - top) / data.ownedEffects().size());
        return new Rect(162, top + index * step, 245, step - 3);
    }

    /** Theme swatches with their row label; returns the hovered theme or null. */
    private MenuTheme drawThemes(GuiGraphicsExtractor g, double mouseX, double mouseY) {
        MenuTheme labelTheme = options.theme();
        MenuTheme hovered = null;
        if (night()) {
            // night page: flat swatches in the theme's own colours inside the shell's 2 px rings, gold ring = selected
            for (var theme : MenuTheme.values()) {
                Rect box = themeBox(theme);
                boolean selected = theme == options.theme();
                boolean hover = box.contains(mouseX, mouseY);
                if (hover) hovered = theme;
                g.fill(box.x, box.y, box.x + box.w, box.y + box.h, NightShell.BLACK);
                g.fill(box.x + 2, box.y + 2, box.x + box.w - 2, box.y + box.h - 2, theme.swatchColor(Tone.CARD));
                g.fill(box.x + 2, box.y + box.h - 5, box.x + box.w - 2, box.y + box.h - 2, theme.swatchColor(Tone.EMPHASIS));
                if (selected) NightKit.ring(g, box.x, box.y, box.w, box.h, 2, NightShell.GOLD);
                else if (hover) NightKit.ring(g, box.x, box.y, box.w, box.h, 2, NightShell.MUTED);
                if (hover && !selected) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
                float fitScale = Math.min(1f, (box.w - 6f) / font.width(theme.swatch));
                scaled(g, theme.swatch, box.x + Math.round((box.w - font.width(theme.swatch) * fitScale) / 2),
                    box.y + 4 + Math.round((1 - fitScale) * 4), fitScale, theme.swatchColor(Tone.TEXT));
            }
            labelTheme = hovered != null ? hovered : labelTheme;
            NightShell.heading(g, font, "Тема · " + labelTheme.label, NightKit.CX, N_ROW_THEME - 15, NightShell.MUTED);
            return hovered;
        }
        for (var theme : MenuTheme.values()) {
            Rect box = themeBox(theme);
            boolean selected = theme == options.theme();
            boolean hover = box.contains(mouseX, mouseY);
            if (hover) labelTheme = theme;
            if (hover) hovered = theme;
            int border = theme.swatchColor(selected || hover ? Tone.EMPHASIS : Tone.LINE);
            // plain box, not the night-aware panel(): every swatch shows its own theme border and hover colour in every theme
            WindowArt.box(g, false, box.x, box.y, box.w, box.h, border, theme.swatchColor(Tone.CARD), theme.swatchColor(Tone.PAPER));
            if (selected) g.fill(box.x + 2, box.y + 1, box.x + box.w - 2, box.y + 3, border);
            float fitScale = Math.min(1f, (box.w - 4f) / font.width(theme.swatch));
            scaled(g, theme.swatch, box.x + Math.round((box.w - font.width(theme.swatch) * fitScale) / 2), box.y + 6 + Math.round((1 - fitScale) * 4), fitScale, theme.swatchColor(Tone.TEXT));
        }
        scaled(g, "Тема · " + labelTheme.label, 45, ROW_THEME + 6, 1.15f, ink());
        return hovered;
    }

    private Rect themeBox(MenuTheme theme) {
        if (night()) return new Rect(NightKit.CX + theme.ordinal() * 50, N_ROW_THEME, 45, 19);
        return new Rect(256 + theme.ordinal() * 50, ROW_THEME, 45, 19);
    }

    private int ink() { return themed(INK, Tone.TEXT); }
    private int muted() { return themed(FADED, Tone.MUTED); }
    private int accent() { return themed(OLIVE, Tone.EMPHASIS); }
    private int darkAccent() { return themed(DARK_OLIVE, Tone.EMPHASIS); }
    private int titleColor() { return themed(PALE, Tone.TITLE); }
    /** Label colour on an ACTION fill: light on olive, dark ink on the gold of the night theme. */
    private int onActionColor() { return themed(PALE, Tone.ON_ACTION); }
    private int warningColor() { return themed(RUST, Tone.WARNING); }

    private int themed(int lightColor, Tone tone) {
        return options.theme().shade(lightColor, tone);
    }

    private void drawQuests(GuiGraphicsExtractor g, double x, double y) {
        int start = firstRow * COLUMNS;
        for (int slot = 0; slot < COLUMNS * VISIBLE_ROWS && slot + start < data.quests().size(); slot++) {
            JournalState.Card card = data.quests().get(start + slot);
            Rect tile = tile(slot);
            cardSurface(g, tile, card.id().equals(quest), card.done() || !card.winner().isEmpty(), x, y);
            questArt(g, card, tile.x + 4, tile.y + 10, 42);
            wrapped(g, shortName(card), tile.x + 47, tile.y + 8, 59, 3, ink());
            g.fill(tile.x + 47, tile.y + 39, tile.x + tile.w - 6, tile.y + 40, themed(0xFFC9B58B, Tone.LINE));
            if (card.done() || !card.winner().isEmpty()) {
                check(g, tile.x + 47, tile.y + 49);
                String label = "Выполнено";
                scaled(g, label, tile.x + 59, tile.y + 47, Math.min(1f, 46f / font.width(label)), darkAccent());
            } else {
                coin(g, tile.x + 47, tile.y + 47);
                g.text(font, Integer.toString(card.reward()), tile.x + 59, tile.y + 47, ink(), false);
            }
        }
        if (maxOffset() > 0) {
            int thumb = 60 + firstRow * 180 / maxOffset();
            g.fill(359, 60, 361, 282, themed(0xFFCDB68B, Tone.LINE));
            g.fill(359, thumb, 361, thumb + 40, accent());
        }
        JournalState.Card card = selectedQuest();
        if (card == null) return;

        if ("ice_boat".equals(card.id())) {
            panel(g, BANNER, themed(0xFFB49D75, Tone.LINE), 0xFFA3C2CD, 0xFF668EAD);
            blitRegion(g, ICE, BANNER.x + 1, BANNER.y + 1, BANNER.w - 2, BANNER.h - 2, 0, 1, .06f, .94f);
        } else {
            panel(g, BANNER, themed(0xFFB49D75, Tone.LINE), themed(0xFFEAD6AE, Tone.CARD), themed(0xFFD8BD88, Tone.CARD));
            g.fill(BANNER.x + 9, BANNER.y + 9, BANNER.x + BANNER.w - 9, BANNER.y + 10, themed(0xFFD4BB8E, Tone.LINE));
            questArt(g, card, BANNER.x + (BANNER.w - 79) / 2, BANNER.y + 4, 79);
        }
        drawDetailTitle(g, card.title());
        wrapped(g, card.hint(), RIGHT_X + 1, 182, RIGHT_W - 3, 4, ink());
        if (card.done()) {
            check(g, RIGHT_X + 2, 235);
            g.text(font, "Выполнено в этом раунде", RIGHT_X + 15, 233, accent(), false);
            progressBar(g, RIGHT_X, 247, RIGHT_W, 1);
        } else if (!card.winner().isEmpty()) {
            g.text(font, teamMode() ? "Выполнено командой" : "Выполнено • первым", RIGHT_X + 1, 226, darkAccent(), false);
            g.text(font, card.winner(), RIGHT_X + 1, 239, ink(), false);
        } else if (card.goal() > 0) {
            g.text(font, card.progress() + " / " + card.goal() + " " + card.unit(), RIGHT_X + 1, 233, darkAccent(), false);
            progressBar(g, RIGHT_X, 247, RIGHT_W, (double) card.progress() / card.goal());
        } else {
            g.text(font, data.playing() ? "В процессе" : "Ожидает начала раунда", RIGHT_X + 1, 235, muted(), false);
        }
        g.fill(RIGHT_X, 262, RIGHT_X + RIGHT_W, 263, themed(0xFFC5AD82, Tone.LINE));
        coin(g, RIGHT_X + 1, 270);
        g.text(font, money(card.reward()) + (card.done() ? " получено" : card.winner().isEmpty() ? " за выполнение" : " получил первый"), RIGHT_X + 15, 270, ink(), false);
    }

    private boolean teamMode() { return data.mode().equals("По командам"); }

    private void drawShop(GuiGraphicsExtractor g, double x, double y) {
        var allTabs = sections();
        var tabs = pageOf(allTabs, tabPage, TABS_PER_PAGE);
        boolean paginate = allTabs.size() > TABS_PER_PAGE;
        for (int i = 0; i < tabs.size() && !oneCategory(); i++) {
            var tab = tabs.get(i);
            Rect rect = sectionTab(i, paginate ? TABS_PER_PAGE : tabs.size(), paginate);
            cardSurface(g, rect, tab.equals(section), false, x, y);
            float scale = Math.min(1f, (rect.w - 5f) / Math.max(1, font.width(tab.title)));
            scaled(g, tab.title, rect.x + (rect.w - Math.round(font.width(tab.title) * scale)) / 2,
                rect.y + 8, scale, ink());
        }
        if (paginate && !oneCategory()) {
            button(g, TAB_PREV, "<", false, tabPage > 0, x, y);
            button(g, TAB_NEXT, ">", false, tabPage < lastTabPage(allTabs), x, y);
        }
        if (targetLayout()) drawTargets(g, x, y);
        else drawOffers(g, x, y);
        JournalState.Offer item = selectedOffer();
        if (item != null) drawOfferDetails(g, item, x, y);
        if (System.nanoTime() < noticeUntil) wrapped(g, notice, LEFT, H - 25, footerTextWidth(), 2, muted());
    }

    private void drawOffers(GuiGraphicsExtractor g, double x, double y) {
        var all = offers();
        var page = pageOf(all, targetOfferPage, offersPerPage());
        var chosenTarget = targetLayout() ? selectedTarget() : null;
        for (int i = 0; i < page.size(); i++) {
            JournalState.Offer item = page.get(i);
            Rect tile = shopTile(i);
            cardSurface(g, tile, item.id().equals(offer), item.owned(), x, y);
            if (chosenTarget != null && item.id().equals("teammate") && item.id().equals(offer)) {
                targetArt(g, chosenTarget, tile.x + 4, tile.y + 6, 40);
            } else {
                shopArt(g, item, tile.x + 4, tile.y + 6, 40);
            }
            shopName(g, item.title(), tile.x + 49, tile.y + 6, tile.w - 55, 2);
            g.fill(tile.x + 49, tile.y + tile.h - 19, tile.x + tile.w - 6, tile.y + tile.h - 18, themed(0xFFC9B58B, Tone.LINE));
            int priceY = tile.y + tile.h - 14;
            if (item.owned()) {
                g.text(font, item.active() ? "Включено" : "Куплено", tile.x + 49, priceY, darkAccent(), false);
            } else {
                coin(g, tile.x + 49, priceY);
                g.text(font, money(item.price()), tile.x + 61, priceY, ink(), false);
            }
        }
        if (offerPaged()) pager(g, offerPagerY(), targetOfferPage, lastOfferPage(all), x, y);
    }

    private void pager(GuiGraphicsExtractor g, int top, int page, int last, double x, double y) {
        button(g, pagerPrev(top), "<", false, page > 0, x, y);
        button(g, pagerNext(top), ">", false, page < last, x, y);
        centerText(g, (page + 1) + " / " + (last + 1), LEFT + SHOP_WIDTH / 2, top + 5, ink());
    }

    /** Shop card name: wraps on spaces only; a word that does not fit shrinks the name to 85 %, then is cut with an ellipsis. */
    private void shopName(GuiGraphicsExtractor g, String title, int x, int y, int width, int maxLines) {
        for (float scale : new float[] {1f, .85f}) {
            int limit = Math.round(width / scale);
            boolean fits = true;
            for (String word : title.split(" ")) if (font.width(word) > limit) fits = false;
            if (fits || scale < 1f) {
                var lines = new java.util.ArrayList<String>();
                String line = "";
                for (String word : title.split(" ")) {
                    if (font.width(word) > limit) word = font.plainSubstrByWidth(word, Math.max(0, limit - font.width("…"))) + "…";
                    String next = line.isEmpty() ? word : line + " " + word;
                    if (font.width(next) <= limit) line = next;
                    else { lines.add(line); line = word; }
                }
                if (!line.isEmpty()) lines.add(line);
                for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
                    scaled(g, lines.get(i), x, y + Math.round(i * 9 * scale), scale, ink());
                }
                return;
            }
        }
    }

    private void drawTargets(GuiGraphicsExtractor g, double x, double y) {
        drawOffers(g, x, y);
        var item = selectedOffer();
        if (item == null || !needsTarget()) return;
        var display = offerDisplay(item);
        var choices = targets();
        int heading = targetHeadingY();
        g.text(font, display.targetPrompt(), LEFT + 1, heading, muted(), false);
        if (choices.isEmpty()) {
            g.text(font, display.emptyTargets(), LEFT + 1, heading + 14, ink(), false);
            return;
        }
        int sizePerPage = targetsPerPage();
        int start = targetPage * sizePerPage;
        for (int i = 0; i < sizePerPage && start + i < choices.size(); i++) {
            var choice = choices.get(start + i);
            Rect row = targetTile(i);
            cardSurface(g, row, choice.id().equals(target), false, x, y);
            targetArt(g, choice, row.x + 3, row.y + 2, 20);
            int width = row.w - 32;
            String title = font.width(choice.title()) <= width ? choice.title()
                : font.plainSubstrByWidth(choice.title(), width - font.width("…")) + "…";
            g.text(font, title, row.x + 27, row.y + (row.h - 8) / 2, ink(), false);
        }
        int last = lastTargetPage(choices);
        if (last > 0) pager(g, targetPagerY(), targetPage, last, x, y);
    }

    private void drawOfferDetails(GuiGraphicsExtractor g, JournalState.Offer item, double x, double y) {
        if (item.section() == ShopSection.EFFECTS) drawEffectPreview(g, item);
        else {
            var selected = selectedTarget();
            panel(g, BANNER, themed(0xFFB49D75, Tone.LINE), item.section() == ShopSection.SCAN ? themed(0xFFD7DCC0, Tone.CARD) : themed(0xFFE8CBAD, Tone.CARD),
                item.section() == ShopSection.SCAN ? themed(0xFFA7B398, Tone.CARD) : themed(0xFFD3A982, Tone.CARD));
            if (selected == null) {
                shopArt(g, item, BANNER.x + (BANNER.w - 72) / 2, BANNER.y + 2, 72);
            } else {
                targetArt(g, selected, BANNER.x + (BANNER.w - 64) / 2, BANNER.y + 3, 64);
                float size = Math.min(1f, (RIGHT_W - 10f) / Math.max(1, font.width(selected.title())));
                int textWidth = Math.round(font.width(selected.title()) * size);
                scaled(g, selected.title(), RIGHT_X + (RIGHT_W - textWidth) / 2, 129, size, darkAccent());
            }
        }
        drawDetailTitle(g, item.title());
        offerDescription(g, item.description());
        String state = item.active() ? "Эффект включён" : item.owned() ? "Уже куплено" : money(item.price());
        if (confirmChaos) button(g, CANCEL, "Отменить", false, true, x, y);
        else if (!item.blocked().isEmpty()) wrapped(g, item.blocked(), RIGHT_X + 1, 226, RIGHT_W, 2, warningColor());
        else {
            if (!item.owned()) coin(g, RIGHT_X, 226);
            g.text(font, state, RIGHT_X + (item.owned() ? 1 : 14), 226, item.owned() ? darkAccent() : ink(), false);
        }
        String action = item.active() ? "Снять эффект" : item.owned() ? "Включить эффект"
            : !item.blocked().isEmpty() ? "Недоступно"
            : data.coins() < item.price() ? "Не хватает монет"
            : needsTarget() && selectedTarget() == null ? "Выбери цель"
            : item.section() == ShopSection.SCAN ? "Разведать за " + item.price()
            : confirmChaos ? "Подтвердить за " + item.price() : "Купить за " + item.price();
        button(g, SHOP_ACTION, action, true, canAct(item), x, y);
        if (item.section() == ShopSection.EFFECTS) {
            boolean custom = dev.minihub.questwire.EffectDef.customId(item.id());
            boolean trying = custom && item.id().equals(EffectClient.tryOnId);
            long left = Math.max(0, (EffectClient.tryOnEnd - System.currentTimeMillis() + 999) / 1000);
            if (custom) button(g, TRY_ON, trying ? "Примерка " + left + " с" : "Примерить", false, true, x, y);
            button(g, custom ? DRAW_OWN : DRAW_OWN_WIDE, "Нарисовать", false, ClientPlayNetworking.canSend(dev.minihub.questwire.EffectWire.Submit.TYPE), x, y);
        }
        if (item.section() == ShopSection.CHAOS) {
            String note = "При остатке 8:00 покупка закрыта · 5:00 эффекты сняты";
            float size = Math.min(.72f, (RIGHT_W - 2f) / font.width(note));
            scaled(g, note, RIGHT_X + Math.round((RIGHT_W - font.width(note) * size) / 2), 277, size, muted());
        }
    }

    private void drawEffectPreview(GuiGraphicsExtractor g, JournalState.Offer item) {
        var custom = EffectClient.def(item.id());
        if (custom != null) {
            EffectPreview.draw(g, custom, EffectClient.texture(custom.hash()), BANNER.x, BANNER.y, BANNER.w, BANNER.h, EffectPreview.now());
            return;
        }
        int rgb = switch (item.id()) {
            case "heart" -> 0xF47993;
            case "music" -> 0xA6CC83;
            case "snow" -> 0xA9DEF0;
            case "flame" -> 0x74D3CC;
            case "stars" -> 0xCA9BED;
            case "sakura" -> 0xFFA7C8;
            case "fireflies" -> 0xE5E98A;
            case "aurora" -> 0x53F0CF;
            default -> 0xF5C371;
        };
        panel(g, BANNER, themed(0xFFAD8E60, Tone.LINE), themed(0xFF403830, Tone.HEADER), themed(0xFF2C2724, Tone.HEADER));
        g.fill(BANNER.x + 14, BANNER.y + 66, BANNER.x + BANNER.w - 14, BANNER.y + 68, themed(0xFF5B4D3B, Tone.HEADER));
        g.fill(BANNER.x + 66, BANNER.y + 57, BANNER.x + 118, BANNER.y + 66, themed(0xFF77644E, Tone.HEADER));
        if (item.id().equals("pink_skulls")) {
            for (int i = 0; i < 7; i++) {
                int x = BANNER.x + 16 + i * 22;
                int y = BANNER.y + 12 + (i * 19) % 38;
                pinkSkull(g, x, y, i % 2 + 2);
            }
            return;
        }
        for (int i = 0; i < 18; i++) {
            int tint = "music".equals(item.id()) ? java.awt.Color.HSBtoRGB(i / 18f, .55f, .95f) & 0xFFFFFF : rgb;
            if ("aurora".equals(item.id()) && i % 2 != 0) tint = 0xB883FC;
            int cx = BANNER.x + 12 + (i * 47 + 13) % (BANNER.w - 24);
            int cy = BANNER.y + 8 + (i * 31 + 7) % 51;
            int radius = 1 + i % 3;
            g.fill(cx - radius, cy, cx + radius + 1, cy + 1, 0xFF000000 | tint);
            g.fill(cx, cy - radius, cx + 1, cy + radius + 1, 0xBF000000 | tint);
        }
        shopArt(g, item, BANNER.x + (BANNER.w - 69) / 2, BANNER.y + 4, 69);
    }

    private void drawDetailTitle(GuiGraphicsExtractor g, String title) {
        float size = Math.min(1.45f, (RIGHT_W - 1f) / Math.max(1, font.width(title)));
        scaled(g, title, RIGHT_X, 155, size, ink());
        g.fill(RIGHT_X, 175, RIGHT_X + RIGHT_W, 176, themed(0xFFC5AD82, Tone.LINE));
    }

    private void cardSurface(GuiGraphicsExtractor g, Rect tile, boolean selected, boolean completed, double x, double y) {
        if (night()) {
            // prototype list tile: raised card with a black outline, gold outline when selected, lighter on hover
            int fill = tile.contains(x, y) && !selected ? NightShell.HOVER : NightShell.RAISE;
            panel(g, tile, selected ? NightShell.GOLD : 0xFF000000, fill, fill);
            if (completed && !selected && tile.w >= 18) g.fill(tile.x + 2, tile.y + tile.h - 4, tile.x + tile.w - 2, tile.y + tile.h - 2, 0xFF4ADE80);
            return;
        }
        panel(g, tile, selected ? accent() : themed(0xFFC2AB7E, Tone.LINE), completed || selected ? themed(0xFFEAE5BD, Tone.SELECTED) : themed(0xFFFCEDCE, Tone.CARD),
            selected ? themed(0xFFDCDDAF, Tone.SELECTED) : completed ? themed(0xFFDFDDB5, Tone.SELECTED) : themed(0xFFEEDCB5, Tone.CARD));
        if (selected) g.fill(tile.x + 2, tile.y + 1, tile.x + tile.w - 2, tile.y + 3, themed(0xFF788C4E, Tone.ACTION));
        else if (tile.contains(x, y)) g.fill(tile.x + 2, tile.y + 1, tile.x + tile.w - 2, tile.y + 2, themed(0xFF998454, Tone.LINE));
    }

    private void button(GuiGraphicsExtractor g, Rect rect, String label, boolean primary, boolean enabled,
            double x, double y) {
        boolean hover = enabled && rect.contains(x, y);
        if (night()) {
            NightShell.button(g, font, rect.x, rect.y, rect.w, rect.h, label, primary ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, enabled, hover);
            if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
            return;
        }
        int top = primary && enabled ? (hover ? themed(0xFF708D42, Tone.ACTION) : themed(0xFF5C7535, Tone.ACTION)) : (hover ? themed(0xFFF7E9CA, Tone.CARD) : themed(0xFFE3D1AC, Tone.CARD));
        int bottom = primary && enabled ? themed(DARK_OLIVE, Tone.ACTION) : themed(0xFFCEB88D, Tone.CARD);
        boolean night = options.theme().night();
        panel(g, rect, primary && enabled ? night ? 0xFF000000 : accent() : themed(0xFFB49D76, Tone.LINE), top, bottom);
        g.text(font, label, rect.x + (rect.w - font.width(label)) / 2, rect.y + (rect.h - 8) / 2,
            primary && enabled ? onActionColor() : enabled ? ink() : warningColor(), false);
    }

    private static void panel(GuiGraphicsExtractor g, Rect rect, int border, int top, int bottom) {
        WindowArt.box(g, WindowArt.night(), rect.x, rect.y, rect.w, rect.h, border, top, bottom);
    }

    private void progressBar(GuiGraphicsExtractor g, int x, int y, int width, double fraction) {
        g.fill(x, y, x + width, y + 7, themed(0xFFD5BD91, Tone.LINE));
        int fill = (int) Math.round(Math.clamp(fraction, 0, 1) * width);
        if (fill > 0) g.fillGradient(x, y, x + fill, y + 7, themed(0xFF78934D, Tone.ACTION), themed(DARK_OLIVE, Tone.ACTION));
    }

    static void coin(GuiGraphicsExtractor g, int x, int y) {
        g.fill(x + 1, y + 1, x + 8, y + 8, 0xFF9F6C27);
        g.fill(x, y + 2, x + 9, y + 7, 0xFF9F6C27);
        g.fill(x + 2, y, x + 7, y + 8, 0xFFFFD676);
        g.fill(x + 1, y + 2, x + 8, y + 6, 0xFFFFD676);
        g.fill(x + 2, y + 2, x + 7, y + 6, 0xFFDF9B39);
        g.fill(x + 3, y + 2, x + 4, y + 6, 0xFFFFE59F);
    }

    private void check(GuiGraphicsExtractor g, int x, int y) { check(g, x, y, accent()); }

    private void check(GuiGraphicsExtractor g, int x, int y, int color) {
        g.fill(x, y + 2, x + 2, y + 4, color);
        g.fill(x + 2, y + 4, x + 4, y + 6, color);
        g.fill(x + 4, y + 2, x + 6, y + 5, color);
        g.fill(x + 6, y, x + 8, y + 3, color);
    }

    /** Width of the night on/off switch (prototype .sw) where the old themes draw a 13 x 13 checkbox. */
    private static final int SWITCH_W = 24;

    /**
     * Small on/off control: night = prototype .sw switch (mint when on, gold stays for selection), the old themes a
     * checkbox on the selected card surface.
     */
    private void checkBox(GuiGraphicsExtractor g, Rect box, boolean on, double x, double y) {
        if (night()) {
            boolean hover = box.contains(x, y);
            NightKit.toggle(g, box.x, box.y, box.w, box.h, on);
            if (hover) {
                g.fill(box.x + 2, box.y + 2, box.x + box.w - 2, box.y + box.h - 2, 0x26FFFFFF);
                g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
            }
            return;
        }
        cardSurface(g, box, on, false, x, y);
        if (on) check(g, box.x + 3, box.y + 3);
    }

    private void wrapped(GuiGraphicsExtractor g, String text, int x, int y, int width, int limit, int color) {
        var lines = font.split(Component.literal(text), width);
        for (int i = 0; i < Math.min(lines.size(), limit); i++) {
            g.text(font, lines.get(i), x, y + i * 11, color, false);
        }
    }

    private void offerDescription(GuiGraphicsExtractor g, String description) {
        int width = RIGHT_W - 3;
        var text = Component.literal(description);
        var lines = font.split(text, width);
        float scale = Math.min(1, 4f / Math.max(1, lines.size()));
        if (scale < 1) lines = font.split(text, (int) (width / scale));
        g.pose().pushMatrix();
        g.pose().translate(RIGHT_X + 1, 183).scale(scale);
        for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), 0, i * 11, ink(), false);
        g.pose().popMatrix();
    }

    /** Window title "Этап · Вкладка" (stage from Bingo when it is present); shrunk so it never runs under the title-bar buttons. */
    private void title(GuiGraphicsExtractor g, String tab) {
        if (night()) { // the chip shows the stage; the top bar is drawn with the rail in drawTabs
            nightTitle = tab;
            return;
        }
        String text = tab;
        var snap = unified() ? BingoBridge.snapshot() : null;
        if (snap != null) text = BingoTabs.stage(snap.phase()) + " · " + tab;
        WindowArt.title(g, font, options.theme(), text, 12, titleRight() - 8);
    }

    private void scaled(GuiGraphicsExtractor g, String text, int x, int y, float size, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(size);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private void centerText(GuiGraphicsExtractor g, String text, int center, int y, int color) {
        g.text(font, text, center - font.width(text) / 2, y, color, false);
    }

    private static void blitRegion(GuiGraphicsExtractor g, Identifier texture, int x, int y, int width, int height,
            float u0, float u1, float v0, float v1) {
        g.blit(texture, x, y, x + width, y + height, u0, u1, v0, v1);
    }

    private void questArt(GuiGraphicsExtractor g, JournalState.Card card, int x, int y, int size) {
        if (!packArt(g, catalog.questArt().get(card.id()), x, y, size)) questArt(g, card.id(), card.icon(), x, y, size);
    }

    static void questArt(GuiGraphicsExtractor g, String id, String icon, int x, int y, int size) {
        int index = ART_IDS.indexOf(id);
        if (index < 0) {
            if (!JournalArt.drawQuest(g, id, x, y, size)) {
                item(g, icon, x + size / 4, y + size / 4, size / 32f);
            } else if (size >= 32 && switch (id) {
                case "gourmet", "chicken_stack", "potato_stack", "black_sheep_boat", "global_67", "milk_sprint" -> true;
                default -> false;
            }) {
                int badge = size / 3;
                int left = x + size - badge;
                int top = y + size - badge;
                g.fill(left - 1, top - 1, left + badge, top + badge, 0xFF5E4933);
                g.fill(left, top, left + badge - 1, top + badge - 1, 0xFFFFE7AE);
                item(g, icon, left + 1, top + 1, (badge - 3) / 16f);
            }
            return;
        }
        float u = (index % 3) / 3f;
        float v = (index / 3) / 3f;
        blitRegion(g, ART, x, y, size, size, u + .001f, u + 1f / 3 - .001f, v + .001f, v + 1f / 3 - .001f);
    }

    private void targetArt(GuiGraphicsExtractor g, JournalState.Target target, int x, int y, int size) {
        if (target.offer().equals("teammate")) {
            var skin = DefaultPlayerSkin.getDefaultSkin();
            try {
                var id = UUID.fromString(target.id());
                var connection = minecraft.getConnection();
                var info = connection == null ? null : connection.getPlayerInfo(id);
                skin = info == null ? DefaultPlayerSkin.get(id) : info.getSkin();
            } catch (IllegalArgumentException invalidId) {
                // Retain the default face for a malformed target from the server.
            }
            PlayerFaceExtractor.extractRenderState(g, skin, x, y, size, 0xFFFFFFFF);
        } else if (!JournalArt.drawTarget(g, target, x, y, size)) {
            shopArt(g, target.offer(), "minecraft:compass", x, y, size);
        }
    }

    private void shopArt(GuiGraphicsExtractor g, JournalState.Offer offer, int x, int y, int size) {
        if (!packArt(g, offerDisplay(offer).texture(), x, y, size)) shopArt(g, offer.id(), offer.icon(), x, y, size);
    }

    private boolean packArt(GuiGraphicsExtractor g, String texture, int x, int y, int size) {
        if (texture == null || texture.isEmpty()) return false;
        var image = Identifier.tryParse(texture);
        if (image == null || !image.getPath().startsWith("textures/") || !image.getPath().endsWith(".png")
                || minecraft.getResourceManager().getResource(image).isEmpty()) return false;
        blitRegion(g, image, x, y, size, size, 0, 1, 0, 1);
        return true;
    }

    static void shopArt(GuiGraphicsExtractor g, String id, String icon, int x, int y, int size) {
        if (EffectPreview.icon(g, icon, x, y, size)) return;
        if (id.equals("pink_skulls")) {
            int pixel = Math.max(1, size / 7);
            pinkSkull(g, x + (size - pixel * 5) / 2, y + (size - pixel * 5) / 2, pixel);
            return;
        }
        int service = SERVICE_IDS.indexOf(id);
        if (service >= 0) {
            float u = (service % 2) / 2f;
            float v = (service / 2) / 2f;
            blitRegion(g, SERVICE_ART, x, y, size, size, u + .001f, u + .499f, v + .001f, v + .499f);
            return;
        }
        int index = CHAOS_IDS.indexOf(id);
        Identifier atlas = CHAOS_ART;
        if (index < 0) {
            index = SHOP_IDS.indexOf(id);
            atlas = SHOP_ART;
        }
        if (index < 0) {
            item(g, icon, x + size / 4, y + size / 4, size / 32f);
            return;
        }
        float u = (index % 3) / 3f;
        float v = (index / 3) / 2f;
        blitRegion(g, atlas, x, y, size, size, u + .001f, u + 1f / 3 - .001f, v + .001f, v + .5f - .001f);
    }

    private static void pinkSkull(GuiGraphicsExtractor g, int x, int y, int p) {
        int pink = 0xFFF367A1;
        g.fill(x + p, y, x + 4 * p, y + 2 * p, 0xFFFF8BB9);
        g.fill(x, y + p, x + p, y + 3 * p, pink);
        g.fill(x + 4 * p, y + p, x + 5 * p, y + 3 * p, pink);
        g.fill(x + 2 * p, y + p, x + 3 * p, y + 4 * p, pink);
        g.fill(x + p, y + 3 * p, x + 4 * p, y + 4 * p, pink);
        g.fill(x + p, y + 4 * p, x + 2 * p, y + 5 * p, pink);
        g.fill(x + 3 * p, y + 4 * p, x + 4 * p, y + 5 * p, pink);
    }

    private static void item(GuiGraphicsExtractor g, String id, int x, int y, float size) {
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(size);
        g.fakeItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id))), 0, 0);
        g.pose().popMatrix();
    }

    /** With a single category (the lobby shop is effects only) the category row is hidden and the cards move up. */
    private boolean oneCategory() { return sections().size() <= 1; }

    private int shopTop() { return oneCategory() ? 54 : SHOP_TOP; }

    private Rect shopTile(int index) {
        return new Rect(LEFT + index % SHOP_COLS * (TILE_W + GAP_X), shopTop() + index / SHOP_COLS * (TILE_H + GAP_Y),
            TILE_W, TILE_H);
    }

    private Rect tile(int index) {
        return new Rect(LEFT + index % COLUMNS * STEP_X, TOP + index / COLUMNS * STEP_Y, STEP_X - 6, STEP_Y - 7);
    }

    private Rect pagerPrev(int top) { return new Rect(LEFT, top, PAGER_W, PAGER_H); }
    private Rect pagerNext(int top) { return new Rect(LEFT + SHOP_WIDTH - PAGER_W, top, PAGER_W, PAGER_H); }

    private int shopRows() {
        return targetLayout() ? 1 : Math.max(1, (SHOP_BOTTOM - shopTop() + GAP_Y) / (TILE_H + GAP_Y));
    }

    private int offersPerPage() { return SHOP_COLS * shopRows(); }
    private boolean offerPaged() { return offers().size() > offersPerPage(); }

    private int offerPagerY() {
        return targetLayout() ? shopTop() + TILE_H + 3 : SHOP_BOTTOM + 4;
    }

    private int targetHeadingY() { return offerPagerY() + (offerPaged() ? PAGER_H + 4 : 0) + 1; }
    private int targetsTop() { return targetHeadingY() + 12; }
    private int targetPagerY() { return targetsTop() + TARGET_ROWS * TARGET_ROW_STEP + 1; }

    /** Wheel area of the offer tiles (with their pager row). */
    private Rect offerWheelArea() {
        int bottom = targetLayout() ? offerPagerY() + PAGER_H : SHOP_BOTTOM + 4 + PAGER_H;
        return new Rect(LEFT, shopTop(), SHOP_WIDTH, bottom - shopTop());
    }

    private Rect targetWheelArea() {
        return new Rect(LEFT, targetHeadingY(), SHOP_WIDTH, targetPagerY() + PAGER_H - targetHeadingY());
    }

    private static Rect sectionTab(int index, int count, boolean paginate) {
        int inset = paginate ? 20 : 0;
        int step = (STEP_X * COLUMNS - 2 * inset) / count;
        return new Rect(LEFT + inset + index * step, 51, step - 6, 24);
    }

    private CatalogDisplay.OfferView offerDisplay(JournalState.Offer item) {
        var display = catalog.offers().get(item.id());
        if (display != null) return display;
        boolean scan = item.section() == ShopSection.SCAN;
        return new CatalogDisplay.OfferView(item.section().name(), item.section().title, "", scan || "teammate".equals(item.id()),
            scan ? "Выбери цель поиска" : "Выбери тиммейта",
            scan ? "В этом измерении нет доступных целей" : "Нет тиммейтов в игре",
            item.section() == ShopSection.CHAOS || "reroll".equals(item.id()));
    }

    private StoreTab tab(JournalState.Offer item) {
        var display = offerDisplay(item);
        return new StoreTab(display.section(), display.sectionTitle());
    }

    private List<JournalState.Offer> offers() {
        return shopOffers().stream().filter(item -> tab(item).equals(section)).toList();
    }

    private List<StoreTab> sections() {
        return shopOffers().stream().map(this::tab).distinct().toList();
    }

    private static <T> List<T> pageOf(List<T> entries, int page, int size) {
        int from = Math.min(entries.size(), page * size);
        return entries.subList(from, Math.min(entries.size(), from + size));
    }

    private static int lastTabPage(List<StoreTab> entries) {
        return Math.max(0, (entries.size() - 1) / TABS_PER_PAGE);
    }

    private boolean helpTab() {
        return section != null && section.id().equals(ShopSection.HELP.name());
    }

    private int targetsPerPage() { return SHOP_COLS * TARGET_ROWS; }

    private Rect targetTile(int slot) {
        return new Rect(LEFT + slot % SHOP_COLS * (TILE_W + GAP_X), targetsTop() + slot / SHOP_COLS * TARGET_ROW_STEP,
            TILE_W, TARGET_ROW_H);
    }

    private int lastOfferPage(List<JournalState.Offer> entries) {
        return Math.max(0, (entries.size() - 1) / offersPerPage());
    }

    private boolean targetLayout() {
        return helpTab() || offers().stream().anyMatch(item -> offerDisplay(item).target());
    }

    private boolean needsTarget() {
        var item = selectedOffer();
        return item != null && offerDisplay(item).target();
    }

    private List<JournalState.Target> targets() {
        if (!needsTarget() || offer == null) return List.of();
        return data.targets().stream().filter(item -> item.offer().equals(offer)).toList();
    }

    private JournalState.Target selectedTarget() {
        return target == null ? null : targets().stream().filter(item -> item.id().equals(target)).findFirst().orElse(null);
    }

    private int lastTargetPage(List<JournalState.Target> choices) {
        return Math.max(0, (choices.size() - 1) / targetsPerPage());
    }

    private JournalState.Card selectedQuest() {
        for (var card : data.quests()) if (card.id().equals(quest)) return card;
        return null;
    }

    private JournalState.Offer selectedOffer() {
        for (var item : offers()) if (item.id().equals(offer)) return item;
        return null;
    }

    private List<String> entries() {
        if (shop) return offers().stream().map(JournalState.Offer::id).toList();
        return data.quests().stream().map(JournalState.Card::id).toList();
    }

    private int maxOffset() {
        return Math.max(0, (data.quests().size() + COLUMNS - 1) / COLUMNS - VISIBLE_ROWS);
    }

    private int visibleRows() {
        return VISIBLE_ROWS;
    }

    private void select(int index) {
        List<String> ids = entries();
        if (ids.isEmpty()) return;
        index = Math.clamp(index, 0, ids.size() - 1);
        if (shop) {
            selectOffer(ids.get(index));
            targetOfferPage = index / offersPerPage();
            return;
        } else quest = ids.get(index);
        int row = index / COLUMNS;
        firstRow = Math.clamp(firstRow, Math.max(0, row - visibleRows() + 1), row);
    }

    private void openTab(boolean selectedShop) {
        if (selectedShop ? data.offers().isEmpty() : !data.questsAvailable()) return;
        shopFromQuests = selectedShop && (!shop || shopFromQuests);
        if (shop != selectedShop) {
            shop = selectedShop;
            firstRow = 0;
            confirmChaos = false;
        }
    }

    private void selectOffer(String id) {
        if (java.util.Objects.equals(offer, id)) return;
        offer = id;
        confirmChaos = false;
        target = null;
        targetPage = 0;
    }

    private boolean canAct(JournalState.Offer item) {
        return item.blocked().isEmpty() && (item.owned() || data.coins() >= item.price())
            && (!needsTarget() || selectedTarget() != null);
    }

    private void act() {
        JournalState.Offer item = selectedOffer();
        long now = System.nanoTime();
        if (item == null || !canAct(item) || now - lastAction < 300_000_000L
                || !ClientPlayNetworking.canSend(JournalAction.TYPE)) return;
        if (offerDisplay(item).confirm() && !confirmChaos) {
            confirmChaos = true;
            lastAction = now;
            return;
        }
        JournalAction.Kind kind = item.active() ? JournalAction.Kind.UNEQUIP
            : item.owned() ? JournalAction.Kind.EQUIP : JournalAction.Kind.BUY;
        ClientPlayNetworking.send(new JournalAction(data.view(), kind, item.id(), target == null ? "" : target));
        confirmChaos = false;
        lastAction = now;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubleClick) {
        if (night() && nightFolder.click(localX(click.x()), localY(click.y()), click.button())) return true;
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            var page = journalPage();
            if (page != null) return journalCall(() -> page.click(nightHost, localX(click.x()), localY(click.y()), click.button()));
            // right / middle drag pans the zoomed mock on the Экран page
            if (!settingsOpen || update.modalOpen()) return false;
            var hook = openPage();
            return hook != null && hook.page().click(localX(click.x()), localY(click.y()), click.button());
        }
        double x = localX(click.x());
        double y = localY(click.y());
        var search = nightSearch();
        if (search != null && search.click(x, y)) return true;
        if (wallet().contains(x, y)) {
            ItogiScreen.openCoins(minecraft); // the coin box opens Статистика → Монеты
            return true;
        }
        if (settingsOpen && update.modalOpen()) {
            update.click(x, y);
            return true;
        }
        if (clickTabs(x, y)) return true;
        if (settingsOpen && unified() && !night() && clickSettingsNav(x, y)) return true;
        if (settingsOpen) {
            var hook = openPage();
            if (hook != null) {
                hook.page().click(x, y, click.button());
                return true;
            }
            if (markerSettingsOpen) return clickMarkerSettings(x, y);
            if (effectsListOpen) {
                if (!doubleClick) clickEffect(x, y);
                return true;
            }
            if (cosmeticSettingsOpen) return clickCosmeticSettings(click, doubleClick, x, y);
            if (night()) {
                for (var accent : JournalOptions.Accent.values()) if (accentBox(accent).contains(x, y)) {
                    options.setAccent(accent);
                    return true;
                }
                if (new Rect(213, 241, 130, 18).contains(x, y)) {
                    openingBindings = true;
                    minecraft.gui.setScreen(new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(this, minecraft.options));
                    return true;
                }
            }
            if (stepRect(ROW_HINT, false).contains(x, y)) options.adjustHintSize(-1);
            else if (stepRect(ROW_HINT, true).contains(x, y)) options.adjustHintSize(1);
            else if (stepRect(ROW_TABS, false).contains(x, y) || stepRect(ROW_TABS, true).contains(x, y)) options.setInvertedTabs(!options.invertedTabs());
            else if (clickTheme(x, y)) return true;
            else if (update.click(night() ? x - N_UPDATE_DX : x, y)) return true; // the night row is drawn shifted
            else if (stepRect(ROW_SIZE, false).contains(x, y)) adjustWindowSize(-5);
            else if (stepRect(ROW_SIZE, true).contains(x, y)) adjustWindowSize(5);
            return true;
        }
        var page = journalPage();
        if (page != null) {
            if (journalCall(() -> page.click(nightHost, x, y, click.button()))) return true;
            return super.mouseClicked(click, doubleClick);
        }
        var effectItem = shop ? selectedOffer() : null;
        if (effectItem != null && effectItem.section() == ShopSection.EFFECTS && !settingsOpen) {
            if (TRY_ON.contains(x, y) && dev.minihub.questwire.EffectDef.customId(effectItem.id())
                    && ClientPlayNetworking.canSend(dev.minihub.questwire.EffectWire.TryOn.TYPE)) {
                ClientPlayNetworking.send(new dev.minihub.questwire.EffectWire.TryOn(
                    effectItem.id().equals(EffectClient.tryOnId) ? "" : effectItem.id()));
                return true;
            }
            if ((dev.minihub.questwire.EffectDef.customId(effectItem.id()) ? DRAW_OWN : DRAW_OWN_WIDE).contains(x, y) && ClientPlayNetworking.canSend(dev.minihub.questwire.EffectWire.Submit.TYPE)) {
                minecraft.gui.setScreen(new EffectEditorScreen(this, EffectEditorScreen.Mode.PLAYER, null, null));
                return true;
            }
        }
        if (shop && SHOP_ACTION.contains(x, y)) {
            if (!doubleClick) act();
        } else if (shop && confirmChaos && CANCEL.contains(x, y)) {
            confirmChaos = false;
        } else if (shop && clickShop(x, y)) {
            return true;
        } else if (!shop && CARD_AREA.contains(x, y)) {
            int start = firstRow * COLUMNS;
            int size = entries().size();
            for (int slot = 0; slot < COLUMNS * visibleRows() && start + slot < size; slot++) {
                if (tile(slot).contains(x, y)) {
                    select(start + slot);
                    break;
                }
            }
        } else return super.mouseClicked(click, doubleClick);
        return true;
    }

    private boolean clickTheme(double x, double y) {
        for (var theme : MenuTheme.values()) {
            if (!themeBox(theme).contains(x, y)) continue;
            boolean wasNight = options.theme().night();
            options.setTheme(theme);
            if (wasNight != theme.night()) init(); // NIGHT frame has the rail and no pull-tab room
            return true;
        }
        return false;
    }

    private boolean clickEffect(double x, double y) {
        for (int i = 0; i < data.ownedEffects().size(); i++) {
            if (!effectRow(i).contains(x, y)) continue;
            var effect = data.ownedEffects().get(i);
            if (ClientPlayNetworking.canSend(JournalAction.TYPE)) {
                var action = effect.active() ? JournalAction.Kind.UNEQUIP : JournalAction.Kind.EQUIP;
                ClientPlayNetworking.send(new JournalAction(data.view(), action, effect.id(), ""));
            }
            return true;
        }
        return false;
    }

    private void closeSettings() {
        if (data.settingsView()) onClose();
        else settingsOpen = false;
    }

    private boolean clickShop(double x, double y) {
        var allTabs = sections();
        boolean paginateTabs = allTabs.size() > TABS_PER_PAGE;
        if (paginateTabs && (TAB_PREV.contains(x, y) || TAB_NEXT.contains(x, y))) {
            tabPage = Math.clamp(tabPage + (TAB_PREV.contains(x, y) ? -1 : 1), 0, lastTabPage(allTabs));
            return true;
        }
        var tabs = pageOf(allTabs, tabPage, TABS_PER_PAGE);
        for (int i = 0; i < tabs.size() && !oneCategory(); i++) {
            var tab = tabs.get(i);
            if (sectionTab(i, paginateTabs ? TABS_PER_PAGE : tabs.size(), paginateTabs).contains(x, y)) {
                if (!tab.equals(section)) {
                    section = tab;
                    var choices = offers();
                    selectOffer(choices.isEmpty() ? null : choices.getFirst().id());
                    firstRow = targetOfferPage = 0;
                }
                return true;
            }
        }
        var items = offers();
        if (offerPaged()) {
            boolean previous = pagerPrev(offerPagerY()).contains(x, y);
            if (previous || pagerNext(offerPagerY()).contains(x, y)) {
                turnOfferPage(previous ? -1 : 1);
                return true;
            }
        }
        var page = pageOf(items, targetOfferPage, offersPerPage());
        for (int i = 0; i < page.size(); i++) {
            if (shopTile(i).contains(x, y)) {
                selectOffer(page.get(i).id());
                return true;
            }
        }
        if (targetLayout() && needsTarget()) {
            var choices = targets();
            boolean previous = pagerPrev(targetPagerY()).contains(x, y);
            if (previous || pagerNext(targetPagerY()).contains(x, y)) turnTargetPage(previous ? -1 : 1);
            else {
                var visible = pageOf(choices, targetPage, targetsPerPage());
                for (int i = 0; i < visible.size(); i++) {
                    if (targetTile(i).contains(x, y)) {
                        target = visible.get(i).id();
                        break;
                    }
                }
            }
            return true;
        }
        return false;
    }

    private void turnOfferPage(int direction) {
        targetOfferPage = Math.clamp(targetOfferPage + direction, 0, lastOfferPage(offers()));
    }

    private void turnTargetPage(int direction) {
        targetPage = Math.clamp(targetPage + direction, 0, lastTargetPage(targets()));
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (nightFolder.open()) return true;
        if (cosmeticSettingsOpen && COSMETIC_LIST.contains(localX(x), localY(y)) && vertical != 0) {
            turnCosmeticPage(vertical > 0 ? -1 : 1);
            return true;
        }
        var hook = openPage();
        if (settingsOpen && hook != null) return hook.page().scroll(localX(x), localY(y), vertical);
        if (settingsOpen) return false;
        var page = journalPage();
        if (page != null) return vertical != 0 && journalCall(() -> page.scroll(nightHost, localX(x), localY(y), vertical));
        if (shop) {
            if (vertical == 0) return false;
            int direction = vertical > 0 ? -1 : 1;
            double lx = localX(x), ly = localY(y);
            if (targetLayout() && needsTarget() && targetWheelArea().contains(lx, ly)) turnTargetPage(direction);
            else if (offerWheelArea().contains(lx, ly)) turnOfferPage(direction);
            else return false;
            return true;
        }
        if (!CARD_AREA.contains(localX(x), localY(y)) || vertical == 0) return false;
        if (maxOffset() == 0) return false;
        firstRow = Math.clamp(firstRow - (vertical > 0 ? 1 : -1), 0, maxOffset());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (night() && nightFolder.key(event)) return true;
        if (settingsOpen) {
            if (event.key() == InputConstants.KEY_ESCAPE && update.modalOpen()) {
                update.closeModal();
                return true;
            }
            if (event.key() == InputConstants.KEY_ESCAPE && night()) {
                exitSettings();
                return true;
            }
            if (event.key() == InputConstants.KEY_ESCAPE) {
                if (pageId != null) closePage();
                else if (markerSettingsOpen) markerSettingsOpen = false;
                else if (cosmeticSettingsOpen) closeCosmeticSettings();
                else if (effectsListOpen) effectsListOpen = false;
                else closeSettings();
                return true;
            }
            var hook = openPage();
            if (hook != null && hook.page().key(event)) return true;
            if (night() && unified() && nightDigit(event)) return true;
            return super.keyPressed(event);
        }
        var search = nightSearch();
        if (search != null && search.key(event)) return true;
        if (night() && unified()) {
            if (QuestHud.matchesOpenKey(event)) {
                onClose();
                return true;
            }
            if (event.key() == InputConstants.KEY_R) {
                nightHost.open(NightSections.GUIDE);
                return true;
            }
            if (nightDigit(event)) return true;
        }
        var page = journalPage();
        if (page != null) {
            if (journalCall(() -> page.key(nightHost, event))) return true;
            if (event.key() == InputConstants.KEY_ESCAPE && canReturnFromShop()) {
                shopBack();
                return true;
            }
            if (event.key() == InputConstants.KEY_TAB) {
                openTab(!shop);
                return true;
            }
            return super.keyPressed(event);
        }
        if (shop) {
            int key = event.key();
            boolean targets = targetLayout() && needsTarget() && !targets().isEmpty();
            if (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_PAGEDOWN) {
                int direction = key == InputConstants.KEY_PAGEUP ? -1 : 1;
                if (targets) turnTargetPage(direction); else turnOfferPage(direction);
                return true;
            }
            if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
                turnOfferPage(key == InputConstants.KEY_LEFT ? -1 : 1);
                return true;
            }
            if (targets && (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN)) {
                var choices = targets();
                int index = choices.indexOf(selectedTarget());
                int direction = key == InputConstants.KEY_UP ? -1 : 1;
                int size = targetsPerPage();
                int next = Math.clamp(index < 0 ? targetPage * size : index + direction, 0, choices.size() - 1);
                target = choices.get(next).id();
                targetPage = next / size;
                return true;
            }
        }
        int offset = switch (event.key()) {
            case InputConstants.KEY_LEFT -> -1;
            case InputConstants.KEY_RIGHT -> 1;
            case InputConstants.KEY_UP -> -(shop ? SHOP_COLS : COLUMNS);
            case InputConstants.KEY_DOWN -> shop ? SHOP_COLS : COLUMNS;
            default -> 0;
        };
        if (offset != 0) {
            select(entries().indexOf(shop ? offer : quest) + offset);
            return true;
        }
        if (event.key() == InputConstants.KEY_TAB) {
            openTab(!shop);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (nightFolder.open()) return true;
        var page = journalPage();
        if (page != null && page.search() != null && page.search().chars(event)) return true;
        if (page != null && journalCall(() -> page.chars(nightHost, event))) return true;
        return super.charTyped(event);
    }

    private double localX(double x) { return (x - originX) / scale; }
    private double localY(double y) { return (y - originY) / scale; }

    private int footerTextWidth() {
        return W - 2 * LEFT;
    }

    private static String money(int number) {
        int ones = number % 10;
        int lastTwo = number % 100;
        String units = lastTwo >= 11 && lastTwo <= 14 ? "монет" : ones == 1 ? "монета"
            : ones >= 2 && ones <= 4 ? "монеты" : "монет";
        return number + " " + units;
    }

    private static String shortName(JournalState.Card card) {
        return switch (card.id()) {
            case "pig_ride" -> "Свинья";
            case "waterfall" -> "Водопад";
            case "slime_bounce" -> "Прыжок на слизь";
            case "biome_cart" -> "Граница биомов";
            case "strider_lava" -> "По лаве";
            case "hay_landing" -> "Стог сена";
            case "pick_break" -> "Алмазная кирка";
            default -> card.title();
        };
    }

    private record Rect(int x, int y, int w, int h) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h;
        }
    }

    // ---- night theme: the prototype's rail and the Задания / Магазин pages (NightSections) ----

    private void journalFail(String id, RuntimeException e) {
        if (brokenPages.add(id)) NIGHT_LOG.warn("Night page {} failed, the old page is used instead: {}", id, String.valueOf(e));
    }

    private boolean journalCall(java.util.function.BooleanSupplier call) {
        try {
            return call.getAsBoolean();
        } catch (RuntimeException e) {
            journalFail(shop ? NightSections.SHOP : NightSections.QUESTS, e);
            return false;
        }
    }

    /** Night page of the journal body (Задания or Магазин), null = the old drawQuests / drawShop page. */
    private NightSections.Page journalPage() {
        if (!night() || settingsOpen || data == null) return null;
        String id = shop ? NightSections.SHOP : NightSections.QUESTS;
        if (brokenPages.contains(id)) return null;
        var page = NightSections.page(id);
        if (page == null) return null;
        try {
            return page.available(nightHost) ? page : null;
        } catch (RuntimeException e) {
            journalFail(id, e);
            return null;
        }
    }

    private void extractNightPage(GuiGraphicsExtractor g, NightSections.Page page, double x, double y, float tick) {
        String id = shop ? NightSections.SHOP : NightSections.QUESTS;
        String key = id + "|" + data.round();
        if (!key.equals(pageKey)) { // opened, quests <-> shop, or a new round
            pageKey = key;
            try {
                page.reset(nightHost);
            } catch (RuntimeException e) {
                journalFail(id, e);
            }
        }
        pendingTooltip = null;
        pendingLines = null;
        String title = page.title();
        title(g, title == null || title.isEmpty() ? BingoTabs.nightLabel(id) : title);
        try {
            page.extract(g, nightHost, (int) Math.floor(x), (int) Math.floor(y), tick);
            pageHint = page.hint(nightHost);
        } catch (RuntimeException e) {
            journalFail(id, e);
        }
    }

    /** Keys 1-9 of the night journal with Bingo: the Nth top rail item, like the Bingo window. */
    private boolean nightDigit(KeyEvent event) {
        int key = event.key();
        if (key < InputConstants.KEY_1 || key > InputConstants.KEY_9) return false;
        var top = tabs().stream().filter(e -> !e.tab().right()).toList();
        int index = key - InputConstants.KEY_1;
        if (index >= top.size()) return false;
        var entry = top.get(index);
        if (NightFolder.isFolder(entry.tab().id()) && openNightFolder(entry.tab().id(), tabs())) return true;
        if (nightRunnable(entry)) entry.action().run();
        return true;
    }

    private boolean safeAvailable(NightSections.Page page, String id) {
        if (page == null || brokenPages.contains(id)) return false;
        try {
            return page.available(nightHost);
        } catch (RuntimeException e) {
            journalFail(id, e);
            return false;
        }
    }

    /** Night rail of the unified journal: the same sections as the Bingo window (NightSections). */
    private List<Entry> nightTabs() {
        var stage = NightSections.stage();
        var list = new java.util.ArrayList<Entry>();
        for (String id : NightSections.rail(stage, false)) nightTab(list, id, stage, false);
        for (String id : NightSections.bottom(nightHost.host())) {
            if (!id.equals(NightSections.SETTINGS)) {
                nightTab(list, id, stage, true);
                continue;
            }
            list.add(new Entry(new PullTabs.Tab(NightSections.SETTINGS, "settings", "Настройки", true), settingsOpen, this::openSettings));
        }
        return list;
    }

    private void nightTab(List<Entry> list, String id, NightSections.Stage stage, boolean bottom) {
        var page = brokenPages.contains(id) ? null : NightSections.page(id);
        String icon = page != null && page.icon() != null && !page.icon().isEmpty() ? page.icon() : BingoTabs.nightIcon(id);
        String label = page != null && page.title() != null && !page.title().isEmpty() ? page.title() : BingoTabs.nightLabel(id);
        var tab = new PullTabs.Tab(id, icon, label, bottom);
        switch (id) {
            case NightSections.QUESTS -> {
                if (data.questsAvailable() || QuestHud.hasEntry(minecraft, "journal")) list.add(new Entry(tab, !shop && !settingsOpen,
                    () -> nightHost.open(NightSections.QUESTS)));
            }
            case NightSections.SHOP -> {
                if (!shopOffers().isEmpty() || QuestHud.hasEntry(minecraft, "shop")) list.add(new Entry(tab,
                    shop && !settingsOpen && stage != NightSections.Stage.LOBBY, () -> nightHost.open(NightSections.SHOP)));
            }
            case NightSections.COLLECTION -> {
                // the lobby shop sells the effects: it lights Персонализация; without the persona page the entry opens it
                Runnable action = safeAvailable(page, id) ? () -> ItogiScreen.openBingo(minecraft, "", id)
                    : !shopOffers().isEmpty() ? () -> nightHost.open(NightSections.SHOP)
                    : QuestHud.hasEntry(minecraft, "shop") ? () -> QuestHud.openEntry(minecraft, "shop") : null;
                if (action != null) list.add(new Entry(tab, stage == NightSections.Stage.LOBBY && shop && !settingsOpen, action));
            }
            case NightSections.HOST -> {
                if (safeAvailable(page, id)) list.add(new Entry(tab, false, () -> ItogiScreen.openBingo(minecraft, "", id)));
                else if (AdminPanel.available(minecraft)) list.add(new Entry(tab, false, () -> AdminPanel.open(minecraft)));
            }
            default -> {
                if (page != null || BingoTabs.nightLegacy(id, false) != null) {
                    list.add(new Entry(tab, false, () -> ItogiScreen.openBingo(minecraft, "", id)));
                }
            }
        }
    }

    private final class JournalNight implements NightSections.Host, NightSections.JournalHost {
        @Override public net.minecraft.client.Minecraft minecraft() { return minecraft != null ? minecraft : net.minecraft.client.Minecraft.getInstance(); }
        @Override public net.minecraft.client.gui.Font font() { return font; }
        @Override public ItogiView view() { return null; }
        @Override public NightSections.JournalHost journal() { return this; }
        @Override public NightSections.Stage stage() { return NightSections.stage(); }

        @Override
        public boolean host() {
            return EngineClient.canStart() || minecraft != null && AdminPanel.available(minecraft);
        }

        @Override
        public void open(String sectionId) {
            if (sectionId == null) return;
            switch (sectionId) {
                case NightSections.SETTINGS -> openSettings();
                case NightSections.QUESTS -> {
                    if (data.questsAvailable()) {
                        leaveSettings();
                        openTab(false);
                    } else QuestHud.openEntry(minecraft, "journal");
                }
                case NightSections.SHOP -> {
                    if (!shopOffers().isEmpty()) {
                        leaveSettings();
                        openTab(true);
                    } else QuestHud.openEntry(minecraft, "shop");
                }
                default -> {
                    if (unified()) {
                        ItogiScreen.openBingo(minecraft, "", sectionId);
                        return;
                    }
                    // no Bingo window: the old results tab of the section, when it has one
                    String legacy = BingoTabs.nightLegacy(sectionId, false);
                    if (legacy == null) return;
                    switch (legacy) {
                        case "history", "stats", "map", "nominations", "race" -> ItogiScreen.open(minecraft, "", legacy);
                        case "admin" -> { if (AdminPanel.available(minecraft)) AdminPanel.open(minecraft); }
                        default -> { }
                    }
                }
            }
        }

        @Override public void openLegacy(String panelId) { }
        @Override public ItogiPanel legacy(String panelId) { return null; }

        @Override
        public void toast(String text) {
            notice = text == null ? "" : text;
            noticeUntil = System.nanoTime() + 3_000_000_000L;
        }

        @Override
        public void head(GuiGraphicsExtractor g, UUID player, int x, int y, int size) {
            if (player == null || minecraft == null) {
                g.fill(x, y, x + size, y + size, 0xFF808080);
                return;
            }
            var skin = DefaultPlayerSkin.get(player);
            var connection = minecraft.getConnection();
            var info = connection == null ? null : connection.getPlayerInfo(player);
            if (info != null) skin = info.getSkin();
            PlayerFaceExtractor.extractRenderState(g, skin, x, y, size, 0xFFFFFFFF);
        }

        @Override public void tooltip(String text) { pendingTooltip = text; }

        @Override
        public void tooltip(List<Component> lines, int x, int y) {
            pendingLines = lines;
            pendingLineX = x;
            pendingLineY = y;
        }

        // ---- JournalHost ----

        @Override public JournalState data() { return data; }
        @Override public List<JournalState.Offer> offers() { return shopOffers(); }
        @Override public CatalogDisplay catalog() { return catalog; }
        @Override public Screen screen() { return JournalScreen.this; }

        @Override
        public void send(JournalAction.Kind kind, String offerId, String targetId) {
            long now = System.nanoTime();
            if (kind == null || now - lastAction < 300_000_000L || !ClientPlayNetworking.canSend(JournalAction.TYPE)) return;
            ClientPlayNetworking.send(new JournalAction(data.view(), kind, offerId == null ? "" : offerId, targetId == null ? "" : targetId));
            lastAction = now;
        }

        @Override
        public void openShop(boolean selectedShop) {
            leaveSettings();
            openTab(selectedShop);
            pageKey = null; // reset the page even when the tab did not change
        }
    }
}
