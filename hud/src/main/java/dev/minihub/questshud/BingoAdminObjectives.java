package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.MenuTheme.Tone;
import dev.minihub.questwire.AdminWire;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * The «Квесты Бинго» view of the operator panel: every objective Bingo can put on a card, one list (category) and one
 * tier at a time, each with a switch. It draws into the body of the existing admin frame (content coordinates of
 * AdminPanel, x 0..568, y 0..324 below the tab row) and owns no window geometry of its own.
 */
final class BingoAdminObjectives {
    private static final int ROW = 20;
    private static final int ROWS = 7;
    private static final Box CATEGORIES = new Box(12, 54, 543, 22);
    private static final Box SEARCH = new Box(420, 80, 135, 22);
    private static final Box ENABLE_ALL = new Box(420, 105, 135, 19);
    private static final Box RESET_MOVES = new Box(238, 105, 177, 19);
    private static final Box LIST = new Box(12, 127, 531, ROW * ROWS);
    private static final Box BAR = new Box(548, 127, 7, ROW * ROWS);
    private static final String[] REPEAT_LABELS = {"обычно", "реже", "намного реже"};
    private static final int[] REPEAT_WIDTH = {62, 52, 96};
    private static final Box RESET_HISTORY = new Box(378, 270, 177, 19);
    private static final int INK = 0xFF31261B;
    private static final int FADED = 0xFF66523B;
    private static final int OLIVE = 0xFF455C2B;
    private static final int PALE = 0xFFFFF1D4;
    private static final int RUST = 0xFF8B442E;

    static boolean available() {
        return ClientPlayNetworking.canSend(AdminWire.PoolRequest.TYPE);
    }

    private final JournalOptions options;
    private boolean open;
    private AdminWire.PoolPage page;
    private List<AdminWire.PoolEntry> rows = List.of();
    private String category = "";
    private String tier = "";
    private String search = "";
    private boolean searching;
    private int scroll;
    private boolean awaiting;
    private long sentAt;
    private String message = "";
    private int repeatStrength = 2;

    BingoAdminObjectives(JournalOptions options) {
        this.options = options;
    }

    boolean open() { return open; }

    /** The text the panel shows in its footer. */
    String message() { return message; }

    void show() {
        open = true;
        page = null;
        rows = List.of();
        category = tier = search = "";
        searching = false;
        scroll = 0;
        message = "";
        request("", "");
    }

    void close() {
        open = false;
        searching = false;
        message = "";
    }

    private void request(String nextCategory, String nextTier) {
        if (!available()) {
            message = "Список целей недоступен на этом сервере";
            return;
        }
        awaiting = true;
        sentAt = System.nanoTime();
        ClientPlayNetworking.send(new AdminWire.PoolRequest(nextCategory, nextTier));
    }

    void accept(AdminWire.PoolPage next) {
        if (!open) return;
        awaiting = false;
        boolean sameList = next.category().equals(category) && next.tier().equals(tier);
        page = next;
        category = next.category();
        tier = next.tier();
        message = next.message();
        repeatStrength = next.repeatStrength();
        rows = sorted(next.entries());
        if (!sameList) scroll = 0;
        clampScroll();
    }

