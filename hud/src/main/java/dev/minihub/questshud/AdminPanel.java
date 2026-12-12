package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.MenuTheme.Tone;
import dev.minihub.questwire.AdminWire;
import dev.minihub.questwire.JournalState;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Operator panel. Every section edits a local draft; nothing reaches the server until «Сохранить» (Ctrl+S).
 * The pieces are {@link AdminDraft} (the editable copy and the save plan) and {@link AdminUi} (controls).
 */
final class AdminPanel extends Screen {
    private static final int WIDTH = 568;
    private static final int FRAME_HEIGHT = 342;
    /** The frame art has a dark band for old top tabs (rows 35..62); it is cut out now that tabs hang below. */
    private static final int CUT_FROM = 35;
    private static final int CUT_TO = 62;
    private static final int HEIGHT = FRAME_HEIGHT - (CUT_TO - CUT_FROM);
    private static final int CONTENT_OFFSET = 18 - (CUT_TO - CUT_FROM);
    private static final String[] TABS = {"Основное", "Квесты", "Цены", "Ивенты", "Награды Бинго"};
    private static final String[] TAB_ICONS = {"general", "tasks", "prices", "events", "rewards"};
    private static final String[] TAB_FALLBACKS = {"settings", "tasks", "shop", "chaos", "nominations"};
    private static final String POOL_TAB = "POOL";
    private final EffectsAdminSection effects = new EffectsAdminSection(this, () -> this.draft, () -> this.saved, this::change);
    private static final String POOL_NAME = "Клетки Бинго";
    private static final String[] MODE_LABELS = {"Общая гонка", "По командам", "Личные карточки"};
    private static final int[] MODE_VALUES = {0, 3, 1};
    private static final String[] MODE_HINTS = {
        "Все играют по одной общей карточке квестов.", "У каждой команды своя карточка.", "У каждого игрока своя карточка."};
    private static final String[] STEPS = {"1 Когда", "2 Эффекты", "3 Срок", "4 Проверка"};
    private static final int UNDO_LIMIT = 100;
    private static final Identifier FRAME = Identifier.fromNamespaceAndPath(
        "minihub_quests_hud", "textures/journal/operator-frame.png");
    private static final Identifier THEMED_FRAMES = Identifier.fromNamespaceAndPath(
        "minihub_quests_hud", "textures/journal/operator-frame-themes.png");
    private static final Identifier ICE = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/ice.png");
    private static final AdminWire.Effect[] EFFECTS = Arrays.stream(AdminWire.Effect.values())
        .filter(effect -> !effect.cosmetic()).toArray(AdminWire.Effect[]::new);
    private static final int[] SEGMENT_LIGHT = {0xFF6BBF59, 0xFF4AA3DF, 0xFFE0A030, 0xFFC26ADF, 0xFFDF6A6A, 0xFF5AD1C6};
    private static final int[] SEGMENT_NIGHT = {0xFF4ADE80, 0xFF4CC2FF, 0xFFFFC93C, 0xFFFF5D73, 0xFFB883FC, 0xFF5AD1C6};
    private static final Tone[] SEGMENT_TONES = {Tone.ACTION, Tone.EMPHASIS, Tone.WARNING, Tone.MUTED, Tone.TITLE, Tone.LINE};

    private final JournalOptions options;
    private final BingoAdminObjectives pool;
    private final AdminUi ui = new AdminUi();
    private AdminWire.State state;
    private AdminWire.RulesState rules;
    private AdminDraft saved;
    private AdminDraft draft;
    private final ArrayDeque<String> undo = new ArrayDeque<>();
    private record RequestedTab(Object connection, AdminWire.Kind kind, boolean effects, long expires) {}
    private static RequestedTab requestedTab;
    private AdminWire.Kind kind = AdminWire.Kind.GENERAL;
    private float scale;
    private float left;
    private float top;
    private boolean saving;
    private boolean awaiting;
    private long sentAt;
    private int lastPlan;
    private final ArrayDeque<String> redo = new ArrayDeque<>();
    private boolean armed;
    private long changedAt;
    private static final long AUTOSAVE_NANOS = 800_000_000L;
    private static long reopenBlockedUntil;
    private String notice = "";
    private boolean noticeBad;
    private String modal = "";
    private String nameValue = "";
    private String nameTarget = "";

    // quests
    private String qSel = "";
    private int qScroll;
    private int qFilter;
    private String qSearch = "";
    // prices
    private String pSel = "";
    private int pScroll;
    private int pGroup;
    private String pSearch = "";
    // events
    private String tSel = "";
    private String eSel = "";
    private int eStep;
    private int eScroll;
    private int fxSel;
    private int fxScroll;
    private boolean picker;
    private String pickSearch = "";
    private int pickScroll;
    private boolean testing;

    private AdminPanel(AdminWire.State state, AdminWire.RulesState rules, JournalOptions options) {
        super(Component.literal("Панель оператора MiniHub"));
        this.state = state;
        this.rules = rules;
        this.options = options;
        this.pool = new BingoAdminObjectives(options);
        this.saved = AdminDraft.from(state, rules);
        this.draft = saved.copy();
        this.tSel = saved.activeTemplate;
    }

    static void register(JournalOptions options) {
        AdminWire.register();
        ClientPlayNetworking.registerGlobalReceiver(AdminWire.State.TYPE,
            (state, context) -> receive(context.client(), state, null, options));
        ClientPlayNetworking.registerGlobalReceiver(AdminWire.RulesState.TYPE,
            (rules, context) -> receive(context.client(), rules.state(), rules, options));
        ClientPlayNetworking.registerGlobalReceiver(AdminWire.PoolPage.TYPE, (page, context) -> {
            if (context.client().gui.screen() instanceof AdminPanel panel) panel.pool.accept(page);
        });
    }

    private static void receive(Minecraft client, AdminWire.State state, AdminWire.RulesState rules, JournalOptions options) {
        if (client.gui.screen() instanceof AdminPanel panel) {
            if (rules != null) panel.rules = rules;
            panel.accept(state);
        } else if (state.message().isEmpty() && available(client) && System.nanoTime() > reopenBlockedUntil) {
            var panel = new AdminPanel(state, rules, options);
            var request = requestedTab;
            requestedTab = null;
            if (options.theme().night() && request != null
                    && request.connection() == client.getConnection() && System.nanoTime() < request.expires()) {
                panel.kind = request.kind();
                if (request.effects()) panel.effects.show();
            }
            client.gui.setScreen(panel);
        }
    }

    static boolean available(Minecraft client) {
        var connection = client.getConnection();
        if (connection == null || !ClientPlayNetworking.canSend(AdminWire.Edit.TYPE)) return false;
        var root = connection.getCommands().getRoot().getChild("minihubquests");
        return root != null && root.getChild("admin") != null;
    }

    static void open(Minecraft client) {
        open(client, AdminWire.Kind.GENERAL);
    }

    static void open(Minecraft client, AdminWire.Kind kind) {
        request(client, kind, false);
    }

    static void openEffects(Minecraft client) {
        request(client, AdminWire.Kind.GENERAL, true);
    }

    private static void request(Minecraft client, AdminWire.Kind kind, boolean effects) {
        if (!available(client)) return;
        requestedTab = new RequestedTab(client.getConnection(), kind, effects, System.nanoTime() + 5_000_000_000L);
        client.getConnection().sendCommand("minihubquests admin");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        super.removed();
    }

    @Override
    protected void init() {
        minecraft.textInputManager().startTextInput(this); // 26.3: no chars reach the screen without it
        var frame = WindowFrame.shell(width, height); // one shared frame for journal, results and admin (night: the rail shell)
        WindowFrame.log("admin", width, height, frame);
        scale = (float) frame.scale();
        left = (float) frame.x();
        top = (float) frame.y();
    }

    // ---------------------------------------------------------------- state from the server

