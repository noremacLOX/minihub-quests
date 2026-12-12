package dev.minihub.mapslot.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenAccess {
    @Accessor("leftPos") int minihubMapslot$leftPos();
    @Accessor("topPos") int minihubMapslot$topPos();
    @Accessor("imageHeight") int minihubMapslot$imageHeight();
}
