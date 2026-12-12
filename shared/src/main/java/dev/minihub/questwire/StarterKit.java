package dev.minihub.questwire;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Stable, append-only palette with compact encoding for the Lobby payload. */
public final class StarterKit {
    public static final int CAPACITY = 27;
    private static final String REPEAT = "repeat:";
    private static final String EXTENDED = "v2:";

    private StarterKit() {}

    public record Choice(String id, String label, int group, int count) {}
    public static final List<Choice> ITEMS = List.of(
        new Choice("stone_pickaxe", "Каменная кирка", 1, 1),
        new Choice("iron_pickaxe", "Железная кирка", 1, 1),
        new Choice("stone_axe", "Каменный топор", 1, 1),
        new Choice("iron_sword", "Железный меч", 1, 1),
        new Choice("shield", "Щит", 1, 1),
        new Choice("water_bucket", "Ведро воды", 1, 1),
        new Choice("bread", "Хлеб", 2, 16),
        new Choice("cooked_beef", "Стейк", 2, 16),
        new Choice("golden_carrot", "Золотая морковь", 2, 8),
        new Choice("apple", "Яблоко", 2, 8),
        new Choice("oak_planks", "Дубовые доски", 3, 64),
        new Choice("cobblestone", "Булыжник", 3, 64),
        new Choice("torch", "Факел", 3, 16),
        new Choice("crafting_table", "Верстак", 3, 1),
        new Choice("furnace", "Печь", 3, 1),
        new Choice("iron_chestplate", "Железный нагрудник", 4, 1),
        new Choice("leather_boots", "Кожаные ботинки", 4, 1),
        new Choice("elytra", "Элитры", 4, 1),
        new Choice("red_bed", "Красная кровать", 5, 1),
        new Choice("oak_boat", "Дубовая лодка", 5, 1),
        new Choice("compass", "Компас", 5, 1),
        new Choice("ender_pearl", "Эндер-жемчуг", 5, 4),
        new Choice("iron_ingot", "Железный слиток", 5, 4),
        new Choice("coal", "Уголь", 5, 8),
        new Choice("stick", "Палка", 5, 8),
        new Choice("carrot", "Морковь", 2, 8),
        new Choice("dirt", "Земля", 3, 16),
        new Choice("firework_rocket", "Фейерверк", 5, 32),
        new Choice("diamond_pickaxe", "Алмазная кирка", 1, 1),
        new Choice("iron_shovel", "Железная лопата", 1, 1),
        new Choice("shears", "Ножницы", 1, 1),
        new Choice("bow", "Лук", 1, 1),
        new Choice("arrow", "Стрела", 1, 16),
        new Choice("flint_and_steel", "Огниво", 1, 1),
        new Choice("fishing_rod", "Удочка", 1, 1),
        new Choice("bucket", "Ведро", 1, 1),
        new Choice("lead", "Поводок", 5, 4),
        new Choice("spyglass", "Подзорная труба", 5, 1),
        new Choice("saddle", "Седло", 5, 1),
        new Choice("ladder", "Лестница", 3, 16),
        new Choice("scaffolding", "Строительные леса", 3, 16),
        new Choice("oak_log", "Дубовое бревно", 3, 16),
        new Choice("glass", "Стекло", 3, 16),
        new Choice("blast_furnace", "Плавильная печь", 3, 1),
        new Choice("smoker", "Коптильня", 3, 1),
        new Choice("iron_helmet", "Железный шлем", 4, 1),
        new Choice("iron_leggings", "Железные поножи", 4, 1),
        new Choice("iron_boots", "Железные ботинки", 4, 1),
        new Choice("turtle_helmet", "Черепаший панцирь", 4, 1),
        new Choice("totem_of_undying", "Тотем бессмертия", 4, 1),
        new Choice("cooked_salmon", "Жареный лосось", 2, 16),
        new Choice("baked_potato", "Печёный картофель", 2, 16),
        new Choice("golden_apple", "Золотое яблоко", 2, 1),
        new Choice("milk_bucket", "Ведро молока", 2, 1),
        new Choice("obsidian", "Обсидиан", 3, 10),
        new Choice("ender_chest", "Эндер-сундук", 3, 1),
        new Choice("emerald", "Изумруд", 5, 8),
        new Choice("paper", "Бумага", 5, 16),
        new Choice("gunpowder", "Порох", 5, 16),
        new Choice("chest", "Сундук", 3, 1),
        new Choice("bone_meal", "Костная мука", 5, 16),
        new Choice("map", "Пустая карта", 5, 1),
        new Choice("crossbow", "Арбалет", 1, 1),
        new Choice("diamond_sword", "Алмазный меч", 1, 1),
        new Choice("oak_sapling", "Саженец дуба", 3, 4),
        new Choice("cookie", "Печенье", 2, 16),
        new Choice("glass_bottle", "Бутылочка", 5, 8),
        new Choice("amethyst_shard", "Осколок аметиста", 5, 4),
        new Choice("diamond", "Алмаз", 5, 4),
        new Choice("netherite_ingot", "Незеритовый слиток", 5, 1));

