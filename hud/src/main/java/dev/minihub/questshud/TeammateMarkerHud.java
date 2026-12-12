package dev.minihub.questshud;

import dev.minihub.questwire.TeammatePositions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.PlayerSkin;
import org.joml.Matrix4f;
import org.joml.Vector4f;

final class TeammateMarkerHud {
    private static final long UPDATE_NANOS = 250_000_000L;
    private static final double SNAP_DISTANCE_SQUARED = 24 * 24;
    private static final Map<UUID, Motion> motion = new HashMap<>();
    private static TeammatePositions snapshot = TeammatePositions.EMPTY;
    private static ClientLevel receivedLevel;

    static void register(JournalOptions options) {
        TeammatePositions.register();
        ClientPlayNetworking.registerGlobalReceiver(TeammatePositions.TYPE, (payload, context) -> {
            update(payload, context.client().level, System.nanoTime());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            update(TeammatePositions.EMPTY, null, System.nanoTime());
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath("minihub_quests_hud", "teammates"),
            (graphics, time) -> {
                if (options.markers().enabled) draw(graphics, Minecraft.getInstance(), time, options.markers());
            });
    }

    private static void update(TeammatePositions next, ClientLevel level, long now) {
        if (level != receivedLevel || !next.dimension().equals(snapshot.dimension())) motion.clear();
        var updated = new HashMap<UUID, Motion>();
        for (var marker : next.markers()) {
            var previous = motion.get(marker.id());
            Vec3 position = marker.position();
            if (previous != null && previous.target.equals(position)) {
                updated.put(marker.id(), previous);
                continue;
            }
            Vec3 start = previous == null || previous.target.distanceToSqr(position) > SNAP_DISTANCE_SQUARED
                ? position : previous.at(now);
            updated.put(marker.id(), new Motion(start, position, now));
        }
        motion.clear();
        motion.putAll(updated);
        snapshot = next;
        receivedLevel = level;
    }

    private static void draw(GuiGraphicsExtractor g, Minecraft client, DeltaTracker time, TeammateMarkerOptions options) {
        if (client.player == null || client.level == null || client.level != receivedLevel || client.gui.screen() != null
                || !client.player.isAlive() || client.player.isSpectator() || snapshot.markers().isEmpty()
                || !client.level.dimension().identifier().equals(snapshot.dimension())) return;
        var camera = client.gameRenderer.mainCamera();
        if (!camera.isInitialized()) return;
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        float partialTick = time.getGameTimeDeltaPartialTick(false);
        var viewer = client.player.getPosition(partialTick);
        var projection = camera.getViewRotationProjectionMatrix(new Matrix4f());
        long now = System.nanoTime();
        var visible = new ArrayList<Projected>();
        for (var marker : snapshot.markers()) {
            var entity = client.level.players().stream().filter(player -> player.getUUID().equals(marker.id()))
                .findFirst().orElse(null);
            var position = entity == null ? motion.get(marker.id()).at(now) : entity.getPosition(partialTick);
            double distance = viewer.distanceTo(position);
            if (distance < 1.75) continue;
            double markerHeight = entity == null ? 2.15 : entity.getBbHeight() + .35;
            var delta = position.add(0, markerHeight, 0).subtract(camera.position());
            var clip = projection.transform(new Vector4f((float) delta.x, (float) delta.y, (float) delta.z, 1));
            var projected = project(marker, clip, distance, width, height, options.iconSize(true));
            if (projected != null) visible.add(projected);
        }
        visible.sort(Comparator.comparingDouble(Projected::distance).reversed());
        var focus = visible.stream().filter(marker -> marker.crosshairDistance <= options.iconSize(true) / 2f + 2)
            .min(Comparator.comparingDouble(Projected::crosshairDistance).thenComparingDouble(Projected::distance)).orElse(null);
        for (var marker : visible) {
            if (marker != focus) drawMarker(g, client, marker, options, false, false);
        }
        if (focus != null) {
            boolean shift = client.options.keyShift.isDown();
            drawMarker(g, client, focus, options, true, shift);
            if (options.tooltip.visible(shift)) {
                drawTooltip(g, client, options, focus.marker.name(), Math.round(focus.distance), focus.x, focus.y,
                    3, 3, width - 3, height - 3);
            }
        }
    }

    private static Projected project(TeammatePositions.Marker marker, Vector4f clip, double distance,
            int width, int height, int size) {
        if (clip.w <= 0.05f || !Float.isFinite(clip.w)) return null;
        float x = (1 + clip.x / clip.w) * width / 2f;
        float y = (1 - clip.y / clip.w) * height / 2f;
        float margin = (size + 1) / 2f + 3;
        if (!(x >= margin && x <= width - margin && y >= margin && y <= height - margin)) return null;
        double fromCrosshair = Math.hypot(x - width / 2f, y - height / 2f);
        return new Projected(marker, Math.round(x), Math.round(y), distance, fromCrosshair);
    }

    private static void drawMarker(GuiGraphicsExtractor g, Minecraft client, Projected marker,
            TeammateMarkerOptions options, boolean aimed, boolean shift) {
        var info = client.getConnection().getPlayerInfo(marker.marker.id());
        var skin = info == null ? DefaultPlayerSkin.get(marker.marker.id()) : info.getSkin();
        drawFace(g, skin, options, marker.x, marker.y, aimed, shift);
    }

    static void drawFace(GuiGraphicsExtractor g, PlayerSkin skin, TeammateMarkerOptions options,
            int centerX, int centerY, boolean aimed, boolean shift) {
        int alpha = options.alpha(aimed && shift);
        if (alpha == 0) return;
        int size = options.iconSize(aimed);
        drawFrame(g, options, centerX, centerY, size, aimed, alpha);
        PlayerFaceExtractor.extractRenderState(g, skin, centerX - size / 2, centerY - size / 2, size, alpha << 24 | 0xFFFFFF);
    }

    /** Pin / corners frame around a square icon centred at (centerX, centerY); shared with scan markers. */
    static void drawFrame(GuiGraphicsExtractor g, TeammateMarkerOptions options, int centerX, int centerY,
            int size, boolean aimed, int alpha) {
        int x = centerX - size / 2;
        int y = centerY - size / 2;
        int right = x + size;
        int bottom = y + size;
        if (options.style == TeammateMarkerOptions.Style.PIN) {
            int border = alpha << 24 | (aimed ? 0xABF4D1 : 0x4C977D);
            g.fill(x - 1, y - 1, right + 1, y, border);
            g.fill(x - 1, bottom, right + 1, bottom + 1, border);
            g.fill(x - 1, y, x, bottom, border);
            g.fill(right, y, right + 1, bottom, border);
            g.fill(centerX - 2, bottom + 1, centerX + 3, bottom + 2, border);
            g.fill(centerX - 1, bottom + 2, centerX + 2, bottom + 3, border);
        } else if (options.style == TeammateMarkerOptions.Style.CORNERS) {
            int corner = alpha << 24 | (aimed ? 0xADF9FF : 0x50D8EC);
            int leg = Math.max(3, size / 4);
            for (int row : new int[]{y - 2, bottom + 1}) {
                g.fill(x - 2, row, x - 2 + leg, row + 1, corner);
                g.fill(right + 2 - leg, row, right + 2, row + 1, corner);
            }
            for (int col : new int[]{x - 2, right + 1}) {
                g.fill(col, y - 1, col + 1, y - 2 + leg, corner);
                g.fill(col, bottom + 2 - leg, col + 1, bottom + 1, corner);
            }
        }
    }

    static void drawTooltip(GuiGraphicsExtractor g, Minecraft client, TeammateMarkerOptions options,
            String name, long distance, int centerX, int centerY, int left, int top, int right, int bottom) {
        if (!options.showName && !options.showDistance) return;
        String blocks = distance + " бл.";
        int offset = (options.iconSize(true) + 1) / 2 + 5;
        boolean below = options.style == TeammateMarkerOptions.Style.CORNERS;
        String first = options.showName ? name : blocks;
        String second = options.showName && options.showDistance ? blocks : "";
        if (below && !second.isEmpty()) {
            first += " · " + second;
            second = "";
        }
        int available = right - left - 12;
        if (available < 8 || bottom - top < 16) return;
        first = client.font.plainSubstrByWidth(first, available);
        second = client.font.plainSubstrByWidth(second, available);
        int w = Math.max(client.font.width(first), client.font.width(second)) + 12;
        int h = second.isEmpty() ? 15 : 26;
        if (h > bottom - top) return;
        int x = below ? centerX - w / 2 : centerX + offset;
        if (!below && x + w > right) x = centerX - offset - w;
        x = Math.clamp(x, left, right - w);
        int y = below ? centerY + offset : centerY - h / 2;
        if (below && y + h > bottom) y = centerY - offset - h;
        y = Math.clamp(y, top, bottom - h);
        g.fill(x, y, x + w, y + h, 0xED182320);
        g.fill(x, y, x + 1, y + h, below ? 0xFF50D8EC : 0xFF75D6AA);
        g.text(client.font, first, x + 6, y + 4, 0xFFFFFFFF, false);
        if (!second.isEmpty()) g.text(client.font, second, x + 6, y + 15, 0xFFACDCC3, false);
    }

    private record Motion(Vec3 start, Vec3 target, long receivedAt) {
        Vec3 at(long now) {
            return start.lerp(target, Math.clamp((now - receivedAt) / (double) UPDATE_NANOS, 0, 1));
        }
    }

    private record Projected(TeammatePositions.Marker marker, int x, int y, double distance, double crosshairDistance) {}
    private TeammateMarkerHud() {}
}
