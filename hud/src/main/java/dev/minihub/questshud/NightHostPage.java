package dev.minihub.questshud;

import dev.minihub.questwire.EngineWire;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Пульт ведущего (prototype V.host_lobby / host_match / host_after) for the own engine: rule presets and options sent as
 * "/bingo set option value" (the root the server registered), start, stop and back to the lobby. The server has no
 * pause, extra time, event-now or coin gifts, so those buttons are not here.
 */
final class NightHostPage implements NightSections.Page {
    private static final String[] STEPS = {"1 Набор", "2 Правила", "3 Игроки и мир"};
    /** The steps as sub-sections of the drilled rail (the rail numbers them by position). */
    private static final String[] STEP_LABELS = {"Набор", "Правила", "Игроки и мир"};
    private static final String[] STEP_ICONS = {"bingo", "tasks", "teams"};
    private static final int LABEL_X = 9, SEG_X = 136, SEG_H = 18, SEG_STEP = 20, CONFIRM_MS = 4000, SENT_MS = 4000;

    /** One option row: label, engine option key, {value, button label} pairs, optional muted note under it. */
    private record Field(String label, String key, String[][] values) {}

    private record Preset(String name, String description, String icon, String[][] sets) {}

    private static final Preset[] PRESETS = {
        new Preset("Классика", "Первая линия побеждает. Лучший выбор для первого раза.", "bingo",
            new String[][] {{"goalLines", "1"}, {"fullCard", "false"}, {"lockout", "false"}, {"timeLimitMin", "0"}}),
        new Preset("Захват", "Клетка достаётся только первой команде, которая её закрыла.", "medal",
            new String[][] {{"lockout", "true"}}),
        new Preset("Блиц 15 минут", "Таймер на 15 минут. Когда время выйдет, побеждает лучший счёт.", "history",
            new String[][] {{"timeLimitMin", "15"}}),
        new Preset("Две линии", "Чтобы победить, нужно собрать две линии.", "stats",
            new String[][] {{"goalLines", "2"}, {"fullCard", "false"}}),
        new Preset("Вся карточка", "Победа только за всю карточку. Долгая игра.", "cells",
            new String[][] {{"fullCard", "true"}}),
    };

    private static final Field[] RULES = {
        new Field("Цель: линий", "goalLines", new String[][] {{"1", "1"}, {"2", "2"}, {"3", "3"}, {"5", "5"}}),
        new Field("Вся карточка", "fullCard", new String[][] {{"true", "Да"}, {"false", "Нет"}}),
        new Field("Режим", "lockout", new String[][] {{"false", "Обычный"}, {"true", "Захват"}}),
        new Field("Лимит времени", "timeLimitMin", new String[][] {{"0", "Нет"}, {"15", "15 мин"}, {"30", "30 мин"}, {"45", "45 мин"}, {"60", "60 мин"}}),
        new Field("Сложность клеток", "difficulty", new String[][] {{"easy", "Лёгкая"}, {"medium", "Обычная"}, {"hard", "Сложная"}, {"extreme", "Экстрим"}}),
    };

    private static final Field[] WORLD = {
        new Field("Игроков в команде", "teamSize", new String[][] {{"1", "1"}, {"2", "2"}, {"3", "3"}, {"4", "4"}}),
        new Field("Клеток-заданий", "maxTasks", new String[][] {{"0", "0"}, {"3", "3"}, {"5", "5"}, {"8", "8"}}),
        new Field("Расстояние стартов", "spawnDistance", new String[][] {{"200", "200"}, {"400", "400"}, {"800", "800"}}),
        new Field("Отсчёт перед стартом", "countdownSec", new String[][] {{"5", "5 с"}, {"10", "10 с"}, {"15", "15 с"}}),
    };

    private final NightKit.Hits hits = new NightKit.Hits();
    private final Map<String, String> sentValue = new HashMap<>();
    private final Map<String, Long> sentAt = new HashMap<>();
    private int step;
    /** Rules editor opened from the match / after-match view (changes apply to the next match). */
    private boolean editing;
    private long stopArmed, lobbyArmed;
    /** Body top of the rules editor: BODY_Y under the step strip, LIFT_Y while the rail lists the steps. */
    private int bodyTop = NightKit.BODY_Y;

    @Override public String title() { return "Пульт ведущего"; }
    @Override public String icon() { return "admin"; }
    @Override public boolean available(NightSections.Host host) { return host != null && host.host(); }

