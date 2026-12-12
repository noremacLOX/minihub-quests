package dev.minihub.quests;

import dev.minihub.questwire.AdminWire;
import dev.minihub.questwire.ShopSection;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

enum ShopService {
    TEAMMATE("teammate", "Телепорт к тиммейту", Items.ENDER_PEARL, 60, ShopSection.HELP,
        "Выбери тиммейта в игре. Телепорт перенесёт тебя на безопасное место рядом с ним."),
    DEATH_POINT("death_point", "Возврат к месту смерти", Items.RECOVERY_COMPASS, 75, ShopSection.HELP,
        "Телепорт на безопасное место рядом с точкой последней смерти в этом матче."),
    REROLL("reroll", "Реролл квестов", Items.PAPER, 50, ShopSection.HELP,
        "Меняет невыполненные квесты в личной карточке. Выполненные останутся на своих местах."),
    TRADER("wandering_trader", "Странствующий торговец", Items.LEAD, 90, ShopSection.HELP,
        "Призывает странствующего торговца с обычными сделками на свободное место перед тобой."),
    DUNGEON_CHEST("dungeon_chest", "Сундук из данжа", Items.CHEST, 100, ShopSection.HELP,
        "Ставит перед тобой сундук с добычей случайной ванильной структуры. В чат матча придёт название структуры."),
    BIOME("biome", "Поиск биома", Items.COMPASS, 70, ShopSection.SCAN,
        "Выбери биом. Получишь координаты ближайшей найденной точки в этом измерении."),
    STRUCTURE("structure", "Поиск постройки", Items.FILLED_MAP, 110, ShopSection.SCAN,
        "Выбери постройку. Получишь её координаты в этом измерении."),
    SWAP("rally", "Рокировка", Items.ENDER_PEARL, 190, ShopSection.CHAOS,
        "Вы со случайным участником Бинго займёте точные позиции друг друга. Переместитесь только вы двое."),
    SCATTER("scatter", "Врассыпную", Items.CHORUS_FRUIT, 260, ShopSection.CHAOS,
        "Каждый участник окажется в 2000–10 000 блоках от своей позиции в том же измерении. Есть 1% на поиск безопасной пещеры."),
    SCATTER_SHORT("scatter_short", "Малый разброс", Items.POPPED_CHORUS_FRUIT, 125, ShopSection.CHAOS,
        "Каждый участник окажется в 200–500 блоках от своей позиции в том же измерении. Есть 1% на поиск безопасной пещеры."),
    SWAP_ALL("swap_all", "Общая рокировка", Items.ENDER_EYE, 245, ShopSection.CHAOS,
        "Каждый участник займёт точную прежнюю позицию другого игрока. Никто не останется на своём месте."),
    GATHER("gather", "Дальний сбор", Items.LODESTONE, 320, ShopSection.CHAOS,
        "Все окажутся в одной безопасной точке Верхнего мира, за 1000 блоков или дальше от прежних позиций. Есть 1% на поиск общей пещеры."),
    CRAFT_LOCK("craft_lock", "Запрет крафта", Items.CRAFTING_TABLE, 160, ShopSection.CHAOS,
        "На 5 минут участники матча не смогут забирать результат ручного крафта в инвентаре или на верстаке."),
    FURNACE_LOCK("furnace_lock", "Холодные печи", Items.FURNACE, 140, ShopSection.CHAOS,
        "На 5 минут останавливает печи, плавильни и коптильни в игровых мирах Бинго. Топливо и прогресс сохраняются."),
    WITCHES("witches", "Ведьма за спиной", Items.WITCH_SPAWN_EGG, 175, ShopSection.CHAOS,
        "За спиной каждого участника матча появится ведьма. Сработает, если для всех найдётся безопасное место.");

    final String id;
    final String title;
    final Item icon;
    final int price;
    final ShopSection section;
    final String description;

    ShopService(String id, String title, Item icon, int price, ShopSection section, String description) {
        this.id = id;
        this.title = title;
        this.icon = icon;
        this.price = price;
        this.section = section;
        this.description = description;
    }

    static ShopService byId(String id) {
        for (var offer : values()) if (offer.id.equals(id)) return offer;
        return null;
    }

    boolean needsTarget() { return section == ShopSection.SCAN || this == TEAMMATE; }

    boolean restriction() { return this == CRAFT_LOCK || this == FURNACE_LOCK; }

    AdminWire.ShopSettings defaultShopSettings() {
        return switch (this) {
            case SCATTER -> distanceDefaults(AdminWire.Effect.SCATTER_FAR);
            case SCATTER_SHORT -> distanceDefaults(AdminWire.Effect.SCATTER_SHORT);
            case GATHER -> distanceDefaults(AdminWire.Effect.GATHER);
            case CRAFT_LOCK, FURNACE_LOCK -> new AdminWire.ShopSettings(0, 0, 300, 0);
            case WITCHES -> new AdminWire.ShopSettings(0, 0, 0, 1);
            default -> null;
        };
    }

    private static AdminWire.ShopSettings distanceDefaults(AdminWire.Effect effect) {
        return new AdminWire.ShopSettings(effect.defaultMinDistance(), effect.defaultMaxDistance(), 0, 0);
    }
}
