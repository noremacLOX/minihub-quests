package dev.minihub.quests;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

final class Quest {
    private static final java.util.Map<String, Quest> BUILTINS = new java.util.LinkedHashMap<>();
    static final Quest PIG = builtin("pig_ride", "Верхом на свинье", "Проедь 50 блоков за одну поездку.", Items.CARROT_ON_A_STICK, 55, 50);
    static final Quest ICE = builtin("ice_boat", "Ледяная трасса", "Проедь 300 блоков по льду на одной лодке.", Items.BLUE_ICE, 80, 300);
    static final Quest SLIME = builtin("slime_bounce", "Прыгучая посадка", "Упади на слизь с 8 блоков и отскочи.", Items.SLIME_BLOCK, 60, 0);
    static final Quest RAIL = builtin("biome_cart", "Через границу биомов", "Проедь из одного биома в другой, не выходя из вагонетки.", Items.MINECART, 40, 0);
    static final Quest HORSE = builtin("horse_bed", "Ночлег у коня", "Привяжи коня к забору и ляг рядом в ту же ночь.", Items.STRAW_BED, 60, 0);
    static final Quest RIVER = builtin("villager_river", "Паром для жителя", "Переплыви реку от берега до берега с жителем.", Items.OAK_BOAT, 65, 0);
    static final Quest STRIDER = builtin("strider_lava", "По лавовому морю", "Проедь 40 блоков по лаве верхом на лавомерке.", Items.WARPED_FUNGUS_ON_A_STICK, 90, 40);
    static final Quest HAY = builtin("hay_landing", "Мягкое приземление", "Упади с 30 блоков и приземлись на стог сена.", Items.HAY_BLOCK, 30, 0);
    static final Quest EGG_GOLEM = builtin("egg_golem", "Яичный вызов", "Подбери яйцо, снесённое курицей, и попади этим яйцом в голема.", Items.EGG, 55, 0);
    static final Quest WHITE_MILK = builtin("white_milk", "Белее молока", "Наполни ведро молоком в полном комплекте белой кожаной брони.", Items.MILK_BUCKET, 85, 0);
    static final Quest PIG_FEED = builtin("pig_feed", "Свекольный пир", "Покорми свёклой 20 разных свиней.", Items.BEETROOT, 145, 20);
    static final Quest SHEEP_PEN = builtin("sheep_pen", "Пять оттенков шерсти", "Собери в одном закрытом загоне овец пяти разных цветов.", Items.WOOL.pink(), 135, 5);
    static final Quest WOLF_SKELETON = builtin("wolf_skeleton", "Косточка для друга", "Пусть твой приручённый волк добьёт скелета.", Items.BONE, 60, 0);
    static final Quest CHICKEN_CART = builtin("chicken_cart", "Куриный экспресс", "Прокати курицу в одной вагонетке хотя бы 10 блоков.", Items.MINECART, 65, 10);
    static final Quest RAIN_BOAT = builtin("rain_boat", "Дождливый рейс", "Пройди на лодке по воде 400 блоков под открытым дождём.", Items.OAK_BOAT, 115, 400);
    static final Quest HIGH_SWIM = builtin("high_swim", "Небесный бассейн", "Нырни с головой или поплыви в воде. Координата ног должна быть Y = 200 или выше.", Items.WATER_BUCKET, 55, 0);
    static final Quest POWDER_WALK = builtin("powder_walk", "Снежная тропа", "Пройди 10 блоков по рыхлому снегу в кожаных ботинках.", Items.POWDER_SNOW_BUCKET, 45, 10);
    static final Quest CAMPFIRE_FISH = builtin("campfire_fish", "Рыбалка у костра", "Разведи костёр на берегу и поймай рыбу, стоя рядом.", Items.FISHING_ROD, 45, 0);
    static final Quest RIVER_BED = builtin("river_bed", "Кровать посреди реки", "Ляг спать на платформе посреди речного русла, окружённой водой.", Items.STRAW_BED, 50, 0);
    static final Quest DEEP_POT = builtin("deep_pot", "Цветок у самых глубин", "Посади цветок в горшок на высоте Y = −50.", Items.FLOWER_POT, 65, 0);
    static final Quest DEEP_FISH = builtin("deep_fish", "Подземная рыбалка", "Поймай рыбу удочкой, пока ты и поплавок ниже Y = 0.", Items.COD, 65, 0);
    static final Quest PICK_BREAK = builtin("pick_break", "До последнего удара", "Сломай алмазную кирку, добывая блок булыжника.", Items.DIAMOND_PICKAXE, 155, 0);
    static final Quest BURNING_ORE = builtin("burning_ore", "Горячие алмазы", "Добудь обычную или глубинную алмазную руду, пока горишь.", Items.DIAMOND_ORE, 105, 0);
    static final Quest DIAMOND_DEATH = builtin("diamond_death", "Алмаз до конца", "Погибни, держа алмаз в любой руке.", Items.DIAMOND, 80, 0);
    static final Quest DEEP_COOK = builtin("deep_cook", "Подземная кухня", "Приготовь еду в печи ниже Y = 0 на топливе из ведра лавы.", Items.LAVA_BUCKET, 95, 0);
    static final Quest CAVE_DROP = builtin("cave_drop", "Спуск в пещеру", "Упади в подземную полость на 15 блоков или больше и выживи.", Items.POINTED_DRIPSTONE, 45, 0);
    static final Quest SHOVEL_ZOMBIE = builtin("shovel_zombie", "Лопата против зомби", "Нанеси зомби последний удар лопатой.", Items.IRON_SHOVEL, 25, 0);
    static final Quest CROSS_FIRE = builtin("cross_fire", "Под перекрёстным огнём", "Заставь скелета выстрелить в тебя так, чтобы его стрела добила зомби.", Items.BOW, 75, 0);
    static final Quest BOAT_ARCHER = builtin("boat_archer", "Стрелок на воде", "Убей скелета своей стрелой, оставаясь в лодке в момент попадания.", Items.ARROW, 50, 0);
    static final Quest PIG_ARROW = builtin("pig_arrow", "В яблочко по всаднику", "Переживи попадание стрелы, сидя верхом на свинье.", Items.SADDLE, 65, 0);
    static final Quest WEB_SPIDER = builtin("web_spider", "В паутине", "Убей паука, стоя в паутине.", Items.COBWEB, 70, 0);
    static final Quest PUMPKIN_CREEPER = builtin("pumpkin_creeper", "Тыква против крипера", "Погибни от взрыва крипера с вырезанной тыквой на голове.", Items.CARVED_PUMPKIN, 50, 0);
    static final Quest GHAST_RETURN = builtin("ghast_return", "Вернуть отправителю", "Отрази огненный шар гаста и убей им именно того, кто выстрелил.", Items.FIRE_CHARGE, 100, 0);
    static final Quest BLAZE_SNOW = builtin("blaze_snow", "Снег против огня", "Попади снежками в ифритов 10 раз.", Items.SNOWBALL, 85, 10);
    static final Quest CAMPFIRE_MENU = builtin("campfire_menu", "Меню у костра", "Приготовь четыре разных продукта на одном костре.", Items.CAMPFIRE, 65, 4);
    static final Quest LAST_HEART = builtin("last_heart", "На последнем сердце", "Съешь золотое яблоко, когда у тебя осталось одно сердце или меньше.", Items.GOLDEN_APPLE, 80, 0);
    static final Quest PUFFER_CURE = builtin("puffer_cure", "Противоядие", "Выпей молоко, пока действует отравление от иглобрюха.", Items.PUFFERFISH, 65, 0);
    static final Quest DAILY_FOOD = builtin("daily_food", "Дегустация", "Съешь десять разных видов еды за один игровой день.", Items.BREAD, 115, 10);
    static final Quest HIVE_HONEY = builtin("hive_honey", "Мёд с пасеки", "Набери мёд в бутылочку и выпей её рядом с ульем.", Items.HONEY_BOTTLE, 55, 0);
    static final Quest HIGH_BELL = builtin("high_bell", "Звон с высоты", "Поставь колокол на высоте Y = 120 или выше и ударь в него.", Items.BELL, 60, 0);
    static final Quest ANVIL_DEATH = builtin("anvil_death", "Тяжёлый случай", "Погибни от удара падающей наковальни.", Items.ANVIL, 75, 0);
    static final Quest PUMPKIN_TRADE = builtin("pumpkin_trade", "Сделка под прикрытием", "Заключи сделку с жителем в лодке, надев вырезанную тыкву.", Items.EMERALD, 65, 0);
    static final Quest BOOK_TRADE = builtin("book_trade", "Книжная покупка", "Купи у жителя зачарованную книгу.", Items.ENCHANTED_BOOK, 75, 0);
    static final Quest NAMED_SHOVEL = builtin("named_shovel", "Именная лопата", "Дай деревянной лопате имя на наковальне и сломай её, копая землю.", Items.WOODEN_SHOVEL, 65, 0);
    static final Quest LAST_SNOWBALL = builtin("last_snowball", "Плевок", "Попади в моба снежком с именем «Последний аргумент». Регистр букв и происхождение снежка не важны.", Items.SNOWBALL, 60, 0);
    static final Quest DYED_WALK = builtin("dyed_walk", "Разноцветный поход", "Пройди 1000 блоков в полном кожаном комплекте, где все четыре части разного цвета.", Items.LEATHER_CHESTPLATE, 115, 1000);
    static final Quest TWO_RECORDS = builtin("two_records", "Две стороны пластинки", "Запусти две разные пластинки на одном проигрывателе.", Items.JUKEBOX, 145, 2);
    static final Quest GOLEM_SNOW = builtin("golem_snow", "Снежная ферма", "Создай снежного голема и собери 300 снежков из оставленного им снега. Голем должен остаться жив.", Items.SNOW_BLOCK, 185, 300);
    static final Quest GOLEM_POPPY = builtin("golem_poppy", "Мак для голема", "Создай железного голема и посади рядом с ним мак.", Items.POPPY, 115, 0);
    static final Quest STRIDER_GLOW = builtin("strider_glow", "Свет над лавой", "Добудь светокамень, оставаясь верхом на лавомерке.", Items.GLOWSTONE, 115, 0);
    static final Quest DEATH_SIGN = builtin("death_sign", "Памятное место", "После гибели вернись в то же измерение и поставь цветок и табличку рядом с местом смерти.", Items.OAK_SIGN, 45, 0);
    static final Quest PINK_PIGS = builtin("pink_pigs", "Инноагент", "Надень полный розовый кожаный комплект рядом с четырьмя свиньями в радиусе 7 блоков. Поросята тоже считаются.", Items.DYE.pink(), 90, 4);
    static final Quest JUKEBOX_FUEL = builtin("jukebox_fuel", "Абсурдная ТопКа (MrTopQ)", "Переплавь золотые поножи в обычной печи, используя проигрыватель как топливо.", Items.GOLDEN_LEGGINGS, 135, 0);
    static final Quest STALAGMITE_DEATH = builtin("stalagmite_death", "Потыкай себе в жопу (@yuki)", "Упади на острый капельник, торчащий из пола, и погибни от удара.", Items.POINTED_DRIPSTONE, 50, 0);
    static final Quest HIGH_GARDENER = builtin("high_gardener", "Садовник-альпинист", "Костной мукой вырасти дерево из саженца, посаженного выше Y = 200.", Items.BONE_MEAL, 65, 0);
    static final Quest ECO_KITCHEN = builtin("eco_kitchen", "Эко-кухня", "Приготовь на костре четыре разных вида мяса: говядину, свинину, баранину, курятину или крольчатину.", Items.CAMPFIRE, 75, 4);
    static final Quest GOURMET = builtin("gourmet", "Гурман, «Я люблю сосать члены @Hikda»", "Собери в инвентаре палку, кость, громоотвод, факел и рычаг.", Items.LIGHTNING_ROD.weathering().unaffected(), 45, 5);
    static final Quest CHICKEN_STACK = builtin("chicken_stack", "Лёля! Что за вагина из курицы? Я не ради этого захожу в интернет @Sope", "Собери в инвентаре 20 единиц сырой курятины.", Items.CHICKEN, 60, 20);
    static final Quest POTATO_STACK = builtin("potato_stack", "Блять, картошина выпала @asuna", "Собери в инвентаре 42 обычные картофелины.", Items.POTATO, 55, 42);
    static final Quest BLACK_SHEEP_BOAT = builtin("black_sheep_boat", "Это мой негр, хватит его трогать! @FlunkyMyss", "Найди или перекрась овцу в чёрный цвет. Посади её в лодку и провези 30 блоков за одну поездку.", Items.WOOL.black(), 75, 30);
    static final Quest GLOBAL_42 = builtin("global_42", "ПЯТЁРКАА", "Отправь в общий чат Бинго по 21 разу: /global 42 и /global сорок два.", Items.WRITABLE_BOOK, 45, 42);
    static final Quest GLOBAL_67 = builtin("global_67", "six-seven @ladno3249", "Отправь /global 67 в общий чат Бинго 67 раз.", Items.PAPER, 50, 67);
    static final Quest MILK_SPRINT = builtin("milk_sprint", "Стёпа, всегда заглатывай @Autrum", "Выпей подряд 5 вёдер молока за 17 секунд с начала первого. Другая еда или напиток сбрасывает серию.", Items.MILK_BUCKET, 70, 5);