    @Override
    public String hint(NightSections.Host host) {
        if (host.stage() == NightSections.Stage.LOBBY || editing) return "Хватает шага 1 · остальное по желанию · справа то, что увидят игроки";
        if (host.stage() == NightSections.Stage.MATCH) return "Опасные действия спрашивают подтверждение";
        return "Новый матч запускается у стола кнопкой СТАРТ";
    }

    /** One-shot: the next reset() opens the rules editor right away (Итоги, "Изменить правила"). */
    private static boolean editNext;

    static void openEditor() { editNext = true; }

    @Override
    public void reset(NightSections.Host host) {
        editing = editNext;
        if (editNext) step = 1;
        editNext = false;
        stopArmed = 0;
        lobbyArmed = 0;
    }

    // ---- sub-sections: the editor steps, only while the editor is shown ----

    private boolean editorShown(NightSections.Host host) {
        return EngineClient.state() != null && (host.stage() == NightSections.Stage.LOBBY || editing);
    }

    @Override
    public java.util.List<NightSections.Sub> subs(NightSections.Host host) {
        if (!editorShown(host)) return java.util.List.of();
        var out = new ArrayList<NightSections.Sub>(STEPS.length);
        for (int i = 0; i < STEPS.length; i++) out.add(new NightSections.Sub(String.valueOf(i), STEP_ICONS[i], STEP_LABELS[i]));
        return out;
    }

    @Override public String sub(NightSections.Host host) { return String.valueOf(step); }

    @Override
    public void openSub(NightSections.Host host, String id) {
        for (int i = 0; i < STEPS.length; i++) if (String.valueOf(i).equals(id)) step = i;
    }

    /** "‹ Пульт ведущего" / Esc in the editor opened from the match or after-match view: back to the console, like "Назад к пульту". */
    @Override
    public boolean back(NightSections.Host host) {
        if (editing && host.stage() != NightSections.Stage.LOBBY) {
            editing = false;
            return true;
        }
        return false;
    }

    // ---- commands ----

    /** Command root that has our "set option value": bingo, bn, else the old "minihubquests match"; null = none for this player. */
    static String root(Minecraft mc) {
        var connection = mc == null ? null : mc.getConnection();
        if (connection == null) return null;
        var tree = connection.getCommands().getRoot();
        for (String name : new String[] {"bingo", "bn"}) {
            var node = tree.getChild(name);
            var set = node == null ? null : node.getChild("set");
            if (set != null && set.getChild("option") != null) return name;
        }
        var legacy = tree.getChild("minihubquests");
        var match = legacy == null ? null : legacy.getChild("match");
        if (match != null && match.getChild("set") != null) return "minihubquests match";
        return null;
    }

    private static boolean has(Minecraft mc, String root, String child) {
        var connection = mc == null ? null : mc.getConnection();
        if (connection == null || root == null) return false;
        com.mojang.brigadier.tree.CommandNode<?> node = connection.getCommands().getRoot();
        for (String part : (root + " " + child).split(" ")) {
            node = node == null ? null : node.getChild(part);
        }
        return node != null;
    }

    private void set(NightSections.Host host, String root, String[][] pairs, String label) {
        var connection = host.minecraft() == null ? null : host.minecraft().getConnection();
        if (connection == null || root == null) {
            host.toast("Сервер не принимает команды настройки");
            return;
        }
        long now = System.currentTimeMillis();
        for (String[] p : pairs) {
            connection.sendCommand(root + " set " + p[0] + " " + p[1]);
            sentValue.put(p[0], p[1]);
            sentAt.put(p[0], now);
        }
        host.toast("Отправлено: " + label);
    }

    /** Current raw value: what was just sent (a few seconds), the lobby payload, or what the State tells. */
    private String value(String key) {
        Long at = sentAt.get(key);
        if (at != null && System.currentTimeMillis() - at < SENT_MS) return sentValue.get(key);
        var lobby = EngineClient.lobby();
        if (lobby != null && lobby.options() != null && lobby.options().get(key) != null) return lobby.options().get(key);
        var s = EngineClient.state();
        if (s == null) return null;
        String goal = s.goal() == null ? "" : s.goal().toLowerCase(java.util.Locale.ROOT);
        return switch (key) {
            case "lockout" -> String.valueOf(s.lockout());
            case "fullCard" -> String.valueOf(goal.contains("карточк"));
            case "goalLines" -> {
                int i = 0;
                while (i < goal.length() && Character.isDigit(goal.charAt(i))) i++;
                yield i == 0 ? null : goal.substring(0, i);
            }
            default -> null;
        };
    }