    private static List<AdminWire.PoolEntry> sorted(List<AdminWire.PoolEntry> entries) {
        var list = new ArrayList<>(entries);
        list.sort(Comparator.comparing((AdminWire.PoolEntry entry) -> entry.name().getString(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(AdminWire.PoolEntry::id));
        return list;
    }

    private List<AdminWire.PoolEntry> visible() {
        if (search.isBlank()) return rows;
        String needle = search.strip().toLowerCase(java.util.Locale.ROOT);
        return rows.stream().filter(entry -> entry.name().getString().toLowerCase(java.util.Locale.ROOT).contains(needle)
            || entry.id().toLowerCase(java.util.Locale.ROOT).contains(needle)).toList();
    }

    private int maxScroll() { return Math.max(0, visible().size() - ROWS); }

    private void clampScroll() { scroll = Math.clamp(scroll, 0, maxScroll()); }

    private AdminWire.PoolCategory current() {
        if (page == null) return null;
        return page.categories().stream().filter(c -> c.id().equals(category)).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ drawing

    void draw(GuiGraphicsExtractor g, Font font, double x, double y) {
        if (awaiting && System.nanoTime() - sentAt >= 8_000_000_000L) {
            awaiting = false;
            message = "Сервер не ответил. Закрой окно и открой его снова.";
        }
        if (page == null || !page.available()) {
            text(g, font, "Клетки Бинго", 15, 54, 1.5f, ink());
            String note = page == null ? "Загрузка списка целей…" : page.message();
            g.text(font, note, 15, 82, page == null ? muted() : warning(), false);
            return;
        }
        var categories = page.categories();
        for (int i = 0; i < categories.size(); i++) {
            var box = categoryBox(i, categories.size());
            control(g, font, box, categories.get(i).label(), categories.get(i).id().equals(category), !awaiting, x, y);
        }
        var selected = current();
        for (int i = 0; i < AdminWire.POOL_TIERS.size(); i++) {
            String label = AdminWire.POOL_TIERS.get(i);
            String counters = selected == null ? "" : " " + selected.enabled().get(i) + "/" + selected.total().get(i);
            boolean usable = !awaiting && selected != null && selected.total().get(i) > 0;
            control(g, font, tierBox(i), label + counters, label.equals(tier), usable, x, y);
        }
        if (night()) { // dark well, gold ring while typing
            g.fill(SEARCH.x(), SEARCH.y(), SEARCH.x() + SEARCH.w(), SEARCH.y() + SEARCH.h(), NightShell.BLACK);
            g.fill(SEARCH.x() + 2, SEARCH.y() + 2, SEARCH.x() + SEARCH.w() - 2, SEARCH.y() + SEARCH.h() - 2, NightShell.NIGHT_BG);
            if (searching) NightKit.ring(g, SEARCH.x() - 1, SEARCH.y() - 1, SEARCH.w() + 2, SEARCH.h() + 2, 1, NightShell.GOLD);
        } else panel(g, SEARCH, searching ? accent() : themed(0xFFB49D76, Tone.LINE), themed(0xFFFFF2D5, Tone.CARD), themed(0xFFF1DFB7, Tone.CARD));
        if (search.isEmpty() && !searching) g.text(font, "Поиск…", SEARCH.x() + 6, SEARCH.y() + 7, muted(), false);
        else g.text(font, fit(font, search, SEARCH.w() - 14) + (searching && System.currentTimeMillis() / 500 % 2 == 0 ? "_" : ""),
            SEARCH.x() + 6, SEARCH.y() + 7, ink(), false);
        if (selected != null) {
            int index = AdminWire.POOL_TIERS.indexOf(tier);
            g.text(font, "Включено " + selected.enabled().get(index) + " из " + selected.total().get(index), 14, 110, ink(), false);
            boolean anyMoved = rows.stream().anyMatch(entry -> !entry.from().isEmpty());
            control(g, font, RESET_MOVES, "Сбросить переносы в тире", false, anyMoved && !awaiting, x, y);
            boolean anyOff = selected.enabled().get(index) < selected.total().get(index);
            control(g, font, ENABLE_ALL, "Включить все в тире", false, anyOff && !awaiting, x, y);
        }
        drawList(g, font, x, y);
        g.text(font, "Повторы целей:", 18, 275, ink(), false);
        for (int i = 0; i < REPEAT_LABELS.length; i++) {
            control(g, font, repeatBox(i), REPEAT_LABELS[i], i == repeatStrength, !awaiting, x, y);
        }
        control(g, font, RESET_HISTORY, "Сбросить историю повторов", false, !awaiting, x, y);
    }

    private static Box repeatBox(int index) {
        int left = 104;
        for (int i = 0; i < index; i++) left += REPEAT_WIDTH[i] + 4;
        return new Box(left, 270, REPEAT_WIDTH[index], 19);
    }

    private void drawList(GuiGraphicsExtractor g, Font font, double x, double y) {
        var shown = visible();
        if (shown.isEmpty()) {
            g.text(font, rows.isEmpty() ? "В этом тире нет целей" : "Ничего не найдено", LIST.x() + 4, LIST.y() + 6, muted(), false);
            return;
        }
        for (int i = 0; i < ROWS && scroll + i < shown.size(); i++) {
            var entry = shown.get(scroll + i);
            var box = rowBox(i);
            boolean hover = box.contains(x, y) && !awaiting;
            if (night()) NightKit.card(g, box.x(), box.y(), box.w(), box.h(), hover ? NightShell.HOVER : NightShell.RAISE);
            else panel(g, box, themed(0xFFC2AB7E, Tone.LINE), themed(0xFFFCEDCE, Tone.CARD),
                hover ? themed(0xFFF5E5C1, Tone.CARD) : themed(0xFFEEDCB5, Tone.CARD));
            icon(g, entry.icon(), box.x() + 3, box.y() + 2);
            int color = entry.enabled() ? ink() : muted();
            g.text(font, fit(font, entry.name().getString(), 148), box.x() + 24, box.y() + 6, color, false);
            String marker = (entry.from().isEmpty() ? "" : "из " + entry.from() + (entry.recent() > 0 ? " · " : ""))
                + (entry.recent() > 0 ? "был " + entry.recent() + (entry.recent() == 1 ? " матч" : " матча") + " назад" : "");
            if (!marker.isEmpty()) text(g, font, fit(font, marker, 130), box.x() + 176, box.y() + 7, .75f, entry.recent() > 0 ? muted() : accent());
            text(g, font, fit(font, entry.id(), 117), box.x() + 276, box.y() + 7, .75f, muted());
            for (int t = 0; t < AdminWire.POOL_TIERS.size(); t++) {
                String letter = AdminWire.POOL_TIERS.get(t);
                boolean here = letter.equals(tier);
                control(g, font, moveBox(box, t), letter, here, !awaiting && !here, x, y);
            }
            if (!entry.from().isEmpty()) control(g, font, resetBox(box), "↩", false, !awaiting, x, y);
            var toggle = new Box(box.x() + box.w() - 74, box.y() + 1, 72, box.h() - 2);
            control(g, font, toggle, entry.enabled() ? "Включено" : "Выключено", entry.enabled(), !awaiting, x, y);
        }
        if (maxScroll() > 0) {
            int thumb = Math.max(12, BAR.h() * ROWS / shown.size());
            int top = BAR.y() + (BAR.h() - thumb) * scroll / maxScroll();
            if (night()) { // black track, gold thumb
                g.fill(BAR.x(), BAR.y(), BAR.x() + BAR.w(), BAR.y() + BAR.h(), NightShell.BLACK);
                g.fill(BAR.x() + 1, BAR.y() + 1, BAR.x() + BAR.w() - 1, BAR.y() + BAR.h() - 1, NightShell.NIGHT_BG);
                g.fill(BAR.x() + 1, top + 1, BAR.x() + BAR.w() - 1, top + thumb - 1, NightShell.GOLD);
            } else {
                g.fill(BAR.x(), BAR.y(), BAR.x() + BAR.w(), BAR.y() + BAR.h(), themed(0xFFC2AB7E, Tone.LINE));
                g.fill(BAR.x(), top, BAR.x() + BAR.w(), top + thumb, accent());
            }
        }
    }

    private static void icon(GuiGraphicsExtractor g, String id, int x, int y) {
        Identifier key = Identifier.tryParse(id);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) key = Identifier.parse("minecraft:paper");
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.fakeItem(new ItemStack(BuiltInRegistries.ITEM.getValue(key)), 0, 0);
        g.pose().popMatrix();
    }

    // ------------------------------------------------------------------ input (coordinates as in AdminPanel's content)

    boolean click(double x, double y) {
        if (awaiting || page == null || !page.available()) return true;
        var categories = page.categories();
        searching = SEARCH.contains(x, y);
        for (int i = 0; i < categories.size(); i++) {
            if (categoryBox(i, categories.size()).contains(x, y)) {
                if (!categories.get(i).id().equals(category)) request(categories.get(i).id(), "");
                return true;
            }
        }
        var selected = current();
        for (int i = 0; i < AdminWire.POOL_TIERS.size(); i++) {
            if (tierBox(i).contains(x, y)) {
                if (selected != null && selected.total().get(i) > 0 && !AdminWire.POOL_TIERS.get(i).equals(tier)) {
                    request(category, AdminWire.POOL_TIERS.get(i));
                }
                return true;
            }
        }
        int tierIndex = AdminWire.POOL_TIERS.indexOf(tier);
        if (selected != null && tierIndex >= 0 && ENABLE_ALL.contains(x, y)) {
            if (selected.enabled().get(tierIndex) < selected.total().get(tierIndex)) send(new AdminWire.PoolEdit(category, tier, "", true));
            return true;
        }
        if (maxScroll() > 0 && x >= BAR.x() - 2 && x < BAR.x() + BAR.w() + 2 && y >= BAR.y() && y < BAR.y() + BAR.h()) {
            scroll = Math.round((float) (y - BAR.y()) / BAR.h() * maxScroll());
            clampScroll();
            return true;
        }
        for (int i = 0; i < REPEAT_LABELS.length; i++) {
            if (repeatBox(i).contains(x, y)) {
                if (i != repeatStrength) setting(AdminWire.POOL_SETTING_REPEAT, i);
                return true;
            }
        }
        if (RESET_HISTORY.contains(x, y)) {
            setting(AdminWire.POOL_SETTING_RESET_HISTORY, 0);
            return true;
        }
        if (selected != null && RESET_MOVES.contains(x, y)) {
            if (rows.stream().anyMatch(entry -> !entry.from().isEmpty())) {
                send(new AdminWire.PoolEdit(category, tier, "", true, AdminWire.POOL_RESET_MOVE));
            }
            return true;
        }
        var shown = visible();
        for (int i = 0; i < ROWS && scroll + i < shown.size(); i++) {
            if (rowBox(i).contains(x, y)) {
                var entry = shown.get(scroll + i);
                for (int t = 0; t < AdminWire.POOL_TIERS.size(); t++) {
                    if (moveBox(rowBox(i), t).contains(x, y)) {
                        if (!AdminWire.POOL_TIERS.get(t).equals(tier)) {
                            send(new AdminWire.PoolEdit(category, tier, entry.id(), true, AdminWire.POOL_TIERS.get(t)));
                        }
                        return true;
                    }
                }
                if (!entry.from().isEmpty() && resetBox(rowBox(i)).contains(x, y)) {
                    send(new AdminWire.PoolEdit(category, tier, entry.id(), true, AdminWire.POOL_RESET_MOVE));
                    return true;
                }
                send(new AdminWire.PoolEdit(category, tier, entry.id(), !entry.enabled()));
                return true;
            }
        }
        return true;
    }

    private void setting(String key, int value) {
        if (!ClientPlayNetworking.canSend(AdminWire.PoolSetting.TYPE)) {
            message = "Эта настройка недоступна на этом сервере";
            return;
        }
        awaiting = true;
        sentAt = System.nanoTime();
        message = "Сохраняется…";
        ClientPlayNetworking.send(new AdminWire.PoolSetting(key, value, category, tier));
    }

    private void send(AdminWire.PoolEdit edit) {
        if (!ClientPlayNetworking.canSend(AdminWire.PoolEdit.TYPE)) {
            message = "Список целей недоступен на этом сервере";
            return;
        }
        awaiting = true;
        sentAt = System.nanoTime();
        message = "Сохраняется…";
        ClientPlayNetworking.send(edit);
    }

    boolean scroll(double x, double y, double vertical) {
        if (vertical == 0 || !LIST.contains(x, y)) return true;
        scroll += vertical > 0 ? -3 : 3;
        clampScroll();
        return true;
    }

    /** True when the key was used. Escape leaves the view, or the search box first. */
    boolean key(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            if (searching || !search.isEmpty()) {
                searching = false;
                search = "";
                scroll = 0;
            } else close();
            return true;
        }
        if (searching) {
            if (event.key() == InputConstants.KEY_BACKSPACE && !search.isEmpty()) {
                search = search.substring(0, search.length() - 1);
                scroll = 0;
            } else if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) searching = false;
            return true;
        }
        if (event.key() == InputConstants.KEY_PAGEUP || event.key() == InputConstants.KEY_PAGEDOWN) {
            scroll += event.key() == InputConstants.KEY_PAGEUP ? -ROWS : ROWS;
            clampScroll();
            return true;
        }
        return false;
    }

