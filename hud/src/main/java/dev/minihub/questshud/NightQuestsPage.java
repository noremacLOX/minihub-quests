package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.NightMatchPages.Kpi;
import dev.minihub.questwire.JournalState;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

/** "Задания" (prototype V.quests) inside the journal: counters, quest tiles with progress and the selected quest's details. */
final class NightQuestsPage implements NightSections.Page {
    private static final int TOP = 84, H = 30, STEP = 33;

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private String selected;
    private final NightSearch search = new NightSearch(() -> scroll.offset = 0);
    @Override public NightSearch search() { return search; }

    private List<JournalState.Card> filtered(JournalState data) {
        return data.quests().stream().filter(c -> search.matches(c.title())).toList();
    }

    @Override public String title() { return "Задания"; }
    @Override public String icon() { return BingoTabs.ICON_QUESTS; }

    @Override public boolean available(NightSections.Host host) { return host.journal() != null; }

    @Override
    public void reset(NightSections.Host host) {
        scroll.offset = 0;
        search.reset();
        selected = null;
    }

    @Override public String hint(NightSections.Host host) { return "Задания дают монеты · монеты тратятся в магазине"; }

    private static boolean teamMode(JournalState data) { return "По командам".equals(data.mode()); }

    /** Finished for this player: done, or (team mode) taken by a team. */
    private static boolean finished(JournalState data, JournalState.Card c) {
        return c.done() || teamMode(data) && !c.winner().isEmpty();
    }

