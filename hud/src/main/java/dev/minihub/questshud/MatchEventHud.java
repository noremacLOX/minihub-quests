package dev.minihub.questshud;

import dev.minihub.questwire.AdminWire;
import dev.minihub.questshud.MenuTheme.Tone;
import dev.minihub.questwire.MatchEventStatus;
import dev.minihub.questwire.SabotageStatus;
import java.util.EnumMap;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

final class MatchEventHud {
    private static final int TOP_MARGIN = 14;
    private static final int EDGE_MARGIN = 6;
    private static final int ROW_STEP = 38;
    private static final int ICON_STEP = 24;
    private static final int BASE_WIDTH = 197;
    private static final EnumMap<AdminWire.Effect, Identifier> ICONS = new EnumMap<>(AdminWire.Effect.class);
    private static MatchEventStatus.Combo status = MatchEventStatus.Combo.HIDDEN;
    private static SabotageStatus sabotage = SabotageStatus.HIDDEN;
    private static final MatchEventStatus.Combo PREVIEW = new MatchEventStatus.Combo(132, 42, "Попутный ветер",
        List.of(AdminWire.Effect.SPEED, AdminWire.Effect.JUMP_BOOST, AdminWire.Effect.NIGHT_VISION));

    static {
        for (var effect : AdminWire.Effect.values()) {
            if (effect.potion()) {
                ICONS.put(effect, Identifier.fromNamespaceAndPath("minihub_quests_hud",
                    "textures/journal/event_effects/" + effect.path + ".png"));
            }
        }
    }

