package dev.minihub.questshud;

import dev.minihub.questwire.JournalState;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

final class JournalArt {
    private static final int COLUMNS = 4;
    private static final float CELL = 1f / COLUMNS;
    private static final float INSET = 0.5f / 512;
    private static final Map<String, Sprite> QUESTS = new HashMap<>();
    private static final Map<String, Sprite> BIOMES = new HashMap<>();
    private static final Map<String, Sprite> STRUCTURES = new HashMap<>();

    static {
        register(QUESTS, "quests-a", "", """
            egg_golem white_milk pig_feed sheep_pen
            wolf_skeleton chicken_cart rain_boat high_swim
            powder_walk campfire_fish river_bed deep_pot
            deep_fish pick_break burning_ore diamond_death
            """);
        register(QUESTS, "quests-b", "", """
            deep_cook cave_drop shovel_zombie cross_fire
            boat_archer pig_arrow web_spider pumpkin_creeper
            ghast_return blaze_snow campfire_menu last_heart
            puffer_cure daily_food hive_honey high_bell
            """);
        register(QUESTS, "quests-c", "", """
            anvil_death pumpkin_trade book_trade named_shovel
            last_snowball dyed_walk two_records golem_snow
            golem_poppy strider_glow death_sign pink_pigs
            jukebox_fuel stalagmite_death
            """);
        register(QUESTS, "quests-d", "", """
            high_gardener eco_kitchen gourmet chicken_stack
            potato_stack black_sheep_boat global_42 global_67
            milk_sprint
            """);
        register(BIOMES, "biomes-a", "minecraft:", """
            plains sunflower_plains meadow forest
            flower_forest birch_forest old_growth_birch_forest dark_forest
            dappled_forest pale_garden cherry_grove jungle
            bamboo_jungle sparse_jungle swamp mangrove_swamp
            """);
        register(BIOMES, "biomes-b", "minecraft:", """
            taiga old_growth_pine_taiga old_growth_spruce_taiga snowy_taiga
            grove snowy_plains snowy_slopes ice_spikes
            frozen_peaks jagged_peaks stony_peaks windswept_forest
            windswept_hills windswept_gravelly_hills savanna savanna_plateau
            """);
        register(BIOMES, "biomes-c", "minecraft:", """
            windswept_savanna desert badlands eroded_badlands
            wooded_badlands mushroom_fields beach snowy_beach
            stony_shore river frozen_river ocean
            deep_ocean cold_ocean deep_cold_ocean frozen_ocean
            """);
        register(BIOMES, "biomes-d", "minecraft:", """
            deep_frozen_ocean lukewarm_ocean deep_lukewarm_ocean warm_ocean
            deep_dark dripstone_caves lush_caves sulfur_caves
            nether_wastes basalt_deltas crimson_forest warped_forest
            soul_sand_valley the_end end_highlands end_midlands
            """);
        register(STRUCTURES, "structures-a", "", """
            #village trial_chambers ancient_city #ruined_portal
            stronghold monument mansion desert_pyramid
            jungle_pyramid #mineshaft #shipwreck buried_treasure
            pillager_outpost swamp_hut #ocean_ruin igloo
            """);
        register(STRUCTURES, "structures-b", "", """
            #abandoned_camp trail_ruins fortress bastion_remnant
            nether_fossil end_city
            """);
        register(BIOMES, "structures-b", "minecraft:", """
            - - - -
            - - end_barrens small_end_islands
            the_void
            """);
    }

    private JournalArt() {}

    private static void register(Map<String, Sprite> sprites, String name, String prefix, String ids) {
        Identifier texture = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/" + name + ".png");
        String[] cells = ids.strip().split("\\s+");
        for (int index = 0; index < cells.length; index++) {
            if (!cells[index].equals("-")) sprites.put(prefix + cells[index], new Sprite(texture, index));
        }
    }

    static boolean drawQuest(GuiGraphicsExtractor g, String id, int x, int y, int size) {
        return draw(g, QUESTS.get(id), x, y, size);
    }

    static boolean drawTarget(GuiGraphicsExtractor g, JournalState.Target target, int x, int y, int size) {
        Map<String, Sprite> sprites = switch (target.offer()) {
            case "biome" -> BIOMES;
            case "structure" -> STRUCTURES;
            default -> Map.of();
        };
        return draw(g, sprites.get(target.id()), x, y, size);
    }

    /** Biome / structure art with an ARGB tint (alpha fades it); false when the id has no cell. */
    static boolean drawTarget(GuiGraphicsExtractor g, String offer, String id, int x, int y, int size, int color) {
        Sprite sprite = (offer.equals("structure") ? STRUCTURES : offer.equals("biome") ? BIOMES : Map.<String, Sprite>of()).get(id);
        if (sprite == null) return false;
        int cell = 512 / COLUMNS;
        g.blit(RenderPipelines.GUI_TEXTURED, sprite.texture(), x, y, (sprite.index() % COLUMNS) * cell,
            (sprite.index() / COLUMNS) * cell, size, size, cell, cell, 512, 512, color);
        return true;
    }

    private static boolean draw(GuiGraphicsExtractor g, Sprite sprite, int x, int y, int size) {
        if (sprite == null) return false;
        float u = (sprite.index() % COLUMNS) * CELL;
        float v = (sprite.index() / COLUMNS) * CELL;
        g.blit(sprite.texture(), x, y, x + size, y + size, u + INSET, u + CELL - INSET,
            v + INSET, v + CELL - INSET);
        return true;
    }

    private record Sprite(Identifier texture, int index) {}
}
