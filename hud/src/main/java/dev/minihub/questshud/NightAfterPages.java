package dev.minihub.questshud;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Registrar of the night "after the match" sections (Итоги, Награды, Карта, Статистика, Хроника) plus Справочник and
 * Пульт ведущего; loaded by name from {@link NightSections}. Also the small drawing helpers these pages share.
 */
final class NightAfterPages {
    static {
        NightSections.register(NightSections.RESULTS, new NightResultsPage());
        NightSections.register(NightSections.AWARDS, new NightAwardsPage());
        NightSections.register(NightSections.MAP, new NightMapPage());
        NightSections.register(NightSections.STATS, new NightStatsPage());
        NightSections.register(NightSections.CHRONICLE, new NightChroniclePage());
        NightSections.register(NightSections.GUIDE, new NightGuidePage());
        NightSections.register(NightSections.HOST, new NightHostPage());
    }

    private NightAfterPages() {}

    private static final Map<String, ItemStack> STACKS = new HashMap<>();

    /** The match pages need the results window and a server that stores matches. */
    static boolean matchAvailable(NightSections.Host host) {
        return host != null && host.view() != null && ItogiStore.available();
    }

    /** Text while the match is not there yet: unavailable, the server error or loading. */
    static String loading(ItogiView view) {
        if (!ItogiStore.available()) return "Итоги недоступны на этом сервере";
        String error = view == null ? "" : ItogiStore.error(ItogiWire.Kind.MATCH, view.matchId());
        return error == null || error.isEmpty() ? "Загрузка итогов…" : error;
    }

    /** Draws the loading / empty text over the whole page body. */
    static void drawLoading(GuiGraphicsExtractor g, Font f, ItogiView view) {
        NightKit.stripLine(g);
        NightKit.empty(g, f, loading(view), 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
    }

    /** The last match (live results) rather than a stored one opened from История. */
    static boolean live(ItogiView view) {
        return view != null && (view.matchId() == null || view.matchId().isEmpty());
    }

    static UUID me(NightSections.Host host) {
        var mc = host == null ? null : host.minecraft();
        return mc == null || mc.player == null ? null : mc.player.getUUID();
    }

    static ItogiData.Player player(ItogiData.Match m, UUID id) {
        if (m == null || id == null || m.players() == null) return null;
        for (var p : m.players()) if (id.equals(p.id())) return p;
        return null;
    }

    static ItogiData.Team team(ItogiData.Match m, String id) {
        if (m == null || id == null || id.isEmpty() || m.teams() == null) return null;
        for (var t : m.teams()) if (id.equals(t.id())) return t;
        return null;
    }

    static int opaque(int rgb) { return 0xFF000000 | (rgb & 0xFFFFFF); }

    static boolean over(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    static void bold(GuiGraphicsExtractor g, Font f, String text, int x, int y, int color) {
        g.text(f, Component.literal(text == null ? "" : text).withStyle(ChatFormatting.BOLD), x, y, color, false);
    }

    /** Item stack scaled to size x size at (x, y). */
    static void item(GuiGraphicsExtractor g, ItemStack stack, int x, int y, int size) {
        if (stack == null || stack.isEmpty()) return;
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(size / 16f);
        g.fakeItem(stack, 0, 0);
        g.pose().popMatrix();
    }

    /** Icon of a card cell id (registry id or objective id) as Bingo showed it; never null. */
    static ItemStack cellStack(String id) {
        String key = id == null ? "" : id;
        return STACKS.computeIfAbsent(key, k -> {
            ItemStack s = null;
            try {
                s = EngineSnapshot.stack(ObjectiveLabels.icon(k));
            } catch (RuntimeException ignored) {
                // unknown id: paper below
            }
            if (s == null) s = EngineSnapshot.stack("minecraft:paper");
            return s == null ? ItemStack.EMPTY : s;
        });
    }

    static String cellName(String id) {
        try {
            return ObjectiveLabels.name(id == null ? "" : id);
        } catch (RuntimeException e) {
            return id == null ? "" : id;
        }
    }

    /** A night button; registers its click when enabled. */
    static void button(GuiGraphicsExtractor g, Font f, NightKit.Hits hits, int x, int y, int w, int h, String label,
            NightShell.Style style, boolean enabled, int mx, int my, Runnable action) {
        boolean hover = enabled && over(mx, my, x, y, w, h);
        NightShell.button(g, f, x, y, w, h, label, style, enabled, hover);
        if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
        if (enabled && action != null) hits.add(x, y, w, h, action);
    }

    /** Static legend chip with a team square and the name in ink (prototype .chip.st), h 13 like every chip. */
    static int legendChip(GuiGraphicsExtractor g, Font f, int x, int y, String name, int rgb) {
        return NightKit.staticChip(g, f, x, y, name, true, rgb);
    }

    /** Player head with a 1 px black ring. */
    static void head(GuiGraphicsExtractor g, NightSections.Host host, UUID id, int x, int y, int size) {
        if (id != null) NightKit.head(g, host, id, x, y, size);
    }

    /** Thin scroll bar at the right edge of a list. */
    static void scrollBar(GuiGraphicsExtractor g, int x, int y, int h, int content, int view, int offset) {
        NightKit.scrollbar(g, x, y, y + h, offset, content);
    }
}
