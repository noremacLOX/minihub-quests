package dev.minihub.mapslot;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

/** Dev-only server check: which maps does the slot accept. */
public final class MapSlotCheck implements ModInitializer {
    private int ticks;
    private final StringBuilder out = new StringBuilder();

    private void line(String s) { out.append(s).append('\n'); }

    private void result(String name, ItemStack stack, ServerLevel level) {
        var t = MapTarget.of(stack, level);
        line(name + ": accepts=" + MapTarget.accepts(stack, level) + (t == null ? "" : " type=" + t.type() + " at " + t.x() + "," + t.z()));
    }

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks != 300) return;
            try { run(server); } catch (Throwable e) { line("EXCEPTION " + e); e.printStackTrace(); }
            try { Files.writeString(Path.of("mapslot-check.log"), out.toString()); } catch (Exception ignored) { }
        });
    }

    private void run(MinecraftServer server) {
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        // 1 real vanilla treasure map if an ocean structure is found
        BlockPos at = level.findNearestMapStructure(StructureTags.ON_TREASURE_MAPS, new BlockPos(0, 64, 0), 100, false);
        line("treasure structure found: " + at);
        if (at == null) at = new BlockPos(300, 60, -200); // no ocean in the scratch world: same construction at a fixed spot
        {
            ItemStack map = MapItem.create(level, at.getX(), at.getZ(), (byte) 1, true, true);
            MapItem.renderBiomePreviewMap(level, map);
            MapItemSavedData.addTargetDecoration(map, at, "+", MapDecorationTypes.RED_X);
            result("vanilla-built treasure map", map, level);
        }
        // 2 explorer map (monument)
        ItemStack monument = MapItem.create(level, 500, 500, (byte) 2, true, true);
        MapItemSavedData.addTargetDecoration(monument, new BlockPos(500, 64, 500), "+", MapDecorationTypes.OCEAN_MONUMENT);
        result("explorer map (monument)", monument, level);
        ItemStack mansion = MapItem.create(level, 800, 800, (byte) 2, true, true);
        MapItemSavedData.addTargetDecoration(mansion, new BlockPos(800, 64, 800), "+", MapDecorationTypes.WOODLAND_MANSION);
        result("explorer map (mansion)", mansion, level);
        // 3 banner marker only in the saved map data, no component
        ItemStack banner = MapItem.create(level, 0, 0, (byte) 0, true, false);
        BlockPos bp = new BlockPos(10, 80, 10);
        level.setBlock(bp, Blocks.BANNER.white().defaultBlockState(), 3);
        MapItemSavedData data = MapItem.getSavedData(banner, level);
        line("banner toggled: " + data.toggleBanner(level, bp) + " component=" + banner.get(DataComponents.MAP_DECORATIONS));
        result("banner-marker map", banner, level);
        // 4 refused: plain filled map and not a map
        ItemStack plain = MapItem.create(level, 0, 0, (byte) 0, true, false);
        result("plain filled map", plain, level);
        result("stick", new ItemStack(Items.STICK), level);
    }
}
