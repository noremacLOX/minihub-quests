package dev.minihub.quests;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;

final class BingoRoundStats {
    private enum Metric {
        DEATHS("Больше всего смертей", "Смерти"), KILLS("Больше всего убитых мобов", "Убито мобов"),
        DAMAGE("Больше всего полученного урона", "Получено урона"), MINING("Больше всего добытых блоков", "Добыто блоков"),
        DISTANCE("Самое большое пройденное расстояние", "Пройдено"), JUMPS("Больше всего прыжков", "Прыжки");

        final String title;
        final String detail;
        Metric(String title, String detail) {
            this.title = title;
            this.detail = detail;
        }

        String display(long value) {
            return switch (this) {
                case DAMAGE -> String.format(Locale.ROOT, "%.1f HP", value / 10.0);
                case DISTANCE -> String.format(Locale.ROOT, "%.1f блока", value / 100.0);
                default -> Long.toString(value);
            };
        }

        static Metric of(Stat<?> stat) {
            if (stat.getType() == Stats.BLOCK_MINED) return MINING;
            if (stat.getType() != Stats.CUSTOM) return null;
            var id = stat.getValue();
            if (Stats.DEATHS.equals(id)) return DEATHS;
            if (Stats.MOB_KILLS.equals(id)) return KILLS;
            if (Stats.DAMAGE_TAKEN.equals(id)) return DAMAGE;
            if (Stats.JUMP.equals(id)) return JUMPS;
            if (Stats.WALK_ONE_CM.equals(id) || Stats.SPRINT_ONE_CM.equals(id) || Stats.CROUCH_ONE_CM.equals(id)
                    || Stats.CLIMB_ONE_CM.equals(id) || Stats.SWIM_ONE_CM.equals(id)
                    || Stats.WALK_ON_WATER_ONE_CM.equals(id) || Stats.WALK_UNDER_WATER_ONE_CM.equals(id)) {
                return DISTANCE;
            }
            return null;
        }
    }

    record Entry(String name, Integer color, long[] totals) {
        long value(Metric metric) {
            return totals == null || totals.length <= metric.ordinal() ? 0 : totals[metric.ordinal()];
        }

        Component displayName() { return styledName(name, color); }
    }

    record Snapshot(String game, Map<UUID, Entry> players) {
        Snapshot { players = Map.copyOf(players); }

        List<String> names() {
            return players.values().stream().map(Entry::name).filter(name -> !name.isBlank()).sorted().toList();
        }

        List<Component> details(String name) {
            var player = players.values().stream().filter(entry -> entry.name().equalsIgnoreCase(name)).findFirst().orElse(null);
            if (player == null) return List.of();
            var messages = new ArrayList<Component>();
            messages.add(Component.empty()
                .append(Component.literal("Бинго • Последний матч").withStyle(ChatFormatting.AQUA))
                .append(" • ").append(player.displayName()));
            for (var metric : Metric.values()) {
                messages.add(Component.empty().append(Component.literal(metric.detail).withStyle(ChatFormatting.AQUA))
                    .append(": ").append(Component.literal(metric.display(player.value(metric))).withStyle(ChatFormatting.YELLOW)));
            }
            return messages;
        }
    }

    record Report(Set<UUID> recipients, List<Component> messages) {}

    private final Map<UUID, Entry> entries = new HashMap<>();
    private String game = "";

    void start(String gameId) {
        if (game.equals(gameId)) return;
        game = gameId;
        entries.clear();
    }

    void remember(ServerPlayer player) {
        entry(player);
    }

    Set<UUID> participants(String gameId) {
        return game.equals(gameId) ? Set.copyOf(entries.keySet()) : Set.of();
    }

    void record(ServerPlayer player, Stat<?> stat, int amount) {
        var metric = Metric.of(stat);
        if (metric != null && amount > 0) entry(player).totals[metric.ordinal()] += amount;
    }

    private Entry entry(ServerPlayer player) {
        return entries.computeIfAbsent(player.getUUID(), ignored -> {
            var color = QuestShop.playerName(player).getStyle().getColor();
            return new Entry(player.getGameProfile().name(), color == null ? null : color.getValue(), new long[Metric.values().length]);
        });
    }

