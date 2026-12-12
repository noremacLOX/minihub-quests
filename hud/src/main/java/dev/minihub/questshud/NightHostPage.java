package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.EngineWire;
import dev.minihub.questwire.AdminWire;
import dev.minihub.questwire.MatchModes;
import dev.minihub.questwire.StarterKit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Пульт ведущего (prototype V.host_lobby / host_match / host_after) for the own engine: rule presets and options sent as
 * "/bingo set option value" (the root the server registered), start, stop and back to the lobby. Only commands advertised by the server are enabled.
 */
final class NightHostPage implements NightSections.Page {
    private static final String[] STEPS = {"1 Режимы", "2 Правила", "3 Игроки и мир", "4 Модули"};
    /** Labels used for the current step in the window title. */
    private static final String[] STEP_LABELS = {"Режимы", "Правила", "Игроки и мир", "Модули"};
    private static final String[] STEP_ICONS = {"bingo", "tasks", "teams", "admin"};
    private static final int LABEL_X = 9, SEG_X = 136, SEG_H = 18, SEG_STEP = 20, CONFIRM_MS = 4000, SENT_MS = 4000;

    /** One option row: label, engine option key, {value, button label} pairs, optional muted note under it. */
    private record Field(String label, String key, String[][] values) {}

    private record Preset(String name, String description, String icon, String[][] sets) {}

    private static final Preset[] PRESETS = {
        new Preset("Классика", "Первая линия побеждает. Лучший выбор для первого раза.", "bingo",
            new String[][] {{"goalLines", "1"}, {"goalCells", "0"}, {"difficulty", "medium"}, {"fullCard", "false"}, {"lockout", "false"}, {"timeLimitMin", "0"}}),
        new Preset("Захват", "Клетка достаётся только первой команде, которая её закрыла.", "medal",
            new String[][] {{"lockout", "true"}, {"goalCells", "13"}, {"timeLimitMin", "30"}, {"difficulty", "medium"}, {"fullCard", "false"}}),
        new Preset("Блиц 15 минут", "Таймер на 15 минут. Когда время выйдет, побеждает лучший счёт.", "history",
            new String[][] {{"timeLimitMin", "15"}, {"goalCells", "25"}, {"lockout", "false"}, {"difficulty", "easy"}, {"fullCard", "false"}}),
        new Preset("Вслепую", "Клетки скрыты до первой находки. Одна линия, 45 минут.", "tasks",
            new String[][] {{"goalLines", "1"}, {"goalCells", "0"}, {"fullCard", "false"}, {"playMode", "hidden"}, {"timeLimitMin", "45"}, {"difficulty", "medium"}}),
        new Preset("Переполох", "Две линии в захвате. Сложные клетки, 40 минут.", "cells",
            new String[][] {{"goalLines", "2"}, {"goalCells", "0"}, {"fullCard", "false"}, {"lockout", "true"}, {"timeLimitMin", "40"}, {"difficulty", "hard"}}),
    };

    private static final Field[] RULES = {
        new Field("Режим", "playMode", new String[][] {{"standard", "Обычный"}, {"lockout", "Захват"}, {"hidden", "Вслепую"},
            {"inventory", "Инвентарь"}, {"consume", "Сгорает"}}),
        new Field("Режим", "lockout", new String[][] {{"false", "Обычный"}, {"true", "Захват"}}),
        new Field("Сложность клеток", "difficulty", new String[][] {{"easy", "Лёгкая"}, {"medium", "Обычная"}, {"hard", "Сложная"}, {"extreme", "Экстрим"}}),
    };

    private static final Field[] WORLD = {
        new Field("Размер команды", "teamSize", new String[][] {{"1", "1"}, {"2", "2"}, {"3", "3"}, {"4", "4"},
            {"5", "5"}, {"6", "6"}, {"7", "7"}, {"8", "8"}}),
        new Field("Расстояние старта", "spawnDistance", new String[][] {{"0", "0"}, {"200", "200"}, {"400", "400"}, {"800", "800"}}),
    };