    static void register(JournalOptions options) {
        MatchEventStatus.register();
        SabotageStatus.register();
        ClientPlayNetworking.registerGlobalReceiver(MatchEventStatus.TYPE, (payload, context) -> status = payload.asCombo());
        ClientPlayNetworking.registerGlobalReceiver(MatchEventStatus.Combo.TYPE, (payload, context) -> status = payload);
        ClientPlayNetworking.registerGlobalReceiver(SabotageStatus.TYPE, (payload, context) -> sabotage = payload);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            status = MatchEventStatus.Combo.HIDDEN;
            sabotage = SabotageStatus.HIDDEN;
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath("minihub_quests_hud", "match_events"),
            (graphics, time) -> draw(graphics, Minecraft.getInstance(), options));
    }

    private static void draw(GuiGraphicsExtractor g, Minecraft client, JournalOptions options) {
        boolean showEvent = options.eventHudScale() > 0 && status.nextSeconds() >= 0;
        if (!showEvent && sabotage.equals(SabotageStatus.HIDDEN)) return;
        if (client.level == null || client.player == null || client.gui.screen() != null) return;
        var dimension = client.level.dimension();
        if (!dimension.equals(Level.OVERWORLD) && !dimension.equals(Level.NETHER) && !dimension.equals(Level.END)) return;
        int rows = (showEvent ? 1 : 0) + (sabotage.craftSeconds() > 0 ? 1 : 0) + (sabotage.furnaceSeconds() > 0 ? 1 : 0);
        int extra = showEvent ? extraWidth(status) : 0;
        int width = begin(g, client, options.eventHudScale(), options.eventHudPosition(), rows, extra);
        if (width == 0) return;
        MenuTheme theme = options.theme();
        var align = options.eventHudAlign();
        if (showEvent) drawEvent(g, client, width, theme, status, align);
        int y = showEvent ? ROW_STEP : 0;
        g.pose().translate(extra, 0);
        if (sabotage.craftSeconds() > 0) {
            drawSabotage(g, client, width - extra, y, "craft_lock", "minecraft:crafting_table",
                "Запрет крафта", sabotage.craftSeconds(), theme, align);
            y += ROW_STEP;
        }
        if (sabotage.furnaceSeconds() > 0) {
            drawSabotage(g, client, width - extra, y, "furnace_lock", "minecraft:furnace",
                "Холодные печи", sabotage.furnaceSeconds(), theme, align);
        }
        g.pose().popMatrix();
    }

    static void preview(GuiGraphicsExtractor g, Minecraft client, JournalOptions options, JournalOptions.HudPosition position) {
        var current = previewStatus();
        int width = begin(g, client, options.eventHudScale(), position, 1, extraWidth(current));
        if (width == 0) return;
        drawEvent(g, client, width, options.theme(), current, options.eventHudAlign());
        g.pose().popMatrix();
    }

    private static int begin(GuiGraphicsExtractor g, Minecraft client, float preferredScale,
            JournalOptions.HudPosition position, int rows, int extra) {
        int screenWidth = client.getWindow().getGuiScaledWidth();
        int screenHeight = client.getWindow().getGuiScaledHeight();
        if (rows <= 0 || screenWidth < 100 || screenHeight <= TOP_MARGIN + EDGE_MARGIN) return 0;
        int totalHeight = (rows - 1) * ROW_STEP + 34;
        float scale = Math.min(preferredScale > 0 ? preferredScale : 1f, (screenWidth - 2 * EDGE_MARGIN) / (160f + extra));
        scale = Math.min(scale, (screenHeight - TOP_MARGIN - EDGE_MARGIN) / (float) totalHeight);
        int width = Math.min(BASE_WIDTH + extra, (int) ((screenWidth - 2 * EDGE_MARGIN) / scale));
        g.pose().pushMatrix();
        g.pose().translate(position.left(screenWidth, width * scale, EDGE_MARGIN),
            position.top(screenHeight, totalHeight * scale, TOP_MARGIN, EDGE_MARGIN)).scale(scale);
        return width;
    }

    /** On-screen size {width, height} of the event plate for the placement editor (same maths as the real HUD). */
    static float[] previewSize(Minecraft client, JournalOptions options) {
        int screenWidth = client.getWindow().getGuiScaledWidth();
        int screenHeight = client.getWindow().getGuiScaledHeight();
        int extra = extraWidth(previewStatus());
        float scale = Math.min(options.eventHudScale() > 0 ? options.eventHudScale() : 1f, (screenWidth - 2 * EDGE_MARGIN) / (160f + extra));
        scale = Math.min(scale, (screenHeight - TOP_MARGIN - EDGE_MARGIN) / 34f);
        int width = Math.min(BASE_WIDTH + extra, (int) ((screenWidth - 2 * EDGE_MARGIN) / scale));
        return new float[] {width * scale, 34 * scale};
    }

    private static MatchEventStatus.Combo previewStatus() {
        return status.nextSeconds() >= 0 ? status : PREVIEW;
    }

    /** The plate (event or sabotage row) is on screen now, so the capture popups must stay clear of it. */
    static boolean plateShown(JournalOptions options) {
        return options.eventHudScale() > 0 && status.nextSeconds() >= 0 || !sabotage.equals(SabotageStatus.HIDDEN);
    }

    static int edgeMargin() { return EDGE_MARGIN; }

    static int topMargin() { return TOP_MARGIN; }

    private static int extraWidth(MatchEventStatus.Combo status) {
        return Math.max(0, status.effects().size() - 1) * ICON_STEP;
    }

    private static void drawEvent(GuiGraphicsExtractor g, Minecraft client, int width, MenuTheme theme,
            MatchEventStatus.Combo status, JournalOptions.Align align) {
        boolean active = status.remainingSeconds() > 0 && !status.effects().isEmpty();
        int accent = active ? color(status.effects().getFirst()) : theme.shade(0xFFE6BE72, Tone.TITLE);
        frame(g, width, 0, accent, theme);
        if (active) {
            for (int i = 0; i < status.effects().size(); i++) {
                drawIcon(g, status.effects().get(i), 6 + i * ICON_STEP, 5, 22);
            }
        } else {
            drawClock(g, 6, 5, accent);
        }
        int labelX = 34 + extraWidth(status);
        String timer = active ? time(status.remainingSeconds()) : "";
        String nextTimer = time(status.nextSeconds());
        int right = width - 7;
        int room = right - labelX - Math.max(client.font.width(timer), client.font.width(nextTimer)) - 5;
        String title = active ? status.title() : "Ивенты Бинго";
        if (client.font.width(title) > room) title = client.font.plainSubstrByWidth(title, room - 8) + "…";
        String next = client.font.width("Следующая проверка") <= room ? "Следующая проверка" : "Проверка";
        int muted = theme == MenuTheme.GRAY ? 0xFFDDE2E7 : theme.shade(0xFFD8C098, Tone.MUTED);
        g.text(client.font, title, align.x(labelX, labelX + room, client.font.width(title)), 6, theme.shade(0xFFFFEDCA, Tone.TITLE), false);
        g.text(client.font, next, align.x(labelX, labelX + room, client.font.width(next)), 18, muted, false);
        g.text(client.font, timer, right - client.font.width(timer), 6, accent, false);
        g.text(client.font, nextTimer, right - client.font.width(nextTimer), 18, muted, false);
    }

    private static void drawSabotage(GuiGraphicsExtractor g, Minecraft client, int width, int y,
            String id, String icon, String title, int seconds, MenuTheme theme, JournalOptions.Align align) {
        int accent = 0xFFFF8978;
        frame(g, width, y, accent, theme);
        JournalScreen.shopArt(g, id, icon, 5, y + 3, 26);
        header(g, client, width, y, "Саботаж", time(seconds), accent, theme, align);
        g.text(client.font, title, align.x(34, width - 7, client.font.width(title)), y + 18, theme.shade(0xFFFFEDCA, Tone.TITLE), false);
    }

    private static void frame(GuiGraphicsExtractor g, int width, int y, int accent, MenuTheme theme) {
        int rim = theme.shade(0xFFAC8450, Tone.LINE);
        int highlight = theme.shade(0xFFF2C77A, Tone.LINE);
        g.fill(2, y + 2, width + 2, y + 34, 0x880C0905);
        g.fill(0, y, width, y + 32, rim);
        g.fillGradient(1, y + 1, width - 1, y + 31,
            theme.shade(0xFF493526, Tone.HEADER), theme.shade(0xFF241911, Tone.HEADER));
        g.fill(1, y + 1, 5, y + 2, highlight);
        g.fill(1, y + 1, 2, y + 5, highlight);
        g.fill(width - 5, y + 1, width - 1, y + 2, highlight);
        g.fill(width - 2, y + 1, width - 1, y + 5, highlight);
        g.fill(1, y + 30, 5, y + 31, highlight);
        g.fill(width - 5, y + 30, width - 1, y + 31, highlight);
        g.fill(3, y + 6, 4, y + 26, accent);
    }

    private static void header(GuiGraphicsExtractor g, Minecraft client, int width, int y,
            String title, String timer, int accent, MenuTheme theme, JournalOptions.Align align) {
        int timerX = width - 7 - client.font.width(timer);
        g.text(client.font, timer, timerX, y + 6, accent, false);
        int room = timerX - 34 - (timer.isEmpty() ? 0 : 5);
        if (client.font.width(title) > room) title = client.font.plainSubstrByWidth(title, room - 8) + "…";
        g.text(client.font, title, align.x(34, 34 + Math.max(0, room), client.font.width(title)), y + 6, theme.shade(0xFFFFEDCA, Tone.TITLE), false);
    }

    static void drawIcon(GuiGraphicsExtractor g, AdminWire.Effect effect, int x, int y, int size) {
        int color = color(effect);
        g.fill(x + 2, y, x + size - 2, y + size, color);
        g.fill(x, y + 2, x + size, y + size - 2, color);
        g.fillGradient(x + 1, y + 2, x + size - 1, y + size - 2, 0xFF443528, 0xFF241C18);
        if (effect.potion()) {
            g.blit(ICONS.get(effect), x + 2, y + 2, x + size - 2, y + size - 2, 0, 1, 0, 1);
        } else {
            JournalScreen.shopArt(g, effect.art, effect.icon, x + 2, y + 2, size - 4);
        }
    }

    private static void drawClock(GuiGraphicsExtractor g, int x, int y, int color) {
        g.fill(x + 2, y, x + 20, y + 22, color);
        g.fill(x, y + 2, x + 22, y + 20, color);
        g.fill(x + 2, y + 2, x + 20, y + 20, 0x1C000000);
        g.fill(x + 10, y + 4, x + 12, y + 12, color);
        g.fill(x + 10, y + 10, x + 17, y + 12, color);
    }

    private static String time(int seconds) {
        int remainder = seconds % 60;
        return seconds / 60 + ":" + (remainder < 10 ? "0" : "") + remainder;
    }

    private static int color(AdminWire.Effect effect) {
        return switch (effect) {
            case SPEED -> 0xFF80CDEB;
            case JUMP_BOOST -> 0xFFA8DB75;
            case HASTE -> 0xFFFFC660;
            case SLOW_FALLING -> 0xFFF1DFAD;
            case NIGHT_VISION -> 0xFF9E9FEA;
            case WATER_BREATHING -> 0xFF73D6C2;
            case FIRE_RESISTANCE -> 0xFFFF9B65;
            case REGENERATION -> 0xFFF58CA4;
            case STRENGTH -> 0xFFE87469;
            case RESISTANCE -> 0xFFB9C8CC;
            case SLOWNESS -> 0xFF8CA9C0;
            case WEAKNESS -> 0xFFB89BC1;
            default -> 0xFFDCC2A4;
        };
    }

    private MatchEventHud() {}
}