    boolean character(CharacterEvent event) {
        if (!searching || search.length() >= 40) return searching;
        String typed = event.codepointAsString();
        if (!typed.isBlank() || typed.equals(" ")) {
            search += typed;
            scroll = 0;
        }
        return true;
    }

    // ------------------------------------------------------------------ drawing helpers (same look as AdminPanel)

    private static Box categoryBox(int index, int count) {
        int step = (CATEGORIES.w() + 6) / Math.max(1, count);
        return new Box(CATEGORIES.x() + index * step, CATEGORIES.y(), step - 6, CATEGORIES.h());
    }

    private static Box tierBox(int index) { return new Box(12 + index * 80, 80, 76, 22); }
    private static Box moveBox(Box row, int tierIndex) { return new Box(row.x() + 366 + tierIndex * 15, row.y() + 2, 14, row.h() - 4); }
    private static Box resetBox(Box row) { return new Box(row.x() + 440, row.y() + 2, 14, row.h() - 4); }
    private static Box rowBox(int index) { return new Box(LIST.x(), LIST.y() + index * ROW, LIST.w(), ROW - 2); }

    private String fit(Font font, String label, int width) {
        if (font.width(label) <= width) return label;
        String cut = label;
        while (cut.length() > 1 && font.width(cut + "…") > width) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }

