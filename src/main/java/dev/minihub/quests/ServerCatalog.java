package dev.minihub.quests;

import dev.minihub.questwire.CatalogDisplay;
import dev.minihub.questwire.JournalState;
import dev.minihub.questwire.ShopSection;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

final class ServerCatalog {
    enum Trigger { INVENTORY, BREAK_BLOCK, KILL_MOB, CONSUME_ITEM }

    private record FileData(List<QuestInput> quests, List<ProductInput> products) {}
    private record QuestInput(String id, String title, String description, String icon, String texture, int reward,
                              Trigger trigger, String target, int count, String unit) {}
    private record ProductInput(String id, String title, String description, String icon, String texture, int price,
                                String section, String sectionTitle, String item, int count, Boolean confirm) {}
    private record Rule(Quest quest, Trigger trigger, Identifier target, String texture) {}

    record Product(String id, String title, String description, String icon, String texture, int price,
                   String section, String sectionTitle, Item item, int count, boolean confirm) {
        JournalState.Offer offer(ServerPlayer player) {
            return new JournalState.Offer(id, title, icon, QuestAdmin.price(this), false, false, ShopSection.HELP,
                description, QuestShop.limitBlock(player, id));
        }

        CatalogDisplay.OfferView display() {
            return new CatalogDisplay.OfferView(section, sectionTitle, texture, false, "", "", confirm);
        }
    }

    private static final int ENTRY_LIMIT = 16;
    private static Map<String, Rule> rules = Map.of();
    private static Map<String, Product> products = Map.of();
    private static Map<Trigger, Map<Identifier, List<Quest>>> objectives = Map.of();

    static void load() {
        var file = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/catalog.json");
        rules = Map.of();
        products = Map.of();
        objectives = Map.of();
        try {
            var saved = QuestAccounts.readJson(file, FileData.class);
            if (saved == null) {
                if (Files.notExists(file)) QuestAccounts.writeJson(file, new FileData(List.of(), List.of()));
                return;
            }
            var loadedQuests = new LinkedHashMap<String, Rule>();
            var loadedProducts = new LinkedHashMap<String, Product>();
            var byTrigger = new EnumMap<Trigger, Map<Identifier, List<Quest>>>(Trigger.class);
            for (var entry : limited(saved.quests)) {
                var rule = rule(entry);
                if (loadedQuests.putIfAbsent(rule.quest.id, rule) != null) throw invalid(rule.quest.id);
                byTrigger.computeIfAbsent(rule.trigger, key -> new HashMap<>())
                    .computeIfAbsent(rule.target, key -> new ArrayList<>()).add(rule.quest);
            }
            var sectionTitles = new HashMap<String, String>();
            for (var entry : limited(saved.products)) {
                var product = product(entry);
                if (loadedProducts.putIfAbsent(product.id, product) != null) throw invalid(product.id);
                var previousName = sectionTitles.putIfAbsent(product.section, product.sectionTitle);
                if (previousName != null && !previousName.equals(product.sectionTitle)) throw invalid(product.section);
            }
            rules = Collections.unmodifiableMap(loadedQuests);
            products = Collections.unmodifiableMap(loadedProducts);
            objectives = byTrigger;
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.error("Некорректный каталог MiniHub в {}", file, failure);
        }
    }

    static Quest quest(String id) {
        var rule = rules.get(id);
        return rule == null ? null : rule.quest;
    }

    static List<Quest> quests() { return rules.values().stream().map(Rule::quest).toList(); }
    static Product product(String id) { return products.get(id); }
    static java.util.Collection<Product> products() { return products.values(); }

    static Map<String, String> questArt() {
        var art = new LinkedHashMap<String, String>();
        rules.forEach((id, rule) -> {
            if (!rule.texture.isEmpty()) art.put(id, rule.texture);
        });
        return art;
    }

    static void inventory(ServerPlayer player) {
        if (rules.isEmpty() || !QuestsMod.canProgress(player)) return;
        for (var quest : QuestsMod.entries(player)) {
            var rule = rules.get(quest.id);
            if (rule == null || rule.trigger != Trigger.INVENTORY || !QuestsMod.pending(player, quest)) continue;
            int count = player.getInventory().getNonEquipmentItems().stream()
                .filter(stack -> !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(rule.target))
                .mapToInt(ItemStack::getCount).sum();
            QuestsMod.session(player).activity.setProgress(player, quest, count);
        }
    }

    static void record(ServerPlayer player, Trigger trigger, Identifier target) {
        var registered = objectives.get(trigger);
        if (registered == null) return;
        var matching = registered.get(target);
        if (matching == null || !QuestsMod.canProgress(player)) return;
        var activity = QuestsMod.session(player).activity;
        matching.forEach(quest -> activity.addProgress(player, quest, 1));
    }

