package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.PersonaWire;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Персонализация: titles, nickname colours and effects in the folder and in-page tabs.
 */
final class NightPersonaPage implements NightSections.Page {
    private enum Tab { TITLE, EFFECT, COLOR, WIN, SOUND }

    private static final int TILE_W = 108, TILE_H = 30, GAP = 6, CHIPS_Y = 84, LIST_Y = 102;

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private Tab tab = Tab.TITLE;
    private String titleSel;
    private String colorSel;
    private int contentH;
    /** Top of the list column: LIST_Y under the tab chips, CHIPS_Y while the rail lists the tabs. */

    @Override public String title() { return "Персонализация"; }
    @Override public String icon() { return "effects"; }
    @Override public boolean available(NightSections.Host host) { return PersonaClient.supported(); }
    @Override public String hint(NightSections.Host host) { return "Всё это только для красоты и на игру не влияет"; }

    @Override
    public void reset(NightSections.Host host) {
        scroll.offset = 0;
        PersonaClient.request();
    }

    // ---- sub-sections ----

    private static String label(Tab t) {
        return switch (t) {
            case TITLE -> "Титул";
            case COLOR -> "Цвет ника";
            case EFFECT -> "Эффект";
            case WIN -> "Победа";
            case SOUND -> "Звук клетки";
        };
    }

    private static String tabIcon(Tab t) {
        return switch (t) {
            case TITLE -> "medal";
            case COLOR -> "theme";
            case EFFECT -> "effects";
            case WIN -> "medal";
            case SOUND -> "bell";
        };
    }

    @Override
    public java.util.List<NightSections.Sub> subs(NightSections.Host host) {
        var out = new ArrayList<NightSections.Sub>();
        for (var t : Tab.values()) out.add(new NightSections.Sub(t.name(), tabIcon(t), label(t)));
        return out;
    }

    @Override public String sub(NightSections.Host host) { return tab.name(); }

    @Override
    public void openSub(NightSections.Host host, String id) {
        for (var t : Tab.values()) if (t.name().equals(id)) open(t);
    }

    private void open(Tab t) {
        if (tab == t) return;
        tab = t;
        preview = -1;
        scroll.offset = 0;
    }

    private static String fmt(PersonaWire.TitleRow row, long value) {
        return row.distance() ? StatsFormat.distance(value) : StatsFormat.grouped(value);
    }

    private static String wornName(PersonaWire.State s) {
        for (var row : s.titles()) if (row.id().equals(s.title())) return row.name();
        return "";
    }

    private static PersonaWire.ColorRow color(PersonaWire.State s, String id) {
        for (var c : s.colors()) if (c.id().equals(id)) return c;
        return null;
    }

