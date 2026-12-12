package dev.minihub.questshud;

import dev.minihub.questwire.CardMix;
import java.util.Arrays;
import java.util.function.BiConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class NightCardMix {
    private static final int[] COLORS = {0xFFFF5454, 0xFFFF8C9C, 0xFFFFC64D, 0xFFF2ED85, 0xFF52DD89};
    private static final String[] RANK_HINTS = {
        "Редкий лут и поздние этапы игры", "Опасные вылазки и редкие находки", "Поиск или цепочка крафтов",
        "Обычные ресурсы и короткий крафт", "Доступно с первых минут"
    };

    private int[] counts;
    private CardMix.Filter filter;
    private String preset;
    private String pendingKey;
    private String pendingValue;
    private long sentAt;
    private boolean rejected;

    NightCardMix(String difficulty, String value) {
        CardMix mix = CardMix.parse(value);
        counts = mix == null ? CardMix.preset(difficulty) : mix.counts();
        filter = mix == null ? CardMix.Filter.ALL : mix.filter();
        preset = mix == null ? difficulty : null;
    }

    boolean confirmed() {
        if (pendingKey == null) return false;
        var lobby = EngineClient.lobby();
        if (lobby != null && pendingValue.equals(lobby.options().get(pendingKey))
            && (!"difficulty".equals(pendingKey) || "auto".equals(lobby.options().get("cardMix")))) return true;
        if (System.currentTimeMillis() - sentAt >= 5000) {
            pendingKey = null;
            rejected = true;
        }
        return false;
    }

    void draw(GuiGraphicsExtractor g, NightSections.Host host, NightKit.Hits hits, int mx, int my,
              Runnable cancel, BiConsumer<String, String> save) {
        var f = host.font();
        NightKit.stripLine(g);
        NightKit.split(g);
        NightAfterPages.button(g, f, hits, 9, 43, 95, 22, "К настройкам", NightShell.Style.PLAIN, true, mx, my, cancel);
        NightShell.heading(g, f, "Состав карточки", 114, 44, NightShell.GOLD);
        NightKit.small(g, f, "Распредели 25 клеток по сложности", 115, 56, 235, NightShell.MUTED);

        int total = Arrays.stream(counts).sum();
        boolean editable = pendingKey == null;
        NightShell.heading(g, f, "Клетки по рангам", 9, 88, NightShell.MUTED);
        for (int i = 0; i < counts.length; i++) {
            int rank = i;
            int x = 9 + i * 68;
            NightAfterPages.button(g, f, hits, x, 107, 64, 22, "+", NightShell.Style.PLAIN,
                editable && total < CardMix.SIZE, mx, my, () -> adjust(rank, 1));
            NightKit.card(g, x, 133, 64, 41, NightShell.RAISE);
            String letter = CardMix.RANKS.get(i);
            String number = Integer.toString(counts[i]);
            NightAfterPages.bold(g, f, letter, x + (64 - f.width(letter)) / 2, 141, COLORS[i]);
            g.text(f, number, x + (64 - f.width(number)) / 2, 157, NightShell.INK, false);
            if (NightAfterPages.over(mx, my, x, 133, 64, 41)) host.tooltip(RANK_HINTS[i]);
            NightAfterPages.button(g, f, hits, x, 178, 64, 22, "−", NightShell.Style.PLAIN,
                editable && counts[i] > 0, mx, my, () -> adjust(rank, -1));
        }
        String status = total == CardMix.SIZE ? "25 из 25 · карточка заполнена" : total + " из 25 · свободно " + (CardMix.SIZE - total);
        g.text(f, status, 9, 210, total == CardMix.SIZE ? COLORS[4] : NightShell.GOLD, false);
        NightShell.heading(g, f, "Готовые наборы", 9, 235, NightShell.MUTED);
        for (int i = 0; i < CardMix.PRESETS.size(); i++) {
            String id = CardMix.PRESETS.get(i);
            NightAfterPages.button(g, f, hits, 9 + i * 68, 251, 64, 21, CardMix.PRESET_LABELS.get(i),
                id.equals(preset) ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, editable, mx, my, () -> {
                    preset = id;
                    counts = CardMix.preset(id);
                    rejected = false;
                });
        }

        NightShell.heading(g, f, "Фильтр клеток", NightKit.DX, 88, NightShell.MUTED);
        int y = 107;
        for (CardMix.Filter type : CardMix.Filter.values()) {
            NightAfterPages.button(g, f, hits, NightKit.DX, y, NightKit.DR - NightKit.DX, 22, type.label(),
                type == filter ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, editable, mx, my, () -> {
                    filter = type;
                    rejected = false;
                });
            y += 26;
        }
        String tip = switch (filter) {
            case ALL -> "Предметы и задания. Лимит заданий берётся из настроек матча.";
            case ITEMS -> "На карточке будут только предметы.";
            case TASKS -> "На карточке будут действия и достижения. Лимит заданий здесь не действует.";
        };
        NightKit.wrap(g, f, tip, NightKit.DX, y + 6, NightKit.DR - NightKit.DX, NightShell.MUTED, 4);
        if (rejected) NightKit.wrap(g, f, "Состав не подтверждён сервером. Проверь фильтр и ранги. Подробности могут быть в чате.",
            NightKit.DX, 248, NightKit.DR - NightKit.DX, NightShell.ROSE, 4);

        NightAfterPages.button(g, f, hits, 9, 291, 161, 23, "Отмена", NightShell.Style.PLAIN, true, mx, my, cancel);
        NightAfterPages.button(g, f, hits, 177, 291, 168, 23, editable ? "Применить состав" : "Сохраняю…",
            NightShell.Style.PRIMARY, editable && total == CardMix.SIZE, mx, my, () -> {
                boolean automatic = preset != null && filter == CardMix.Filter.ALL;
                pendingKey = automatic ? "difficulty" : "cardMix";
                pendingValue = automatic ? preset : new CardMix(filter, counts).code();
                sentAt = System.currentTimeMillis();
                rejected = false;
                save.accept(pendingKey, pendingValue);
            });
    }

    private void adjust(int rank, int change) {
        counts[rank] += change;
        preset = null;
        rejected = false;
    }
}
