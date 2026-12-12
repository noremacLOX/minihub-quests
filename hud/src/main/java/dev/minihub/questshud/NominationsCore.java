package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiData.Stat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pure logic of the podium and the joke nominations (task D). No game classes here. */
final class NominationsCore {
    private NominationsCore() {}

    /** A player or a team as one row of the results. head = null for a team. */
    record Entry(String id, String name, int color, UUID head, int place, int cells, int coins,
                 Map<String, Long> stats, double far, int joinT, double played,
                 Map<String, Map<String, Long>> detail) {
        long stat(String key) { return stats.getOrDefault(key, 0L); }
    }

    record Nomination(String icon, String title, List<Entry> winners, String value) {}

    static List<Entry> entries(ItogiData.Match m, boolean teamMode) {
        List<Entry> out = new ArrayList<>();
        Map<UUID, ItogiData.Player> byId = new HashMap<>();
        for (var p : m.players()) byId.put(p.id(), p);
        if (teamMode && m.teams() != null && !m.teams().isEmpty()) {
            for (var t : m.teams()) {
                Map<String, Long> sum = new HashMap<>();
                double far = 0;
                int coins = 0;
                for (UUID id : t.members()) {
                    var p = byId.get(id);
                    if (p == null) continue;
                    coins += p.coins();
                    far = Math.max(far, far(m, p));
                    for (var e : p.stats().entrySet()) {
                        if (Stat.FARTHEST.equals(e.getKey())) sum.merge(e.getKey(), e.getValue(), Math::max);
                        else sum.merge(e.getKey(), e.getValue(), Long::sum);
                    }
                }
                if (t.stats() != null) sum.putAll(t.stats());
                double tp = 0;
                for (UUID id : t.members()) tp = Math.max(tp, played(m, id));
                out.add(new Entry(t.id(), t.name(), t.color(), null, t.place(), t.cells(), coins, sum, far, 0, tp == 0 ? 1 : tp, null));
            }
        } else {
            for (var p : m.players()) {
                out.add(new Entry(p.id().toString(), p.name(), p.color(), p.id(), p.place(), p.cells(), p.coins(),
                    p.stats() == null ? Map.of() : p.stats(), far(m, p), joinT(m, p.id()), played(m, p.id()), p.detail()));
            }
        }
        return out;
    }

    /** JOIN that is a first arrival, not a "вернулся" after a LEAVE. */
    static boolean lateJoin(ItogiData.Event e) {
        return "JOIN".equals(e.kind()) && (e.text() == null || !e.text().contains("вернул"));
    }

    /** Second of the first JOIN event of the player, 0 when present from the start. */
    static int joinT(ItogiData.Match m, UUID id) {
        int t = 0;
        for (var e : m.events()) if (lateJoin(e) && id.equals(e.actor())) { t = e.t(); break; }
        return t;
    }

    /** Share of the match the player was connected: JOIN/LEAVE events cut the time away. */
    static double played(ItogiData.Match m, UUID id) {
        int total = Math.max(1, m.durationSec());
        int away = 0, since = -1;
        var evs = new ArrayList<>(m.events());
        evs.sort(Comparator.comparingInt(ItogiData.Event::t));
        boolean joinedLater = evs.stream().anyMatch(e -> lateJoin(e) && id.equals(e.actor()));
        if (joinedLater) {
            for (var e : evs) if (lateJoin(e) && id.equals(e.actor())) { away += e.t(); break; }
        }
        boolean first = true;
        for (var e : evs) {
            if (!id.equals(e.actor())) continue;
            if ("LEAVE".equals(e.kind())) since = e.t();
            else if ("JOIN".equals(e.kind())) {
                if (joinedLater && first && lateJoin(e)) { first = false; continue; }
                if (since >= 0) { away += e.t() - since; since = -1; }
            }
        }
        if (since >= 0) away += total - since;
        return Math.max(0, Math.min(1, 1 - away / (double) total));
    }

