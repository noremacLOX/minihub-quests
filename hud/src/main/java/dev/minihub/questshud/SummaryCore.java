package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Pure logic of the "Сводка" tab: header facts and key moments computed from the stored match. No game classes. */
final class SummaryCore {
    private SummaryCore() {}

    record Fact(String label, String value) {}
    /** t = second on the map to jump to; color = RGB of the player the moment is about (0 = none). */
    record Moment(String title, String text, int t, int color) {}
    record Result(List<Fact> facts, List<Moment> moments, String winnerName, int winnerColor) {}

    private record Cap(int t, UUID actor, String item) {}

    static Result compute(ItogiData.Match m, Function<String, String> itemName) {
        boolean teamMatch = m.teams() != null && m.players().stream().anyMatch(p -> p.teamId() != null && !p.teamId().isEmpty())
            && m.teams().size() < m.players().size();
        var podium = NominationsCore.podium(NominationsCore.entries(m, teamMatch));
        var win = podium.isEmpty() ? null : podium.get(0);

        String finish = "";
        for (var e : m.events()) if ("FINISH".equals(e.kind()) && e.text() != null && !e.text().isEmpty()) finish = e.text();
        String winnerName = win == null || !m.completed() && win.cells() == 0 ? "Ничья" : win.name();
        String how = !finish.isEmpty() ? finish : goalText(m.goal());

        var facts = new ArrayList<Fact>();
        facts.add(new Fact("Режим", modeText(m.mode())));
        facts.add(new Fact("Цель", goalText(m.goal())));
        int cellCount = m.cells() == null ? 0 : m.cells().size();
        facts.add(new Fact("Карточка", cellCount == 0 ? "-" : cellCount + " " + NominationsCore.plural(cellCount, "клетка", "клетки", "клеток")));
        facts.add(new Fact("Длительность", StatsFormat.duration(m.durationSec())));
        facts.add(new Fact("Победитель", winnerName));
        facts.add(new Fact("Как победили", how.isEmpty() ? "-" : how));
        facts.add(new Fact("Дата", StatsFormat.date(m.startedAt())));
        int pc = m.players().size();
        facts.add(new Fact("Игроков", pc + " " + NominationsCore.plural(pc, "игрок", "игрока", "игроков")));

        var caps = captures(m);
        var moments = new ArrayList<Moment>();
        if (!caps.isEmpty()) {
            var first = caps.get(0);
            var w = NominationsCore.who(m, first.actor(), false);
            moments.add(new Moment("Первая клетка", w.name() + " · «" + itemName.apply(first.item()) + "»", first.t(), w.color()));
            int bestGap = -1;
            Cap bestCap = null;
            for (int i = 1; i < caps.size(); i++) {
                int gap = caps.get(i).t() - caps.get(i - 1).t();
                if (gap > bestGap) { bestGap = gap; bestCap = caps.get(i); }
            }
            if (bestCap != null && bestGap > 0) {
                var wl = NominationsCore.who(m, bestCap.actor(), false);
                moments.add(new Moment("Самая долгая клетка", "«" + itemName.apply(bestCap.item()) + "» · " + wl.name()
                    + " · пауза " + StatsFormat.duration(bestGap), bestCap.t(), wl.color()));
            }
        }
        if (win != null && !caps.isEmpty()) {
            Set<UUID> members = members(m, win);
            Cap last = null;
            for (var c : caps) if (c.actor() != null && members.contains(c.actor())) last = c;
            if (last != null) {
                var wd = NominationsCore.who(m, last.actor(), false);
                moments.add(new Moment("Решающая клетка", wd.name() + " · «" + itemName.apply(last.item()) + "»", last.t(), win.color()));
            }
        }
        var comeback = comeback(m);
        if (comeback != null) moments.add(comeback);
        var trip = farthest(m);
        if (trip != null) moments.add(trip);
        return new Result(facts, moments, winnerName, win == null ? 0 : win.color());
    }

    static String modeText(String mode) {
        if (mode == null || mode.isEmpty()) return "-";
        return switch (mode.toLowerCase(java.util.Locale.ROOT)) {
            case "bingo" -> "Бинго";
            default -> mode;
        };
    }

