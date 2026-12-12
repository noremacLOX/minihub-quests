package dev.minihub.questwire;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Client and server agree on the five ranks and preset counts, from S to D. */
public final class CardMix {
    public static final List<String> RANKS = List.of("S", "A", "B", "C", "D");
    public static final List<String> PRESETS = List.of("easy", "medium", "hard", "extreme", "master");
    public static final List<String> PRESET_LABELS = List.of("Лёгкая", "Обычная", "Сложная", "Экстрим", "Мастер");
    public static final int SIZE = 25;
    private static final Map<String, int[]> COUNTS = Map.of(
        "easy", new int[]{0, 0, 2, 8, 15},
        "medium", new int[]{0, 1, 5, 9, 10},
        "hard", new int[]{1, 3, 7, 8, 6},
        "extreme", new int[]{3, 6, 7, 6, 3},
        "master", new int[]{5, 7, 7, 4, 2});

    public enum Filter {
        ALL("Все"), ITEMS("Предметы"), TASKS("Задания");
        private final String label;
        Filter(String label) { this.label = label; }
        public String label() { return label; }
    }

    private final Filter filter;
    private final int[] counts;

    public CardMix(Filter filter, int[] counts) {
        if (counts.length != RANKS.size() || Arrays.stream(counts).anyMatch(n -> n < 0 || n > SIZE)
            || Arrays.stream(counts).sum() != SIZE)
            throw new IllegalArgumentException("Задай пять чисел от 0 до 25, в сумме ровно 25");
        this.filter = filter;
        this.counts = counts.clone();
    }

    public Filter filter() { return filter; }
    public int[] counts() { return counts.clone(); }
    public static int[] preset(String id) { return COUNTS.getOrDefault(id, COUNTS.get("medium")).clone(); }

    public static CardMix parse(String raw) {
        if (raw == null || "auto".equalsIgnoreCase(raw)) return null;
        String[] parts = raw.split(":", -1);
        if (parts.length != 2 || !parts[1].matches("[0-9]{1,2}(,[0-9]{1,2}){4}"))
            throw new IllegalArgumentException("Формат all:1,5,8,8,3, items:... или tasks:...");
        Filter type;
        try {
            type = Filter.valueOf(parts[0].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Допустимые фильтры all, items и tasks");
        }
        return new CardMix(type, Arrays.stream(parts[1].split(",")).mapToInt(Integer::parseInt).toArray());
    }

    public String code() {
        return filter.name().toLowerCase(Locale.ROOT) + ":" + String.join(",", Arrays.stream(counts).mapToObj(Integer::toString).toList());
    }
}
