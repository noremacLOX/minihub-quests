package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Награды (prototype V.awards): the joke nominations of the match as tiles, the winners on the right. */
final class NightAwardsPage implements NightSections.Page {
    private static final int TILE_W = 165, TILE_H = 36, GAP = 6, TOP = 84;

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private ItogiData.Match cached;
    private List<NominationsCore.Nomination> noms = List.of();
    private String podium = "-";
    private int selected;
    private int content;

    @Override public String title() { return "Награды"; }
    @Override public String icon() { return "nominations"; }
    @Override public boolean available(NightSections.Host host) { return NightAfterPages.matchAvailable(host); }
    @Override public String hint(NightSections.Host host) { return "Награды придумывает мод по статистике матча"; }

    @Override
    public void reset(NightSections.Host host) {
        scroll.offset = 0;
        cached = null;
    }

    private static String entityName(String id) {
        try {
            var key = Identifier.tryParse(id);
            return key == null ? id : BuiltInRegistries.ENTITY_TYPE.getValue(key).getDescription().getString();
        } catch (RuntimeException e) {
            return id;
        }
    }

    private void build(ItogiData.Match m) {
        cached = m;
        selected = 0;
        try {
            noms = List.copyOf(NominationsCore.nominations(NominationsCore.entries(m, false),
                (kind, id) -> "mob".equals(kind) ? entityName(id) : NightAfterPages.cellName(id)));
        } catch (RuntimeException e) {
            noms = List.of();
        }
        try {
            boolean teams = m.teams() != null && !m.teams().isEmpty();
            var top = NominationsCore.podium(NominationsCore.entries(m, teams));
            var parts = new ArrayList<String>();
            for (int i = 0; i < top.size(); i++) parts.add((i + 1) + ". " + top.get(i).name());
            podium = parts.isEmpty() ? "-" : String.join("  ", parts);
        } catch (RuntimeException e) {
            podium = "-";
        }
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        Font f = host.font();
        var view = host.view();
        var m = view == null ? null : view.match();
        if (m == null) {
            NightAfterPages.drawLoading(g, f, view);
            return;
        }
        if (m != cached) build(m);
        NightKit.strip(g, f, List.of(new NightKit.Kpi("Наград за матч", String.valueOf(noms.size()), 0),
            new NightKit.Kpi("Пьедестал", podium, 0)));
        NightKit.split(g);
        if (noms.isEmpty()) {
            NightKit.empty(g, f, "В этом матче наград нет: никто не набрал статистики", NightKit.CX, NightKit.BODY_Y, NightKit.CR - NightKit.CX, 120);
            return;
        }
        selected = Math.clamp(selected, 0, noms.size() - 1);
        int bottom = NightKit.BOTTOM - 2;
        int rows = (noms.size() + 1) / 2;
        content = rows * (TILE_H + GAP) - GAP;
        scroll.clamp(content, bottom - TOP);
        g.enableScissor(NightKit.CX, TOP - 2, NightKit.CR + 4, bottom);
        for (int i = 0; i < noms.size(); i++) {
            var n = noms.get(i);
            int x = NightKit.CX + (i % 2) * (TILE_W + GAP);
            int y = TOP + (i / 2) * (TILE_H + GAP) - scroll.offset;
            if (y + TILE_H < TOP || y > bottom) continue;
            boolean hover = my >= TOP && my < bottom && NightAfterPages.over(mx, my, x, y, TILE_W, TILE_H);
            NightKit.tile(g, x, y, TILE_W, TILE_H, i == selected, hover, false);
            NightKit.iconBox(g, x + 6, y + 6, 24);
            NightAfterPages.item(g, NightAfterPages.cellStack(n.icon()), x + 10, y + 10, 16);
            NightKit.title(g, f, n.title(), x + 36, y + 7, TILE_W - 42, NightShell.GOLD);
            NightKit.small(g, f, NominationsCore.names(n.winners()) + " · " + n.value(), x + 36, y + 21, TILE_W - 42, NightShell.MUTED);
            final int index = i;
            if (y >= TOP - TILE_H && y < bottom) hits.add(x, Math.max(y, TOP), TILE_W, Math.min(y + TILE_H, bottom) - Math.max(y, TOP), () -> selected = index);
        }
        g.disableScissor();
        NightAfterPages.scrollBar(g, NightKit.CR + 4, TOP, bottom - TOP, content, bottom - TOP, scroll.offset);
        drawDetail(g, host, f, noms.get(selected), mx, my);
    }

    private void drawDetail(GuiGraphicsExtractor g, NightSections.Host host, Font f, NominationsCore.Nomination n, int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = NightKit.BODY_Y + 8;
        NightKit.iconBox(g, x, y, 28);
        NightAfterPages.item(g, NightAfterPages.cellStack(n.icon()), x + 6, y + 6, 16);
        NightKit.title(g, f, n.title(), x + 34, y + 10, w - 34, NightShell.GOLD);
        y += 36;
        int shown = 0;
        for (var e : n.winners()) {
            if (shown == 4) {
                NightKit.small(g, f, "и ещё " + (n.winners().size() - 4), x, y + 2, w, NightShell.MUTED);
                y += 12;
                break;
            }
            if (e.head() != null) NightAfterPages.head(g, host, e.head(), x + 1, y + 1, 14);
            else NightKit.dot(g, x, y, 16, e.color());
            NightKit.title(g, f, e.name(), x + 22, y + 4, w - 22, NightAfterPages.opaque(e.color()));
            y += 20;
            shown++;
        }
        y = NightKit.wrap(g, f, n.value(), x, y + 2, w, NightShell.INK, 3) + 6;
        y = NightKit.wrap(g, f, "Награды шуточные и раздаются всем, а не только победителям.", x, y, w, NightShell.MUTED, 4) + 8;
        NightAfterPages.button(g, f, hits, x, Math.min(y, NightKit.BOTTOM - 22), w, 18, "Подробнее", NightShell.Style.PLAIN, true, mx, my,
            () -> host.openLegacy("nominations"));
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (mx >= NightKit.SPLIT || my < NightKit.BODY_Y) return false;
        return scroll.wheel(amount, TILE_H + GAP, content, NightKit.BOTTOM - 2 - TOP);
    }

    @Override
    public boolean key(NightSections.Host host, net.minecraft.client.input.KeyEvent e) {
        if (noms.isEmpty()) return false;
        int k = e.key();
        int step = k == com.mojang.blaze3d.platform.InputConstants.KEY_LEFT ? -1 : k == com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT ? 1
            : k == com.mojang.blaze3d.platform.InputConstants.KEY_UP ? -2 : k == com.mojang.blaze3d.platform.InputConstants.KEY_DOWN ? 2 : 0;
        if (step == 0) return false;
        selected = Math.clamp(selected + step, 0, noms.size() - 1);
        return true;
    }
}
