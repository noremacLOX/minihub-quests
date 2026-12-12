package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.EngineWire;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Стол (prototype V.table): rules of this game, the team columns to sit at, ready mark and the host's start. */
final class NightTablePage implements NightSections.Page {
    private static final int COLS = 4, GAP = 6, COL_W = (NightKit.CR - NightKit.CX - 3 * GAP) / COLS, MIN_H = 80;

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private int contentH, cell;
    private boolean preview = true;

    @Override public String title() { return "Стол"; }
    @Override public String icon() { return "bingo"; }
    @Override public boolean available(NightSections.Host host) { return EngineClient.active(); }
    @Override public String hint(NightSections.Host host) { return preview ? "Карточка, с которой начнётся матч · Клик по клетке покажет её цель" : "Выбери команду и отметь готовность"; }
    @Override public void reset(NightSections.Host host) { scroll.offset = 0; preview = true; cell = 0; }

    private static UUID me(NightSections.Host host) {
        var player = host.minecraft().player;
        return player == null ? null : player.getUUID();
    }

    private static String myName(NightSections.Host host) {
        var player = host.minecraft().player;
        return player == null ? "" : player.getName().getString();
    }

    private static LinkedHashSet<UUID> members(EngineWire.State s) {
        var set = new LinkedHashSet<UUID>();
        for (var team : s.teams()) for (var m : team.members()) set.add(m.id());
        return set;
    }