    private final NightKit.Hits hits = new NightKit.Hits();
    private final Map<String, String> sentValue = new HashMap<>();
    private final Map<String, Long> sentAt = new HashMap<>();
    private int step;
    private NightLoadout loadout;
    private NightCardMix cardMix;

    private final NightSearch modeName = new NightSearch(() -> {});
    private boolean namingMode;
    private String selectedMode;

    @Override public NightSearch search() {
        return loadout != null ? loadout.search : namingMode ? modeName : null;
    }
    /** Rules editor opened from the match / after-match view (changes apply to the next match). */
    private boolean editing;
    private long armedUntil;
    private String armed = "";

    @Override public String title() { return "Пульт ведущего"; }
    @Override public String icon() { return "admin"; }
    @Override public boolean available(NightSections.Host host) { return host != null && host.host(); }

    @Override
    public String hint(NightSections.Host host) {
        if (cardMix != null) return "Минус освобождает клетку · плюс добавляет · Esc возвращает к правилам";
        if (loadout != null) return "Клик по предмету добавляет его в набор · Esc отменяет изменения";
        if (host.stage() == NightSections.Stage.LOBBY || editing) return "Хватает шага 1 · остальное по желанию · справа то, что увидят игроки";
        if (host.stage() == NightSections.Stage.MATCH) return "Опасные действия спрашивают подтверждение";
        return "Новый матч запускается у стола кнопкой СТАРТ";
    }

    /** One-shot: the next reset() opens the rules editor right away (Итоги, "Изменить правила"). */
    private static boolean editNext;

    static void openEditor() { editNext = true; }

    @Override
    public void reset(NightSections.Host host) {
        cardMix = null;
        namingMode = false;
        loadout = null;
        editing = editNext;
        if (editNext) step = 1;
        editNext = false;
        armed = "";
        armedUntil = 0;
    }

