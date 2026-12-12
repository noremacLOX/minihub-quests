package dev.minihub.questshud;

import dev.minihub.questwire.StarterKit;
import java.util.ArrayList;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Local draft. Changes are sent in one server-validated option only on save. */
final class NightLoadout {
    private static final String[] GROUPS = {"Все", "Инструменты", "Еда", "Блоки", "Броня", "Разное"};
    private static final String[] PRESETS = {"none", "tools", "food", "fast"};
    private static final String[] NAMES = {"Нет", "Инструменты", "Еда", "Быстрый старт"};
    private final ArrayList<StarterKit.Slot> slots = new ArrayList<>();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    final NightSearch search = new NightSearch(() -> scroll.offset = 0);
    private final boolean expanded;
    private boolean repeat;
    private int selected, group, paletteTop, paletteHeight;

    NightLoadout(String code, boolean expanded) {
        this.expanded = expanded;
        repeat = StarterKit.repeats(code);
        load(code);
    }

    private void load(String code) {
        slots.clear();
        slots.addAll(StarterKit.decode(code));
        selected = 0;
    }

    private void add(int index) {
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).index() == index) {
                selected = i;
                return;
            }
        }
        if (slots.size() >= StarterKit.CAPACITY) return;
        selected = slots.size();
        slots.add(new StarterKit.Slot(index, StarterKit.ITEMS.get(index).count()));
    }

    void draw(GuiGraphicsExtractor g, NightSections.Host host, NightKit.Hits hits, int mx, int my, Runnable cancel, Consumer<String> save) {
        Font f = host.font();
        NightKit.stripLine(g);
        NightKit.split(g);
        NightAfterPages.button(g, f, hits, 9, 43, 95, 22, "К настройкам", NightShell.Style.PLAIN, true, mx, my, cancel);
        NightShell.heading(g, f, "Стартовый набор", 114, 44, NightShell.GOLD);
        NightKit.small(g, f, slots.size() + " из 27 ячеек", 115, 56, 114, NightShell.MUTED);
        int x = 235;
        for (int i = 0; i < NAMES.length; i++) {
            String id = PRESETS[i];
            int w = f.width(NAMES[i]) + 13;
            NightAfterPages.button(g, f, hits, x, 44, w, 20, NAMES[i],
                slots.equals(StarterKit.decode(id)) ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, true, mx, my, () -> load(id));
            x += w + 3;
        }
        for (int i = 0; i < StarterKit.CAPACITY; i++) {
            int dx = 10 + i % 9 * 37, dy = 86 + i / 9 * 36;
            boolean hover = i < slots.size() && NightAfterPages.over(mx, my, dx, dy, 35, 34);
            NightKit.well(g, dx, dy, 35, 34, hover || i == selected && i < slots.size());
            if (i >= slots.size()) continue;
            var slot = slots.get(i);
            NightKit.item(g, "minecraft:" + slot.item().id(), dx + 5, dy + 4, 24);
            String n = "" + slot.count();
            if (slot.count() > 1) g.text(f, n, dx + 31 - f.width(n), dy + 22, NightShell.INK, true);
            if (hover) host.tooltip(slot.item().label());
            int at = i;
            hits.add(dx, dy, 35, 34, () -> selected = at);
        }
        if (!slots.isEmpty()) {
            var slot = slots.get(selected);
            NightKit.title(g, f, slot.item().label() + " · " + slot.count() + " шт.", 10, 203, 330, NightShell.INK);
            x = 10;
            int max = StarterKit.max(slot.index());
            for (int n : new int[]{-1, 0, 1, 16, 64}) {
                int target = Math.clamp(n == -1 ? slot.count() - 1 : n == 0 ? slot.count() + 1 : n, 1, max);
                String label = n == -1 ? "-" : n == 0 ? "+" : "" + n;
                NightAfterPages.button(g, f, hits, x, 217, 34, 20, label, NightShell.Style.PLAIN, target != slot.count() && n <= max,
                    mx, my, () -> slots.set(selected, new StarterKit.Slot(slot.index(), target)));
                x += 37;
            }
            NightAfterPages.button(g, f, hits, 248, 217, 94, 20, "Удалить", NightShell.Style.DANGER, true, mx, my, () -> {
                slots.remove(selected);
                selected = Math.max(0, selected - 1);
            });
        } else NightKit.wrap(g, f, "Выбери предметы справа или готовый набор сверху.", 10, 204, 330, NightShell.MUTED, 2);
        if (expanded) NightAfterPages.button(g, f, hits, 10, 246, 145, 19, repeat ? "Пополнение · Вкл" : "Пополнение · Выкл",
            repeat ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, true, mx, my, () -> repeat = !repeat);
        String hint = repeat ? "В матче предметы пополняются до заданного количества."
            : "Набор выдаётся один раз в начале матча.";
        NightKit.wrap(g, f, hint, 10, expanded ? 271 : 250, 330, NightShell.MUTED, 2);
        NightAfterPages.button(g, f, hits, 10, 291, 161, 23, "Отмена", NightShell.Style.PLAIN, true, mx, my, cancel);
        NightAfterPages.button(g, f, hits, 177, 291, 165, 23, "Сохранить набор", NightShell.Style.PRIMARY, true, mx, my,
            () -> save.accept(StarterKit.encode(slots, repeat)));

        int dx = NightKit.DX, dy = 100;
        NightShell.heading(g, f, "Предметы", dx, 86, NightShell.MUTED);
        for (int i = 0; i < GROUPS.length; i++) {
            int w = f.width(GROUPS[i]) + 11;
            if (dx + w > NightKit.DR) { dx = NightKit.DX; dy += 20; }
            int id = i;
            NightAfterPages.button(g, f, hits, dx, dy, w, 18, GROUPS[i], group == i ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN,
                true, mx, my, () -> {
                    group = id;
                    scroll.offset = 0;
                });
            dx += w + 2;
        }
        var visible = new ArrayList<Integer>();
        int limit = expanded ? StarterKit.ITEMS.size() : 27;
        for (int i = 0; i < limit; i++) {
            var item = StarterKit.ITEMS.get(i);
            if ((group == 0 || item.group() == group) && search.matches(item.label() + " " + item.id())) visible.add(i);
        }
        paletteTop = dy + 25;
        paletteHeight = (visible.size() + 5) / 6 * 30;
        int bottom = NightKit.BOTTOM - 5;
        int view = bottom - paletteTop;
        scroll.clamp(paletteHeight, view);
        g.enableScissor(NightKit.DX, paletteTop, NightKit.DR, bottom);
        for (int at = 0; at < visible.size(); at++) {
            int id = visible.get(at);
            var item = StarterKit.ITEMS.get(id);
            int sx = NightKit.DX + at % 6 * 31, sy = paletteTop + at / 6 * 30 - scroll.offset;
            int top = Math.max(sy, paletteTop);
            int height = Math.min(sy + 28, bottom) - top;
            if (height <= 0) continue;
            boolean hover = NightAfterPages.over(mx, my, sx, top, 29, height);
            NightKit.well(g, sx, sy, 29, 28, hover || slots.stream().anyMatch(slot -> slot.index() == id));
            NightKit.item(g, "minecraft:" + item.id(), sx + 4, sy + 4, 20);
            hits.add(sx, top, 29, height, () -> add(id));
            if (hover) host.tooltip(item.label());
        }
        g.disableScissor();
        NightAfterPages.scrollBar(g, NightKit.DR - 2, paletteTop, view, paletteHeight, view, scroll.offset);
        if (visible.isEmpty()) NightKit.wrap(g, f, "Ничего не найдено", NightKit.DX, paletteTop + 4, 190, NightShell.MUTED, 2);
    }

    boolean wheel(double x, double y, double amount) {
        int bottom = NightKit.BOTTOM - 5;
        return x >= NightKit.SPLIT && y >= paletteTop && y < bottom
            && scroll.wheel(amount, 30, paletteHeight, bottom - paletteTop);
    }
}
