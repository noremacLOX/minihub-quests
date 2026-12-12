package dev.minihub.questshud;

import com.google.gson.Gson;
import dev.minihub.questwire.ScanPoints;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Shop-scan waypoints in the world (biome / structure art in the teammate-marker frame). The list is the journal settings page ScanMarkerPage. */
final class ScanMarkerHud {
    private static final Gson JSON = new Gson();
    private static final Path HIDDEN_FILE = FabricLoader.getInstance().getConfigDir().resolve("minihub-scan-hidden.json");
    private static ScanPoints snapshot = ScanPoints.EMPTY;
    private static Hidden hidden = load();

    static void register(JournalOptions options) {
        ScanPoints.register();
        SettingsHooks.registerPage(ScanMarkerPage.ID, "Точки разведки", "compass", new ScanMarkerPage());
        ClientPlayNetworking.registerGlobalReceiver(ScanPoints.TYPE, (payload, context) -> {
            snapshot = payload;
            if (!payload.round().isEmpty() && !payload.round().equals(hidden.round)) {
                hidden = new Hidden(payload.round(), new HashSet<>());
                save();
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> snapshot = ScanPoints.EMPTY);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath("minihub_quests_hud", "scan_markers"),
            (graphics, time) -> {
                if (options.markers().enabled) draw(graphics, Minecraft.getInstance(), time, options.markers());
            });
    }

    static List<ScanPoints.Point> points() { return snapshot.points(); }

    static boolean hidden(ScanPoints.Point point) { return hidden.ids.contains(point.id()); }

    static void toggle(ScanPoints.Point point) {
        if (!hidden.ids.remove(point.id())) hidden.ids.add(point.id());
        hidden = new Hidden(snapshot.round(), hidden.ids);
        save();
    }

    static void remove(ScanPoints.Point point) {
        if (ClientPlayNetworking.canSend(ScanPoints.Remove.TYPE)) ClientPlayNetworking.send(new ScanPoints.Remove(point.id()));
    }

    /** World anchor: structures have no known height, so they float at the viewer's eye level. */
    static Vec3 anchor(ScanPoints.Point point, double eyeY) {
        return new Vec3(point.x() + .5, point.hasY() ? point.y() + 1.5 : eyeY, point.z() + .5);
    }

    private static void draw(GuiGraphicsExtractor g, Minecraft client, DeltaTracker time, TeammateMarkerOptions options) {
        if (client.player == null || client.level == null || client.gui.screen() != null || snapshot.points().isEmpty()
                || !client.player.isAlive() || client.player.isSpectator()) return;
        var camera = client.gameRenderer.mainCamera();
        if (!camera.isInitialized()) return;
        var dimension = client.level.dimension().identifier();
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        var viewer = client.player.getPosition(time.getGameTimeDeltaPartialTick(false));
        var projection = camera.getViewRotationProjectionMatrix(new Matrix4f());
        int size = options.iconSize(true);
        var visible = new ArrayList<Projected>();
        for (var point : snapshot.points()) {
            if (!point.dimension().equals(dimension) || hidden(point)) continue;
            var position = anchor(point, camera.position().y);
            double distance = Math.hypot(position.x - viewer.x, position.z - viewer.z);
            if (point.hasY()) distance = viewer.distanceTo(position);
            if (distance < 2) continue;
            var delta = position.subtract(camera.position());
            var clip = projection.transform(new Vector4f((float) delta.x, (float) delta.y, (float) delta.z, 1));
            if (clip.w <= 0.05f || !Float.isFinite(clip.w)) continue;
            float x = (1 + clip.x / clip.w) * width / 2f;
            float y = (1 - clip.y / clip.w) * height / 2f;
            float margin = (size + 1) / 2f + 3;
            if (!(x >= margin && x <= width - margin && y >= margin && y <= height - margin)) continue;
            visible.add(new Projected(point, Math.round(x), Math.round(y), distance,
                Math.hypot(x - width / 2f, y - height / 2f)));
        }
        visible.sort(Comparator.comparingDouble(Projected::distance).reversed());
        var focus = visible.stream().filter(marker -> marker.crosshairDistance <= size / 2f + 2)
            .min(Comparator.comparingDouble(Projected::crosshairDistance)).orElse(null);
        boolean shift = client.options.keyShift.isDown();
        for (var marker : visible) {
            if (marker != focus) drawIcon(g, options, marker.point, marker.x, marker.y, false, false);
        }
        if (focus != null) {
            drawIcon(g, options, focus.point, focus.x, focus.y, true, shift);
            if (options.tooltip.visible(shift)) {
                TeammateMarkerHud.drawTooltip(g, client, options, focus.point.title(), Math.round(focus.distance),
                    focus.x, focus.y, 3, 3, width - 3, height - 3);
            }
        }
    }

    static void drawIcon(GuiGraphicsExtractor g, TeammateMarkerOptions options, ScanPoints.Point point,
            int centerX, int centerY, boolean aimed, boolean shift) {
        int alpha = options.alpha(aimed && shift);
        if (alpha == 0) return;
        int size = options.iconSize(aimed);
        TeammateMarkerHud.drawFrame(g, options, centerX, centerY, size, aimed, alpha);
        int x = centerX - size / 2;
        int y = centerY - size / 2;
        if (!JournalArt.drawTarget(g, point.offer(), point.target(), x, y, size, alpha << 24 | 0xFFFFFF)) {
            g.fill(x, y, x + size, y + size, alpha << 24 | 0x3E5A4C);
            g.centeredText(Minecraft.getInstance().font, "?", centerX, centerY - 4, alpha << 24 | 0xFFFFFF);
        }
    }

    private static Hidden load() {
        try {
            if (Files.exists(HIDDEN_FILE)) {
                var saved = JSON.fromJson(Files.readString(HIDDEN_FILE), Hidden.class);
                if (saved != null && saved.round != null && saved.ids != null) return new Hidden(saved.round, new HashSet<>(saved.ids));
            }
        } catch (Exception ignored) {
        }
        return new Hidden("", new HashSet<>());
    }

    private static void save() {
        try {
            Files.writeString(HIDDEN_FILE, JSON.toJson(hidden));
        } catch (Exception ignored) {
        }
    }

    private record Hidden(String round, Set<Integer> ids) {}
    private record Projected(ScanPoints.Point point, int x, int y, double distance, double crosshairDistance) {}
    private ScanMarkerHud() {}
}