    /** Blocks from the spawn to the farthest point. */
    static double far(ItogiData.Match m, ItogiData.Player p) {
        double d = Math.hypot(p.farX() - m.spawnX(), p.farZ() - m.spawnZ());
        if (d > 0) return d;
        return p.stats() == null ? 0 : p.stats().getOrDefault(Stat.FARTHEST, 0L);
    }

    /** Places 1..3: the Bingo place when known, otherwise cells then coins. */
    static List<Entry> podium(List<Entry> all) {
        List<Entry> sorted = new ArrayList<>(all);
        boolean known = sorted.stream().anyMatch(e -> e.place() > 0);
        Comparator<Entry> byScore = Comparator.comparingInt(Entry::cells).reversed()
            .thenComparing(Comparator.comparingInt(Entry::coins).reversed());
        if (known) {
            sorted.sort(Comparator.comparingInt((Entry e) -> e.place() > 0 ? e.place() : Integer.MAX_VALUE).thenComparing(byScore));
        } else {
            sorted.sort(byScore);
        }
        return sorted.subList(0, Math.min(3, sorted.size()));
    }

    static long distance(Entry e) { return e.stat(Stat.DISTANCE); }
    static long fish(Entry e) { return e.stat(Stat.SWIM) + e.stat(Stat.UNDERWATER) + e.stat(Stat.ON_WATER); }

    /** The up to eight nominations, empty ones skipped. */
    static List<Nomination> nominations(List<Entry> all) { return nominations(all, null); }

    /** namer(kind, id) gives a localised name; kind is "block" or "mob". May be null. */
    static List<Nomination> nominations(List<Entry> all, java.util.function.BiFunction<String, String, String> namer) {
        List<Nomination> out = new ArrayList<>();
        add(out, "minecraft:leather_boots", "Марафонец", all, NominationsCore::distance, true, v -> km(v));
        add(out, "minecraft:cod", "Рыба", all, NominationsCore::fish, true, v -> km(v) + " вплавь");
        add(out, "minecraft:tnt", "Камикадзе", all, e -> e.stat(Stat.DEATHS), true,
            v -> v + " " + plural(v, "смерть", "смерти", "смертей"));
        homebody(out, all);
        add(out, "minecraft:iron_pickaxe", "Крот", all, e -> e.stat(Stat.BLOCKS_MINED), true,
            v -> group(v) + " " + plural(v, "блок", "блока", "блоков"), "blocks_mined", "block", namer);
        add(out, "minecraft:compass", "Турист", all, e -> Math.round(e.far()), true, v -> group(v) + " бл. от спавна");
        add(out, "minecraft:rabbit_foot", "Кузнечик", all, e -> e.stat(Stat.JUMPS), true,
            v -> group(v) + " " + plural(v, "прыжок", "прыжка", "прыжков"));
        add(out, "minecraft:iron_sword", "Мясник", all, e -> e.stat(Stat.MOB_KILLS), true,
            v -> v + " " + plural(v, "моб", "моба", "мобов"), "mob_kills", "mob", namer);
        late(out, all);
        return out;
    }

    /** Fun nomination: the latest joiner who still captured a cell (player mode only). */
    private static void late(List<Nomination> out, List<Entry> all) {
        Entry best = null;
        for (Entry e : all) if (e.head() != null && e.joinT() > 0 && e.cells() > 0 && (best == null || e.joinT() > best.joinT())) best = e;
        if (best != null) out.add(new Nomination("minecraft:clock", "Опоздавший", List.of(best), "зашёл на " + clock(best.joinT())));
    }

    interface Value { long of(Entry e); }
    interface Fmt { String of(long v); }