    private static int nickRgb(PersonaWire.State s) {
        var c = color(s, s.color());
        return c == null ? NightShell.INK : 0xFF000000 | c.rgb();
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mouseX, int mouseY, float tick) {
        hits.clear();
        var f = host.font();
        var s = PersonaClient.state();
        if (s == null) {
            NightKit.stripLine(g);
            NightKit.empty(g, f, PersonaClient.supported() ? "Загрузка..." : "Нужен обновлённый сервер MiniHub Quests", 0,
                NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var nick = color(s, s.color());
        String worn = wornName(s);
        var kpis = new ArrayList<NightKit.Kpi>();
        kpis.add(new NightKit.Kpi("Титул", worn.isEmpty() ? "не надет" : worn, worn.isEmpty() ? 0 : NightShell.GOLD & 0xFFFFFF));
        kpis.add(new NightKit.Kpi("Цвет ника", nick == null ? "Обычный" : nick.name(), nick == null ? 0 : nick.rgb() & 0xFFFFFF));
        if (tab == Tab.TITLE) {
            int mine = 0;
            for (var row : s.titles()) if (row.mine()) mine++;
            kpis.add(new NightKit.Kpi("Твоих титулов", mine + " из " + s.titles().size(), 0));
        }
        NightKit.strip(g, f, kpis);
        NightKit.split(g);
        int cx = NightKit.CX;
        for (var t : Tab.values()) {
            String label = label(t);
            int w = NightKit.chipWidth(f, label);
            boolean hover = mouseX >= cx && mouseX < cx + w && mouseY >= CHIPS_Y && mouseY < CHIPS_Y + 13;
            NightKit.chip(g, f, cx, CHIPS_Y, label, tab == t, hover);
            hits.add(cx, CHIPS_Y, w, 13, () -> open(t));
            cx += w + 4;
        }
        switch (tab) {
            case TITLE -> titles(g, host, s, mouseX, mouseY);
            case COLOR -> colors(g, host, s, mouseX, mouseY);
            case EFFECT -> effects(g, host, mouseX, mouseY);
            case WIN, SOUND -> celebration(g, host, mouseX, mouseY);
        }
    }

    // ---- titles ----

    private static String tileState(PersonaWire.State s, PersonaWire.TitleRow row) {
        if (row.id().equals(s.title())) return "надет";
        if (row.mine()) return row.permanent() ? "получен" : "ты топ-1";
        if (row.permanent()) return row.rule();
        return row.holderName().isEmpty() ? "свободен" : "у " + row.holderName();
    }

    private void titles(GuiGraphicsExtractor g, NightSections.Host host, PersonaWire.State s, int mouseX, int mouseY) {
        var f = host.font();
        PersonaWire.TitleRow current = null;
        for (var row : s.titles()) if (row.id().equals(titleSel)) current = row;
        if (current == null && !s.titles().isEmpty()) {
            for (var row : s.titles()) if (row.id().equals(s.title())) current = row;
            if (current == null) current = s.titles().get(0);
            titleSel = current.id();
        }
        // the note about the match minimum takes the last 13 px: the list (drawing, scroll, hits) ends above it
        boolean note = s.myMatches() < s.minMatches();
        int top = LIST_Y, bottom = NightKit.BOTTOM - (note ? 13 : 0);
        scroll.clamp(contentH, bottom - top);
        g.enableScissor(0, top, NightKit.SPLIT, bottom);
        int y = top + 2 - scroll.offset;
        for (int pass = 0; pass < 2; pass++) {
            boolean permanent = pass == 1;
            var group = s.titles().stream().filter(r -> r.permanent() == permanent).toList();
            if (group.isEmpty()) continue;
            NightShell.heading(g, f, permanent ? "Навсегда: за достижение" : "Переходящие: у лучшего за все матчи", NightKit.CX, y, NightShell.MUTED);
            y += 12;
            for (int i = 0; i < group.size(); i++) {
                var row = group.get(i);
                int tx = NightKit.CX + i % 3 * (TILE_W + GAP);
                int ty = y + i / 3 * (TILE_H + GAP);
                boolean worn = row.id().equals(s.title());
                String st = tileState(s, row);
                tileBox(g, host, tx, ty, row.id().equals(titleSel), !row.mine(), mouseX, mouseY, top, bottom);
                iconBox(g, tx + 5, ty + 5, permanent ? "tasks" : "medal", 0);
                NightKit.title(g, f, row.name(), tx + 28, ty + 6, TILE_W - 32, NightShell.INK);
                NightKit.small(g, f, st, tx + 28, ty + 18, TILE_W - 32, worn ? NightShell.GOLD : NightShell.MUTED);
                String id = row.id();
                addHit(tx, ty, TILE_W, TILE_H, top, bottom, () -> titleSel = id);
            }
            y += (group.size() + 2) / 3 * (TILE_H + GAP) + 6;
        }
        if (s.titles().isEmpty()) {
            NightKit.empty(g, f, "Титулов на сервере пока нет", NightKit.CX, y, NightKit.CR - NightKit.CX, 40);
            y += 40;
        }
        g.disableScissor();
        contentH = y + scroll.offset - top;
        NightKit.scrollbar(g, NightKit.CR + 4, top, bottom, scroll.offset, contentH);
        if (note) {
            // the rule that blocks the top titles, at the bottom of the list column
            String text = "Переходящие титулы выдаются после " + s.minMatches() + " матчей · у тебя " + s.myMatches();
            g.fill(NightKit.CX - 2, bottom, NightKit.CR + 2, bottom + 13, 0xE612102A);
            NightKit.small(g, f, text, NightKit.CX, bottom + 3, NightKit.CR - NightKit.CX, NightShell.MUTED);
        }
        if (current != null) titleDetail(g, host, s, current, mouseX, mouseY);
    }

    private void titleDetail(GuiGraphicsExtractor g, NightSections.Host host, PersonaWire.State s, PersonaWire.TitleRow row,
            int mouseX, int mouseY) {
        var f = host.font();
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        NightKit.title(g, f, "[" + row.name() + "]", x, 86, w, NightShell.GOLD);
        String about = row.permanent() ? row.rule() + ". Этот титул остаётся навсегда."
            : row.rule() + " за все матчи. Титул у того, кто на первом месте, и переходит, если тебя обгонят.";
        int y = NightKit.wrap(g, f, about, x, 99, w, NightShell.MUTED, 4) + 3;
        double ratio;
        if (row.permanent()) {
            y = line(g, f, "У тебя ", fmt(row, row.myValue()) + " из " + fmt(row, row.goal()), x, y, w);
            ratio = row.goal() > 0 ? row.myValue() / (double) row.goal() : 0;
        } else if (row.mine()) {
            y = line(g, f, "Ты первый: ", fmt(row, row.myValue()), x, y, w);
            ratio = 1;
        } else {
            if (row.holderName().isEmpty()) y = line(g, f, "", "Пока никто не занял", x, y, w);
            else y = line(g, f, "Сейчас у " + row.holderName() + ": ", fmt(row, row.holderValue()), x, y, w);
            long gap = Math.max(0, row.holderValue() - row.myValue());
            y = line(g, f, "У тебя: ", fmt(row, row.myValue()) + (gap > 0 ? ", не хватает " + fmt(row, gap) : ""), x, y, w);
            ratio = row.holderValue() > 0 ? row.myValue() / (double) row.holderValue() : 0;
        }
        NightKit.bar(g, x, y + 1, w, 8, ratio, NightShell.GOLD);
        y += 14;
        boolean worn = row.id().equals(s.title());
        int bw = w - 50;
        boolean hover = over(mouseX, mouseY, x, y, bw, 18);
        if (row.mine()) {
            NightShell.button(g, f, x, y, bw, 18, worn ? "Снять" : "Надеть", worn ? NightShell.Style.PLAIN : NightShell.Style.PRIMARY, true, hover);
            String id = row.id();
            hits.add(x, y, bw, 18, () -> PersonaClient.choose(worn ? "" : id, PersonaWire.KEEP));
        } else {
            NightShell.button(g, f, x, y, bw, 18, row.permanent() ? "Ещё не получен" : "Титул у другого игрока", NightShell.Style.PLAIN, false, false);
        }
        boolean autoHover = over(mouseX, mouseY, x + bw + 4, y, 46, 18);
        NightShell.button(g, f, x + bw + 4, y, 46, 18, "Авто", s.auto() ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, true, autoHover);
        hits.add(x + bw + 4, y, 46, 18, () -> PersonaClient.choose(PersonaWire.AUTO, PersonaWire.KEEP));
        if (autoHover) host.tooltip("Титул выбирается сам: первый из твоих");
        seen(g, host, s, x, y + 26, w);
    }

    // ---- nick colour ----

    private void colors(GuiGraphicsExtractor g, NightSections.Host host, PersonaWire.State s, int mouseX, int mouseY) {
        var f = host.font();
        var list = new ArrayList<PersonaWire.ColorRow>();
        list.add(new PersonaWire.ColorRow("", "Обычный", NightShell.INK & 0xFFFFFF, true, ""));
        list.addAll(s.colors());
        if (colorSel == null || list.stream().noneMatch(c -> c.id().equals(colorSel))) colorSel = s.color();
        int top = LIST_Y, bottom = NightKit.BOTTOM;
        scroll.clamp(contentH, bottom - top);
        g.enableScissor(0, top, NightKit.SPLIT, bottom);
        int y = top + 2 - scroll.offset;
        for (int i = 0; i < list.size(); i++) {
            var c = list.get(i);
            int tx = NightKit.CX + i % 3 * (TILE_W + GAP);
            int ty = y + i / 3 * (TILE_H + GAP);
            boolean chosen = c.id().equals(s.color());
            tileBox(g, host, tx, ty, c.id().equals(colorSel), !c.unlocked(), mouseX, mouseY, top, bottom);
            iconBox(g, tx + 5, ty + 5, null, 0xFF000000 | c.rgb());
            NightKit.title(g, f, c.name(), tx + 28, ty + 6, TILE_W - 32, NightShell.INK);
            String st = chosen ? "выбрано" : c.unlocked() ? "открыто" : "за: " + c.unlock();
            NightKit.small(g, f, st, tx + 28, ty + 18, TILE_W - 32, chosen ? NightShell.GOLD : NightShell.MUTED);
            String id = c.id();
            addHit(tx, ty, TILE_W, TILE_H, top, bottom, () -> colorSel = id);
        }
        y += (list.size() + 2) / 3 * (TILE_H + GAP);
        g.disableScissor();
        contentH = y + scroll.offset - top;
        NightKit.scrollbar(g, NightKit.CR + 4, top, bottom, scroll.offset, contentH);
        PersonaWire.ColorRow current = list.get(0);
        for (var c : list) if (c.id().equals(colorSel)) current = c;
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        NightKit.title(g, f, current.name(), x, 86, w, 0xFF000000 | current.rgb());
        int dy = NightKit.wrap(g, f, "Цвет твоего ника в чате, в списке игроков и над головой. В команде остаётся цвет команды.",
            x, 99, w, NightShell.MUTED, 4) + 3;
        if (!current.unlock().isEmpty()) dy = line(g, f, "Открывается за: ", current.unlock(), x, dy, w);
        boolean chosen = current.id().equals(s.color());
        boolean hover = over(mouseX, mouseY, x, dy, w, 18);
        if (current.unlocked()) {
            NightShell.button(g, f, x, dy, w, 18, chosen ? "Уже выбрано" : "Выбрать", NightShell.Style.PRIMARY, !chosen, hover && !chosen);
            String id = current.id();
            if (!chosen) hits.add(x, dy, w, 18, () -> PersonaClient.choose(PersonaWire.KEEP, id));
        } else NightShell.button(g, f, x, dy, w, 18, "Ещё не открыто", NightShell.Style.PLAIN, false, false);
        seen(g, host, s, x, dy + 26, w);
    }

    // ---- effects ----

    private void effects(GuiGraphicsExtractor g, NightSections.Host host, int mouseX, int mouseY) {
        var f = host.font();
        int x = NightKit.CX, w = NightKit.CR - NightKit.CX;
        int y = NightKit.wrap(g, f, "Эффект вокруг игрока: пламя, ноты, снежинки и другие. Его видят все игроки, на игру он не влияет.",
            x, LIST_Y + 4, w, NightShell.INK, 4) + 4;
        y = NightKit.wrap(g, f, "Эффекты покупаются за монеты в магазине лобби. Там же их можно примерить, надеть и нарисовать свой.",
            x, y, w, NightShell.MUTED, 4) + 8;
        boolean open = QuestHud.hasEntry(host.minecraft(), "shop");
        boolean hover = over(mouseX, mouseY, x, y, 160, 18);
        NightShell.button(g, f, x, y, 160, 18, "Открыть эффекты", NightShell.Style.PRIMARY, open, hover && open);
        if (open) hits.add(x, y, 160, 18, () -> QuestHud.openEntry(host.minecraft(), "shop"));
        else NightKit.wrap(g, f, "Магазин сейчас закрыт.", x, y + 24, w, NightShell.MUTED, 2);
        var s = PersonaClient.state();
        if (s != null) seen(g, host, s, NightKit.DX, 86, NightKit.DR - NightKit.DX);
    }

    private record Choice(String name, String description) {}
    private static final Choice[] WINS = {
        new Choice("Прыжки", "Места команд появляются на пьедестале с отскоком."),
        new Choice("Фейерверк", "Над пьедесталом вспыхивает салют в цвет победителей."),
        new Choice("Дождь из монет", "Сверху сыплются золотые монеты."),
        new Choice("Молния", "Над победителями вспыхивает молния без урона.")
    };
    private static final Choice[] SOUNDS = {
        new Choice("Обычный", "Звук получения опыта."),
        new Choice("Колокольчик", "Короткий звон."),
        new Choice("Фанфары", "Три восходящие ноты."),
        new Choice("Кошка", "Мяу!")
    };
    private int preview = -1;

    private void celebration(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my) {
        boolean sound = tab == Tab.SOUND;
        var choices = sound ? SOUNDS : WINS;
        var options = QuestHud.options();
        int equipped = sound ? options.cellSound() : options.winFx();
        if (preview < 0) preview = equipped;
        Font f = host.font();
        for (int i = 0; i < choices.length; i++) {
            int x = NightKit.CX + i % 2 * 170, y = LIST_Y + i / 2 * 41;
            boolean hover = over(mx, my, x, y, 165, 36);
            NightKit.tile(g, x, y, 165, 36, i == preview, hover, false);
            iconBox(g, x + 7, y + 8, tabIcon(tab), 0);
            NightKit.title(g, f, choices[i].name(), x + 34, y + 7, 126, NightShell.INK);
            NightKit.small(g, f, i == equipped ? "выбрано" : "открыто", x + 34, y + 21, 126,
                i == equipped ? NightShell.MINT : NightShell.MUTED);
            int index = i;
            hits.add(x, y, 165, 36, () -> preview = index);
        }
        int x = NightKit.DX, w = NightKit.DR - x;
        NightKit.title(g, f, choices[preview].name(), x, 86, w, NightShell.INK);
        int y = NightKit.wrap(g, f, choices[preview].description(), x, 104, w, NightShell.MUTED, 4) + 10;
        y = NightKit.wrap(g, f, sound ? "Когда твоя команда закрывает клетку. Слышишь только ты."
            : "В конце матча на твоём экране.", x, y, w, NightShell.MUTED, 4) + 10;
        NightAfterPages.button(g, f, hits, x, y, w, NightShell.BTN_H, equipped == preview ? "Уже выбрано" : "Выбрать",
            NightShell.Style.PRIMARY, equipped != preview, mx, my, () -> {
                if (sound) options.setCellSound(preview);
                else options.setWinFx(preview);
                host.toast("Выбрано · " + choices[preview].name());
            });
        if (sound) NightAfterPages.button(g, f, hits, x, y + 23, w, NightShell.BTN_H, "Послушать",
            NightShell.Style.PLAIN, true, mx, my, () -> NightCelebration.play(preview));
        else NightCelebration.preview(g, f, x + w / 2, y + 93, preview);
    }

    // ---- shared bits ----

    private void tileBox(GuiGraphicsExtractor g, NightSections.Host host, int x, int y, boolean sel, boolean locked,
            int mouseX, int mouseY, int top, int bottom) {
        boolean hover = mouseX >= x && mouseX < x + TILE_W && mouseY >= Math.max(y, top) && mouseY < Math.min(y + TILE_H, bottom);
        NightKit.tile(g, x, y, TILE_W, TILE_H, sel, hover, locked);
    }

    /** 20 x 20 night box with an icon, or a bold "A" in the given colour. */
    private static void iconBox(GuiGraphicsExtractor g, int x, int y, String icon, int rgb) {
        NightKit.iconBox(g, x, y, 20);
        if (icon != null) {
            if (!PullTabs.iconSized(g, icon, x + 3, y + 3, 14)) PullTabs.icon(g, icon, x + 6, y + 6, 1);
            return;
        }
        var font = net.minecraft.client.Minecraft.getInstance().font;
        Component a = Component.literal("A").withStyle(net.minecraft.ChatFormatting.BOLD);
        g.text(font, a, x + 10 - font.width(a) / 2, y + 6, rgb, false);
    }

    private void addHit(int x, int y, int w, int h, int top, int bottom, Runnable r) {
        int vy = Math.max(y, top), vh = Math.min(y + h, bottom) - vy;
        if (vh > 0) hits.add(x, vy, w, vh, r);
    }

    /** Muted label then an ink value on one wrapped line; returns the next y. */
    private static int line(GuiGraphicsExtractor g, Font f, String label, String value, int x, int y, int w) {
        Component c = Component.literal(label).withColor(NightShell.MUTED & 0xFFFFFF)
            .append(Component.literal(value).withStyle(net.minecraft.ChatFormatting.BOLD).withColor(NightShell.INK & 0xFFFFFF));
        for (var seq : f.split(c, w)) {
            g.text(f, seq, x, y, NightShell.MUTED, false);
            y += 10;
        }
        return y + 2;
    }

    /** "Как тебя видят": chat line, player list row and the name over the head, with the worn title and colour. */
    private static void seen(GuiGraphicsExtractor g, NightSections.Host host, PersonaWire.State s, int x, int y, int w) {
        var f = host.font();
        if (y > NightKit.BOTTOM - 70) return;
        NightShell.heading(g, f, "Как тебя видят", x, y, NightShell.MUTED);
        y += 12;
        var player = host.minecraft().player;
        String name = player == null ? "Игрок" : player.getName().getString();
        UUID id = player == null ? null : player.getUUID();
        String title = wornName(s);
        Component tag = title.isEmpty() ? Component.empty() : Component.literal("[" + title + "] ").withColor(PersonaClient.TITLE_RGB);
        Component nick = Component.literal(name).withColor(nickRgb(s) & 0xFFFFFF);
        int h = Math.min(NightKit.BOTTOM - 4 - y, 64);
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, NightShell.NIGHT_BG);
        int ty = y + 5;
        NightKit.small(g, f, "в чате", x + 6, ty, w - 12, NightShell.MUTED);
        ty += 8;
        Component chat = Component.literal("<").append(tag.copy()).append(nick.copy()).append("> всем привет");
        fitText(g, f, chat, x + 6, ty, w - 12);
        ty += 12;
        if (ty + 18 > y + h) return;
        NightKit.small(g, f, "в списке игроков (Tab)", x + 6, ty, w - 12, NightShell.MUTED);
        ty += 8;
        NightKit.head(g, host, id, x + 6, ty, 8);
        fitText(g, f, Component.empty().append(tag.copy()).append(nick.copy()), x + 17, ty, w - 23);
        ty += 12;
        if (ty + 18 > y + h) return;
        NightKit.small(g, f, "над головой", x + 6, ty, w - 12, NightShell.MUTED);
        ty += 8;
        Component over = Component.empty().append(tag.copy()).append(nick.copy());
        int ow = Math.min(f.width(over), w - 16);
        g.fill(x + 6, ty - 1, x + 10 + ow, ty + 9, 0x77000000);
        fitText(g, f, over, x + 8, ty, w - 16);
    }

    private static void fitText(GuiGraphicsExtractor g, Font f, Component c, int x, int y, int w) {
        int width = f.width(c);
        if (width <= w) {
            g.text(f, c, x, y, NightShell.INK, false);
            return;
        }
        float s = Math.max(.6f, w / (float) width);
        g.enableScissor(x, y - 1, x + w, y + 9);
        g.pose().pushMatrix();
        g.pose().translate(x, y + (8 - 8 * s) / 2f).scale(s);
        g.text(f, c, 0, 0, NightShell.INK, false);
        g.pose().popMatrix();
        g.disableScissor();
    }

    private static boolean over(int mx, int my, int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (mx >= NightKit.SPLIT || my < LIST_Y || my >= NightKit.BOTTOM || tab == Tab.EFFECT) return false;
        return scroll.wheel(amount, TILE_H + GAP, contentH, NightKit.BOTTOM - LIST_Y);
    }
}
