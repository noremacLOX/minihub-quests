package dev.minihub.mapslot;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

/** Which map the player is following and where its target is. Same rules on server and client. */
public record MapTarget(ItemStack stack, String type, double x, double z) {
    public static final String TREASURE = "red_x";

    /** Any filled map with a target: the MAP_DECORATIONS component (treasure, explorer) or a marker in the saved map data (banners). */
    public static boolean accepts(ItemStack stack, Level level) {
        return of(stack, level) != null;
    }

    public static MapTarget of(ItemStack stack) {
        return of(stack, null);
    }

    public static MapTarget of(ItemStack stack, Level level) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof MapItem)) return null;
        MapDecorations decorations = stack.get(DataComponents.MAP_DECORATIONS);
        if (decorations != null && !decorations.decorations().isEmpty()) {
            MapDecorations.Entry entry = decorations.decorations().values().iterator().next();
            String type = entry.type().unwrapKey().map(key -> key.identifier().getPath()).orElse("target");
            return new MapTarget(stack, type, entry.x(), entry.z());
        }
        if (level == null) return null;
        MapItemSavedData data = MapItem.getSavedData(stack, level);
        if (data == null) return null;
        for (MapDecoration decoration : data.getDecorations()) {
            String type = decoration.type().unwrapKey().map(key -> key.identifier().getPath()).orElse("target");
            if (type.startsWith("player") || type.equals("frame")) continue;
            double blocks = 1 << data.scale;
            return new MapTarget(stack, type, data.centerX + decoration.x() / 2.0 * blocks, data.centerZ + decoration.y() / 2.0 * blocks);
        }
        return null;
    }

    /** A map held in a hand wins over the one in the slot, so you can check another map quickly. */
    public static MapTarget pick(Player player, ItemStack slot) {
        if (player == null || player.level().dimension() != Level.OVERWORLD) return null;
        Level level = player.level();
        MapTarget target = of(player.getMainHandItem(), level);
        if (target == null) target = of(player.getOffhandItem(), level);
        if (target == null) target = of(slot, level);
        return target;
    }

    public boolean treasure() {
        return TREASURE.equals(type);
    }
}