    private void accept(AdminWire.State update) {
        var before = saved;
        boolean remote = AdminWire.PANEL_UPDATED.equals(update.message());
        state = update;
        saved = AdminDraft.from(update, rules);
        if (saving && !remote) {
            awaiting = false;
            draft.reconcile(saved, this::renamed);
            var steps = draft.plan(saved);
            if (steps.isEmpty()) {
                saving = false;
                draft = saved.copy();
                notice = "Сохранено";
                noticeBad = false;
            } else if (saved.same(before)) {
                saving = false;
                notice = update.message().isEmpty() ? "Сервер не принял изменение" : update.message();
                noticeBad = true;
            } else sendNext();
        } else {
            if (draft.same(before)) draft = saved.copy();
            if (!update.message().isEmpty() && !remote) {
                notice = update.message();
                noticeBad = false;
            } else if (remote) {
                notice = "Другой оператор изменил настройки";
                noticeBad = false;
            }
            awaiting = false;
        }
        if (draft.template(tSel) == null) tSel = draft.activeTemplate;
    }

    private void renamed(String oldId, String newId) {
        if (tSel.equals(oldId)) tSel = newId;
        if (eSel.equals(oldId)) eSel = newId;
    }

    private void saveAll() {
        if (saving || draft.same(saved)) return;
        String bad = draft.problem();
        if (bad != null) {
            notice = bad;
            noticeBad = true;
            return;
        }
        if (!available(minecraft)) {
            notice = "Настройки недоступны";
            noticeBad = true;
            return;
        }
        effects.flush(draft);
        if (draft.plan(saved).isEmpty()) {
            notice = "Сохранено";
            noticeBad = false;
            return;
        }
        saving = true;
        sendNext();
    }

    private void sendNext() {
        var steps = draft.plan(saved);
        if (steps.isEmpty()) return;
        lastPlan = steps.size();
        awaiting = true;
        sentAt = System.nanoTime();
        notice = "Сохраняется: " + steps.getFirst().what() + "…";
        noticeBad = false;
        ClientPlayNetworking.send(steps.getFirst().make().apply(state));
    }

    // ---------------------------------------------------------------- draft helpers

    /** Remember the draft for «Откатить последнее», then run the change. */
    private void change(Runnable edit) {
        String before = draft.json();
        if (undo.isEmpty() || !undo.peek().equals(before)) undo.push(before);
        while (undo.size() > UNDO_LIMIT) undo.removeLast();
        redo.clear();
        edit.run();
        notice = "";
        arm();
    }

    private void arm() {
        armed = true;
        changedAt = System.nanoTime();
    }

    private void undoLast() {
        if (undo.isEmpty()) return;
        redo.push(draft.json());
        draft = new com.google.gson.Gson().fromJson(undo.pop(), AdminDraft.class);
        notice = "";
        arm();
    }

    private void redoLast() {
        if (redo.isEmpty()) return;
        undo.push(draft.json());
        draft = new com.google.gson.Gson().fromJson(redo.pop(), AdminDraft.class);
        notice = "";
        arm();
    }

    private AdminWire.Row general(String id) {
        return state.rows().stream().filter(row -> row.kind() == AdminWire.Kind.GENERAL && row.id().equals(id)).findFirst().orElse(null);
    }

    private static <T> T first(List<T> list, java.util.function.Predicate<T> test) {
        return list.stream().filter(test).findFirst().orElse(null);
    }

