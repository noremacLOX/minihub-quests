package dev.minihub.quests;

import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;

/** Russian texts for post-match events. The dedicated server only has English translations, so these are our own. */
final class ItogiText {
    private ItogiText() {}

    private static final Map<String, String> CAUSES = Map.ofEntries(
        Map.entry("inFire", "сгорел"), Map.entry("onFire", "сгорел"), Map.entry("campfire", "сгорел у костра"),
        Map.entry("lava", "умер в лаве"), Map.entry("hotFloor", "обжёгся о магму"), Map.entry("inWall", "задохнулся в стене"),
        Map.entry("cramming", "раздавлен в толпе"), Map.entry("drown", "утонул"), Map.entry("starve", "умер от голода"),
        Map.entry("cactus", "исколот кактусом"), Map.entry("sweetBerryBush", "исколот кустом"), Map.entry("fall", "разбился"),
        Map.entry("flyIntoWall", "врезался в стену"), Map.entry("outOfWorld", "выпал из мира"),
        Map.entry("outsideBorder", "вышел за границу мира"), Map.entry("generic", "погиб"), Map.entry("genericKill", "погиб"),
        Map.entry("magic", "убит магией"), Map.entry("indirectMagic", "убит магией"), Map.entry("wither", "иссушён"),
        Map.entry("dragonBreath", "сгорел в дыхании дракона"), Map.entry("anvil", "придавлен наковальней"),
        Map.entry("fallingBlock", "придавлен блоком"), Map.entry("fallingStalactite", "пронзён сталактитом"),
        Map.entry("stalagmite", "напоролся на сталагмит"), Map.entry("lightningBolt", "убит молнией"),
        Map.entry("freeze", "замёрз"), Map.entry("explosion", "взорвался"), Map.entry("badRespawnPoint", "взорвался"),
        Map.entry("fireworks", "взорван фейерверком"), Map.entry("thorns", "исколот шипами"),
        Map.entry("sonic_boom", "убит звуковым ударом"), Map.entry("sting", "ужален"), Map.entry("dryout", "высох"));

    private static final Map<String, String> MOBS = Map.ofEntries(
        Map.entry("zombie", "зомби"), Map.entry("zombie_villager", "зомби-житель"), Map.entry("skeleton", "скелет"),
        Map.entry("creeper", "крипер"), Map.entry("spider", "паук"), Map.entry("cave_spider", "пещерный паук"),
        Map.entry("enderman", "эндермен"), Map.entry("witch", "ведьма"), Map.entry("drowned", "утопленник"),
        Map.entry("husk", "кадавр"), Map.entry("stray", "зимогор"), Map.entry("blaze", "ифрит"), Map.entry("ghast", "гаст"),
        Map.entry("piglin", "пиглин"), Map.entry("zombified_piglin", "зомби-пиглин"), Map.entry("piglin_brute", "пиглин-громила"),
        Map.entry("hoglin", "хоглин"), Map.entry("zoglin", "зоглин"), Map.entry("wither_skeleton", "скелет-иссушитель"),
        Map.entry("magma_cube", "магмовый куб"), Map.entry("slime", "слизень"), Map.entry("phantom", "фантом"),
        Map.entry("pillager", "разбойник"), Map.entry("vindicator", "поборник"), Map.entry("evoker", "заклинатель"),
        Map.entry("vex", "вредина"), Map.entry("ravager", "разоритель"), Map.entry("guardian", "страж"),
        Map.entry("elder_guardian", "древний страж"), Map.entry("warden", "хранитель"), Map.entry("bee", "пчела"),
        Map.entry("wolf", "волк"), Map.entry("iron_golem", "железный голем"), Map.entry("polar_bear", "белый медведь"),
        Map.entry("silverfish", "чешуйница"), Map.entry("endermite", "эндермит"), Map.entry("shulker", "шалкер"),
        Map.entry("ender_dragon", "эндер-дракон"), Map.entry("wither", "иссушитель"), Map.entry("breeze", "вихрь"),
        Map.entry("bogged", "болотник"), Map.entry("llama", "лама"), Map.entry("goat", "коза"),
        Map.entry("pufferfish", "иглобрюх"), Map.entry("creaking", "скрипун"), Map.entry("panda", "панда"),
        Map.entry("dolphin", "дельфин"), Map.entry("trader_llama", "лама торговца"), Map.entry("tnt", "динамит"),
        Map.entry("arrow", "стрела"), Map.entry("trident", "трезубец"), Map.entry("fireball", "огненный шар"));