    private boolean night() { return options.theme().night(); }

    private void control(GuiGraphicsExtractor g, Font font, Box box, String label, boolean active, boolean usable, double x, double y) {
        boolean hover = usable && box.contains(x, y);
        if (night()) { // NightShell button: gold when selected, raised otherwise
            NightShell.button(g, font, box.x(), box.y(), box.w(), box.h(), fit(font, label, box.w() - 6),
                active ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, usable || active, hover);
            if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
            return;
        }
        panel(g, box, active ? options.theme().night() ? 0xFF000000 : accent() : themed(0xFFB49D76, Tone.LINE),
            active ? hover ? themed(0xFF708D42, Tone.ACTION) : themed(0xFF5C7535, Tone.ACTION)
                : hover ? themed(0xFFF7E9CA, Tone.CARD) : themed(0xFFE3D1AC, Tone.CARD),
            active ? themed(0xFF30461F, Tone.ACTION) : themed(0xFFCEB88D, Tone.CARD));
        String shown = fit(font, label, box.w() - 6);
        g.text(font, shown, box.x() + (box.w() - font.width(shown)) / 2, box.y() + (box.h() - 8) / 2,
            !usable ? muted() : active ? themed(PALE, Tone.ON_ACTION) : ink(), false);
    }

    private static void panel(GuiGraphicsExtractor g, Box box, int border, int top, int bottom) {
        WindowArt.box(g, WindowArt.night(), box.x(), box.y(), box.w(), box.h(), border, top, bottom);
    }

    private static void text(GuiGraphicsExtractor g, Font font, String label, int x, int y, float size, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(size);
        g.text(font, label, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private int ink() { return themed(INK, Tone.TEXT); }
    private int muted() { return themed(FADED, Tone.MUTED); }
    private int accent() { return themed(OLIVE, Tone.EMPHASIS); }
    private int titleColor() { return themed(PALE, Tone.TITLE); }
    private int warning() { return themed(RUST, Tone.WARNING); }
    private int themed(int light, Tone tone) { return options.theme().shade(light, tone); }

    private record Box(int x, int y, int w, int h) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }
}
