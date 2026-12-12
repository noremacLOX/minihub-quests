package dev.minihub.quests;

import dev.minihub.questwire.JournalState;
import java.text.Collator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;

final class SurveyTargets {
    private static final Map<String, String> BIOMES = """
        badlands=Пустошь
        bamboo_jungle=Бамбуковые джунгли
        basalt_deltas=Базальтовые дельты
        beach=Пляж
        birch_forest=Берёзовый лес
        cherry_grove=Вишнёвая роща
        cold_ocean=Холодный океан
        crimson_forest=Багровый лес
        dappled_forest=Пёстрый лес
        dark_forest=Тёмный лес
        deep_cold_ocean=Глубокий холодный океан
        deep_dark=Мрачные глубины
        deep_frozen_ocean=Глубокий замёрзший океан
        deep_lukewarm_ocean=Глубокий умеренный океан
        deep_ocean=Глубокий океан
        desert=Пустыня
        dripstone_caves=Карстовые пещеры
        end_barrens=Окраины Края
        end_highlands=Возвышенности Края
        end_midlands=Равнины Края
        eroded_badlands=Размытая пустошь
        flower_forest=Цветочный лес
        forest=Лес
        frozen_ocean=Замёрзший океан
        frozen_peaks=Замёрзшие вершины
        frozen_river=Замёрзшая река
        grove=Роща
        ice_spikes=Ледяные пики
        jagged_peaks=Зубчатые вершины
        jungle=Джунгли
        lukewarm_ocean=Умеренный океан
        lush_caves=Пышные пещеры
        mangrove_swamp=Мангровое болото
        meadow=Луг
        mushroom_fields=Грибные поля
        nether_wastes=Пустоши Незера
        ocean=Океан
        old_growth_birch_forest=Старый берёзовый лес
        old_growth_pine_taiga=Старовозрастная сосновая тайга
        old_growth_spruce_taiga=Старовозрастная еловая тайга
        pale_garden=Бледный сад
        plains=Равнины
        river=Река
        savanna=Саванна
        savanna_plateau=Плато саванны
        small_end_islands=Малые острова Края
        snowy_beach=Заснеженный пляж
        snowy_plains=Заснеженные равнины
        snowy_slopes=Заснеженные склоны
        snowy_taiga=Заснеженная тайга
        soul_sand_valley=Долина песка душ
        sparse_jungle=Редкие джунгли
        stony_peaks=Каменистые вершины
        stony_shore=Каменистый берег
        sulfur_caves=Серные пещеры
        sunflower_plains=Подсолнечные равнины
        swamp=Болото
        taiga=Тайга
        the_end=Край
        the_void=Бездна
        warm_ocean=Тёплый океан
        warped_forest=Искажённый лес
        windswept_forest=Ветреный лес
        windswept_gravelly_hills=Ветреные гравийные холмы
        windswept_hills=Ветреные холмы
        windswept_savanna=Ветреная саванна
        wooded_badlands=Лесистая пустошь
        """.lines().collect(Collectors.toUnmodifiableMap(line -> line.split("=", 2)[0], line -> line.split("=", 2)[1]));

    private static final Map<String, String> STRUCTURES = Map.ofEntries(
        Map.entry("#village", "Деревня"), Map.entry("trial_chambers", "Камеры испытаний"),
        Map.entry("ancient_city", "Древний город"), Map.entry("#ruined_portal", "Разрушенный портал"),
        Map.entry("stronghold", "Крепость с порталом в Край"), Map.entry("monument", "Подводная крепость"),
        Map.entry("mansion", "Лесной особняк"), Map.entry("desert_pyramid", "Пирамида в пустыне"),
        Map.entry("jungle_pyramid", "Храм в джунглях"), Map.entry("#mineshaft", "Заброшенная шахта"),
        Map.entry("#shipwreck", "Затонувший корабль"), Map.entry("buried_treasure", "Зарытый клад"),
        Map.entry("pillager_outpost", "Аванпост разбойников"), Map.entry("swamp_hut", "Хижина ведьмы"),
        Map.entry("#ocean_ruin", "Подводные руины"), Map.entry("igloo", "Иглу"),
        Map.entry("#abandoned_camp", "Заброшенный лагерь"), Map.entry("trail_ruins", "Руины троп"),
        Map.entry("fortress", "Незерская крепость"), Map.entry("bastion_remnant", "Развалины бастиона"),
        Map.entry("nether_fossil", "Ископаемые Незера"), Map.entry("end_city", "Город Края"));

    private SurveyTargets() {}

    static List<JournalState.Target> list(ServerLevel level) {
        var collator = Collator.getInstance(Locale.forLanguageTag("ru"));
        var source = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
        Stream<JournalState.Target> biomes = source.stream().flatMap(biome -> biome.unwrapKey().stream()).map(key -> {
            var id = key.identifier();
            String title = id.getNamespace().equals("minecraft") ? BIOMES.getOrDefault(id.getPath(), id.getPath()) : id.toString();
            return new JournalState.Target(ShopService.BIOME.id, id.toString(), title);
        }).filter(target -> target.id().length() <= 160 && target.title().length() <= 120)
            .sorted((a, b) -> collator.compare(a.title(), b.title()));
        Stream<JournalState.Target> structures = STRUCTURES.entrySet().stream()
            .filter(entry -> structureSet(level, entry.getKey()).stream()
                .anyMatch(structure -> structure.value().biomes().stream().anyMatch(source::contains)))
            .map(entry -> new JournalState.Target(ShopService.STRUCTURE.id, entry.getKey(), entry.getValue()))
            .sorted((a, b) -> collator.compare(a.title(), b.title()));
        return Stream.concat(structures, biomes).limit(JournalState.TARGET_LIMIT).toList();
    }

    static BlockPos locate(ServerLevel level, BlockPos origin, JournalState.Target target) {
        if (target.offer().equals(ShopService.BIOME.id)) {
            var key = ResourceKey.create(Registries.BIOME, Identifier.parse(target.id()));
            var border = level.getWorldBorder();
            int radius = Math.min(6400, (int) Math.ceil(border.getSize()));
            var result = level.findClosestBiome3d(holder -> holder.is(key), origin, radius, 32, 64);
            return result == null ? null : result.getFirst();
        }
        return level.findNearestMapStructure(structureSet(level, target.id()), origin, 72, false);
    }

    private static HolderSet<Structure> structureSet(ServerLevel level, String name) {
        var registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        if (name.startsWith("#")) {
            var tag = TagKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace(name.substring(1)));
            return registry.get(tag).<HolderSet<Structure>>map(holders -> holders).orElseGet(HolderSet::empty);
        }
        var key = ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace(name));
        return registry.get(key).<HolderSet<Structure>>map(HolderSet::direct).orElseGet(HolderSet::empty);
    }
}