    private static void add(List<Nomination> out, String icon, String title, List<Entry> all, Value val, boolean max, Fmt fmt,
                            String detailKey, String kind, java.util.function.BiFunction<String, String, String> namer) {
        int before = out.size();
        add(out, icon, title, all, val, max, fmt);
        if (namer == null || out.size() == before) return;
        var n = out.get(before);
        if (n.winners().size() != 1) return;
        var d = n.winners().get(0).detail();
        if (d == null || d.get(detailKey) == null || d.get(detailKey).isEmpty()) return;
        var top = java.util.Collections.max(d.get(detailKey).entrySet(), Map.Entry.comparingByValue());
        String name = namer.apply(kind, top.getKey());
        if (name != null && !name.isEmpty()) out.set(before, new Nomination(n.icon(), n.title(), n.winners(), n.value() + ", больше всего " + name));
    }

    private static void add(List<Nomination> out, String icon, String title, List<Entry> all, Value val, boolean max, Fmt fmt) {
        long best = 0;
        for (Entry e : all) best = Math.max(best, val.of(e));
        if (best <= 0) return;
        List<Entry> winners = new ArrayList<>();
        for (Entry e : all) if (val.of(e) == best) winners.add(e);
        out.add(new Nomination(icon, title, winners, fmt.of(best)));
    }

    /** Smallest distance, only when somebody moved and there is more than one participant. */
    private static void homebody(List<Nomination> out, List<Entry> allEntries) {
        List<Entry> all = allEntries.stream().filter(e -> e.played() >= 0.5).toList();
        if (all.size() < 2 || all.stream().noneMatch(e -> distance(e) > 0)) return;
        long min = Long.MAX_VALUE, max = 0;
        for (Entry e : all) { min = Math.min(min, distance(e)); max = Math.max(max, distance(e)); }
        if (min == max) return;
        List<Entry> winners = new ArrayList<>();
        for (Entry e : all) if (distance(e) == min) winners.add(e);
        out.add(new Nomination("minecraft:red_bed", "Домосед", winners, min == 0 ? "не сдвинулся с места" : km(min)));
    }

    /** "Mur", "Mur, Lina", "Mur, Lina +2". */
    static String names(List<Entry> winners) {
        if (winners.size() <= 2) return String.join(", ", winners.stream().map(Entry::name).toList());
        return winners.get(0).name() + ", " + winners.get(1).name() + " +" + (winners.size() - 2);
    }

    /** Blocks to "800 бл." below a kilometre, otherwise "2,7 км". */
    static String km(long blocks) {
        if (blocks < 1000) return blocks + " бл.";
        return String.format(java.util.Locale.ROOT, "%.1f км", blocks / 1000.0).replace('.', ',');
    }

    static String group(long v) {
        String s = Long.toString(Math.abs(v));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) b.append(' ');
            b.append(s.charAt(i));
        }
        return (v < 0 ? "-" : "") + b;
    }

    static String plural(long n, String one, String few, String many) {
        long a = Math.abs(n) % 100, d = a % 10;
        if (a >= 11 && a <= 14) return many;
        if (d == 1) return one;
        if (d >= 2 && d <= 4) return few;
        return many;
    }

    static String clock(int sec) {
        return String.format("%02d:%02d", sec / 60, sec % 60);
    }

    /** Name and colour of the one who acted: the player, or in team mode the player's team. */
    record Who(String key, String name, int color) {}

    static Who who(ItogiData.Match m, UUID id, boolean teamMode) {
        if (id == null) return new Who("", "-", 0x9AA0AA);
        ItogiData.Player p = null;
        for (var q : m.players()) if (q.id().equals(id)) { p = q; break; }
        if (p == null) return new Who(id.toString(), "?", 0x9AA0AA);
        if (teamMode && m.teams() != null && p.teamId() != null && !p.teamId().isEmpty()) {
            for (var t : m.teams()) if (t.id().equals(p.teamId())) return new Who("team:" + t.id(), t.name(), t.color());
        }
        return new Who(p.id().toString(), p.name(), p.color());
    }
}
