package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Профиль (prototype V.profile): all-time numbers of the local player and his Bingo cells. */
final class NightProfilePage implements NightSections.Page {
    private static final int HEAD_Y = 84, TABLE_HEAD_Y = 97, ROWS_Y = 112, ROW_H = NightKit.TABLE_ROW_H;
    private static final int[] COLS = {NightKit.FIRST_COL, 146, 206, 240}; // "Попадалась" needs ~56 px at the 0.8 head scale
    private static final int BAR_W = 100; // ends at 340, before CR

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private ItogiData.CellStats learned;
    private List<ItogiData.CellStat> sorted = List.of();
    private String selected;

    @Override public String title() { return "Профиль"; }
    @Override public String icon() { return "medal"; }
    @Override public boolean available(NightSections.Host host) { return ItogiStore.available(); }
    @Override public String hint(NightSections.Host host) { return "Личная статистика копится от матча к матчу"; }
    @Override public void reset(NightSections.Host host) { scroll.offset = 0; }

    private static UUID me(NightSections.Host host) {
        var player = host.minecraft().player;
        return player == null ? null : player.getUUID();
    }

    private static int closed(ItogiData.CellStat c) { return Math.max(0, c.appeared() - c.missed()); }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mouseX, int mouseY, float tick) {
        hits.clear();
        var f = host.font();
        UUID me = me(host);
        if (me == null) {
            NightKit.stripLine(g);
            NightKit.empty(g, f, "Профиль недоступен", 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var profile = ItogiStore.profile(me);
        var cells = ItogiStore.cells(me.toString());
        if (cells != null && cells != learned) {
            learned = cells;
            ObjectiveLabels.learn(cells);
            var list = new ArrayList<>(cells.cells());
            list.sort(Comparator.comparingInt(ItogiData.CellStat::appeared).reversed()
                .thenComparing(Comparator.comparingInt(NightProfilePage::closed).reversed()));
            sorted = List.copyOf(list);
        }
        String dots = "...";
        String matches = profile == null ? dots : String.valueOf(profile.matches());
        String wins = profile == null ? dots : String.valueOf(profile.wins());
        String closedText;
        if (profile != null && profile.totals().containsKey(ItogiData.Stat.CELLS)) {
            closedText = StatsFormat.grouped(profile.totals().get(ItogiData.Stat.CELLS));
        } else if (cells != null) {
            int sum = 0;
            for (var c : cells.cells()) sum += c.closedSelf();
            closedText = String.valueOf(sum);
        } else closedText = dots;
        String favorite = profile == null ? dots : profile.favoriteItem() == null || profile.favoriteItem().isEmpty() ? "-"
            : ObjectiveLabels.name(profile.favoriteItem());
        NightKit.strip(g, f, List.of(new NightKit.Kpi("Матчей", matches, 0), new NightKit.Kpi("Побед", wins, 0),
            new NightKit.Kpi("Клеток закрыто", closedText, 0), new NightKit.Kpi("Любимая клетка", favorite, 0)));
        NightKit.split(g);
        drawTable(g, host, me, cells, mouseX, mouseY);
        drawDetail(g, host, me, profile, mouseX, mouseY);
    }

    private void drawTable(GuiGraphicsExtractor g, NightSections.Host host, UUID me, ItogiData.CellStats cells, int mouseX, int mouseY) {
        var f = host.font();
        NightShell.heading(g, f, "Твои клетки за всё время", NightKit.CX, HEAD_Y, NightShell.MUTED);
        if (cells == null) {
            String error = ItogiStore.error(ItogiWire.Kind.CELLS, me.toString());
            NightKit.empty(g, f, error.isEmpty() ? "Загрузка..." : error, NightKit.CX, ROWS_Y, NightKit.CR - NightKit.CX, 80);
            return;
        }
        if (sorted.isEmpty()) {
            NightKit.empty(g, f, "Ещё нет сыгранных матчей с карточкой Бинго", NightKit.CX, ROWS_Y, NightKit.CR - NightKit.CX, 80);
            return;
        }
        NightKit.tableHead(g, f, TABLE_HEAD_Y, COLS, new String[] {"Клетка", "Попадалась", "Закрыл", ""});
        int top = ROWS_Y, bottom = NightKit.BOTTOM;
        int content = sorted.size() * ROW_H;
        scroll.clamp(content, bottom - top);
        g.enableScissor(0, top, NightKit.SPLIT, bottom);
        int x = NightKit.ROW_X, w = NightKit.CR - x;
        for (int i = 0; i < sorted.size(); i++) {
            int y = top + i * ROW_H - scroll.offset;
            if (y + ROW_H <= top || y >= bottom) continue;
            var c = sorted.get(i);
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= Math.max(y, top) && mouseY < Math.min(y + ROW_H - 1, bottom);
            boolean sel = c.item().equals(selected);
            NightKit.row(g, x, y, w, ROW_H - 1, sel, hover);
            NightKit.item(g, ObjectiveLabels.icon(c.item()), COLS[0], y + 4, 10);
            NightKit.cut(g, f, ObjectiveLabels.name(c.item()), COLS[0] + 14, y + 5, COLS[1] - COLS[0] - 18, NightShell.INK);
            g.text(f, String.valueOf(c.appeared()), COLS[1], y + 5, NightShell.INK, false);
            int done = closed(c);
            g.text(f, String.valueOf(done), COLS[2], y + 5, done == 0 ? NightShell.MUTED : NightShell.INK, false);
            NightKit.bar(g, COLS[3], y + 5, BAR_W, 8, c.appeared() == 0 ? 0 : done / (double) c.appeared(), NightShell.GOLD);
            int vy = Math.max(y, top), vh = Math.min(y + ROW_H - 1, bottom) - vy;
            String id = c.item();
            if (vh > 0) hits.add(x, vy, w, vh, () -> selected = id.equals(selected) ? null : id);
        }
        g.disableScissor();
        NightKit.scrollbar(g, NightKit.CR + 4, top, bottom, scroll.offset, content);
    }

    /** Muted label with a bold ink value, wrapped; returns the next y. */
    private static int para(GuiGraphicsExtractor g, Font f, String label, String value, String tail, int x, int y, int w) {
        Component line = Component.literal(label).withColor(NightShell.MUTED & 0xFFFFFF)
            .append(Component.literal(value).withStyle(ChatFormatting.BOLD).withColor(NightShell.INK & 0xFFFFFF));
        if (tail != null && !tail.isEmpty()) line = line.copy().append(Component.literal(tail).withColor(NightShell.MUTED & 0xFFFFFF));
        for (var seq : f.split(line, w)) {
            g.text(f, seq, x, y, NightShell.MUTED, false);
            y += 10;
        }
        return y + 3;
    }

    private void drawDetail(GuiGraphicsExtractor g, NightSections.Host host, UUID me, ItogiData.Profile profile, int mouseX, int mouseY) {
        var f = host.font();
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        NightKit.head(g, host, me, x + 1, 85, 12);
        String name = profile != null ? profile.name() : host.minecraft().player == null ? "" : host.minecraft().player.getName().getString();
        NightKit.title(g, f, name, x + 17, 86, w - 17, NightShell.INK);
        int y = 104;
        if (profile == null) {
            String error = ItogiStore.error(ItogiWire.Kind.PROFILE, me.toString());
            NightKit.wrap(g, f, error.isEmpty() ? "Загрузка..." : error, x, y, w, NightShell.MUTED, 4);
        } else {
            long matches = profile.matches();
            if (matches > 0) y = para(g, f, "Побед ", Math.round(100.0 * profile.wins() / matches) + "%", " из " + matches + " "
                + NightKit.plural((int) Math.min(Integer.MAX_VALUE, matches), "матча", "матчей", "матчей"), x, y, w);
            y = para(g, f, "Лучшая серия побед ", String.valueOf(profile.bestStreak()), null, x, y, w);
            var records = profile.records();
            long bestCells = records.getOrDefault(ItogiData.Stat.CELLS, 0L);
            if (bestCells > 0) y = para(g, f, "Рекорд клеток за матч ", String.valueOf(bestCells), null, x, y, w);
            long bestWay = records.getOrDefault(ItogiData.Stat.DISTANCE, 0L);
            if (bestWay > 0) y = para(g, f, "Рекорд пути за матч ", StatsFormat.distance(bestWay), null, x, y, w);
            if (profile.favoriteItem() != null && !profile.favoriteItem().isEmpty() && profile.favoriteCount() > 0) {
                y = para(g, f, "Чаще всего закрывал: ", ObjectiveLabels.name(profile.favoriteItem()),
                    " (" + profile.favoriteCount() + " " + NightKit.plural(profile.favoriteCount(), "раз", "раза", "раз") + ")", x, y, w);
            }
        }
        ItogiData.CellStat never = null;
        for (var c : sorted) if (closed(c) == 0 && (never == null || c.appeared() > never.appeared())) never = c;
        if (never != null && never.appeared() > 0) {
            y = para(g, f, "Ни разу не закрыл: ", ObjectiveLabels.name(never.item()), ". Попадалась " + never.appeared() + " "
                + NightKit.plural(never.appeared(), "раз", "раза", "раз") + ".", x, y, w);
        }
        ItogiData.CellStat pick = null;
        for (var c : sorted) if (c.item().equals(selected)) pick = c;
        if (pick != null && y < 250) {
            y += 2;
            NightShell.heading(g, f, "Клетка", x, y, NightShell.MUTED);
            y += 12;
            NightKit.item(g, ObjectiveLabels.icon(pick.item()), x, y - 1, 10);
            NightKit.title(g, f, ObjectiveLabels.name(pick.item()), x + 14, y, w - 14, NightShell.INK);
            y += 13;
            y = para(g, f, "Сам закрыл первым ", String.valueOf(pick.closedSelf()), ", команда без тебя " + pick.closedTeam(), x, y, w);
            if (pick.avgT() >= 0 && pick.closedSelf() > 0) y = para(g, f, "В среднем на ", NightKit.clock(pick.avgT()), null, x, y, w);
        }
        int by = NightKit.BOTTOM - 26;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= by && mouseY < by + 18;
        boolean can = host.view() != null;
        NightShell.button(g, f, x, by, w, 18, "Вся статистика", NightShell.Style.PLAIN, can, hover && can);
        if (can) hits.add(x, by, w, 18, () -> host.view().openProfile(me));
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (mx >= NightKit.SPLIT || my < ROWS_Y || my >= NightKit.BOTTOM) return false;
        return scroll.wheel(amount, ROW_H * 2, sorted.size() * ROW_H, NightKit.BOTTOM - ROWS_Y);
    }
}
