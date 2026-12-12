package dev.minihub.quests.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;

/** Matches rank quotas to unique cell groups. A second pass minimizes tasks if the random card exceeds their cap. */
final class ExactCardDeal {
    private ExactCardDeal() {}

    static List<CellPool.Def> pick(List<CellPool.Def> candidates, int[] counts, int taskLimit, Random random) {
        var card = match(candidates, counts, false);
        if (card == null) return null;
        if (tasks(card) > taskLimit) card = match(candidates, counts, true);
        if (card == null || tasks(card) > taskLimit) return null;
        Collections.shuffle(card, random);
        return List.copyOf(card);
    }

    private static long tasks(List<CellPool.Def> cells) {
        return cells.stream().filter(cell -> cell.kind().task()).count();
    }

    private static final class Edge {
        final int to, cost;
        int free;
        Edge reverse;

        Edge(int to, int free, int cost) {
            this.to = to;
            this.free = free;
            this.cost = cost;
        }
    }

    private record Choice(Edge edge, CellPool.Def cell) {}

    private static Edge connect(List<List<Edge>> graph, int from, int to, int capacity, int cost) {
        var forward = new Edge(to, capacity, cost);
        var reverse = new Edge(from, 0, -cost);
        forward.reverse = reverse;
        reverse.reverse = forward;
        graph.get(from).add(forward);
        graph.get(to).add(reverse);
        return forward;
    }

    private static List<CellPool.Def> match(List<CellPool.Def> candidates, int[] counts, boolean minimizeTasks) {
        int firstGroup = 1 + counts.length;
        var groups = new LinkedHashMap<String, Integer>();
        for (var def : candidates) groups.computeIfAbsent(def.group(), key -> firstGroup + groups.size());
        int sink = firstGroup + groups.size();
        var graph = new ArrayList<List<Edge>>(sink + 1);
        for (int i = 0; i <= sink; i++) graph.add(new ArrayList<>());
        for (int i = 0; i < counts.length; i++) connect(graph, 0, i + 1, counts[i], 0);
        for (int vertex : groups.values()) connect(graph, vertex, sink, 1, 0);

        var choices = new ArrayList<Choice>();
        for (var def : candidates) {
            int rank = def.tier().ordinal();
            if (counts[rank] == 0) continue;
            int cost = minimizeTasks && def.kind().task() ? 1 : 0;
            choices.add(new Choice(connect(graph, rank + 1, groups.get(def.group()), 1, cost), def));
        }
        for (int i = 0, n = Arrays.stream(counts).sum(); i < n; i++) {
            if (!addCell(graph, sink)) return null;
        }
        var card = new ArrayList<CellPool.Def>();
        for (var choice : choices) if (choice.edge().free == 0) card.add(choice.cell());
        return card;
    }

    /** Shortest residual path can reassign an already selected group to a different tier. */
    private static boolean addCell(List<List<Edge>> graph, int sink) {
        int[] dist = new int[graph.size()];
        Arrays.fill(dist, Integer.MAX_VALUE);
        Edge[] path = new Edge[graph.size()];
        boolean[] queued = new boolean[graph.size()];
        var queue = new ArrayDeque<Integer>();
        queue.add(0);
        queued[0] = true;
        dist[0] = 0;
        while (!queue.isEmpty()) {
            int from = queue.removeFirst();
            queued[from] = false;
            for (var edge : graph.get(from)) {
                if (edge.free == 0 || dist[edge.to] <= dist[from] + edge.cost) continue;
                dist[edge.to] = dist[from] + edge.cost;
                path[edge.to] = edge;
                if (!queued[edge.to]) {
                    queue.addLast(edge.to);
                    queued[edge.to] = true;
                }
            }
        }
        if (path[sink] == null) return false;
        for (int v = sink; v != 0; ) {
            var edge = path[v];
            edge.free--;
            edge.reverse.free++;
            v = edge.reverse.to;
        }
        return true;
    }
}