    private boolean matches(Preset p) {
        for (String[] s : p.sets()) if (!s[1].equalsIgnoreCase(String.valueOf(value(s[0])))) return false;
        return true;
    }

    private Preset currentPreset() {
        if (EngineClient.lobby() == null) return null; // without the options the full set is unknown
        Preset best = null;
        for (var p : PRESETS) if (matches(p) && (best == null || p.sets().length > best.sets().length)) best = p;
        return best;
    }

    // ---- drawing ----

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        Font f = host.font();
        var state = EngineClient.state();
        if (state == null) {
            NightKit.stripLine(g);
            NightKit.split(g);
            NightKit.empty(g, f, "Пульт работает с движком Bingo Night. На этом сервере другой Бинго или матч ещё не начинался.",
                NightKit.CX, NightKit.BODY_Y, NightKit.CR - NightKit.CX, 120);
            adminButton(g, host, f, NightKit.DX, NightKit.BODY_Y + 8, mx, my);
            return;
        }
        var stage = host.stage();
        if (stage == NightSections.Stage.LOBBY) editing = false;
        if (stage == NightSections.Stage.LOBBY || editing) drawEditor(g, host, f, state, stage, mx, my);
        else drawControl(g, host, f, state, stage, mx, my);
    }

    private void adminButton(GuiGraphicsExtractor g, NightSections.Host host, Font f, int x, int y, int mx, int my) {
        if (host.minecraft() == null || !AdminPanel.available(host.minecraft())) return;
        NightAfterPages.button(g, f, hits, x, y, NightKit.DR - x, 18, "Админ-панель", NightShell.Style.PLAIN, true, mx, my,
            () -> AdminPanel.open(host.minecraft()));
    }

    // -- lobby: the rules editor --

    private void drawEditor(GuiGraphicsExtractor g, NightSections.Host host, Font f, EngineWire.State state, NightSections.Stage stage,
            int mx, int my) {
        String root = root(host.minecraft());
        // steps in the strip, unless the rail lists them: then the editor starts under the top bar
        boolean drilled = host.drilled();
        bodyTop = drilled ? NightKit.LIFT_Y : NightKit.BODY_Y;
        if (!drilled) NightKit.stripLine(g);
        int total = NightKit.DR - NightKit.CX;
        int w = (total + 2 * (STEPS.length - 1)) / STEPS.length;
        if (!drilled) for (int i = 0; i < STEPS.length; i++) {
            int x = NightKit.CX + i * (w - 2);
            int bw = i == STEPS.length - 1 ? NightKit.DR - x : w;
            boolean on = i == step;
            boolean hover = !on && NightAfterPages.over(mx, my, x, 41, bw, 30);
            g.fill(x, 41, x + bw, 71, NightShell.BLACK);
            g.fill(x + 2, 43, x + bw - 2, 69, on ? NightShell.GOLD : hover ? NightShell.HOVER : NightShell.NIGHT_BG);
            String label = STEPS[i];
            if (on) {
                int lw = f.width(net.minecraft.network.chat.Component.literal(label).withStyle(net.minecraft.ChatFormatting.BOLD));
                NightAfterPages.bold(g, f, label, x + (bw - lw) / 2, 52, NightShell.ON_GOLD);
            } else {
                g.text(f, label, x + (bw - f.width(label)) / 2, 52, hover ? NightShell.INK : NightShell.MUTED, false);
            }
            if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
            final int index = i;
            hits.add(x, 41, bw, 30, () -> step = index);
        }
        NightKit.split(g, bodyTop);

        int bottomNote = NightKit.BOTTOM - 4;
        if (root == null) {
            bottomNote -= 10;
            NightKit.small(g, f, "Сервер не принимает команды настройки от тебя", NightKit.CX, bottomNote, NightKit.CR - NightKit.CX, NightShell.ROSE);
        } else if (EngineClient.lobby() == null) {
            bottomNote -= 10;
            NightKit.small(g, f, "Сервер не сообщает текущие настройки", NightKit.CX, bottomNote, NightKit.CR - NightKit.CX, NightShell.MUTED);
        }
        switch (step) {
            case 0 -> drawPresets(g, host, f, root, mx, my);
            case 1 -> drawFields(g, host, f, root, RULES, mx, my);
            default -> drawFields(g, host, f, root, WORLD, mx, my);
        }

        // detail: what players will see, warnings, start
        int x = NightKit.DX, dw = NightKit.DR - NightKit.DX;
        int y = bodyTop + 7;
        NightShell.heading(g, f, "Так увидят игроки", x, y, NightShell.MUTED);
        y = NightKit.rulesBox(g, f, NightKit.rules(state, EngineClient.lobby()), x, y + 12, dw) + 6;
        int buttonsTop;
        boolean admin = host.minecraft() != null && AdminPanel.available(host.minecraft());
        if (stage == NightSections.Stage.LOBBY) {
            int adminY = NightKit.BOTTOM - 20;
            int tableY = admin ? adminY - 22 : adminY;
            int startY = tableY - 30;
            buttonsTop = startY;
            NightAfterPages.button(g, f, hits, x, startY, dw, 26, "СТАРТ", NightShell.Style.START, EngineClient.canStart(), mx, my, () -> {
                EngineClient.start();
                host.toast("Отправлено: старт матча");
            });
            NightAfterPages.button(g, f, hits, x, tableY, dw, 18, "Вернуться к столу", NightShell.Style.PLAIN, true, mx, my,
                () -> host.open(NightSections.TABLE));
            if (admin) adminButton(g, host, f, x, adminY, mx, my);
        } else {
            int doneY = NightKit.BOTTOM - 20;
            buttonsTop = doneY;
            NightAfterPages.button(g, f, hits, x, doneY, dw, 18, "Назад к пульту", NightShell.Style.PRIMARY, true, mx, my, () -> editing = false);
            y = NightKit.wrap(g, f, "Изменения применятся со следующего матча.", x, y, dw, NightShell.MUTED, 3) + 4;
        }
        if (warning()) {
            String text = "В «Захвате» с целью «Линии» игра может зайти в тупик: все линии перекроют соперники.";
            var lines = NightKit.lines(f, text, dw - 12);
            int h = lines.size() * 10 + 10;
            int wx = x, wy = y, ww = dw;
            if (wy + h > buttonsTop - 4) { // no room under the rules: bottom of the content column
                wx = NightKit.CX;
                ww = NightKit.CR - NightKit.CX;
                lines = NightKit.lines(f, text, ww - 12);
                h = lines.size() * 10 + 10;
                wy = bottomNote - 4 - h;
            }
            NightKit.warn(g, wx, wy, ww, h);
            for (int i = 0; i < lines.size(); i++) g.text(f, lines.get(i), wx + 6, wy + 5 + i * 10, NightKit.WARN_INK, false);
        }
    }

    /** Prototype warnings(): lockout with a line goal can end with every line blocked. */
    private boolean warning() {
        return "true".equalsIgnoreCase(String.valueOf(value("lockout"))) && !"true".equalsIgnoreCase(String.valueOf(value("fullCard")));
    }

    private void drawPresets(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, int mx, int my) {
        int tw = 165, th = 44, gap = 6, top = bodyTop + 7;
        var current = currentPreset();
        int n = PRESETS.length + 1;
        for (int i = 0; i < n; i++) {
            int x = NightKit.CX + (i % 2) * (tw + gap);
            int y = top + (i / 2) * (th + gap);
            boolean custom = i == PRESETS.length;
            var p = custom ? null : PRESETS[i];
            boolean enabled = custom || root != null;
            boolean hover = enabled && NightAfterPages.over(mx, my, x, y, tw, th);
            NightKit.tile(g, x, y, tw, th, !custom && p == current, hover, !enabled);
            NightKit.iconBox(g, x + 6, y + 9, 26);
            String icon = custom ? "tasks" : p.icon();
            if (!PullTabs.iconSized(g, icon, x + 11, y + 14, 16)) PullTabs.icon(g, icon, x + 10, y + 13, 2);
            NightKit.title(g, f, custom ? "Своя игра" : p.name(), x + 38, y + 6, tw - 44, custom ? NightShell.INK : NightShell.GOLD);
            String desc = custom ? "Настроить всё самому на шагах 2 и 3." : p.description();
            smallWrap(g, f, desc, x + 38, y + 18, tw - 44, NightShell.MUTED, 2);
            if (!enabled) continue;
            if (custom) hits.add(x, y, tw, th, () -> step = 1);
            else hits.add(x, y, tw, th, () -> set(host, root, p.sets(), p.name()));
        }
        int y = top + ((n + 1) / 2) * (th + gap) + 2;
        NightKit.wrap(g, f, "Набор задаёт сразу всё. Дальше можно ничего не трогать и нажать СТАРТ.", NightKit.CX, y,
            NightKit.CR - NightKit.CX, NightShell.MUTED, 3);
    }

    /** x0.8 text wrapped into at most maxLines lines. */
    private static void smallWrap(GuiGraphicsExtractor g, Font f, String text, int x, int y, int w, int color, int maxLines) {
        var lines = NightKit.lines(f, text, Math.round(w / .8f));
        for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
            String line = lines.get(i);
            if (i == maxLines - 1 && lines.size() > maxLines) line = NightKit.fit(f, line + " …", Math.round(w / .8f));
            NightKit.small(g, f, line, x, y + i * 9, w, color);
        }
    }

    private void drawFields(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, Field[] fields, int mx, int my) {
        int y = bodyTop + 9;
        for (var field : fields) {
            String current = value(field.key());
            NightKit.cut(g, f, field.label(), LABEL_X, y + 5, SEG_X - LABEL_X - 4, NightShell.INK);
            int x = SEG_X;
            int rowY = y;
            for (String[] v : field.values()) {
                int bw = f.width(v[1]) + 10;
                if (x + bw > NightKit.CR + 2) { // wrap the segment to the next line
                    x = SEG_X;
                    rowY += SEG_STEP;
                }
                boolean on = current != null && current.equalsIgnoreCase(v[0]);
                boolean enabled = root != null;
                boolean hover = enabled && !on && NightAfterPages.over(mx, my, x, rowY, bw, SEG_H);
                NightKit.segment(g, f, x, rowY, bw, SEG_H, v[1], on, enabled, hover);
                if (enabled && !on) {
                    final String[][] pair = {{field.key(), v[0]}};
                    hits.add(x, rowY, bw, SEG_H, () -> set(host, root, pair, field.label() + ": " + v[1]));
                }
                x += bw - 2;
            }
            y = rowY + SEG_STEP;
            String note = note(field.key(), current);
            if (note != null) {
                NightKit.small(g, f, note, SEG_X, y, NightKit.CR - SEG_X, NightShell.MUTED);
                y += 10;
            }
            y += 6;
        }
    }

    private static String note(String key, String current) {
        return switch (key) {
            case "lockout" -> "true".equalsIgnoreCase(current) ? "Клетка достаётся только первой команде." : "Клетку может закрыть каждая команда.";
            case "timeLimitMin" -> current != null && !"0".equals(current) ? "Когда время выйдет, побеждает команда с лучшим счётом." : null;
            case "difficulty" -> "Чем сложнее, тем больше редких предметов на карточке.";
            case "goalLines" -> "Не важно, пока включена вся карточка.";
            case "spawnDistance" -> "Блоков от центра зоны до мест старта команд.";
            default -> null;
        };
    }

    // -- match and after: control --

    private void drawControl(GuiGraphicsExtractor g, NightSections.Host host, Font f, EngineWire.State state, NightSections.Stage stage,
            int mx, int my) {
        var rules = NightKit.rules(state, EngineClient.lobby());
        var kpis = new ArrayList<NightKit.Kpi>();
        kpis.add(new NightKit.Kpi("Игра", rules.preset(), 0));
        if (stage == NightSections.Stage.MATCH) {
            kpis.add(new NightKit.Kpi("Состояние", "Идёт · " + NightKit.clock(state.elapsedSec()), NightShell.MINT));
            if (state.remainingSec() >= 0) kpis.add(new NightKit.Kpi("Осталось", NightKit.clock(state.remainingSec()), 0));
        } else {
            kpis.add(new NightKit.Kpi("Состояние", "Матч окончен", NightShell.GOLD));
            if (state.countdownSec() > 0) kpis.add(new NightKit.Kpi("Лобби через", state.countdownSec() + " с", 0));
        }
        NightKit.strip(g, f, kpis);
        NightKit.split(g);
        String root = root(host.minecraft());
        boolean canLobby = EngineClient.canStart();
        boolean admin = host.minecraft() != null && AdminPanel.available(host.minecraft());
        int x = NightKit.CX, w = NightKit.CR - NightKit.CX;
        int y = NightKit.rulesBox(g, f, rules, x, NightKit.BODY_Y + 7, w) + 10;
        long now = System.currentTimeMillis();
        if (stage == NightSections.Stage.MATCH) {
            NightShell.heading(g, f, "Управление матчем", x, y, NightShell.MUTED);
            y += 13;
            int bw = (w - 6) / 2;
            boolean stopOk = root != null && has(host.minecraft(), root, "stop");
            boolean stopHot = now < stopArmed;
            NightAfterPages.button(g, f, hits, x, y, bw, 18, stopHot ? "Точно остановить?" : "Остановить матч",
                stopHot ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, stopOk, mx, my, () -> {
                    if (System.currentTimeMillis() < stopArmed) {
                        stopArmed = 0;
                        var connection = host.minecraft().getConnection();
                        if (connection != null) connection.sendCommand(root + " stop");
                        host.toast("Отправлено: остановить матч");
                    } else {
                        stopArmed = System.currentTimeMillis() + CONFIRM_MS;
                        lobbyArmed = 0;
                    }
                });
            boolean lobbyHot = now < lobbyArmed;
            NightAfterPages.button(g, f, hits, x + bw + 6, y, w - bw - 6, 18, lobbyHot ? "Точно вернуть всех?" : "Вернуть всех в лобби",
                lobbyHot ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, canLobby, mx, my, () -> {
                    if (System.currentTimeMillis() < lobbyArmed) {
                        lobbyArmed = 0;
                        EngineClient.toLobby();
                        host.toast("Отправлено: все возвращаются в лобби");
                    } else {
                        lobbyArmed = System.currentTimeMillis() + CONFIRM_MS;
                        stopArmed = 0;
                    }
                });
            y += 22;
            NightAfterPages.button(g, f, hits, x, y, bw, 18, "Правила следующего матча", NightShell.Style.PLAIN, true, mx, my, () -> {
                editing = true;
                step = 1;
            });
            if (admin) NightAfterPages.button(g, f, hits, x + bw + 6, y, w - bw - 6, 18, "Админ-панель", NightShell.Style.PLAIN, true, mx, my,
                () -> AdminPanel.open(host.minecraft()));
            y += 24;
            if (stopHot) NightKit.wrap(g, f, "Нажми ещё раз, чтобы остановить матч.", x, y, w, NightShell.ROSE, 2);
            else if (lobbyHot) NightKit.wrap(g, f, "Нажми ещё раз, чтобы вернуть всех в лобби.", x, y, w, NightShell.ROSE, 2);

            int dx = NightKit.DX, dw = NightKit.DR - NightKit.DX;
            int dy = NightKit.BODY_Y + 8;
            NightKit.title(g, f, "Пульт во время матча", dx, dy, dw, NightShell.INK);
            dy = NightKit.wrap(g, f, "Правила посреди матча не меняются. Изменения в «Правилах» применятся со следующего матча.",
                dx, dy + 14, dw, NightShell.MUTED, 6) + 6;
            NightKit.wrap(g, f, "«Остановить матч» завершает игру сразу. «Вернуть всех в лобби» отправляет всех к столу.",
                dx, dy, dw, NightShell.MUTED, 6);
        } else {
            NightShell.heading(g, f, "Что дальше", x, y, NightShell.MUTED);
            y += 13;
            NightAfterPages.button(g, f, hits, x, y, 200, 24, "Вернуть всех в лобби", NightShell.Style.START, canLobby, mx, my, () -> {
                EngineClient.toLobby();
                host.toast("Отправлено: все возвращаются в лобби");
            });
            NightAfterPages.button(g, f, hits, x + 206, y + 3, w - 206, 18, "Изменить правила", NightShell.Style.PLAIN, true, mx, my, () -> {
                editing = true;
                step = 1;
            });
            y += 30;
            if (admin) NightAfterPages.button(g, f, hits, x, y, 200, 18, "Админ-панель", NightShell.Style.PLAIN, true, mx, my,
                () -> AdminPanel.open(host.minecraft()));

            int dx = NightKit.DX, dw = NightKit.DR - NightKit.DX;
            int dy = NightKit.BODY_Y + 8;
            NightKit.title(g, f, "После матча", dx, dy, dw, NightShell.INK);
            dy = NightKit.wrap(g, f, "«Вернуть всех в лобби» отправляет всех к столу. Новый матч запускается там кнопкой СТАРТ.",
                dx, dy + 14, dw, NightShell.MUTED, 6) + 6;
            NightKit.wrap(g, f, "«Изменить правила» меняет настройки следующего матча.", dx, dy, dw, NightShell.MUTED, 4);
        }
    }

    // ---- input ----

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == 0 && hits.click(mx, my);
    }
}