    /**
     * Host name: from the lobby payload, else the player himself when he may start; "" when the server says
     * no operator is online (empty host in the payload); "-" when the server is old and the host is unknown.
     */
    private static String hostName(NightSections.Host host, EngineWire.State s, EngineWire.Lobby lobby) {
        if (lobby != null && lobby.host() != null && !lobby.host().isEmpty()) return lobby.host();
        if (s != null && s.canStart()) return myName(host);
        return lobby != null ? "" : "-";
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mouseX, int mouseY, float tick) {
        hits.clear();
        var f = host.font();
        var s = EngineClient.state();
        if (s == null) {
            NightKit.stripLine(g);
            NightKit.empty(g, f, "Нет связи с движком Бинго. Зайди в лобби Бинго на сервере.", 0, NightKit.BODY_Y, 566,
                NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var lobby = EngineClient.lobby();
        var seated = members(s);
        int total = seated.size();
        String readyText;
        if (lobby == null) readyText = "нет отметок";
        else {
            int ready = 0;
            for (UUID id : seated) if (lobby.ready().contains(id)) ready++;
            readyText = ready + " из " + total;
        }
        boolean draft = s.phase() == EngineWire.PHASE_LOBBY && s.cells().size() == 25;
        if (draft) {
            NightKit.stripLine(g);
            NightAfterPages.button(g, f, hits, NightKit.CX, 46, 109, 20, "Карточка", preview ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN,
                true, mouseX, mouseY, () -> preview = true);
            NightAfterPages.button(g, f, hits, NightKit.CX + 114, 46, 104, 20, "Команды", preview ? NightShell.Style.PLAIN : NightShell.Style.PRIMARY,
                true, mouseX, mouseY, () -> preview = false);
            NightKit.cut(g, f, "Игроков за столом · " + total + "        Готовы · " + readyText, 248, 52, 306, NightShell.MUTED);
        } else NightKit.strip(g, f, List.of(
            new NightKit.Kpi("За столом", total + " " + NightKit.plural(total, "игрок", "игрока", "игроков"), 0),
            new NightKit.Kpi("Готовы", readyText, 0),
            new NightKit.Kpi("Ведущий", hostName(host, s, lobby).isEmpty() ? "нет в сети" : hostName(host, s, lobby), 0)));
        NightKit.split(g);
        if (draft && preview) drawDraft(g, host, s, mouseX, mouseY);
        else drawContent(g, host, s, mouseX, mouseY);
        drawDetail(g, host, s, lobby, mouseX, mouseY);
    }

    private void drawDraft(GuiGraphicsExtractor g, NightSections.Host host, EngineWire.State state, int mx, int my) {
        var f = host.font();
        int x0 = NightKit.CX, y0 = NightKit.BODY_Y + 7, pitch = 40;
        for (int i = 0; i < state.cells().size(); i++) {
            var def = state.cells().get(i);
            var tile = EngineSnapshot.tile(def, "");
            int x = x0 + i % 5 * pitch, y = y0 + i / 5 * pitch;
            boolean hover = over(mx, my, x, y, pitch - 2, pitch - 2);
            NightKit.tile(g, x, y, pitch - 2, pitch - 2, cell == i, hover, false);
            if (tile.hidden()) g.text(f, "?", x + 17, y + 15, NightShell.MUTED, false);
            else BingoDraw.icon(g, tile, x + 7, y + 7, 24);
            if (def.kind() != EngineWire.KIND_TASK && def.count() > 1) g.text(f, "" + def.count(), x + 24, y + 26, NightShell.INK, true);
            int next = i;
            hits.add(x, y, pitch - 2, pitch - 2, () -> cell = next);
            if (hover) host.tooltip(BingoDraw.plain(tile.name()));
        }
        int x = x0 + 5 * pitch + 8, w = NightKit.CR - x;
        var def = state.cells().get(Math.clamp(cell, 0, state.cells().size() - 1));
        var selected = EngineSnapshot.tile(def, "");
        NightShell.heading(g, f, "Клетка " + (cell + 1), x, y0 + 5, NightShell.MUTED);
        int y = NightKit.wrap(g, f, BingoDraw.plain(selected.name()), x, y0 + 20, w, NightShell.INK, 4) + 10;
        if (!def.lore().isBlank()) y = NightKit.wrap(g, f, def.lore(), x, y, w, NightShell.MUTED, 7) + 8;
        var mc = host.minecraft();
        var connection = mc.getConnection();
        String root = NightHostPage.root(mc);
        var command = root == null || connection == null ? null : connection.getCommands().getRoot().getChild(root);
        if (state.canStart() && command != null && command.getChild("reroll") != null) {
            NightAfterPages.button(g, f, hits, x, 259, w, 20, "Другая карточка", NightShell.Style.PRIMARY, true, mx, my, () -> {
                connection.sendCommand(root + " reroll");
                host.toast("Запрос · другая карточка");
            });
            NightKit.wrap(g, f, "При смене сбрасывается готовность игроков.", x, 287, w, NightShell.MUTED, 3);
        }
    }

    private void drawContent(GuiGraphicsExtractor g, NightSections.Host host, EngineWire.State s, int mouseX, int mouseY) {
        var f = host.font();
        int top = NightKit.BODY_Y, bottom = NightKit.BOTTOM;
        int view = bottom - top;
        scroll.clamp(contentH, view);
        int y0 = top + 7 - scroll.offset;
        boolean lobbyPhase = s.phase() == EngineWire.PHASE_LOBBY;
        String mine = s.myTeam() == null ? "" : s.myTeam();
        g.enableScissor(0, top, NightKit.SPLIT, bottom);
        int y = NightKit.rulesBox(g, f, NightKit.rules(s, EngineClient.lobby()), NightKit.CX, y0, NightKit.CR - NightKit.CX);
        y += 9;
        NightShell.heading(g, f, lobbyPhase ? "Команды · нажми, чтобы сесть" : "Команды матча", NightKit.CX, y, NightShell.MUTED);
        y += 13;
        var teams = s.teams();
        if (teams.isEmpty()) {
            NightKit.empty(g, f, "Команд пока нет", NightKit.CX, y, NightKit.CR - NightKit.CX, 40);
            y += 40;
        }
        boolean inView = mouseY >= top && mouseY < bottom && mouseX < NightKit.SPLIT;
        for (int row = 0; row * COLS < teams.size(); row++) {
            int rowH = MIN_H;
            for (int c = 0; c < COLS && row * COLS + c < teams.size(); c++) {
                rowH = Math.max(rowH, 42 + teams.get(row * COLS + c).members().size() * 10);
            }
            for (int c = 0; c < COLS && row * COLS + c < teams.size(); c++) {
                var team = teams.get(row * COLS + c);
                int x = NightKit.CX + c * (COL_W + GAP);
                drawColumn(g, host, team, x, y, rowH, team.key().equals(mine), lobbyPhase, inView, mouseX, mouseY, top, bottom);
            }
            y += rowH + GAP;
        }
        g.disableScissor();
        contentH = y + scroll.offset - (top + 7) + 7;
        scroll.clamp(contentH, view);
        NightKit.scrollbar(g, NightKit.CR + 4, top, bottom, scroll.offset, contentH);
    }

    private void drawColumn(GuiGraphicsExtractor g, NightSections.Host host, EngineWire.Team team, int x, int y, int h, boolean mine,
            boolean lobbyPhase, boolean inView, int mouseX, int mouseY, int top, int bottom) {
        var f = host.font();
        int rgb = 0xFF000000 | team.rgb();
        boolean hover = inView && mouseX >= x && mouseX < x + COL_W && mouseY >= y && mouseY < y + h;
        boolean joinable = lobbyPhase && !mine;
        NightKit.card(g, x, y, COL_W, h, hover && joinable ? NightShell.HOVER : NightShell.RAISE);
        g.fill(x + 2, y + 2, x + COL_W - 2, y + 6, rgb); // team colour top bar
        if (mine) NightKit.ring(g, x, y, COL_W, h, 2, NightShell.GOLD);
        NightKit.title(g, f, team.name(), x + 6, y + 10, COL_W - 12, rgb);
        int my = y + 23;
        if (team.members().isEmpty()) {
            NightKit.small(g, f, "свободно", x + 6, my + 1, COL_W - 12, NightShell.MUTED);
        }
        for (var m : team.members()) {
            NightKit.head(g, host, m.id(), x + 6, my, 8);
            NightKit.name(g, f, m.id(), m.name(), x + 17, my, COL_W - 23, NightShell.INK);
            my += 10;
        }
        int bx = x + 5, by = y + h - 20, bw = COL_W - 10, bh = 15;
        boolean overButton = inView && mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh;
        String label = mine ? (overButton && lobbyPhase ? "Выйти" : "Ты здесь") : "Сесть сюда";
        NightShell.button(g, f, bx, by, bw, bh, label, NightShell.Style.PLAIN, lobbyPhase, overButton);
        if (!lobbyPhase) return;
        int cy = Math.max(y, top), ch = Math.min(y + h, bottom) - cy;
        if (ch <= 0) return;
        String key = team.key();
        if (mine) {
            int vy = Math.max(by, top), vh = Math.min(by + bh, bottom) - vy;
            if (vh > 0) hits.add(bx, vy, bw, vh, BingoTeams::leave);
        } else hits.add(x, cy, COL_W, ch, () -> BingoTeams.join(key));
    }

    private void drawDetail(GuiGraphicsExtractor g, NightSections.Host host, EngineWire.State s, EngineWire.Lobby lobby,
            int mouseX, int mouseY) {
        var f = host.font();
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        UUID me = me(host);
        NightKit.head(g, host, me, x + 1, 85, 12);
        NightKit.title(g, f, myName(host), x + 17, 86, w - 17, NightShell.INK);
        EngineWire.Team myTeam = null;
        for (var t : s.teams()) if (t.key().equals(s.myTeam())) myTeam = t;
        if (myTeam != null) {
            String lead = "Команда ";
            g.text(f, lead, x, 102, NightShell.MUTED, false);
            NightKit.title(g, f, myTeam.name(), x + f.width(lead), 102, w - f.width(lead), 0xFF000000 | myTeam.rgb());
        } else g.text(f, "Ты пока без команды", x, 102, NightShell.MUTED, false);
        int y = 118;
        boolean lobbyPhase = s.phase() == EngineWire.PHASE_LOBBY;
        if (EngineClient.readySupported() && lobbyPhase) {
            boolean ready = me != null && lobby != null && lobby.ready().contains(me);
            boolean hover = over(mouseX, mouseY, x, y, w, 18);
            NightShell.button(g, f, x, y, w, 18, ready ? "Готов. Отменить" : "Я готов",
                ready ? NightShell.Style.PLAIN : NightShell.Style.PRIMARY, true, hover);
            hits.add(x, y, w, 18, () -> EngineClient.ready(!ready));
            y += 28;
        }
        if (host.host()) {
            NightShell.heading(g, f, "Ты ведущий", x, y, NightShell.MUTED);
            y += 12;
            boolean canBuild = NightSections.page(NightSections.HOST) != null || AdminPanel.available(host.minecraft());
            if (canBuild) {
                boolean hover = over(mouseX, mouseY, x, y, w, 18);
                NightShell.button(g, f, x, y, w, 18, "", NightShell.Style.PLAIN, true, hover);
                String label = "Собрать игру";
                int lw = f.width(label) + 14;
                int lx = x + (w - lw) / 2;
                if (!PullTabs.iconSized(g, "admin", lx, y + 4, 10)) PullTabs.icon(g, "admin", lx, y + 4, 1);
                g.text(f, label, lx + 14, y + 5, NightShell.INK, false);
                hits.add(x, y, w, 18, () -> host.open(NightSections.HOST));
                y += 24;
            }
            if (lobbyPhase) {
                boolean hover = over(mouseX, mouseY, x, y, w, 24);
                boolean can = s.canStart();
                NightShell.button(g, f, x, y, w, 24, "СТАРТ", NightShell.Style.START, can, hover && can);
                if (can) hits.add(x, y, w, 24, EngineClient::start);
                y += 30;
                NightKit.wrap(g, f, can ? "Можно стартовать, не дожидаясь всех." : "Стартовать может оператор, который стоит в лобби.",
                    x, y, w, NightShell.MUTED, 3);
            } else starting(g, host, s, x, y, w);
        } else {
            if (!lobbyPhase) {
                starting(g, host, s, x, y, w);
                return;
            }
            String name = hostName(host, s, lobby);
            Component line = name.isEmpty()
                ? Component.literal("Ведущего сейчас нет в сети: стартовать может только оператор.").withColor(NightShell.MUTED & 0xFFFFFF)
                : name.equals("-") // old server: the host is unknown
                ? Component.literal("Игру запускает оператор сервера.").withColor(NightShell.MUTED & 0xFFFFFF)
                : Component.literal("Игру запускает ведущий ").withColor(NightShell.MUTED & 0xFFFFFF)
                    .append(Component.literal(name).withStyle(ChatFormatting.BOLD).withColor(NightShell.INK & 0xFFFFFF))
                    .append(Component.literal(".").withColor(NightShell.MUTED & 0xFFFFFF));
            int ly = y + 2;
            for (var seq : f.split(line, w)) {
                g.text(f, seq, x, ly, NightShell.MUTED, false);
                ly += 10;
            }
        }
    }

    /** STARTING / COUNTDOWN (and a running match) instead of the start button. */
    private static void starting(GuiGraphicsExtractor g, NightSections.Host host, EngineWire.State s, int x, int y, int w) {
        var f = host.font();
        String head, sub;
        switch (s.phase()) {
            case EngineWire.PHASE_STARTING -> { head = "Матч запускается"; sub = "Ищем места старта..."; }
            case EngineWire.PHASE_COUNTDOWN -> { head = "Матч запускается"; sub = "Старт через " + s.countdownSec() + " с"; }
            case EngineWire.PHASE_LIVE -> { head = "Матч идёт"; sub = "Время " + NightKit.clock(s.elapsedSec()); }
            default -> { head = "Матч окончен"; sub = s.countdownSec() > 0 ? "Возврат в лобби через " + s.countdownSec() + " с" : ""; }
        }
        NightKit.card(g, x, y, w, 34, NightShell.RAISE);
        NightKit.title(g, f, head, x + 8, y + 7, w - 16, NightShell.MINT);
        NightKit.cut(g, f, sub, x + 8, y + 20, w - 16, NightShell.INK);
    }

    private static boolean over(int mx, int my, int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        return hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (preview && EngineClient.phase(EngineWire.PHASE_LOBBY) && EngineClient.state().cells().size() == 25) return false;
        if (mx >= NightKit.SPLIT || my < NightKit.BODY_Y || my >= NightKit.BOTTOM) return false;
        return scroll.wheel(amount, 24, contentH, NightKit.BOTTOM - NightKit.BODY_Y);
    }
}