    // ---------------------------------------------------------------- frame

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        WindowArt.backdrop(g, options.theme(), width, height, 0x59170F0A, 0x80100D09);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        double x = (mouseX - left) / scale;
        double y = (mouseY - top) / scale;
        g.pose().pushMatrix();
        g.pose().translate(left, top).scale(scale);
        MenuTheme theme = options.theme();
        if (theme.night()) {
            // the journal's shell: rail with a back row and the sections, top bar with chip + title + close, footer
            ui.begin(g, font, theme, x, y - CONTENT_OFFSET);
            NightShell.window(g, font, WIDTH, WindowFrame.H);
            NightShell.header(g, font, WIDTH, CHIP, sectionName(), false, NightShell.closeBox(WIDTH).x() - 8, (int) x, (int) y);
            NightShell.rail(g, font, WindowFrame.H, railItems(), activeSection(), (int) x, (int) y);
            nightFooter(g);
            ui.dimX0 = -NightShell.RAIL;
            ui.dimY0 = -CONTENT_OFFSET;
            ui.dimX1 = WIDTH;
            ui.dimY1 = WindowFrame.H + NightShell.FOOT - CONTENT_OFFSET;
        } else {
            g.fill(5, 7, WIDTH + 3, HEIGHT + 4, 0xA5150C07);
            if (theme == MenuTheme.LIGHT) {
                frameSlices(g, FRAME, 0, 1);
            } else {
                float v = theme.frameRow() / 4f;
                frameSlices(g, THEMED_FRAMES, v, .25f);
            }
            String title = "Админка · " + sectionName();
            int titleLeft = (WIDTH - Math.round(font.width(title) * 1.8f)) / 2;
            ui.begin(g, font, theme, x, y - CONTENT_OFFSET);
            ui.text(title, titleLeft + 1, 10, 1.8f, 0xFF301C11);
            ui.text(title, titleLeft, 9, 1.8f, ui.title());
            PullTabs.draw(g, font, theme, 0, 0, WIDTH, HEIGHT, sectionTabs(), activeSection(), (int) x, (int) y);
            PullTabs.drawTop(g, theme, 0, 0, WIDTH, "close", (int) x, (int) y);
        }
        g.pose().translate(0, CONTENT_OFFSET);
        y -= CONTENT_OFFSET;
        if (!saving) awaiting = false;
        if (effects.open()) {
            effects.draw(ui);
            drawBar();
            if (!modal.isEmpty()) drawModal();
            effects.drawModal(ui);
        } else if (pool.open()) {
            pool.draw(g, font, x, y);
            if (!theme.night()) { // night: the message sits in the footer
                g.fill(12, 291, 555, 292, ui.line());
                if (!pool.message().isEmpty()) ui.paragraph(pool.message(), 13, 297, 330, 2, ui.muted());
            }
        } else {
            switch (kind) {
                case GENERAL -> drawGeneral();
                case QUEST -> drawQuests();
                case PRODUCT -> drawPrices();
                case EVENT -> drawEvents();
                case PODIUM -> drawRewards();
            }
            drawBar();
            if (picker) drawPicker();
            if (!modal.isEmpty()) drawModal();
        }
        g.pose().popMatrix();
    }

    private static void frameSlices(GuiGraphicsExtractor g, Identifier texture, float v, float span) {
        g.blit(texture, 0, 0, WIDTH, CUT_FROM, 0, 1, v, v + span * CUT_FROM / FRAME_HEIGHT);
        g.blit(texture, 0, CUT_FROM, WIDTH, HEIGHT, 0, 1, v + span * CUT_TO / FRAME_HEIGHT, v + span);
    }

    private List<PullTabs.Tab> sectionTabs() {
        var list = new ArrayList<PullTabs.Tab>();
        for (var tab : AdminWire.Kind.values()) {
            list.add(new PullTabs.Tab(tab.name(), PullTabs.hasIcon(TAB_ICONS[tab.ordinal()]) ? TAB_ICONS[tab.ordinal()] : TAB_FALLBACKS[tab.ordinal()], TABS[tab.ordinal()], false));
        }
        if (BingoAdminObjectives.available()) list.add(new PullTabs.Tab(POOL_TAB, PullTabs.hasIcon("cells") ? "cells" : "bingo", POOL_NAME, false));
        list.add(EffectsAdminSection.tab());
        return list;
    }

    private static final NightShell.Chip CHIP = new NightShell.Chip("АДМИНКА", NightShell.GOLD);
    private static final String BACK = NightShell.BACK;

    private String activeSection() {
        return effects.open() ? EffectsAdminSection.TAB_ID : pool.open() ? POOL_TAB : kind.name();
    }

    /** Night rail: "‹ Журнал" back row, then one item per section (the old pull tabs). */
    private List<NightShell.Item> railItems() {
        var list = new ArrayList<NightShell.Item>();
        list.add(NightShell.back("Журнал"));
        for (var tab : sectionTabs()) list.add(new NightShell.Item(tab.id(), tab.icon(), tab.name(), false));
        return list;
    }

    /** Back row: leaves the panel (saving as on close) and reopens the journal when the server offers it. */
    private void toJournal() {
        var client = minecraft;
        onClose();
        if (QuestHud.hasEntry(client, "journal")) QuestHud.openEntry(client, "journal");
    }

    private record Status(String text, int color) {}

    private Status status() {
        boolean dirty = !draft.same(saved);
        String problem = draft.problem();
        if (noticeBad && !notice.isEmpty()) return new Status("Не сохранилось: " + notice, ui.warn());
        if (dirty && problem != null) return new Status("Не сохранилось: " + problem, ui.warn());
        if (saving || dirty) return new Status("Сохраняю…", ui.muted());
        return new Status("Сохранено", ui.muted());
    }

    private void nightFooter(GuiGraphicsExtractor g) {
        if (pool.open()) {
            AdminUi.footer(g, font, WIDTH, WindowFrame.H, "Esc: назад", pool.message(), NightShell.MUTED);
            return;
        }
        String hint = (undo.isEmpty() ? "" : "Ctrl+Z: отменить · ") + "Ctrl+S: сохранить · Esc: закрыть";
        var st = status();
        AdminUi.footer(g, font, WIDTH, WindowFrame.H, hint, st.text(), st.color());
    }

    private String sectionName() {
        return effects.open() ? EffectsAdminSection.TITLE : pool.open() ? POOL_NAME : TABS[kind.ordinal()];
    }

    /** Bottom bar: a slim status line, no buttons (changes are saved automatically). */
    private void drawBar() {
        if (options.theme().night()) return; // night: status and hints live in the footer strip
        ui.g.fill(12, 291, 555, 292, ui.line());
        var st = status();
        ui.paragraph(st.text(), 13, 296, 400, 2, st.color());
        if (!undo.isEmpty()) {
            String hint = "Ctrl+Z: отменить";
            ui.text(hint, 555 - font.width(hint), 296, ui.muted());
        }
    }

    // ---------------------------------------------------------------- Основное

    private void drawGeneral() {
        ui.heading("В матче Бинго", 18, 55, 1.2f);
        String[] ids = {"chaos", "scan", "events"};
        String[] art = {"rally", "biome", ""};
        for (int i = 0; i < ids.length; i++) {
            var row = general(ids[i]);
            if (row == null) continue;
            int y = 68 + i * 43;
            ui.box(12, y, 543, 39);
            JournalScreen.shopArt(ui.g, art[i], row.icon(), 19, y + 2, 34);
            ui.title(row.title(), 62, y + 6, 410, 1.2f);
            ui.paragraph(row.description(), 62, y + 21, 390, 2, ui.muted());
            boolean on = i == 0 ? draft.chaos : i == 1 ? draft.scan : draft.eventsOn;
            final int index = i;
            ui.sw(480, y + 12, on, () -> change(() -> {
                if (index == 0) draft.chaos = !draft.chaos;
                else if (index == 1) draft.scan = !draft.scan;
                else draft.eventsOn = !draft.eventsOn;
            }));
        }
        if (draft.limitsKnown) {
            ui.box(12, 200, 543, 39);
            ui.title("Задержка телепорта", 22, 207, 370, 1.2f);
            ui.text("Секунд предупреждения перед перемещением игроков. 0 = сразу.", 22, 224, ui.muted());
            ui.stepper("delay", 400, 213, 140, draft.delay, 0, AdminWire.MAX_TELEPORT_SECONDS, v -> 1, "с",
                v -> change(() -> draft.delay = v));
        }
        ui.heading("Режим квестов", 18, 247, 1.2f);
        for (int i = 0; i < MODE_VALUES.length; i++) {
            if (draft.mode == MODE_VALUES[i]) ui.text("Со следующего раунда. " + MODE_HINTS[i], 120, 249, ui.muted());
        }
        for (int i = 0; i < MODE_LABELS.length; i++) {
            int value = MODE_VALUES[i];
            ui.button(12 + i * 183, 262, 177, 22, MODE_LABELS[i], draft.mode == value, true, () -> change(() -> draft.mode = value));
        }
    }

    // ---------------------------------------------------------------- shared list pieces

    // ---------------------------------------------------------------- Квесты

    private List<AdminDraft.Quest> visibleQuests() {
        return draft.quests.stream().filter(q -> ui.matches(q.name, qSearch)
            && (qFilter == 0 || (qFilter == 1) == q.on)).toList();
    }

    private void drawQuests() {
        var list = visibleQuests();
        ui.textField("q-search", 12, 50, 222, qSearch, "Поиск квеста", 40, text -> { qSearch = text.strip(); qScroll = 0; });
        String[] filters = {"Все", "Вкл", "Выкл"};
        int fx = 12;
        for (int i = 0; i < filters.length; i++) {
            final int f = i;
            fx += ui.chip(fx, 69, filters[i], qFilter == i, () -> { qFilter = f; qScroll = 0; });
        }
        long on = draft.quests.stream().filter(q -> q.on).count();
        String counted = on + " из " + draft.quests.size();
        ui.text(counted, 234 - ui.font.width(counted), 72, on < 9 ? ui.warn() : ui.muted());
        qScroll = ui.scrollList(12, 86, 218, 144, list.size(), 24, qScroll, v -> qScroll = v);
        for (int r = 0; r < 6; r++) {
            int index = qScroll + r;
            if (index >= list.size()) break;
            var q = list.get(index);
            var old = first(saved.quests, s -> s.id.equals(q.id));
            boolean changed = old == null || old.on != q.on || old.reward != q.reward;
            int y = 86 + r * 24;
            ui.rowFrame(12, y, 218, 23, q.id.equals(qSelected()), !q.on, () -> qSel = q.id);
            JournalScreen.questArt(ui.g, q.id, q.icon.isBlank() ? "minecraft:paper" : q.icon, 15, y + 3, 17);
            ui.text(ui.fit(ui.shown(q.name, changed), 118), 36, y + 7, q.on ? ui.ink() : ui.muted());
            String reward = Integer.toString(q.reward);
            ui.text(reward, 192 - ui.font.width(reward), y + 7, q.on ? ui.ink() : ui.muted());
            JournalScreen.coin(ui.g, 194, y + 7);
            ui.checkbox(214, y + 5, q.on, () -> change(() -> q.on = !q.on));
        }
        if (list.isEmpty()) ui.text("Ничего не найдено", 20, 100, ui.muted());
        ui.text("Для найденных (" + list.size() + "):", 16, 236, ui.muted());
        int cx = 12;
        cx += ui.chip(cx, 248, "Включить", false, () -> change(() -> list.forEach(q -> q.on = true)));
        cx += ui.chip(cx, 248, "Выключить", false, () -> change(() -> list.forEach(q -> q.on = false)));
        ui.chip(cx, 248, "Всем 30", false, () -> change(() -> list.forEach(q -> q.reward = 30)));
        cx = 12;
        cx += ui.chip(cx, 264, "Награды ×1,5", false, () -> change(() -> list.forEach(q -> q.reward = round5(q.reward * 1.5))));
        ui.chip(cx, 264, "Награды ×0,5", false, () -> change(() -> list.forEach(q -> q.reward = round5(q.reward * .5))));
        var sel = first(draft.quests, q -> q.id.equals(qSelected()));
        if (sel == null) return;
        var old = first(saved.quests, s -> s.id.equals(sel.id));
        ui.box(240, 50, 315, 238);
        JournalScreen.questArt(ui.g, sel.id, sel.icon.isBlank() ? "minecraft:paper" : sel.icon, 250, 58, 36);
        ui.text(ui.fit(sel.name, 250), 294, 60, 1.3f, ui.ink());
        ui.paragraph(sel.desc, 294, 76, 252, 3, ui.muted());
        ui.g.fill(250, 108, 545, 109, ui.line());
        ui.text("На карточках игроков", 250, 119, ui.ink());
        ui.sw(480, 116, sel.on, () -> change(() -> sel.on = !sel.on));
        ui.text("Награда за выполнение", 250, 145, ui.ink());
        ui.stepper("q-reward", 410, 141, 135, sel.reward, 0, JournalState.COIN_LIMIT, v -> 5, "монет", v -> change(() -> sel.reward = v));
        ui.paragraph("0 = квест засчитывается, но монет не даёт. Шаг 5, с Shift 50. Число можно напечатать.", 250, 163, 295, 2, ui.muted());
        if (old != null && (old.on != sel.on || old.reward != sel.reward)) {
            ui.text("Было: " + old.reward + " монет, " + (old.on ? "включён" : "выключён") + ".", 250, 196, ui.accent());
            ui.button(250, 208, 130, 16, "Вернуть как было", false, true, () -> change(() -> { sel.on = old.on; sel.reward = old.reward; }));
        }
        ui.g.fill(250, 232, 545, 233, ui.line());
        ui.text("Так это увидит игрок в журнале", 250, 239, ui.muted());
        ui.box(250, 252, 295, 28);
        JournalScreen.questArt(ui.g, sel.id, sel.icon.isBlank() ? "minecraft:paper" : sel.icon, 255, 256, 20);
        ui.text(ui.fit(sel.name, 200), 280, 262, sel.on ? ui.ink() : ui.muted());
        String coins = sel.on ? Integer.toString(sel.reward) : "-";
        ui.text(coins, 520 - ui.font.width(coins), 262, ui.ink());
        if (sel.on) JournalScreen.coin(ui.g, 524, 262);
    }

    private static int round5(double value) { return (int) Math.min(JournalState.COIN_LIMIT, Math.max(0, Math.round(value / 5) * 5)); }

    private String qSelected() {
        if (draft.quests.stream().noneMatch(q -> q.id.equals(qSel))) qSel = draft.quests.isEmpty() ? "" : draft.quests.getFirst().id;
        return qSel;
    }

    // ---------------------------------------------------------------- Цены

    private List<String> groups() {
        var names = new ArrayList<String>();
        for (var p : draft.products) if (!names.contains(p.category)) names.add(p.category);
        return names;
    }

    private List<AdminDraft.Product> visibleProducts() {
        var names = groups();
        pGroup = Math.clamp(pGroup, 0, names.size()); // 0 = всё
        return draft.products.stream().filter(p -> ui.matches(p.name, pSearch)
            && (!pSearch.isEmpty() || pGroup == 0 || p.category.equals(names.get(pGroup - 1)))).toList();
    }

    private void drawPrices() {
        var list = visibleProducts();
        var names = groups();
        ui.textField("p-search", 12, 50, 222, pSearch, "Поиск по всему магазину", 40, text -> { pSearch = text.strip(); pScroll = 0; });
        String group = pGroup == 0 ? "Всё" : names.get(pGroup - 1);
        var labels = new ArrayList<String>();
        labels.add("Всё (" + draft.products.size() + ")");
        for (var n : names) labels.add(n + " (" + draft.products.stream().filter(p -> p.category.equals(n)).count() + ")");
        int cx0 = 12, cy0 = 69, chipRows = 1;
        for (int i = 0; i < labels.size(); i++) {
            int cw = ui.font.width(labels.get(i)) + 13;
            if (cx0 + cw - 3 > 234 && cx0 > 12) { cx0 = 12; cy0 += 15; chipRows++; }
            final int gi = i;
            cx0 += ui.chip(cx0, cy0, labels.get(i), pGroup == i, () -> { pGroup = gi; pScroll = 0; });
        }
        int listTop = 86 + (chipRows - 1) * 15;
        int listRows = chipRows > 1 ? 5 : 6;
        pScroll = ui.scrollList(12, listTop, 218, listRows * 24, list.size(), 24, pScroll, v -> pScroll = v);
        for (int r = 0; r < listRows; r++) {
            int index = pScroll + r;
            if (index >= list.size()) break;
            var p = list.get(index);
            var old = first(saved.products, s -> s.id.equals(p.id));
            boolean changed = old == null || !new com.google.gson.Gson().toJson(old).equals(new com.google.gson.Gson().toJson(p));
            int y = listTop + r * 24;
            ui.rowFrame(12, y, 218, 23, p.id.equals(pSelected(list)), !p.on, () -> pSel = p.id);
            JournalScreen.shopArt(ui.g, p.id, p.icon.isBlank() ? "minecraft:paper" : p.icon, 15, y + 3, 17);
            ui.text(ui.fit(ui.shown(p.name, changed), 112), 36, y + 7, p.on ? ui.ink() : ui.muted());
            String price = Integer.toString(p.price);
            ui.text(price, 192 - ui.font.width(price), y + 7, p.on ? ui.ink() : ui.muted());
            JournalScreen.coin(ui.g, 194, y + 7);
            ui.checkbox(214, y + 5, p.on, () -> change(() -> p.on = !p.on));
        }
        if (list.isEmpty()) ui.text("Ничего не найдено", 20, listTop + 14, ui.muted());
        ui.text(pSearch.isEmpty() ? "Для раздела «" + ui.fit(group, 110) + "»:" : "Для найденных:", 16, 236, ui.muted());
        int cx = 12;
        cx += ui.chip(cx, 248, "Цены ×1,5", false, () -> change(() -> list.forEach(p -> p.price = round5(p.price * 1.5))));
        cx += ui.chip(cx, 248, "×0,5", false, () -> change(() -> list.forEach(p -> p.price = round5(p.price * .5))));
        ui.chip(cx, 248, "Округлить до 5", false, () -> change(() -> list.forEach(p -> p.price = round5(p.price))));
        cx = 12;
        cx += ui.chip(cx, 264, "Включить", false, () -> change(() -> list.forEach(p -> p.on = true)));
        cx += ui.chip(cx, 264, "Выключить", false, () -> change(() -> list.forEach(p -> p.on = false)));
        ui.chip(cx, 264, "Сбросить", false, () -> change(() -> list.forEach(p -> {
            var old = first(saved.products, s -> s.id.equals(p.id));
            if (old == null) return;
            p.price = old.price; p.on = old.on; p.limitPlayer = old.limitPlayer; p.limitRound = old.limitRound;
            p.min = old.min; p.max = old.max; p.seconds = old.seconds; p.witches = old.witches;
        })));
        var sel = first(draft.products, p -> p.id.equals(pSelected(list)));
        if (sel == null) return;
        var old = first(saved.products, s -> s.id.equals(sel.id));
        ui.box(240, 50, 315, 238);
        if (sel.id.equals("ice_boat")) ui.g.blit(ICE, 250, 58, 36, 36, 0, 1, .06f, .94f);
        else JournalScreen.shopArt(ui.g, sel.id, sel.icon.isBlank() ? "minecraft:paper" : sel.icon, 250, 58, 36);
        ui.text(ui.fit(sel.name, 190), 294, 60, 1.3f, ui.ink());
        ui.text(ui.fit(sel.category, 80), 465, 62, sel.on ? ui.accent() : ui.warn());
        ui.paragraph(sel.desc, 294, 76, 252, 3, ui.muted());
        ui.g.fill(250, 108, 545, 109, ui.line());
        ui.text("В продаже", 250, 119, ui.ink());
        ui.sw(480, 116, sel.on, () -> change(() -> sel.on = !sel.on));
        ui.text("Цена", 250, 145, ui.ink());
        ui.stepper("p-price", 410, 141, 135, sel.price, 0, JournalState.COIN_LIMIT, v -> 5, "монет", v -> change(() -> sel.price = v));
        int y = 166;
        if (draft.limitsKnown) {
            ui.text("Лимит на игрока за раунд", 250, y + 4, ui.ink());
            ui.zero = "без лимита";
            ui.stepper("p-lim-player", 440, y, 105, sel.limitPlayer, 0, 999, v -> 1, "", v -> change(() -> sel.limitPlayer = v));
            y += 20;
            ui.text("Лимит на всех за раунд", 250, y + 4, ui.ink());
            ui.zero = "без лимита";
            ui.stepper("p-lim-round", 440, y, 105, sel.limitRound, 0, 999, v -> 1, "", v -> change(() -> sel.limitRound = v));
            y += 20;
        }
        switch (sel.param) {
            case "dist" -> {
                ui.text("Расстояние от, блоков", 250, y + 4, ui.ink());
                ui.stepper("p-min", 440, y, 105, (int) sel.min, 1, 1_000_000, v -> v < 1000 ? 50 : 500, "", v -> change(() -> { sel.min = v; if (sel.max < v) sel.max = v; }));
                y += 20;
                ui.text("Расстояние до, блоков", 250, y + 4, ui.ink());
                ui.stepper("p-max", 440, y, 105, (int) sel.max, 1, 1_000_000, v -> v < 1000 ? 50 : 500, "", v -> change(() -> { sel.max = Math.max(v, sel.min); }));
                y += 20;
            }
            case "dur" -> {
                ui.text("Длительность, сек", 250, y + 4, ui.ink());
                ui.stepper("p-sec", 440, y, 105, sel.seconds, 1, AdminWire.MAX_SHOP_DURATION, v -> v < 60 ? 5 : 30, "с", v -> change(() -> sel.seconds = v));
                y += 20;
            }
            case "wit" -> {
                ui.text("Ведьм на игрока", 250, y + 4, ui.ink());
                ui.stepper("p-wit", 440, y, 105, sel.witches, 1, AdminWire.MAX_WITCHES, v -> 1, "", v -> change(() -> sel.witches = v));
                y += 20;
            }
            default -> { }
        }
        if (old != null && !new com.google.gson.Gson().toJson(old).equals(new com.google.gson.Gson().toJson(sel))) {
            ui.text("Было: " + old.price + " монет, " + (old.on ? "в продаже" : "снят") + ".", 250, 253, ui.accent());
            ui.button(430, 249, 115, 16, "Вернуть как было", false, true, () -> change(() -> {
                sel.price = old.price; sel.on = old.on; sel.limitPlayer = old.limitPlayer; sel.limitRound = old.limitRound;
                sel.min = old.min; sel.max = old.max; sel.seconds = old.seconds; sel.witches = old.witches;
            }));
        }
        ui.text("0 в лимите = без ограничения. Шаг цены 5, с Shift 50.", 250, 272, ui.muted());
    }

    private String pSelected(List<AdminDraft.Product> list) {
        if (draft.products.stream().noneMatch(p -> p.id.equals(pSel))) pSel = draft.products.isEmpty() ? "" : draft.products.getFirst().id;
        if (!pSel.isEmpty() && !list.isEmpty() && list.stream().noneMatch(p -> p.id.equals(pSel))) pSel = list.getFirst().id;
        return pSel;
    }

    // ---------------------------------------------------------------- Награды Бинго

    private void drawRewards() {
        ui.heading("Монеты каждому участнику по итогам матча", 18, 55, 1.2f);
        for (int i = 0; i < draft.rewards.size(); i++) {
            var r = draft.rewards.get(i);
            var old = first(saved.rewards, s -> s.id.equals(r.id));
            boolean changed = old == null || old.on != r.on || old.value != r.value;
            int y = 70 + i * 32;
            ui.box(12, y, 543, 29);
            ui.text(ui.shown(r.name, changed), 24, y + 10, 1.1f, r.on ? ui.ink() : ui.muted());
            ui.stepper("r-" + r.id, 300, y + 7, 150, r.value, 0, JournalState.COIN_LIMIT, v -> 5, "монет", v -> change(() -> {
                r.value = v;
                r.on = v > 0;
            }));
            ui.sw(480, y + 8, r.on && r.value > 0, () -> change(() -> {
                r.on = !(r.on && r.value > 0);
                if (r.on && r.value == 0) r.value = old == null || old.value == 0 ? 50 : old.value;
            }));
        }
        int y = 70 + draft.rewards.size() * 32 + 4;
        ui.text("Для всех наград:", 18, y + 4, ui.muted());
        int cx = 110;
        cx += ui.chip(cx, y, "×1,5", false, () -> change(() -> draft.rewards.forEach(r -> { r.value = round5(r.value * 1.5); r.on = r.value > 0; })));
        cx += ui.chip(cx, y, "×0,5", false, () -> change(() -> draft.rewards.forEach(r -> { r.value = round5(r.value * .5); r.on = r.value > 0; })));
        cx += ui.chip(cx, y, "Включить все", false, () -> change(() -> draft.rewards.forEach(r -> {
            if (r.value == 0) r.value = 50;
            r.on = true;
        })));
        cx += ui.chip(cx, y, "Выключить все", false, () -> change(() -> draft.rewards.forEach(r -> r.on = false)));
        ui.paragraph("Шаг 5, с Shift 50. 0 монет или выключатель отключают награду. «Больше всего клеток»: при равенстве награду получают все лидеры.",
            14, y + 22, 530, 2, ui.muted());
    }

    // ---------------------------------------------------------------- Ивенты

    private AdminDraft.Template curTpl() {
        var t = draft.template(tSel);
        if (t == null) {
            t = draft.template(draft.activeTemplate);
            if (t == null && !draft.templates.isEmpty()) t = draft.templates.getFirst();
            if (t != null) tSel = t.id;
        }
        return t;
    }

    private AdminDraft.Ev curEv(AdminDraft.Template t) {
        if (t == null) return null;
        var ev = first(t.events, e -> e.id.equals(eSel));
        if (ev == null && !t.events.isEmpty()) {
            ev = t.events.getFirst();
            eSel = ev.id;
        }
        return ev;
    }

    private static int chanceSum(AdminDraft.Template t) {
        return t.events.stream().filter(e -> e.on).mapToInt(e -> e.chance).sum();
    }

    private int segmentColor(int index) {
        if (options.theme().night()) return SEGMENT_NIGHT[index % 6];
        return options.theme() == MenuTheme.LIGHT ? SEGMENT_LIGHT[index % 6] : options.theme().shade(0xFFFFFFFF, SEGMENT_TONES[index % 6]);
    }

    private void openName(String target, String value) {
        modal = "name";
        nameTarget = target;
        nameValue = value;
        ui.focus("name", value, false, target.startsWith("tpl") ? AdminWire.Template.NAME_LIMIT : AdminWire.Event.NAME_LIMIT, text -> nameValue = text);
    }

    private String nameError = "";

    private void submitName() {
        String name = nameValue.strip();
        var t = curTpl();
        nameError = "";
        if (name.isEmpty()) { nameError = "Введи название"; return; }
        switch (nameTarget) {
            case "tpl-new", "tpl-rename" -> {
                if (draft.templates.stream().anyMatch(x -> x != (nameTarget.equals("tpl-rename") ? t : null) && x.title.equalsIgnoreCase(name))) {
                    nameError = "Шаблон с таким названием уже есть";
                    return;
                }
                if (nameTarget.equals("tpl-new") && draft.templates.size() >= AdminWire.Template.LIMIT) { nameError = "Достигнут лимит шаблонов"; return; }
                change(() -> {
                    if (nameTarget.equals("tpl-new")) {
                        var created = new AdminDraft.Template();
                        created.id = AdminDraft.newId();
                        created.title = name;
                        draft.templates.add(created);
                        tSel = created.id;
                        eSel = "";
                        eScroll = 0;
                    } else if (t != null) t.title = name;
                });
            }
            case "ev-new" -> {
                if (t == null || t.events.size() >= AdminWire.Event.LIMIT) { nameError = "Достигнут лимит ивентов"; return; }
                change(() -> {
                    var e = new AdminDraft.Ev();
                    e.id = AdminDraft.newId();
                    e.title = name;
                    e.chance = Math.clamp(100 - chanceSum(t), 0, 10);
                    var fx = new AdminDraft.Effect();
                    fx.effect = AdminWire.Effect.SPEED.name();
                    e.effects.add(fx);
                    t.events.addFirst(e);
                    eSel = e.id;
                    eStep = 0;
                    fxSel = 0;
                });
            }
            case "ev-rename" -> {
                var e = curEv(t);
                if (e != null) change(() -> e.title = name);
            }
            default -> { }
        }
        modal = "";
        ui.cancelFocus();
    }

    private void drawEvents() {
        var t = curTpl();
        int count = draft.templates.size();
        if (t == null) {
            ui.text("Шаблонов нет", 18, 60, ui.muted());
            ui.button(12, 76, 120, 17, "+ Новый шаблон", true, true, () -> openName("tpl-new", ""));
            return;
        }
        int idx = draft.templates.indexOf(t);
        boolean active = t.id.equals(draft.activeTemplate);
        ui.button(12, 50, 16, 15, "◀", false, count > 1, () -> { tSel = draft.templates.get(Math.floorMod(idx - 1, count)).id; eSel = ""; eScroll = 0; fxSel = 0; });
        ui.panel(30, 50, 208, 15, ui.line(), ui.field(), ui.card2());
        ui.center(ui.fit((active ? "✓ " : "") + t.title + " (" + t.events.size() + ")", 200), 134, 54, ui.ink());
        ui.button(240, 50, 16, 15, "▶", false, count > 1, () -> { tSel = draft.templates.get(Math.floorMod(idx + 1, count)).id; eSel = ""; eScroll = 0; fxSel = 0; });
        int cx = 12;
        cx += ui.chip(cx, 68, "Новый", false, () -> openName("tpl-new", ""));
        cx += ui.chip(cx, 68, "Переименовать", false, () -> openName("tpl-rename", t.title));
        ui.chip(cx, 68, "Удалить", false, () -> {
            if (active || count < 2) { notice = "Активный шаблон удалить нельзя"; noticeBad = true; return; }
            change(() -> { draft.templates.remove(t); tSel = draft.activeTemplate; eSel = ""; });
        });
        if (active) ui.chip(12, 85, "✓ Активный", true, () -> { });
        else ui.chip(12, 85, "Сделать активным", false, () -> change(() -> draft.activeTemplate = t.id));
        ui.text("Ивенты:", 150, 88, ui.ink());
        ui.sw(194, 85, draft.eventsOn, () -> change(() -> draft.eventsOn = !draft.eventsOn));
        ui.text("Бросок раз в", 16, 106, ui.ink());
        ui.stepper("interval", 80, 102, 110, draft.interval, 1, AdminWire.MAX_EVENT_INTERVAL, v -> v < 30 ? 1 : 5, "мин", v -> change(() -> draft.interval = v));
        int sum = chanceSum(t);
        int segX = 12;
        ui.panel(12, 121, 256, 10, ui.line(), ui.field(), ui.field());
        for (int i = 0; i < t.events.size(); i++) {
            var e = t.events.get(i);
            if (!e.on || e.chance <= 0) continue;
            int w = Math.min(254 * e.chance / Math.max(100, sum), 254 - (segX - 13));
            if (w <= 0) continue;
            ui.g.fill(segX + 1, 122, segX + 1 + w, 130, segmentColor(i));
            segX += w;
        }
        String verdict = sum > 100 ? "больше 100, сохранить нельзя" : sum == 100 ? "ровно 100" : "без ивента: " + (100 - sum) + "%";
        ui.text("Шансы: " + sum + "% из 100 · " + verdict, 12, 134, sum > 100 ? ui.warn() : ui.muted());
        eScroll = ui.scrollList(12, 146, 250, 110, t.events.size(), 22, eScroll, v -> eScroll = v);
        var cur = curEv(t);
        for (int r = 0; r < 5; r++) {
            int index = eScroll + r;
            if (index >= t.events.size()) break;
            var e = t.events.get(index);
            var oldT = saved.template(t.id);
            var oe = oldT == null ? null : first(oldT.events, x -> x.id.equals(e.id));
            boolean changed = oe == null || !new com.google.gson.Gson().toJson(oe).equals(new com.google.gson.Gson().toJson(e));
            int y = 146 + r * 22;
            final int at = index;
            ui.rowFrame(12, y, 250, 21, e == cur, !e.on, () -> { eSel = e.id; fxSel = 0; fxScroll = 0; });
            ui.button(14, y + 1, 12, 9, "▲", false, at > 0, () -> change(() -> java.util.Collections.swap(t.events, at, at - 1)));
            ui.button(14, y + 11, 12, 9, "▼", false, at < t.events.size() - 1, () -> change(() -> java.util.Collections.swap(t.events, at, at + 1)));
            ui.g.fill(29, y + 3, 33, y + 18, segmentColor(index));
            ui.text(ui.fit(ui.shown(e.title, changed), 108), 37, y + 7, e.on ? ui.ink() : ui.muted());
            ui.stepper("chance-" + e.id, 148, y + 3, 82, e.chance, 0, 100, v -> 5, "%", v -> change(() -> e.chance = v));
            ui.checkbox(236, y + 4, e.on, () -> change(() -> e.on = !e.on));
        }
        if (t.events.isEmpty()) ui.text("В шаблоне нет ивентов", 20, 160, ui.muted());
        cx = 12;
        cx += ui.chip(cx, 262, "+ Новый ивент", true, () -> openName("ev-new", ""));
        cx += ui.chip(cx, 262, "Копия", false, () -> {
            if (cur == null || t.events.size() >= AdminWire.Event.LIMIT) return;
            change(() -> {
                var copy = new com.google.gson.Gson().fromJson(new com.google.gson.Gson().toJson(cur), AdminDraft.Ev.class);
                copy.id = AdminDraft.newId();
                copy.title = cur.title + " (копия)";
                copy.chance = 0;
                t.events.add(t.events.indexOf(cur) + 1, copy);
                eSel = copy.id;
            });
        });
        ui.chip(cx, 262, "Выровнять шансы", false, () -> {
            var enabled = t.events.stream().filter(e -> e.on).toList();
            if (enabled.isEmpty()) return;
            int each = 100 / enabled.size() / 5 * 5;
            if (each == 0) each = 100 / enabled.size();
            final int share = each;
            change(() -> enabled.forEach(e -> e.chance = share));
        });
        ui.text("Порядок строк сохраняется на сервере", 16, 279, ui.muted());
        drawWizard(t, cur, sum);
    }

    private void drawWizard(AdminDraft.Template t, AdminDraft.Ev ev, int sum) {
        if (ev == null) {
            ui.box(274, 50, 281, 238);
            ui.paragraph("В шаблоне нет ивентов. Нажми «+ Новый ивент».", 284, 64, 260, 3, ui.muted());
            return;
        }
        for (int i = 0; i < STEPS.length; i++) {
            final int step = i;
            ui.button(274 + i * 71, 50, 69, 16, STEPS[i], eStep == i, true, () -> { eStep = step; picker = false; });
        }
        ui.box(274, 70, 281, 190);
        switch (eStep) {
            case 0 -> {
                ui.text(ui.fit(ev.title, 150), 284, 80, 1.3f, ui.ink());
                ui.button(449, 78, 96, 16, "Переименовать", false, true, () -> openName("ev-rename", ev.title));
                ui.g.fill(284, 100, 545, 101, ui.line());
                ui.text("Включён", 284, 113, ui.ink());
                ui.sw(490, 110, ev.on, () -> change(() -> ev.on = !ev.on));
                ui.text("Шанс выпадения", 284, 139, ui.ink());
                ui.stepper("ev-chance", 415, 135, 130, ev.chance, 0, 100, v -> 5, "%", v -> change(() -> ev.chance = v));
                int free = Math.max(0, 100 - sum + (ev.on ? ev.chance : 0));
                ui.paragraph("Ещё можно распределить: " + free + "%. Раз в " + draft.interval + " мин сервер бросает кубик на 100: попал в шанс, ивент запускается. Сумма шансов включённых ивентов не больше 100.",
                    284, 160, 262, 5, ui.muted());
            }
            case 1 -> drawEffects(ev);
            case 2 -> {
                ui.text("Длительность ивента", 284, 84, ui.ink());
                ui.stepper("ev-dur", 415, 80, 130, ev.seconds, 1, AdminWire.Event.MAX_DURATION, v -> v < 20 ? 1 : v < 120 ? 5 : 10, "с", v -> change(() -> ev.seconds = v));
                ui.paragraph("От 1 секунды до часа. Это общий срок ивента. Эффект может быть короче: это задаётся на шаге 2 у самого эффекта (0 = как у ивента). После конца ивента до следующего броска проходит " + draft.interval + " мин.",
                    284, 108, 262, 6, ui.muted());
            }
            default -> drawCheck(t, ev, sum);
        }
        ui.button(274, 264, 90, 17, "‹ Назад", false, eStep > 0, () -> eStep--);
        ui.button(465, 264, 90, 17, "Далее ›", eStep < 3, eStep < 3, () -> eStep++);
    }

    private void drawEffects(AdminDraft.Ev ev) {
        ui.text("Эффекты (" + ev.effects.size() + " из " + AdminWire.Event.MAX_EFFECTS + ")", 284, 78, ui.ink());
        ui.button(440, 74, 108, 16, "+ Добавить", true, ev.effects.size() < AdminWire.Event.MAX_EFFECTS, () -> { picker = true; pickSearch = ""; pickScroll = 0; });
        fxSel = Math.clamp(fxSel, 0, Math.max(0, ev.effects.size() - 1));
        fxScroll = ui.scrollList(284, 94, 256, 60, ev.effects.size(), 15, fxScroll, v -> fxScroll = v);
        for (int r = 0; r < 4; r++) {
            int index = fxScroll + r;
            if (index >= ev.effects.size()) break;
            var fx = ev.effects.get(index);
            var kind = AdminDraft.kindOf(fx);
            int y = 94 + r * 15;
            final int at = index;
            ui.rowFrame(284, y, 256, 14, index == fxSel, false, () -> fxSel = at);
            ui.text(ui.fit(kind.title + (kind.potion() && fx.level > 1 ? " " + fx.level : ""), 240), 289, y + 3, ui.ink());
        }
        if (ev.effects.isEmpty()) {
            ui.text("Добавь хотя бы один эффект", 289, 100, ui.warn());
            return;
        }
        var fx = ev.effects.get(fxSel);
        var kind = AdminDraft.kindOf(fx);
        ui.g.fill(284, 160, 545, 161, ui.line());
        ui.text(ui.fit(kind.title, 140), 284, 166, 1.2f, ui.ink());
        ui.button(440, 164, 30, 14, "▲", false, fxSel > 0, () -> change(() -> { java.util.Collections.swap(ev.effects, fxSel, fxSel - 1); fxSel--; }));
        ui.button(472, 164, 76, 14, "Убрать", false, true, () -> change(() -> { ev.effects.remove(fx); fxSel = Math.max(0, fxSel - 1); }));
        int y = 184;
        boolean any = false;
        if (kind.potion()) {
            ui.text("Уровень", 284, y + 4, ui.ink());
            ui.stepper("fx-level", 415, y, 130, fx.level, 1, AdminWire.Event.MAX_LEVEL, v -> 1, "", v -> change(() -> fx.level = v));
            y += 20;
            any = true;
        }
        if (kind.distanceBased()) {
            ui.text("От, блоков", 284, y + 4, ui.ink());
            ui.stepper("fx-min", 415, y, 130, (int) fx.min, 1, 1_000_000, v -> v < 100 ? 1 : v < 1000 ? 50 : 500, "", v -> change(() -> { fx.min = v; if (fx.max < v) fx.max = v; }));
            y += 20;
            ui.text("До, блоков", 284, y + 4, ui.ink());
            ui.stepper("fx-max", 415, y, 130, (int) fx.max, 1, 1_000_000, v -> v < 100 ? 1 : v < 1000 ? 50 : 500, "", v -> change(() -> fx.max = Math.max(v, fx.min)));
            y += 20;
            any = true;
        }
        if (kind == AdminWire.Effect.WITCHES) {
            ui.text("Ведьм на игрока", 284, y + 4, ui.ink());
            ui.stepper("fx-wit", 415, y, 130, fx.witches, 1, AdminWire.MAX_WITCHES, v -> 1, "", v -> change(() -> fx.witches = v));
            y += 20;
            any = true;
        }
        if (kind.hasDuration()) {
            ui.text("Сколько секунд", 284, y + 4, ui.ink());
            ui.zero = "как у ивента";
            ui.stepper("fx-sec", 415, y, 130, fx.seconds, 0, AdminWire.Event.MAX_DURATION, v -> v < 20 ? 1 : v < 120 ? 5 : 10, "с", v -> change(() -> fx.seconds = v));
            any = true;
        }
        if (!any) ui.text("У этого эффекта нет настроек", 284, y + 4, ui.muted());
    }

    private void drawCheck(AdminDraft.Template t, AdminDraft.Ev ev, int sum) {
        ui.text("Так игроки увидят ивент", 284, 78, ui.muted());
        ui.panel(284, 92, 261, 50, ui.accent(), ui.card(), ui.card2());
        ui.text(ui.fit(ev.title, 245), 292, 98, 1.2f, ui.ink());
        StringBuilder effects = new StringBuilder();
        for (var fx : ev.effects) {
            var kind = AdminDraft.kindOf(fx);
            if (effects.length() > 0) effects.append(", ");
            effects.append(kind.title);
            if (kind.potion() && fx.level > 1) effects.append(' ').append(fx.level);
        }
        ui.text("осталось " + ev.seconds / 60 + ":" + String.format("%02d", ev.seconds % 60), 292, 114, ui.muted());
        ui.paragraph(effects.toString(), 292, 126, 245, 1, ui.ink());
        var wire = AdminDraft.event(ev);
        boolean valid = wire.valid();
        ui.button(284, 150, 128, 17, "▶ Проверить на себе", true, valid && !testing, () -> testEvent(wire, true));
        ui.button(416, 150, 129, 17, "■ Остановить", false, testing, () -> testEvent(wire, false));
        ui.paragraph(testing ? "Идёт проверка на тебе. Другие игроки её не видят, в матч она не засчитывается."
            : "Проверка действует только на тебя: зелья и запреты; телепорты и вызовы не выполняются.", 284, 172, 261, 3, ui.muted());
        String verdict = sum > 100 ? "Сумма шансов " + sum + "% больше 100: сохранить нельзя."
            : !valid ? "Проверь название, длительность и параметры эффектов."
            : "Шанс " + ev.chance + "% раз в " + draft.interval + " мин. Готово к сохранению.";
        ui.paragraph(verdict, 284, 214, 261, 3, sum > 100 || !valid ? ui.warn() : ui.ink());
    }

    private void testEvent(AdminWire.Event event, boolean start) {
        if (!available(minecraft)) return;
        ClientPlayNetworking.send(new AdminWire.EventTest(event, start));
        testing = start;
    }

    private void drawPicker() {
        var t = curTpl();
        var ev = curEv(t);
        if (ev == null) { picker = false; return; }
        ui.hit(-50, -50, WIDTH + 100, 500, () -> picker = false);
        ui.dim(0x99000000);
        ui.modalBox(70, 54, 428, 232);
        ui.hit(70, 54, 428, 232, () -> { });
        ui.title("Выбери эффект", 82, 62, 404, 1.3f);
        ui.textField("pick-search", 82, 80, 404, pickSearch, "Поиск эффекта", 30, text -> { pickSearch = text.strip(); pickScroll = 0; });
        var used = ev.effects.stream().map(f -> f.effect).toList();
        var items = Arrays.stream(EFFECTS).filter(e -> !used.contains(e.name()) && ui.matches(e.title, pickSearch)).toList();
        int rows = (items.size() + 2) / 3;
        pickScroll = ui.scrollList(82, 100, 400, 160, rows, 16, pickScroll, v -> pickScroll = v);
        for (int r = 0; r < 10; r++) {
            for (int c = 0; c < 3; c++) {
                int index = (pickScroll + r) * 3 + c;
                if (index >= items.size()) break;
                var effect = items.get(index);
                int x = 82 + c * 134;
                int y = 100 + r * 16;
                ui.button(x, y, 131, 15, effect.title, false, true, () -> {
                    change(() -> {
                        var fx = new AdminDraft.Effect();
                        fx.effect = effect.name();
                        fx.min = effect.defaultMinDistance();
                        fx.max = effect.defaultMaxDistance();
                        if (effect == AdminWire.Effect.WITCHES) fx.witches = 1;
                        ev.effects.add(fx);
                        fxSel = ev.effects.size() - 1;
                    });
                    picker = false;
                });
            }
        }
        if (items.isEmpty()) ui.text("Ничего не найдено", 86, 106, ui.muted());
        ui.button(412, 264, 74, 16, "Закрыть", false, true, () -> picker = false);
    }

    private void drawModal() {
        ui.hit(-50, -50, WIDTH + 100, 500, () -> { });
        ui.dim(0xAA000000);
        if (modal.equals("name")) {
            ui.modalBox(130, 100, 308, 96);
            String title = switch (nameTarget) {
                case "tpl-new" -> "Название нового шаблона";
                case "tpl-rename" -> "Новое название шаблона";
                case "ev-new" -> "Название нового ивента";
                default -> "Новое название ивента";
            };
            ui.title(title, 144, 110, 280, 1.2f);
            ui.textField("name", 144, 130, 280, nameValue, "Название", nameTarget.startsWith("tpl") ? AdminWire.Template.NAME_LIMIT : AdminWire.Event.NAME_LIMIT, text -> nameValue = text);
            if (!nameError.isEmpty()) ui.text(nameError, 144, 150, ui.warn());
            boolean create = nameTarget.endsWith("new");
            ui.button(144, 168, 130, 18, create ? "Создать" : "Сохранить", true, true, this::submitName);
            ui.button(294, 168, 130, 18, "Отмена", false, true, () -> { modal = ""; nameError = ""; ui.cancelFocus(); });
        }
    }

    // ---------------------------------------------------------------- input

    @Override
    public void tick() {
        super.tick();
        if (armed && !saving && !ui.focused() && System.nanoTime() - changedAt >= AUTOSAVE_NANOS) {
            armed = false;
            if (!draft.same(saved) && draft.problem() == null) saveAll();
        }
        if (saving && System.nanoTime() - sentAt >= 8_000_000_000L) {
            saving = false;
            notice = "Сервер не ответил. Переоткрой панель и проверь, что сохранилось.";
            noticeBad = true;
        }
    }

    /** Sends every unsaved step at once (packets arrive in order); the panel is closing, so nothing waits for replies. */
    private void flushOnClose() {
        if (saved == null || draft.same(saved) || draft.problem() != null || !available(minecraft)) return;
        effects.flush(draft);
        var steps = draft.plan(saved);
        for (int i = saving ? 1 : 0; i < steps.size(); i++) ClientPlayNetworking.send(steps.get(i).make().apply(state));
        reopenBlockedUntil = System.nanoTime() + 5_000_000_000L;
    }

    @Override
    public void onClose() {
        ui.commitFocus();
        flushOnClose();
        if (testing && available(minecraft)) {
            var t = curTpl();
            var ev = curEv(t);
            if (ev != null) ClientPlayNetworking.send(new AdminWire.EventTest(AdminDraft.event(ev), false));
            testing = false;
        }
        effects.onClose();
        super.onClose();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        double x = (event.x() - left) / scale;
        double panelY = (event.y() - top) / scale;
        double y = panelY - CONTENT_OFFSET;
        ui.shiftHeld = event.hasShiftDown();
        boolean night = options.theme().night();
        if (night ? NightShell.closeBox(WIDTH).contains(x, panelY) : PullTabs.hitTop(0, 0, WIDTH, x, panelY)) {
            onClose();
            return true;
        }
        if (modal.isEmpty() && !picker && !effects.modal()) {
            String hit = night ? NightShell.hitRail(WindowFrame.H, railItems(), x, panelY) : PullTabs.hit(0, 0, WIDTH, HEIGHT, sectionTabs(), x, panelY);
            if (night && BACK.equals(hit)) {
                toJournal();
                return true;
            }
            if ("back".equals(hit)) {
                if (effects.open()) effects.close();
                else if (pool.open()) pool.close();
                else onClose();
                return true;
            }
            if (EffectsAdminSection.TAB_ID.equals(hit)) {
                pool.close();
                if (!effects.open()) effects.show();
                return true;
            }
            if (POOL_TAB.equals(hit)) {
                effects.close();
                if (!pool.open()) pool.show();
                return true;
            }
            for (var tab : AdminWire.Kind.values()) {
                if (tab.name().equals(hit)) {
                    pool.close();
                    effects.close();
                    if (tab != kind) {
                        ui.commitFocus();
                        kind = tab;
                        picker = false;
                    }
                    return true;
                }
            }
        }
        if (!effects.open() && pool.open()) return pool.click(x, y);
        if (modal.isEmpty() && !effects.modal() && ui.grab(x, y, picker)) return true;
        return ui.click(x, y) || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (ui.drag((event.y() - top) / scale - CONTENT_OFFSET)) return true;
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        ui.release();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        double x = (mx - left) / scale;
        double y = (my - top) / scale - CONTENT_OFFSET;
        if (pool.open()) return pool.scroll(x, y, vertical);
        if (vertical == 0) return false;
        if (!modal.isEmpty() || effects.modal()) return true;
        if (ui.wheel(x, y, vertical, picker)) return true;
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (pool.open() && pool.character(event)) return true;
        if (!pool.open() && ui.focused()) return ui.typed(event.codepoint());
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (pool.open() && pool.key(event)) return true;
        int key = event.key();
        boolean enter = key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER;
        if (!pool.open()) {
            if (event.hasControlDown() && key == InputConstants.KEY_S) {
                ui.commitFocus();
                saveAll();
                return true;
            }
            if (event.hasControlDown() && !ui.focused() && (key == InputConstants.KEY_Y || key == InputConstants.KEY_Z && event.hasShiftDown())) {
                redoLast();
                return true;
            }
            if (event.hasControlDown() && key == InputConstants.KEY_Z && !ui.focused()) {
                undoLast();
                return true;
            }
            if (ui.focused()) {
                if (key == InputConstants.KEY_ESCAPE) ui.cancelFocus();
                else if (enter) {
                    ui.enter();
                    if (modal.equals("name")) submitName();
                } else if (key == InputConstants.KEY_BACKSPACE) ui.backspace();
                return true;
            }
        }
        if (!pool.open() && modal.isEmpty() && ui.scrollKey(key, picker)) return true;
        if (key == InputConstants.KEY_ESCAPE) {
            if (effects.modal()) effects.dismiss();
            else if (!modal.isEmpty()) {
                modal = "";
                nameError = "";
                ui.cancelFocus();
            } else if (picker) picker = false;
            else onClose();
            return true;
        }
        return super.keyPressed(event);
    }
}