    // ---- editor steps ----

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
        cardMix = null;
        loadout = null;
        for (int i = 0; i < STEPS.length; i++) if (String.valueOf(i).equals(id)) step = i;
    }

    /** Escape closes the active editor one level at a time. */
    @Override
    public boolean back(NightSections.Host host) {
        if (namingMode) {
            namingMode = false;
            return true;
        }
        if (cardMix != null) {
            cardMix = null;
            return true;
        }
        if (loadout != null) {
            loadout = null;
            return true;
        }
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
            if ("goalCells".equals(p[0]) && value("goalCells") == null) continue;
            connection.sendCommand(root + " set " + p[0] + " " + p[1]);
            if ("playMode".equals(p[0])) {
                sentValue.put("lockout", Boolean.toString("lockout".equals(p[1])));
                sentAt.put("lockout", now);
            }
            if ("lockout".equals(p[0]) && value("playMode") != null) {
                sentValue.put("playMode", Boolean.parseBoolean(p[1]) ? "lockout" : "standard");
                sentAt.put("playMode", now);
            }
            if (!"difficulty".equals(p[0]) && !"cardMix".equals(p[0])) {
                sentValue.put(p[0], p[1]);
                sentAt.put(p[0], now);
            }
        }
        host.toast("Запрос · " + label);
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
        for (String[] pair : p.sets()) {
            String actual = value(pair[0]);
            if ("goalCells".equals(pair[0]) && actual == null) continue;
            if ("lockout".equals(pair[0]) && "false".equals(pair[1]) && value("playMode") != null && !"standard".equals(value("playMode"))) return false;
            if (!pair[1].equalsIgnoreCase(actual)) return false;
        }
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
        if (cardMix != null && cardMix.confirmed()) {
            cardMix = null;
            host.toast("Состав карточки применён");
        }
        if (cardMix != null) {
            cardMix.draw(g, host, hits, mx, my, () -> cardMix = null,
                (key, code) -> set(host, root, new String[][] {{key, code}}, "Состав карточки"));
            return;
        }
        if (loadout != null) {
            loadout.draw(g, host, hits, mx, my, () -> loadout = null, code -> {
                set(host, root, new String[][] {{"kit", code}}, "Стартовый набор");
                loadout = null;
            });
            return;
        }
        NightKit.stripLine(g);
        int total = NightKit.DR - NightKit.CX;
        int w = (total + 2 * (STEPS.length - 1)) / STEPS.length;
        for (int i = 0; i < STEPS.length; i++) {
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
            hits.add(x, 41, bw, 30, () -> openSub(host, Integer.toString(index)));
        }
        NightKit.split(g);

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
            case 1 -> drawRules(g, host, f, root, mx, my);
            case 2 -> {
                drawFields(g, host, f, root, WORLD, NightKit.BODY_Y + 9, mx, my);
                String kit = value("kit");
                if (kit != null) {
                    NightKit.cut(g, f, "Стартовый набор", LABEL_X, NightKit.BODY_Y + 99, 122, NightShell.INK);
                    int size = StarterKit.decode(kit).size();
                    NightAfterPages.button(g, f, hits, SEG_X, NightKit.BODY_Y + 94, 205, 20, "Настроить · " + size + " из 27" + (StarterKit.repeats(kit) ? " · ∞" : ""),
                        NightShell.Style.PLAIN, root != null, mx, my, () -> loadout = new NightLoadout(kit, value("matchModes") != null));
                }
            }
            default -> modules(g, host, f, root, mx, my);
        }

        // detail: what players will see, warnings, start
        int x = NightKit.DX, dw = NightKit.DR - NightKit.DX;
        int y = NightKit.BODY_Y + 7;
        NightShell.heading(g, f, "Так увидят игроки", x, y, NightShell.MUTED);
        y = NightKit.rulesBox(g, f, NightKit.rules(state, EngineClient.lobby()), x, y + 12, dw) + 6;
        int buttonsTop;
        boolean admin = host.minecraft() != null && AdminPanel.available(host.minecraft());
        if (stage == NightSections.Stage.LOBBY) {
            int adminY = NightKit.BOTTOM - 20;
            int tableY = admin ? adminY - 22 : adminY;
            int startY = tableY - NightShell.BTN_GO_H - 6;
            buttonsTop = startY;
            NightAfterPages.button(g, f, hits, x, startY, dw, NightShell.BTN_GO_H, "СТАРТ", NightShell.Style.START, EngineClient.canStart(), mx, my, () -> {
                EngineClient.start();
                host.toast("Запрос · старт матча");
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
        if (step == 1 && warning()) {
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
        return (value("goalCells") == null || "0".equals(value("goalCells"))) && Boolean.parseBoolean(value("lockout")) && !"true".equalsIgnoreCase(String.valueOf(value("fullCard")));
    }

    private void drawPresets(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, int mx, int my) {
        int tw = 165, th = 42, gap = 5, top = NightKit.BODY_Y + 7;
        var current = currentPreset();
        int n = PRESETS.length + 1;
        for (int i = 0; i < n; i++) {
            int x = NightKit.CX + (i % 2) * (tw + gap);
            int y = top + (i / 2) * (th + gap);
            boolean custom = i == PRESETS.length;
            var p = custom ? null : PRESETS[i];
            boolean enabled = custom || root != null && (value("playMode") != null
                || java.util.Arrays.stream(p.sets()).noneMatch(pair -> pair[0].equals("playMode")));
            boolean hover = enabled && NightAfterPages.over(mx, my, x, y, tw, th);
            NightKit.tile(g, x, y, tw, th, !custom && p == current, hover, !enabled);
            NightKit.iconBox(g, x + 6, y + 9, 26);
            String icon = custom ? "tasks" : p.icon();
            if (!PullTabs.iconSized(g, icon, x + 11, y + 14, 16)) PullTabs.icon(g, icon, x + 10, y + 13, 2);
            NightKit.title(g, f, custom ? "Своя игра" : p.name(), x + 38, y + 6, tw - 44, custom ? NightShell.INK : NightShell.GOLD);
            String desc = custom ? "Выбрать правила, мир и модули." : p.description();
            smallWrap(g, f, desc, x + 38, y + 18, tw - 44, NightShell.MUTED, 2);
            if (!enabled) continue;
            if (custom) hits.add(x, y, tw, th, () -> step = 1);
            else hits.add(x, y, tw, th, () -> set(host, root, p.sets(), p.name()));
        }
        int y = top + ((n + 1) / 2) * (th + gap) + 2;
        if (has(host.minecraft(), root, "modepreset") && value("matchModes") != null) {
            savedModes(g, host, f, root, y, mx, my);
        } else NightKit.wrap(g, f, "Готовый режим задаёт цель, таймер и сложность.", NightKit.CX, y,
            NightKit.CR - NightKit.CX, NightShell.MUTED, 2);
    }

    private void savedModes(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, int y, int mx, int my) {
        var modes = new ArrayList<String[]>();
        for (int i = 0; i < MatchModes.LIMIT; i++) {
            String entry = value("mode" + i);
            if (entry != null && entry.contains("|")) modes.add(entry.split("\\|", 2));
        }
        int index = 0;
        for (int i = 0; i < modes.size(); i++) if (modes.get(i)[0].equals(selectedMode)) index = i;
        var mode = modes.isEmpty() ? null : modes.get(index);
        NightShell.heading(g, f, "Свои шаблоны", NightKit.CX, y + 4, NightShell.MUTED);
        NightAfterPages.button(g, f, hits, 203, y, 142, 18, namingMode ? "Сохранить шаблон" : "Сохранить текущий",
            NightShell.Style.PRIMARY, modes.size() < MatchModes.LIMIT, mx, my, () -> {
                if (!namingMode) {
                    namingMode = true;
                    modeName.reset();
                    modeName.placeholder("Название режима");
                    modeName.focus();
                    return;
                }
                String name = modeName.value().strip();
                if (name.isEmpty() || name.length() > MatchModes.NAME_LENGTH) {
                    host.toast("Введи название до 32 символов");
                    modeName.focus();
                    return;
                }
                if (modes.stream().anyMatch(entry -> entry[1].equalsIgnoreCase(name))) {
                    host.toast("Такое название уже есть");
                    modeName.focus();
                    return;
                }
                host.minecraft().getConnection().sendCommand(root + " modepreset save " + name);
                namingMode = false;
                modeName.reset();
                host.toast("Запрос · сохранить режим");
            });
        if (namingMode) {
            NightKit.wrap(g, f, "Введи название в верхней строке. В шаблон войдут текущие правила, стартовый набор и выбранные ивенты.",
                NightKit.CX, y + 26, NightKit.CR - NightKit.CX, NightShell.MUTED, 3);
            return;
        }
        if (mode == null) {
            NightKit.wrap(g, f, "Настрой игру и сохрани её как свой режим.", NightKit.CX, y + 27, NightKit.CR - NightKit.CX, NightShell.MUTED, 2);
            return;
        }
        int current = index;
        NightAfterPages.button(g, f, hits, 9, y + 22, 23, 18, "‹", NightShell.Style.PLAIN, modes.size() > 1, mx, my,
            () -> selectedMode = modes.get(Math.floorMod(current - 1, modes.size()))[0]);
        NightKit.cut(g, f, mode[1], 38, y + 27, 119, NightShell.INK);
        NightAfterPages.button(g, f, hits, 160, y + 22, 23, 18, "›", NightShell.Style.PLAIN, modes.size() > 1, mx, my,
            () -> selectedMode = modes.get((current + 1) % modes.size())[0]);
        control(g, host, f, root, 189, y + 22, 156, "Применить", "modepreset load " + mode[0], false, mx, my);
        control(g, host, f, root, 9, y + 45, 93, "Обновить", "modepreset update " + mode[0], true, mx, my);
        control(g, host, f, root, 107, y + 45, 83, "Удалить", "modepreset delete " + mode[0], true, mx, my);
        NightKit.small(g, f, (index + 1) + " из " + modes.size(), 195, y + 50, 145, NightShell.MUTED);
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

    private void drawRules(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, int mx, int my) {
        int y = NightKit.BODY_Y + 9;
        String raw = value("winGoal");
        if (raw == null) raw = Boolean.parseBoolean(value("fullCard")) || "25".equals(value("goalCells")) ? "card"
            : number("goalCells", 0) > 0 ? "cells:" + value("goalCells") : "lines:" + number("goalLines", 1);
        String kind = raw.split(":", 2)[0];
        NightKit.cut(g, f, "Условие победы", LABEL_X, y + 5, SEG_X - LABEL_X - 4, NightShell.INK);
        int x = SEG_X;
        String[] keys = {"lines", "cells", "card"};
        String[] names = {"Линии", "Клетки", "Вся карточка"};
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            int w = f.width(names[i]) + 13;
            NightAfterPages.button(g, f, hits, x, y, w, SEG_H, names[i],
                key.equals(kind) ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, root != null,
                mx, my, () -> {
                    if (!key.equals(kind)) goal(host, root, key, key.equals("lines") ? number("goalLines", 1) : 13);
                });
            x += w + 3;
        }
        y += 24;
        if ("lines".equals(kind)) {
            NightKit.cut(g, f, "Сколько линий", LABEL_X, y + 5, SEG_X - LABEL_X - 4, NightShell.INK);
            int lines = Integer.parseInt(raw.substring("lines:".length()));
            for (int n = 1; n <= 5; n++) {
                int count = n;
                NightAfterPages.button(g, f, hits, SEG_X + (n - 1) * 29, y, 27, SEG_H, Integer.toString(n),
                    n == lines ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN,
                    root != null, mx, my, () -> goal(host, root, "lines", count));
            }
        } else if ("cells".equals(kind)) {
            NightKit.cut(g, f, "Сколько клеток", LABEL_X, y + 5, SEG_X - LABEL_X - 4, NightShell.INK);
            int cells = Integer.parseInt(raw.substring("cells:".length()));
            counter(g, f, root, y, cells, 1, 25, cells + " из 25", new int[]{-5, -1, 1, 5}, mx, my,
                next -> goal(host, root, "cells", next));
        }
        String explanation = switch (kind) {
            case "lines" -> "Линия = полный ряд, столбец или диагональ.";
            case "cells" -> "Засчитываются любые закрытые клетки.";
            default -> "Для победы нужно закрыть все 25 клеток.";
        };
        NightKit.small(g, f, explanation, SEG_X, y + 20, NightKit.CR - SEG_X, NightShell.MUTED);
        y += 37;
        NightKit.cut(g, f, "Лимит времени", LABEL_X, y + 5, SEG_X - LABEL_X - 4, NightShell.INK);
        int minutes = number("timeLimitMin", 60);
        counter(g, f, root, y, minutes, 0, 600, minutes == 0 ? "Без лимита" : minutes + " мин", new int[]{-15, -5, 5, 15}, mx, my,
            next -> set(host, root, new String[][] {{"timeLimitMin", Integer.toString(next)}}, "Лимит времени"));
        if (minutes > 0) NightKit.small(g, f, "По таймеру побеждает команда с лучшим счётом.",
            SEG_X, y + 20, NightKit.CR - SEG_X, NightShell.MUTED);
        drawFields(g, host, f, root, RULES, y + 37, mx, my);
    }

    private int number(String key, int fallback) {
        String current = value(key);
        return current == null ? fallback : Integer.parseInt(current);
    }

    private void goal(NightSections.Host host, String root, String kind, int count) {
        if (value("winGoal") != null) {
            set(host, root, new String[][] {{"winGoal", "card".equals(kind) ? kind : kind + ":" + count}}, "Условие победы");
        } else {
            var pairs = switch (kind) {
                case "lines" -> new String[][] {{"goalLines", Integer.toString(count)}, {"goalCells", "0"}, {"fullCard", "false"}};
                case "cells" -> new String[][] {{"goalCells", Integer.toString(count)}, {"fullCard", "false"}};
                default -> new String[][] {{"fullCard", "true"}};
            };
            set(host, root, pairs, "Условие победы");
        }
    }

    private void counter(GuiGraphicsExtractor g, Font f, String root, int y, int current, int min,
                         int max, String label, int[] changes, int mx, int my, java.util.function.IntConsumer change) {
        int[] positions = {SEG_X, SEG_X + 31, NightKit.CR - 60, NightKit.CR - 29};
        for (int i = 0; i < positions.length; i++) {
            int delta = changes[i];
            int next = Math.clamp(current + delta, min, max);
            NightAfterPages.button(g, f, hits, positions[i], y, 29, SEG_H, delta > 0 ? "+" + delta : "−" + (-delta),
                NightShell.Style.PLAIN, root != null && next != current, mx, my, () -> change.accept(next));
        }
        NightKit.card(g, SEG_X + 62, y, NightKit.CR - SEG_X - 124, SEG_H, NightShell.RAISE);
        g.text(f, label, (SEG_X + NightKit.CR - f.width(label)) / 2, y + 5, NightShell.INK, false);
    }

    private void drawFields(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, Field[] fields, int y, int mx, int my) {
        for (var field : fields) {
            String current = value(field.key());
            if ("playMode".equals(field.key()) && current == null
                || "lockout".equals(field.key()) && value("playMode") != null) continue;
            String mix = value("cardMix");
            if ("difficulty".equals(field.key()) && mix != null) {
                NightKit.cut(g, f, "Состав карточки", LABEL_X, y + 5, SEG_X - LABEL_X - 4, NightShell.INK);
                int presetIndex = dev.minihub.questwire.CardMix.PRESETS.indexOf(current == null ? "" : current);
                String label = !"auto".equals(mix) ? "Свой состав" : presetIndex < 0 ? "Обычная"
                    : dev.minihub.questwire.CardMix.PRESET_LABELS.get(presetIndex);
                String difficulty = current;
                NightAfterPages.button(g, f, hits, SEG_X, y, NightKit.CR - SEG_X, SEG_H, "Настроить · " + label,
                    NightShell.Style.PLAIN, root != null, mx, my, () -> cardMix = new NightCardMix(difficulty, mix));
                y += SEG_STEP + 6;
                continue;
            }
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
                    String[][] pair = {{field.key(), v[0]}};
                    hits.add(x, rowY, bw, SEG_H, () -> set(host, root, pair, field.label() + " · " + v[1]));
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
            case "playMode" -> switch (current == null ? "standard" : current) {
                case "hidden" -> "Клетки скрыты до первой находки.";
                case "consume" -> "При закрытии забирается нужное количество.";
                case "inventory" -> "Удерживай предмет, чтобы сохранить клетку.";
                case "lockout" -> "Клетку получает первая команда.";
                default -> "Клетку может закрыть каждая команда.";
            };
            case "lockout" -> "true".equalsIgnoreCase(current) ? "Клетка достаётся только первой команде." : "Клетку может закрыть каждая команда.";
            case "difficulty" -> "Выше сложность, больше редких предметов.";
            case "teamSize" -> "Максимум игроков. Команды могут быть меньше.";
            case "spawnDistance" -> "Блоков от центра зоны до мест старта команд.";
            default -> null;
        };
    }

    // -- match and after: control --

    private void modules(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, int mx, int my) {
        int x = NightKit.CX, y = NightKit.BODY_Y + 8;
        NightShell.heading(g, f, "Мастерская", x, y, NightShell.MUTED);
        workshop(g, host, f, y + 15, mx, my);
        y += 84;
        NightShell.heading(g, f, "Режим заданий", x, y, NightShell.MUTED);
        var modes = new String[][] {{"shared", "Общая гонка"}, {"team", "По командам"}, {"personal", "Личные"}};
        for (int i = 0; i < modes.length; i++) {
            var m = modes[i];
            if (value("questMode") == null) {
                control(g, host, f, root, x + i * 113, y + 14, 109, m[1], "mode " + m[0], false, mx, my);
            } else {
                NightAfterPages.button(g, f, hits, x + i * 113, y + 14, 109, 18, m[1],
                    m[0].equals(value("questMode")) ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN,
                    root != null, mx, my, () -> set(host, root, new String[][] {{"questMode", m[0]}}, "Режим заданий"));
            }
        }
        if (value("matchModes") != null) {
            String events = value("modeEvents");
            String workshop = value("workshopEvents");
            NightKit.cut(g, f, "Ивенты режима · " + (events == null || events.isEmpty() ? "нет шаблона" : events),
                x, y + 48, NightKit.CR - x, NightShell.INK);
            control(g, host, f, root, x, y + 63, 168, "Привязать из мастерской", "modepreset events", false, mx, my);
            NightKit.small(g, f, workshop == null ? "" : workshop, x + 173, y + 68, 160, NightShell.MUTED);
            NightKit.wrap(g, f, "Выбери шаблон в мастерской ивентов, затем привяжи его к режиму.",
                x, y + 86, NightKit.CR - x, NightShell.MUTED, 2);
        }
    }

    private void workshop(GuiGraphicsExtractor g, NightSections.Host host, Font f, int y, int mx, int my) {
        String[] names = {"Задания", "Цены и лимиты", "Ивенты", "Награды за места", "Общие настройки", "Эффекты"};
        var kinds = new AdminWire.Kind[] {AdminWire.Kind.QUEST, AdminWire.Kind.PRODUCT, AdminWire.Kind.EVENT,
            AdminWire.Kind.PODIUM, AdminWire.Kind.GENERAL};
        boolean available = AdminPanel.available(host.minecraft());
        for (int i = 0; i < names.length; i++) {
            int index = i;
            NightAfterPages.button(g, f, hits, NightKit.CX + i % 3 * 113, y + i / 3 * 26, 109, 23, names[i],
                NightShell.Style.PLAIN, available, mx, my, () -> {
                    if (index == kinds.length) AdminPanel.openEffects(host.minecraft());
                    else AdminPanel.open(host.minecraft(), kinds[index]);
                });
        }
    }

    private void control(GuiGraphicsExtractor g, NightSections.Host host, Font f, String root, int x, int y, int w,
            String label, String action, boolean confirm, int mx, int my) {
        boolean enabled = has(host.minecraft(), root, action.split(" ")[0]);
        boolean pending = action.equals(armed) && System.currentTimeMillis() < armedUntil;
        NightAfterPages.button(g, f, hits, x, y, w, NightShell.BTN_H, pending ? "Подтвердить" : label,
            confirm ? NightShell.Style.DANGER : NightShell.Style.PLAIN, enabled, mx, my, () -> {
                if (confirm && (!action.equals(armed) || System.currentTimeMillis() >= armedUntil)) {
                    armed = action;
                    armedUntil = System.currentTimeMillis() + CONFIRM_MS;
                    host.toast(label + " · нажми ещё раз");
                    return;
                }
                if (confirm && armedUntil - System.currentTimeMillis() > CONFIRM_MS - 300) return;
                armed = "";
                var connection = host.minecraft().getConnection();
                if (connection != null && has(host.minecraft(), root, action.split(" ")[0])) {
                    if (action.startsWith("modepreset load ")) {
                        sentValue.clear();
                        sentAt.clear();
                    }
                    connection.sendCommand(root + " " + action);
                    host.toast("Запрос отправлен · " + label);
                }
            });
        if (!enabled && NightAfterPages.over(mx, my, x, y, w, NightShell.BTN_H))
            host.tooltip("Сервер не поддерживает это действие или нет прав");
    }

    private void drawControl(GuiGraphicsExtractor g, NightSections.Host host, Font f, EngineWire.State state, NightSections.Stage stage,
            int mx, int my) {
        var rules = NightKit.rules(state, EngineClient.lobby());
        var kpis = new ArrayList<NightKit.Kpi>();
        kpis.add(new NightKit.Kpi("Игра", rules.preset(), 0));
        if (stage == NightSections.Stage.MATCH) {
            kpis.add(new NightKit.Kpi("Состояние", (Boolean.parseBoolean(value("paused")) ? "Пауза · " : "Идёт · ") + NightKit.clock(state.elapsedSec()), NightShell.MINT));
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
        if (stage == NightSections.Stage.MATCH) {
            NightShell.heading(g, f, "Управление матчем", x, y, NightShell.MUTED);
            y += 13;
            boolean paused = Boolean.parseBoolean(value("paused"));
            control(g, host, f, root, x, y, 109, paused ? "Продолжить" : "Пауза", paused ? "resume" : "pause", false, mx, my);
            control(g, host, f, root, x + 113, y, 109, "Запустить ивент", "eventnow", false, mx, my);
            control(g, host, f, root, x + 226, y, 109, "Всем 100 монет", "bonus", true, mx, my);
            y += 22;
            NightKit.cut(g, f, "Добавить время", x, y + 5, 107, NightShell.MUTED);
            for (int i = 1; i <= 3; i++)
                control(g, host, f, root, x + 113 + (i - 1) * 75, y, 71, "+" + 5 * i + " мин", "extend " + 5 * i, false, mx, my);
            y += 22;
            control(g, host, f, root, x, y, 109, "Завершить матч", "finish", true, mx, my);
            control(g, host, f, root, x + 113, y, 109, "Без победителя", "stop", true, mx, my);
            control(g, host, f, root, x + 226, y, 109, "Всех в лобби", "lobby all", true, mx, my);
            if (admin) {
                NightShell.heading(g, f, "Мастерская", x, y + 26, NightShell.MUTED);
                workshop(g, host, f, y + 39, mx, my);
            }

            int dx = NightKit.DX, dw = NightKit.DR - NightKit.DX;
            int dy = NightKit.BODY_Y + 8;
            NightKit.title(g, f, "Пульт во время матча", dx, dy, dw, NightShell.INK);
            dy = NightKit.wrap(g, f, "Правила посреди матча не меняются. Изменения в «Правилах» применятся со следующего матча.",
                dx, dy + 14, dw, NightShell.MUTED, 6) + 6;
            dy = NightKit.wrap(g, f, "Пауза останавливает таймер и проверку клеток. Мир, задания и ивенты продолжают работать.",
                dx, dy, dw, NightShell.MUTED, 5) + 6;
            NightKit.wrap(g, f, "«Завершить матч» определит места по счёту. Две соседние кнопки отменят игру без призов.",
                dx, dy, dw, NightShell.MUTED, 5);
            NightAfterPages.button(g, f, hits, dx, NightShell.ACTION_Y, dw, NightShell.BTN_H, "Правила следующего матча",
                NightShell.Style.PLAIN, true, mx, my, () -> { editing = true; step = 1; });
        } else {
            NightShell.heading(g, f, "Что дальше", x, y, NightShell.MUTED);
            y += 13;
            NightAfterPages.button(g, f, hits, x, y, 200, 24, "Вернуть всех в лобби", NightShell.Style.START, canLobby, mx, my, () -> {
                EngineClient.toLobby();
                host.toast("Запрос · все возвращаются в лобби");
            });
            NightAfterPages.button(g, f, hits, x + 206, y + 3, w - 206, 18, "Изменить правила", NightShell.Style.PLAIN, true, mx, my, () -> {
                editing = true;
                step = 1;
            });
            y += 30;
            control(g, host, f, root, x, y, 200, "ЕЩЁ РАЗ", "again", true, mx, my);
            y += 22;
            if (admin) NightAfterPages.button(g, f, hits, x, y, 200, 18, "Админ-панель", NightShell.Style.PLAIN, true, mx, my,
                () -> AdminPanel.open(host.minecraft()));

            int dx = NightKit.DX, dw = NightKit.DR - NightKit.DX;
            int dy = NightKit.BODY_Y + 8;
            NightKit.title(g, f, "После матча", dx, dy, dw, NightShell.INK);
            dy = NightKit.wrap(g, f, "«Вернуть всех в лобби» отправляет всех к столу. «Ещё раз» запустит новую игру для игроков лобби с новой карточкой.",
                dx, dy + 14, dw, NightShell.MUTED, 6) + 6;
            NightKit.wrap(g, f, "«Изменить правила» меняет настройки следующего матча.", dx, dy, dw, NightShell.MUTED, 4);
        }
    }

    // ---- input ----

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        return loadout != null && loadout.wheel(mx, my, amount);
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }
}
