package dev.minihub.questshud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/**
 * Карта (prototype V.map): the team legend in the strip, the body is the screen's own {@link MapPanel} (the same
 * instance openMapAt / jumpTo drive), so replay, layers and the legend keep working as before.
 */
final class NightMapPage implements NightSections.Page {
    private static final int X = 4, Y = NightKit.BODY_Y + 2, W = 558, H = NightKit.BOTTOM - NightKit.BODY_Y - 4;

    @Override public String title() { return "Карта"; }
    @Override public String icon() { return "map"; }
    @Override public String hint(NightSections.Host host) { return "Колесо: масштаб · тяни мышью · пробел: повтор матча"; }

    @Override
    public boolean available(NightSections.Host host) {
        return NightAfterPages.matchAvailable(host) && host.legacy("map") != null;
    }

    private static ItogiPanel map(NightSections.Host host) {
        return host.view() == null ? null : host.legacy("map");
    }

    private static boolean ready(NightSections.Host host) {
        return map(host) != null && host.view().match() != null;
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        Font f = host.font();
        var view = host.view();
        var m = view == null ? null : view.match();
        if (m == null) {
            NightAfterPages.drawLoading(g, f, view);
            return;
        }
        NightKit.stripLine(g);
        // legend: one static chip per team (players when the match had no teams)
        int x = NightKit.CX, y = 48;
        boolean teams = m.teams() != null && !m.teams().isEmpty();
        int count = teams ? m.teams().size() : m.players() == null ? 0 : m.players().size();
        for (int i = 0; i < count; i++) {
            String name = teams ? m.teams().get(i).name() : m.players().get(i).name();
            int color = teams ? m.teams().get(i).color() : m.players().get(i).color();
            int w = f.width(name) + 22;
            if (x + w > NightKit.DR) {
                NightKit.small(g, f, "+" + (count - i), x, y + 3, 30, NightShell.MUTED);
                break;
            }
            x += NightAfterPages.legendChip(g, f, x, y, name, color) + 5;
        }
        var map = map(host);
        if (map == null) {
            NightKit.empty(g, f, "Карта недоступна", 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        map.extract(g, view, X, Y, W, H, mx, my, tick);
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return ready(host) && map(host).click(host.view(), mx, my, button);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        return ready(host) && map(host).scroll(host.view(), mx, my, amount);
    }

    @Override
    public boolean drag(NightSections.Host host, double mx, double my, double dx, double dy) {
        return ready(host) && map(host).drag(host.view(), mx, my, dx, dy);
    }

    @Override
    public boolean release(NightSections.Host host, double mx, double my) {
        return ready(host) && map(host).release(host.view(), mx, my);
    }

    @Override
    public boolean key(NightSections.Host host, KeyEvent e) {
        return ready(host) && map(host).key(host.view(), e);
    }

    @Override
    public boolean chars(NightSections.Host host, CharacterEvent e) {
        return ready(host) && map(host).chars(host.view(), e);
    }

    @Override
    public void reset(NightSections.Host host) {
        var map = map(host);
        if (map != null) map.reset(host.view());
    }
}