    static String goalText(String goal) {
        if (goal == null || goal.isEmpty()) return "-";
        if (goal.matches("\\d+")) {
            int n = Integer.parseInt(goal);
            return n + " " + NominationsCore.plural(n, "клетка", "клетки", "клеток");
        }
        return goal;
    }

    private static Set<UUID> members(ItogiData.Match m, NominationsCore.Entry win) {
        Set<UUID> out = new HashSet<>();
        if (m.teams() != null) for (var t : m.teams()) if (t.id().equals(win.id()) && t.members() != null) out.addAll(t.members());
        if (out.isEmpty()) {
            try { out.add(UUID.fromString(win.id())); } catch (IllegalArgumentException ignored) { }
        }
        return out;
    }

    /** All captures by time: CELL events, or the first-capture data of the card cells when there are no events. */
    private static List<Cap> captures(ItogiData.Match m) {
        var out = new ArrayList<Cap>();
        for (var e : m.events()) if ("CELL".equals(e.kind())) out.add(new Cap(e.t(), e.actor(), e.item() == null ? "" : e.item()));
        if (out.isEmpty() && m.cells() != null) {
            for (var c : m.cells()) if (c.t() >= 0) out.add(new Cap(c.t(), c.firstPlayer(), c.item()));
        }
        out.sort(Comparator.comparingInt(Cap::t));
        return out;
    }

    private static int cellsAt(List<ItogiData.TeamPoint> pts, int t) {
        int v = 0;
        for (var p : pts) if (p.t() <= t) v = p.cells();
        return v;
    }

    /** The finishing leader was behind another team at some moment: the biggest deficit (at least 2 cells). */
    private static Moment comeback(ItogiData.Match m) {
        if (m.race() == null || m.race().isEmpty()) return null;
        var lines = RaceDraw.lines(m);
        if (lines.size() < 2) return null;
        RaceDraw.Line leader = null;
        int best = -1;
        boolean tie = false;
        for (var l : lines) {
            int fin = l.pts().isEmpty() ? 0 : l.pts().get(l.pts().size() - 1).cells();
            if (fin > best) { best = fin; leader = l; tie = false; } else if (fin == best) tie = true;
        }
        if (leader == null || tie || best <= 0) return null;
        int worst = 0, worstT = 0;
        var times = new HashSet<Integer>();
        for (var l : lines) for (var p : l.pts()) times.add(p.t());
        for (int t : times) {
            int top = 0;
            for (var l : lines) if (l != leader) top = Math.max(top, cellsAt(l.pts(), t));
            int deficit = top - cellsAt(leader.pts(), t);
            if (deficit > worst) { worst = deficit; worstT = t; }
        }
        if (worst < 2) return null;
        return new Moment("Камбэк", leader.name() + " · отставание " + worst + " "
            + NominationsCore.plural(worst, "клетка", "клетки", "клеток") + " на " + StatsFormat.duration(worstT) + ", но победа",
            worstT, leader.color());
    }

    /** Track point farthest from spawn; the overworld only when the match has overworld tracks (as the export picture). */
    private static Moment farthest(ItogiData.Match m) {
        if (m.tracks() == null) return null;
        boolean overworld = m.tracks().stream().anyMatch(t -> t.dimension() != null && t.dimension().endsWith("overworld"));
        double best = 0;
        UUID who = null;
        int bt = 0;
        for (var tr : m.tracks()) {
            if (overworld && !(tr.dimension() != null && tr.dimension().endsWith("overworld"))) continue;
            for (int i = 0; i < tr.x().length; i++) {
                double d = Math.hypot(tr.x()[i] - m.spawnX(), tr.z()[i] - m.spawnZ());
                if (d > best) { best = d; who = tr.player(); bt = tr.t()[i]; }
            }
        }
        if (who == null || best < 1) return null;
        var w = NominationsCore.who(m, who, false);
        return new Moment("Дальний поход", w.name() + " · " + StatsFormat.distance(Math.round(best)) + " от старта", bt, w.color());
    }
}
