package dev.minihub.questshud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.minihub.questshud.mixin.PreviewHudAccess;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Copies the game colour buffer once per editor frame, before the menus are composited. */
public final class PlacementScene {
    private static GpuTexture frame;
    private static GpuTextureView view;
    private static boolean requested, ready, unsupported, flipY;

    private PlacementScene() {}

    static boolean draw(GuiGraphicsExtractor g, Minecraft client, int width, int height) {
        if (client.level == null || client.player == null || unsupported) return false;
        requested = true;
        if (!ready || view == null) return false;
        g.blit(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR), 0, 0, width, height, 0, 1,
            flipY ? 1 : 0, flipY ? 0 : 1);
        return true;
    }

    static void hud(GuiGraphicsExtractor g, Minecraft client) {
        if (client.level == null || client.player == null) return;
        var hud = (PreviewHudAccess) client.gui.hud;
        hud.minihub$crosshair(g, DeltaTracker.ZERO);
        hud.minihub$hotbar(g, DeltaTracker.ZERO);
    }

    public static void capture() {
        if (!requested) {
            if (frame != null) release();
            return;
        }
        requested = false;
        var src = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
        if (src == null || src.isClosed() || (src.usage() & GpuTexture.USAGE_COPY_SRC) == 0) return;

        int width = src.getWidth(0), height = src.getHeight(0);
        // Keep the current extracted view alive through the composite on a resize.
        if (frame != null && (frame.getWidth(0) != width || frame.getHeight(0) != height || frame.getFormat() != src.getFormat())) {
            if (ready) {
                ready = false;
                return;
            }
            release();
        }
        try {
            var device = RenderSystem.getDevice();
            if (frame == null) {
                // Raw OpenGL render targets start at the bottom, unlike GUI textures.
                flipY = device.getDeviceInfo().backendName().toLowerCase(java.util.Locale.ROOT).contains("opengl");
                frame = device.createTexture("Bingo HUD preview", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    src.getFormat(), width, height, 1, 1);
                view = device.createTextureView(frame);
            }
            var encoder = device.createCommandEncoder();
            encoder.copyTextureToTexture(src, frame, 0, 0, 0, 0, 0, width, height);
            encoder.submit();
            ready = true;
        } catch (RuntimeException ex) {
            ready = false;
            unsupported = true;
            com.mojang.logging.LogUtils.getLogger().warn("Could not copy the placement preview frame", ex);
        }
    }

    private static void release() {
        if (view != null) view.close();
        if (frame != null) frame.close();
        view = null;
        frame = null;
        ready = false;
    }
}