    final String id;
    final String name;
    final String hint;
    final Item icon;
    final int reward;
    final int distance;

    private final String customUnit;

    static Quest byId(String id) {
        var builtin = BUILTINS.get(id);
        return builtin != null ? builtin : ServerCatalog.quest(id);
    }

    static boolean isBuiltin(String id) { return BUILTINS.containsKey(id); }

    static Quest[] values() {
        return java.util.stream.Stream.concat(BUILTINS.values().stream(), ServerCatalog.quests().stream())
            .toArray(Quest[]::new);
    }

    private static Quest builtin(String id, String name, String hint, Item icon, int reward, int distance) {
        var quest = new Quest(id, name, hint, icon, reward, distance, null);
        BUILTINS.put(id, quest);
        return quest;
    }

    String unit() {
        if (customUnit != null) return customUnit;
        return switch (id) {
            case "blaze_snow" -> "попаданий";
            case "pig_feed", "pink_pigs" -> "свиней";
            case "sheep_pen" -> "цветов";
            case "campfire_menu", "daily_food" -> "продуктов";
            case "eco_kitchen" -> "видов мяса";
            case "gourmet" -> "предметов";
            case "chicken_stack" -> "тушек";
            case "potato_stack" -> "картофелин";
            case "global_42", "global_67" -> "сообщений";
            case "milk_sprint" -> "вёдер";
            case "two_records" -> "пластинок";
            case "golem_snow" -> "снежков";
            default -> "блоков";
        };
    }

    Quest(String id, String name, String hint, Item icon, int reward, int distance, String customUnit) {
        this.customUnit = customUnit;
        this.id = id;
        this.name = name;
        this.hint = hint;
        this.icon = icon;
        this.reward = reward;
        this.distance = distance;
    }
}