    /** "умер в лаве", "убит: зомби", "убит: Kostik". */
    static String death(DamageSource source) {
        var killer = source.getEntity();
        String msg = source.getMsgId();
        if (killer instanceof ServerPlayer player) return "убит: " + player.getGameProfile().name();
        if (killer != null) {
            String mob = MatchRecorder.entityName(killer);
            return msg.startsWith("explosion") ? "взорван: " + mob : "убит: " + mob;
        }
        return CAUSES.getOrDefault(msg, "погиб");
    }

    static String entity(String path) {
        return MOBS.getOrDefault(path, "моб");
    }

    /** Structures that get a STRUCTURE event, by registry path prefix. Mineshafts and buried treasure are left out (too many). */
    private static final String[][] STRUCTURES = {
        {"village_", "Деревня"}, {"ruined_portal", "Разрушенный портал"}, {"desert_pyramid", "Пустынный храм"},
        {"jungle_pyramid", "Храм в джунглях"}, {"shipwreck", "Затонувший корабль"}, {"pillager_outpost", "Аванпост разбойников"},
        {"igloo", "Иглу"}, {"monument", "Океанский монумент"}, {"mansion", "Лесной особняк"}, {"fortress", "Крепость Незера"},
        {"bastion_remnant", "Бастион"}, {"stronghold", "Крепость Края"}, {"ancient_city", "Древний город"},
        {"trail_ruins", "Руины троп"}, {"end_city", "Город Края"}, {"swamp_hut", "Хижина ведьмы"},
        {"trial_chambers", "Испытательные залы"}};

    /** Russian name of a structure, null when it is not tracked. */
    static String structure(String path) {
        for (var entry : STRUCTURES) if (path.startsWith(entry[0])) return entry[1];
        return null;
    }

    /** "в Незере", "в Крае", "в Верхнем мире". */
    static String inDimension(String id) {
        return switch (id) {
            case "minecraft:the_nether" -> "в Незере";
            case "minecraft:the_end" -> "в Крае";
            case "minecraft:overworld" -> "в Верхнем мире";
            default -> "в " + id;
        };
    }

    private static volatile Map<String, String> bingoLang;

    /**
     * Russian team name exactly as the Bingo sidebar shows it, read from the Bingo jar's own ru_ru.json
     * ("bingo_red" -> key "bingo.team.red"). Null when Bingo or the key is missing.
     */
    static String bingoTeam(String teamId) {
        var lang = bingoLang;
        if (lang == null) bingoLang = lang = loadBingoLang();
        String color = teamId.startsWith("bingo_") ? teamId.substring("bingo_".length()) : teamId;
        String name = lang.get("bingo.team." + color);
        return name == null || name.isBlank() ? null : name;
    }

    private static Map<String, String> loadBingoLang() {
        try {
            var container = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(BingoRoundSource.MOD_ID).orElse(null);
            if (container == null) return Map.of();
            var path = container.findPath("assets/" + BingoRoundSource.MOD_ID + "/lang/ru_ru.json").orElse(null);
            if (path == null) return Map.of();
            try (var reader = java.nio.file.Files.newBufferedReader(path, java.nio.charset.StandardCharsets.UTF_8)) {
                var json = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                var result = new java.util.HashMap<String, String>();
                for (var entry : json.entrySet()) {
                    if (entry.getKey().startsWith("bingo.team.") && entry.getValue().isJsonPrimitive()) {
                        result.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
                return Map.copyOf(result);
            }
        } catch (java.io.IOException | RuntimeException failure) {
            QuestsMod.LOG.warn("Could not read Bingo team names from its ru_ru.json", failure);
            return Map.of();
        }
    }
}
