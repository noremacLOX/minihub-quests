package dev.minihub.questshud.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Hud.class)
public interface PreviewHudAccess {
    @Invoker("extractHotbarAndDecorations")
    void minihub$hotbar(GuiGraphicsExtractor graphics, DeltaTracker time);

    @Invoker("extractCrosshair")
    void minihub$crosshair(GuiGraphicsExtractor graphics, DeltaTracker time);
}