    static String buy(ServerPlayer player, Product item) {
        if (!QuestsMod.canProgress(player) || !player.isAlive()) return "Доступно во время матча Бинго";
        if (!QuestAdmin.productEnabled(item.id)) return "Товар отключён оператором";
        var account = QuestsMod.session(player).account;
        if (account == null) return "Кошелёк недоступен";
        String limit = QuestShop.limitBlock(player, item.id);
        if (!limit.isEmpty()) return limit;
        int price = QuestAdmin.price(item);
        if (account.coins() < price) return "Не хватает монет";
        ItemStack reward = new ItemStack(item.item, item.count);
        var inventory = player.getInventory();
        int room = 0;
        for (var stack : inventory.getNonEquipmentItems()) {
            if (stack.isEmpty()) room += reward.getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(stack, reward)) room += Math.max(0, stack.getMaxStackSize() - stack.getCount());
            if (room >= item.count) break;
        }
        if (room < item.count) return "Освободи место в инвентаре";
        if (!QuestsMod.update(player, account.spend(price, item.id))) return "Покупка не сохранилась";
        MatchRecorder.spent(player, price, item.id);
        inventory.placeItemBackInInventory(reward, Prediction.SERVER_ONLY);
        QuestShop.announcePurchase(player, item.title);
        return "Куплено: " + item.title;
    }

    private static Rule rule(QuestInput entry) {
        String id = key(entry.id);
        if (Quest.isBuiltin(id) || entry.trigger == null || entry.count < 1 || entry.count > 10000) throw invalid(id);
        var target = identifier(entry.target);
        boolean exists = switch (entry.trigger) {
            case INVENTORY, CONSUME_ITEM -> item(entry.target) != null;
            case BREAK_BLOCK -> BuiltInRegistries.BLOCK.getOptional(target).isPresent();
            case KILL_MOB -> BuiltInRegistries.ENTITY_TYPE.getOptional(target).isPresent();
        };
        if (!exists) throw invalid(entry.target);
        var quest = new Quest(id, text(entry.title, 96), text(entry.description, 320), item(entry.icon),
            coins(entry.reward), entry.count, entry.unit == null ? "шт." : text(entry.unit, 32));
        return new Rule(quest, entry.trigger, target, texture(entry.texture));
    }

    private static Product product(ProductInput entry) {
        String id = key(entry.id);
        if (Cosmetic.byId(id) != null || ShopService.byId(id) != null || entry.count < 1 || entry.count > 64) throw invalid(id);
        String section = key(entry.section);
        for (var builtin : ShopSection.values()) {
            if (builtin.name().equalsIgnoreCase(section)) {
                throw new IllegalArgumentException("Используй отдельный id вкладки вместо " + section);
            }
        }
        return new Product(id, text(entry.title, 96), text(entry.description, 240), BuiltInRegistries.ITEM.getKey(item(entry.icon)).toString(),
            texture(entry.texture), coins(entry.price), section, text(entry.sectionTitle, 48),
            item(entry.item), entry.count, entry.confirm == null || entry.confirm);
    }

    private static <T> List<T> limited(List<T> list) {
        if (list == null) return List.of();
        if (list.size() > ENTRY_LIMIT) throw new IllegalArgumentException("Лимит пользовательских записей: " + ENTRY_LIMIT);
        return list;
    }

    private static String key(String value) {
        if (value == null || !value.matches("[a-z0-9_-]{1,48}")) throw invalid(value);
        return value;
    }

    private static String text(String value, int limit) {
        if (value == null || value.isBlank() || value.strip().length() > limit) throw invalid(value);
        return value.strip();
    }

    private static Identifier identifier(String value) {
        var id = value == null ? null : Identifier.tryParse(value);
        if (id == null || id.toString().length() > 128) throw invalid(value);
        return id;
    }

    private static Item item(String value) {
        var id = identifier(value);
        if (id.equals(Identifier.withDefaultNamespace("air"))) throw invalid(value);
        return BuiltInRegistries.ITEM.getOptional(id).orElseThrow(() -> invalid(value));
    }

    private static String texture(String value) {
        if (value == null || value.isBlank()) return "";
        var id = identifier(value);
        if (!id.getPath().startsWith("textures/") || !id.getPath().endsWith(".png")) throw invalid(value);
        return id.toString();
    }

    private static int coins(int value) {
        if (value < 0 || value > JournalState.COIN_LIMIT) throw invalid(Integer.toString(value));
        return value;
    }

    private static IllegalArgumentException invalid(String value) {
        return new IllegalArgumentException("Некорректное значение каталога: " + value);
    }

    private ServerCatalog() {}
}
