package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-player numbers derived from one stored match (deaths, time per dimension, coins spent). No Minecraft types. */
final class MatchInsights {
    private MatchInsights() {}

    /** Keys put into {@link StatsCore.Ent} value maps for the compare view. */
    static final String SPENT = "x_spent", DIM_O = "x_dim_o", DIM_N = "x_dim_n", DIM_E = "x_dim_e";

    /** "o", "n" or "e" for overworld, nether, end. */
    static String dimKey(String dimension) {
        return dimension == null ? "o" : dimension.contains("nether") ? "n" : dimension.contains("end") ? "e" : "o";
    }

    static String dimName(String dimension) {
        return switch (dimKey(dimension)) { case "n" -> "Незер"; case "e" -> "Энд"; default -> "Верхний мир"; };
    }

    /** Cause of a DEATH event: the server text without the leading player name ("убит: Зомби"), "погиб" when empty. */
    static String deathCause(ItogiData.Event e, String actorName) {
        String text = e.text() == null ? "" : e.text().trim();
        if (actorName != null && !actorName.isEmpty() && text.startsWith(actorName)) text = text.substring(actorName.length()).trim();
        return text.isEmpty() ? "погиб" : text;
    }

    /** Deaths per player from DEATH events; players without events fall back to the stored stat. */
    static Map<UUID, Integer> deaths(ItogiData.Match m) {
        var out = new HashMap<UUID, Integer>();
        if (m.events() != null) for (var e : m.events()) if ("DEATH".equals(e.kind()) && e.actor() != null) out.merge(e.actor(), 1, Integer::sum);
        for (var p : m.players()) {
            if (out.containsKey(p.id())) continue;
            long stat = p.stats() == null ? 0 : p.stats().getOrDefault(ItogiData.Stat.DEATHS, 0L);
            if (stat > 0) out.put(p.id(), (int) stat);
        }
        return out;
    }

    /** Seconds per dimension [overworld, nether, end] counted from the track timestamps. */
    static Map<UUID, int[]> dimSeconds(ItogiData.Match m) {
        var out = new HashMap<UUID, int[]>();
        for (var track : m.tracks()) {
            int n = track.t().length;
            if (n == 0) continue;
            int sec = n == 1 ? 2 : track.t()[n - 1] - track.t()[0];
            int slot = switch (dimKey(track.dimension())) { case "n" -> 1; case "e" -> 2; default -> 0; };
            out.computeIfAbsent(track.player(), k -> new int[3])[slot] += Math.max(0, sec);
        }
        return out;
    }

    /** Coins spent per player: negative coin-ledger entries, or the price of SABOTAGE/SCAN events in older archives. */
    static Map<UUID, Integer> spent(ItogiData.Match m) {
        var out = new HashMap<UUID, Integer>();
        if (m.coinLog() != null) {
            for (var g : m.coinLog()) if (g.amount() < 0 && g.player() != null) out.merge(g.player(), -g.amount(), Integer::sum);
        } else if (m.events() != null) {
            for (var e : m.events()) {
                if (("SABOTAGE".equals(e.kind()) || "SCAN".equals(e.kind())) && e.actor() != null && e.coins() > 0) out.merge(e.actor(), e.coins(), Integer::sum);
            }
        }
        return out;
    }

    /** Title of a shop purchase from the event text ("Имя · «Название» · жертва"), else the shop id. */
    static String shopTitle(ItogiData.Event e) {
        String text = e.text() == null ? "" : e.text();
        int open = text.indexOf('«'), close = text.indexOf('»');
        if (open >= 0 && close > open) return text.substring(open + 1, close);
        if ("SCAN".equals(e.kind())) return "Сканер";
        return e.item() == null ? "" : e.item();
    }
}