    Snapshot snapshot(String gameId, Set<UUID> participants, Map<UUID, RoundSource.PlayerLabel> labels) {
        var players = new HashMap<UUID, Entry>();
        boolean currentGame = game.equals(gameId);
        for (var id : participants) {
            var entry = currentGame ? entries.get(id) : null;
            var label = labels.get(id);
            String name = entry != null ? entry.name() : label == null ? "" : label.name();
            Integer color = label != null ? label.color() : entry == null ? null : entry.color();
            players.put(id, new Entry(name, color, entry == null ? new long[Metric.values().length] : entry.totals.clone()));
        }
        return new Snapshot(gameId, players);
    }

    static Report report(Snapshot snapshot, List<QuestRounds.Prize> prizes, Map<UUID, RoundSource.PlayerLabel> labels) {
        var rows = snapshot.players().values().stream()
            .sorted(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER)).toList();
        var messages = new ArrayList<Component>();
        messages.add(Component.literal("Бинго • Награды матча").withStyle(ChatFormatting.GOLD));
        if (prizes.isEmpty()) messages.add(Component.literal("Денежных наград за итоги матча нет."));
        for (int place = 1; place <= 3; place++) {
            addRewardLine(messages, snapshot, labels, prizes, "bingo-place-" + place, place + "-е место");
        }
        addRewardLine(messages, snapshot, labels, prizes, QuestRounds.MOST_CELLS, "Больше всего клеток");
        prizes.stream().filter(prize -> prize.quest().equals(QuestRounds.PARTICIPATION)).findFirst().ifPresent(prize ->
            messages.add(Component.empty().append(Component.literal("За участие").withStyle(ChatFormatting.GOLD))
                .append(" · ").append(Component.literal("по " + prize.coins() + " монет").withStyle(ChatFormatting.GREEN))));
        messages.add(Component.literal("Бинго • Лидеры матча").withStyle(ChatFormatting.AQUA));
        for (var metric : Metric.values()) {
            long highest = rows.stream().mapToLong(row -> row.value(metric)).max().orElse(0);
            var line = Component.empty().append(Component.literal(metric.title).withStyle(ChatFormatting.AQUA)).append(": ");
            if (highest == 0) {
                line.append(Component.literal("-").withStyle(ChatFormatting.GRAY));
            } else {
                boolean first = true;
                for (var row : rows) {
                    if (row.value(metric) != highest) continue;
                    if (!first) line.append(", ");
                    line.append(row.displayName());
                    first = false;
                }
                line.append(" · ").append(Component.literal(metric.display(highest)).withStyle(ChatFormatting.YELLOW));
            }
            messages.add(line);
        }
        messages.add(Component.literal("Вся статистика игрока: ").append(Component.literal(BingoCommands.root() + " stats <ник>")
            .withStyle(ChatFormatting.AQUA)));
        return new Report(snapshot.players().keySet(), List.copyOf(messages));
    }

    private static void addRewardLine(List<Component> messages, Snapshot snapshot,
            Map<UUID, RoundSource.PlayerLabel> labels, List<QuestRounds.Prize> prizes, String id, String title) {
        var awards = prizes.stream().filter(prize -> prize.quest().equals(id)).toList();
        if (awards.isEmpty()) return;
        var names = awards.stream().map(prize -> {
            var entry = snapshot.players().get(prize.player());
            var label = labels.get(prize.player());
            if (entry != null && !entry.name().isBlank()) return entry.displayName();
            return label == null ? Component.literal("Участник") : styledName(label.name(), label.color());
        }).sorted(Comparator.comparing(Component::getString, String.CASE_INSENSITIVE_ORDER)).toList();
        var line = Component.empty().append(Component.literal(title).withStyle(ChatFormatting.GOLD)).append(" · ");
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) line.append(", ");
            line.append(names.get(i));
        }
        var amount = (names.size() == 1 ? "+" : "по ") + awards.getFirst().coins() + " монет";
        line.append(" · ").append(Component.literal(amount).withStyle(ChatFormatting.GREEN));
        messages.add(line);
    }

    private static MutableComponent styledName(String name, Integer color) {
        var component = Component.literal(name);
        return color == null ? component : component.withStyle(style -> style.withColor(color));
    }
}
