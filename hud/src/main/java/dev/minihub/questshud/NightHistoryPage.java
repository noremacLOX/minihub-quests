package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** История (prototype V.history): stored matches, any of them opens as a whole results page. */
final class NightHistoryPage implements NightSections.Page {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int HEAD_Y = 84, ROWS_Y = 99, ROW_H = NightKit.TABLE_ROW_H;
    private static final int[] COLS = {NightKit.FIRST_COL, 50, 150, 256, 300};

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private String selected;
    private int rows;

    @Override public String title() { return "История"; }
    @Override public String icon() { return "history"; }
    @Override public boolean available(NightSections.Host host) { return ItogiStore.available(); }
    @Override public String hint(NightSections.Host host) { return "Любой прошлый матч открывается целиком"; }
    @Override public void reset(NightSections.Host host) { scroll.offset = 0; ItogiStore.refreshIndex(); }

    private static String day(long millis) { return DAY.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())); }

    private static String time(long millis) { return TIME.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())); }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mouseX, int mouseY, float tick) {
        hits.clear();
        var f = host.font();
        var index = ItogiStore.index();
        if (index == null) {
            NightKit.stripLine(g);
            String error = ItogiStore.error(ItogiWire.Kind.INDEX, "");
            NightKit.empty(g, f, error.isEmpty() ? "Загрузка..." : error, 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var matches = index.matches();
        int mine = 0;
        for (var h : matches) if (h.mine()) mine++;
        var kpis = new ArrayList<NightKit.Kpi>();
        kpis.add(new NightKit.Kpi("Сохранено матчей", String.valueOf(matches.size()), 0));
        kpis.add(new NightKit.Kpi("С тобой", String.valueOf(mine), 0));
        if (index.keep() > 0) kpis.add(new NightKit.Kpi("Хранится последних", String.valueOf(index.keep()), 0));
        NightKit.strip(g, f, kpis);
        NightKit.split(g);
        rows = matches.size();
        if (matches.isEmpty()) {
            NightKit.empty(g, f, "Сохранённых матчей пока нет. Итоги появятся здесь после первого матча.", NightKit.CX, NightKit.BODY_Y,
                NightKit.CR - NightKit.CX, NightKit.BOTTOM - NightKit.BODY_Y);
            NightKit.empty(g, f, "Выбери матч в списке", NightKit.DX, NightKit.BODY_Y, NightKit.DR - NightKit.DX, 60);
            return;
        }
        ItogiData.Header current = null;
        for (var h : matches) if (h.id().equals(selected)) current = h;
        if (current == null) {
            current = matches.get(0);
            selected = current.id();
        }
        NightKit.tableHead(g, f, HEAD_Y, COLS, new String[] {"Дата", "Игра", "Победитель", "Длился", "Игроков"});
        int top = ROWS_Y, bottom = NightKit.BOTTOM;
        scroll.clamp(rows * ROW_H, bottom - top);
        g.enableScissor(0, top, NightKit.SPLIT, bottom);
        int x = NightKit.ROW_X, w = NightKit.CR - x;
        for (int i = 0; i < matches.size(); i++) {
            int y = top + i * ROW_H - scroll.offset;
            if (y + ROW_H <= top || y >= bottom) continue;
            var h = matches.get(i);
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= Math.max(y, top) && mouseY < Math.min(y + ROW_H - 1, bottom);
            NightKit.row(g, x, y, w, ROW_H - 1, h.id().equals(selected), hover);
            int ty = y + 5;
            g.text(f, h.startedAt() > 0 ? day(h.startedAt()) : "-", COLS[0], ty, NightShell.INK, false);
            NightKit.cut(g, f, h.goal() == null || h.goal().isEmpty() ? "-" : h.goal(), COLS[1], ty, COLS[2] - COLS[1] - 6, NightShell.INK);
            if (h.winnerName() == null || h.winnerName().isEmpty()) {
                g.text(f, "-", COLS[2], ty, NightShell.MUTED, false);
            } else {
                NightKit.dot(g, COLS[2], ty, 8, h.winnerColor());
                NightKit.cut(g, f, h.winnerName(), COLS[2] + 12, ty, COLS[3] - COLS[2] - 18, 0xFF000000 | h.winnerColor());
            }
            g.text(f, StatsFormat.duration(h.durationSec()), COLS[3], ty, NightShell.INK, false);
            g.text(f, String.valueOf(h.players()), COLS[4], ty, NightShell.INK, false);
            if (h.mine()) {
                NightKit.dot(g, NightKit.CR - 9, y + 6, 5, NightShell.GOLD & 0xFFFFFF);
                if (hover && mouseX >= NightKit.CR - 12) host.tooltip("Ты играл в этом матче");
            }
            String id = h.id();
            int vy = Math.max(y, top), vh = Math.min(y + ROW_H - 1, bottom) - vy;
            if (vh > 0) hits.add(x, vy, w, vh, () -> selected = id);
        }
        g.disableScissor();
        NightKit.scrollbar(g, NightKit.CR + 4, top, bottom, scroll.offset, rows * ROW_H);
        detail(g, host, current, mouseX, mouseY);
    }

    private void detail(GuiGraphicsExtractor g, NightSections.Host host, ItogiData.Header h, int mouseX, int mouseY) {
        var f = host.font();
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        NightKit.title(g, f, "Матч " + (h.startedAt() > 0 ? day(h.startedAt()) : ""), x, 86, w, NightShell.INK);
        if (h.startedAt() > 0) NightKit.small(g, f, "начался в " + time(h.startedAt()), x, 98, w, NightShell.MUTED);
        int y = 110;
        String goal = h.goal() == null || h.goal().isEmpty() ? "Бинго" : h.goal();
        Component line;
        if (h.winnerName() == null || h.winnerName().isEmpty()) {
            line = Component.literal(goal + " · без победителя, ").withColor(NightShell.MUTED & 0xFFFFFF)
                .append(Component.literal(StatsFormat.duration(h.durationSec())).withStyle(ChatFormatting.BOLD).withColor(NightShell.INK & 0xFFFFFF));
        } else {
            line = Component.literal(goal + " · победили ").withColor(NightShell.MUTED & 0xFFFFFF)
                .append(Component.literal(h.winnerName()).withStyle(ChatFormatting.BOLD).withColor(h.winnerColor() & 0xFFFFFF))
                .append(Component.literal(" за ").withColor(NightShell.MUTED & 0xFFFFFF))
                .append(Component.literal(StatsFormat.duration(h.durationSec())).withStyle(ChatFormatting.BOLD).withColor(NightShell.INK & 0xFFFFFF));
        }
        for (var seq : f.split(line, w)) {
            g.text(f, seq, x, y, NightShell.MUTED, false);
            y += 10;
        }
        y += 3;
        g.text(f, h.players() + " " + NightKit.plural(h.players(), "игрок", "игрока", "игроков") + (h.mine() ? " · ты играл" : ""),
            x, y, NightShell.MUTED, false);
        y += 16;
        boolean can = host.view() != null;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 20;
        NightShell.button(g, f, x, y, w, 20, "Открыть итоги", NightShell.Style.PRIMARY, can, hover && can);
        String id = h.id();
        if (can) hits.add(x, y, w, 20, () -> host.view().openHistoryMatch(id));
        NightKit.wrap(g, f, "Итоги, награды, карта, статистика и хроника этого матча.", x, y + 26, w, NightShell.MUTED, 3);
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (mx >= NightKit.SPLIT || my < ROWS_Y || my >= NightKit.BOTTOM) return false;
        return scroll.wheel(amount, ROW_H * 2, rows * ROW_H, NightKit.BOTTOM - ROWS_Y);
    }

    @Override
    public boolean key(NightSections.Host host, net.minecraft.client.input.KeyEvent e) {
        var index = ItogiStore.index();
        if (index == null || index.matches().isEmpty()) return false;
        List<ItogiData.Header> list = index.matches();
        int at = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(selected)) at = i;
        switch (e.key()) {
            case InputConstants.KEY_UP, InputConstants.KEY_DOWN -> {
                at = Math.clamp(at + (e.key() == InputConstants.KEY_UP ? -1 : 1), 0, list.size() - 1);
                selected = list.get(at).id();
                int y = at * ROW_H, view = NightKit.BOTTOM - ROWS_Y;
                if (y < scroll.offset) scroll.offset = y;
                else if (y + ROW_H > scroll.offset + view) scroll.offset = y + ROW_H - view;
                return true;
            }
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (host.view() == null) return false;
                host.view().openHistoryMatch(list.get(at).id());
                return true;
            }
            default -> {
                return false;
            }
        }
    }
}