    public record Slot(int index, int count) {
        public Slot {
            if (index < 0 || index >= ITEMS.size() || count < 1 || count > max(index))
                throw new IllegalArgumentException("Проверь предмет и размер стопки");
        }
        public Choice item() { return ITEMS.get(index); }
    }

    public static int max(int index) {
        return switch (index) {
            case 0, 1, 2, 3, 4, 5, 15, 16, 17, 18, 19, 28, 29, 30, 31, 33, 34, 37, 38, 45, 46, 47, 48, 49, 53, 62, 63 -> 1;
            case 21, 35 -> 16;
            default -> 64;
        };
    }

    public static boolean repeats(String code) { return code != null && code.startsWith(REPEAT); }

    public static String encode(List<Slot> slots, boolean repeat) {
        String code = encode(slots);
        return repeat ? REPEAT + code : code;
    }

    public static String encode(List<Slot> slots) {
        if (slots.isEmpty()) return "none";
        if (slots.size() > CAPACITY) throw new IllegalArgumentException("В наборе не больше 27 стопок");
        if (slots.stream().anyMatch(slot -> slot.index() >= 36)) {
            byte[] data = new byte[slots.size() * 2];
            for (int i = 0; i < slots.size(); i++) {
                data[i * 2] = (byte) slots.get(i).index();
                data[i * 2 + 1] = (byte) slots.get(i).count();
            }
            return EXTENDED + Base64.getUrlEncoder().withoutPadding().encodeToString(data);
        }
        var out = new StringBuilder();
        for (var s : slots) out.append(Character.forDigit(s.index(), 36)).append(s.count() / 10).append(s.count() % 10);
        return out.toString();
    }

    public static List<Slot> decode(String value) {
        if (value == null) throw new IllegalArgumentException("Набор не задан");
        if (repeats(value)) value = value.substring(REPEAT.length());
        if (value.startsWith(EXTENDED)) return decodeExtended(value.substring(EXTENDED.length()));
        String code = switch (value) {
            case "none" -> "";
            case "tools" -> "001201608c16";
            case "food" -> "716616";
            case "fast" -> "101301401716c32i01j01";
            default -> value;
        };
        if (code.length() > CAPACITY * 3 || !code.matches("(?:[0-9a-z][0-9]{2})*"))
            throw new IllegalArgumentException("Нужен набор из редактора или none, tools, food, fast");
        var result = new ArrayList<Slot>();
        for (int i = 0; i < code.length(); i += 3) {
            int index = Character.digit(code.charAt(i), 36);
            append(result, index, Integer.parseInt(code.substring(i + 1, i + 3)));
        }
        return List.copyOf(result);
    }
    private static List<Slot> decodeExtended(String code) {
        if (code.length() > 72) throw new IllegalArgumentException("В наборе не больше 27 стопок");
        byte[] data = Base64.getUrlDecoder().decode(code);
        if (data.length % 2 != 0 || data.length > CAPACITY * 2) throw new IllegalArgumentException("Неверный код набора");
        var result = new ArrayList<Slot>();
        for (int i = 0; i < data.length; i += 2) append(result, Byte.toUnsignedInt(data[i]), Byte.toUnsignedInt(data[i + 1]));
        return List.copyOf(result);
    }

    private static void append(List<Slot> slots, int index, int count) {
        if (slots.stream().anyMatch(slot -> slot.index() == index)) throw new IllegalArgumentException("Повтор предмета");
        slots.add(new Slot(index, count));
    }
}