    private JournalState.Card selectedCard(List<JournalState.Card> quests) {
        if (quests.isEmpty()) return null;
        for (var c : quests) if (c.id().equals(selected)) return c;
        selected = quests.get(0).id();
        return quests.get(0);
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        var font = host.font();
        var journal = host.journal();
        JournalState data = journal == null ? null : journal.data();
        if (data == null) {
            NightMatchPages.strip(g, font, List.of());
            NightKit.empty(g, font, "Задания загружаются…", 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var quests = data.quests();
        int done = 0, coins = 0;
        for (var c : quests) {
            if (finished(data, c)) done++;
            if (c.done()) coins += c.reward();
        }
        List<Kpi> kpis = new ArrayList<>();
        kpis.add(new Kpi("Выполнено", done + " из " + quests.size(), 0));
        kpis.add(new Kpi("Монет за задания", coins + " " + NightKit.plural(coins, "монета", "монеты", "монет"), NightShell.GOLD));
        if (!data.playing()) kpis.add(new Kpi("Статус", "До начала матча", NightShell.MUTED));
        NightMatchPages.strip(g, font, kpis);
        NightKit.split(g);
        quests = filtered(data);
        if (quests.isEmpty()) {
            String text = !search.empty() ? "Ничего не найдено" : data.questsAvailable() ? "Заданий пока нет" : "Задания в этой игре выключены";
            NightKit.empty(g, font, text, NightKit.CX, NightKit.BODY_Y, NightKit.CR - NightKit.CX, NightKit.BOTTOM - NightKit.BODY_Y);
            NightKit.empty(g, font, "Задания не влияют на победу. Это способ заработать монеты для магазина.",
                NightKit.DX, NightKit.BODY_Y, NightKit.DR - NightKit.DX, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var sel = selectedCard(quests);
        int content = quests.size() * STEP - (STEP - H);
        int view = NightKit.BOTTOM - TOP;
        scroll.clamp(content, view);
        g.enableScissor(0, TOP - 3, NightKit.SPLIT, NightKit.BOTTOM);
        for (int i = 0; i < quests.size(); i++) {
            var c = quests.get(i);
            int y = TOP + i * STEP - scroll.offset;
            if (y + H <= TOP - 3 || y >= NightKit.BOTTOM) continue;
            boolean over = my >= TOP && my < NightKit.BOTTOM && NightMatchPages.inside(mx, my, NightKit.CX, y, NightKit.CR - NightKit.CX, H);
            tile(g, host, font, data, c, NightKit.CX, y, NightKit.CR - NightKit.CX, c == sel, over);
            String id = c.id();
            hits.add(NightKit.CX, Math.max(y, TOP), NightKit.CR - NightKit.CX, Math.min(y + H, NightKit.BOTTOM) - Math.max(y, TOP),
                () -> selected = id);
        }
        g.disableScissor();
        NightMatchPages.scrollbar(g, NightKit.CR + 4, TOP, NightKit.BOTTOM, scroll.offset, content);
        detail(g, host, font, data, sel);
    }

    private static void art(GuiGraphicsExtractor g, NightSections.Host host, JournalState.Card c, int x, int y, int size) {
        var catalog = host.journal().catalog();
        String pack = catalog == null ? null : catalog.questArt().get(c.id());
        if (!NightMatchPages.packArt(g, host.minecraft(), pack, x, y, size)) JournalScreen.questArt(g, c.id(), c.icon(), x, y, size);
    }

    private static void tile(GuiGraphicsExtractor g, NightSections.Host host, Font font, JournalState data, JournalState.Card c,
            int x, int y, int w, boolean selected, boolean over) {
        NightKit.tile(g, x, y, w, H, selected, over, false);
        NightMatchPages.iconBox(g, x + 3, y + 2, 26);
        art(g, host, c, x + 5, y + 4, 22);
        boolean fin = finished(data, c);
        String count = c.goal() > 0 ? Math.min(c.progress(), c.goal()) + "/" + c.goal() : fin ? "готово" : "";
        int countW = font.width(count);
        int tx = x + 34;
        NightKit.title(g, font, c.title(), tx, y + 4, w - 34 - countW - 12, fin ? NightShell.MINT : NightShell.INK);
        String sub;
        if (!c.winner().isEmpty() && !c.done()) sub = teamMode(data) ? "Забрала команда " + c.winner() : "Первым выполнил " + c.winner();
        else sub = c.hint();
        NightKit.small(g, font, sub, tx, y + 14, w - 34 - countW - 12, NightShell.MUTED);
        double frac = c.goal() > 0 ? c.progress() / (double) c.goal() : fin ? 1 : 0;
        NightKit.bar(g, tx, y + 22, w - 34 - 44, 5, frac, fin ? NightShell.MINT : NightShell.GOLD);
        if (!count.isEmpty()) NightMatchPages.rightText(g, font, count, x + w - 6, y + 11, fin ? NightShell.MINT : NightShell.GOLD);
    }

    private static void detail(GuiGraphicsExtractor g, NightSections.Host host, Font font, JournalState data, JournalState.Card c) {
        if (c == null) return;
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        NightMatchPages.iconBox(g, x, 82, 28);
        art(g, host, c, x + 2, 84, 24);
        int ty = NightKit.lines(font, c.title(), w - 34).size() > 1 ? 85 : 92;
        if (ty == 85) NightKit.wrap(g, font, c.title(), x + 34, 84, w - 34, NightShell.INK, 2);
        else NightKit.title(g, font, c.title(), x + 34, ty, w - 34, NightShell.INK);
        int y = NightKit.wrap(g, font, c.hint(), x, 116, w, NightShell.MUTED, 4) + 6;
        g.text(font, "Награда", x, y, NightShell.MUTED, false);
        int cx = x + font.width("Награда") + 5;
        JournalScreen.coin(g, cx, y - 1);
        g.text(font, NightMatchPages.bold(String.valueOf(c.reward())), cx + 12, y, NightShell.GOLD, false);
        y += 13;
        if (c.goal() > 0) {
            String unit = c.unit() == null || c.unit().isBlank() ? "" : " " + c.unit();
            g.text(font, Math.min(c.progress(), c.goal()) + " из " + c.goal() + unit, x, y, NightShell.INK, false);
            y += 11;
            NightKit.bar(g, x, y, w, 6, c.progress() / (double) c.goal(), c.done() ? NightShell.MINT : NightShell.GOLD);
            y += 11;
        }
        String status;
        int color;
        if (c.done()) { status = "Выполнено, монеты начислены"; color = NightShell.MINT; }
        else if (!c.winner().isEmpty()) {
            status = (teamMode(data) ? "Выполнено командой " : "Первым выполнил ") + c.winner();
            color = NightShell.SKY;
        } else if (data.playing()) { status = "В процессе"; color = NightShell.MUTED; }
        else { status = "Ждёт начала матча"; color = NightShell.MUTED; }
        y = NightKit.wrap(g, font, status, x, y, w, color, 2) + 6;
        y = NightKit.wrap(g, font, "Задания не влияют на победу. Это способ заработать монеты для магазина.", x, y, w, NightShell.MUTED, 3);
        if (!data.playing()) NightKit.wrap(g, font, "Выполнение доступно во время матча", x, Math.max(y + 6, 296), w, NightShell.GOLD, 2);
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        var journal = host.journal();
        if (journal == null || journal.data() == null || mx >= NightKit.SPLIT) return false;
        int n = filtered(journal.data()).size();
        return scroll.wheel(amount, STEP, n * STEP - (STEP - H), NightKit.BOTTOM - TOP);
    }

    @Override
    public boolean key(NightSections.Host host, KeyEvent e) {
        int dir = switch (e.key()) {
            case InputConstants.KEY_UP -> -1;
            case InputConstants.KEY_DOWN -> 1;
            default -> 0;
        };
        var journal = host.journal();
        if (dir == 0 || journal == null || journal.data() == null) return false;
        var quests = filtered(journal.data());
        if (quests.isEmpty()) return false;
        var cur = selectedCard(quests);
        int index = Math.clamp(quests.indexOf(cur) + dir, 0, quests.size() - 1);
        selected = quests.get(index).id();
        int y = index * STEP;
        int view = NightKit.BOTTOM - TOP;
        if (y < scroll.offset) scroll.offset = y;
        else if (y + H > scroll.offset + view) scroll.offset = y + H - view;
        return true;
    }
}
