package dev.minihub.quests;

import dev.minihub.questwire.JournalAction;
import dev.minihub.questwire.JournalState;
import dev.minihub.questwire.SabotageRules;
import dev.minihub.questwire.ShopSection;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

final class QuestMenu extends ChestMenu {
    private static final int SIZE = 45;
    private static final int NAVIGATION = 40;
    private static final int WALLET = 4;
    private static final int CUSTOM_TAB = 0;
    private static final int BACK = 36, PREVIOUS = 37, NEXT = 43, PURCHASE = 44;
    private static final int[] SECTION_SLOTS = {5, 6, 7, 8};
    private static final Item[] SECTION_ICONS = {Items.FIREWORK_STAR, Items.COMPASS, Items.ENDER_PEARL, Items.RECOVERY_COMPASS};
    private static final int[] TARGET_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private static final int[] QUEST_SLOTS = {11, 13, 15, 20, 22, 24, 29, 31, 33};
    private static final int[] SHOP_SLOTS = {11, 13, 15, 20, 22, 24, 29, 31, 33};
    private final SimpleContainer icons;
    private final boolean shop;
    private ShopSection section;
    private ShopService service;
    private boolean customShop;
    private ServerCatalog.Product customProduct;
    private JournalState.Target target;
    private ServerLevel targetLevel;
    private List<JournalState.Target> catalog = List.of();
    private int page;

    private QuestMenu(int id, ServerPlayer player, SimpleContainer icons, boolean shop) {
        super(MenuType.GENERIC_9x5, id, player.getInventory(), icons, 5);
        this.icons = icons;
        this.shop = shop;
        refresh(player);
    }

    static int open(ServerPlayer player, boolean shop) {
        if (!shop && !QuestsMod.canOpenQuests(player)) {
            player.sendSystemMessage(Component.literal("Журнал квестов доступен в игровом мире Бинго.")
                .withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        if (shop && QuestShop.area(player) == QuestShop.Area.CLOSED) {
            player.sendSystemMessage(Component.literal("Магазин открыт в лобби и во время матча Бинго.")
                .withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        if (QuestsMod.session(player).account == null) {
            player.sendSystemMessage(Component.literal("Данные квестов недоступны. Сообщи администратору.")
                .withStyle(ChatFormatting.RED));
            return 0;
        }
        if (shop && !QuestsMod.canOpenQuests(player) && QuestShop.offers(player).isEmpty()) {
            player.sendSystemMessage(Component.literal("Сейчас в магазине нет доступных товаров.")
                .withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        if (QuestJournal.open(player, shop)) return 1;
        return player.openMenu(new SimpleMenuProvider(
            (id, inventory, owner) -> new QuestMenu(id, player, new SimpleContainer(SIZE), shop),
            Component.literal(shop ? "MiniHub • Магазин" : "MiniHub • Дополнительные квесты"))).isPresent() ? 1 : 0;
    }

    boolean shop() {
        return shop;
    }

    void refresh(ServerPlayer player) {
        QuestsMod.Session session = QuestsMod.session(player);
        QuestAccounts.Account account = session.account;
        if (account == null) return;
        var slots = new ItemStack[SIZE];
        java.util.Arrays.fill(slots, ItemStack.EMPTY);
        var round = QuestsMod.ROUNDS.current();
        List<Quest> quests = QuestsMod.entries(player);
        var completed = account.completedIn(round.id());
        var team = round.mode() == QuestRounds.Mode.TEAM ? QuestsMod.ROUNDS.team(player.getUUID()) : null;
        long complete = quests.stream().filter(quest -> completed.contains(quest.id)
            || team != null && QuestsMod.ROUNDS.otherWinner(player, quest) != null).count();
        String mode = round.mode() == QuestRounds.Mode.TEAM && team == null ? QuestRounds.Mode.PERSONAL.label : round.mode().label;
        String balance = "Монеты " + account.coins() + " / " + JournalState.COIN_LIMIT;
        slots[WALLET] = !QuestsMod.canOpenQuests(player)
            ? icon(Items.GOLD_INGOT, balance, ChatFormatting.GOLD)
            : icon(Items.GOLD_INGOT, balance, ChatFormatting.GOLD,
                line(mode + " • Выполнено " + complete + " / " + quests.size(), ChatFormatting.GRAY));
        if (shop) {
            var area = QuestShop.area(player);
            if (area != QuestShop.Area.CLOSED) {
                alignSection(area);
                if (area != QuestShop.Area.MATCH || customProducts().isEmpty()) customShop = false;
                if (area == QuestShop.Area.MATCH && !customProducts().isEmpty()) {
                    slots[CUSTOM_TAB] = icon(Items.CHEST, "Дополнительные товары",
                        customShop ? ChatFormatting.GREEN : ChatFormatting.AQUA);
                    if (customShop) customIcons(slots);
                }
                if (!customShop) shopIcons(player, account, area.sections, slots);
                else for (int i = 0; i < area.sections.size(); i++) {
                    var tab = area.sections.get(i);
                    slots[SECTION_SLOTS[i]] = icon(SECTION_ICONS[tab.ordinal()], tab.title, ChatFormatting.AQUA);
                }
            }
        } else {
            for (int index = 0; index < Math.min(QUEST_SLOTS.length, quests.size()); index++) {
                Quest quest = quests.get(index);
                boolean done = completed.contains(quest.id);
                var other = QuestsMod.ROUNDS.otherWinner(player, quest);
                int progress = QuestsMod.progress(session, quest);
                String status = done ? "✓ Выполнено" : other != null ? (team != null ? "✓ За команду: " : "Первым выполнил ") + other.name() : quest.distance > 0
                    ? progress + " / " + quest.distance + " " + quest.unit() : "В процессе";
                slots[QUEST_SLOTS[index]] = icon(quest.icon, quest.name,
                    done ? ChatFormatting.GREEN : ChatFormatting.YELLOW,
                    line(quest.hint, ChatFormatting.GRAY),
                    line(status, done ? ChatFormatting.GREEN : other != null ? ChatFormatting.GRAY : ChatFormatting.AQUA),
                    line("Награда: " + QuestAdmin.reward(quest) + " монет", ChatFormatting.GOLD));
            }
        }
        if (shop ? QuestsMod.canOpenQuests(player) : QuestShop.area(player) != QuestShop.Area.CLOSED) {
            slots[NAVIGATION] = icon(shop ? Items.BOOK : Items.EMERALD, shop ? "К заданиям" : "Открыть магазин", ChatFormatting.AQUA);
        }
        for (int i = 0; i < slots.length; i++) setIcon(i, slots[i]);
    }

    private static List<ServerCatalog.Product> customProducts() {
        return ServerCatalog.products().stream().filter(item -> QuestAdmin.productEnabled(item.id())).toList();
    }

    private static List<Cosmetic> cosmeticProducts() {
        return java.util.Arrays.stream(Cosmetic.values()).filter(item -> QuestAdmin.productEnabled(item.id)).toList();
    }

    private void customIcons(ItemStack[] slots) {
        var products = customProducts();
        page = Math.min(page, Math.max(0, (products.size() - 1) / SHOP_SLOTS.length));
        if (customProduct != null && !products.contains(customProduct)) customProduct = null;
        for (int i = 0; i < SHOP_SLOTS.length && page * SHOP_SLOTS.length + i < products.size(); i++) {
            var item = products.get(page * SHOP_SLOTS.length + i);
            slots[SHOP_SLOTS[i]] = icon(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                net.minecraft.resources.Identifier.parse(item.icon())), item.title(),
                item == customProduct ? ChatFormatting.GREEN : ChatFormatting.YELLOW,
                line(item.description(), ChatFormatting.GRAY), line("Цена: " + QuestAdmin.price(item) + " монет", ChatFormatting.GOLD));
        }
        if (page > 0) slots[PREVIOUS] = icon(Items.ARROW, "Предыдущая страница", ChatFormatting.AQUA);
        if ((page + 1) * SHOP_SLOTS.length < products.size()) slots[NEXT] = icon(Items.ARROW, "Следующая страница", ChatFormatting.AQUA);
        if (customProduct != null) {
            slots[PURCHASE] = icon(Items.EMERALD, "Купить за " + QuestAdmin.price(customProduct) + " монет", ChatFormatting.GREEN,
                line(customProduct.title(), ChatFormatting.YELLOW));
        }
    }

    private void shopIcons(ServerPlayer player, QuestAccounts.Account account, List<ShopSection> tabs, ItemStack[] slots) {
        for (int i = 0; i < tabs.size(); i++) {
            var tab = tabs.get(i);
            slots[SECTION_SLOTS[i]] = icon(SECTION_ICONS[tab.ordinal()], tab.title,
                tab == section ? ChatFormatting.GREEN : ChatFormatting.AQUA);
        }
        if (section == ShopSection.EFFECTS) {
            var products = cosmeticProducts();
            page = Math.min(page, Math.max(0, (products.size() - 1) / SHOP_SLOTS.length));
            int offset = page * SHOP_SLOTS.length;
            for (int index = 0; index < SHOP_SLOTS.length && offset + index < products.size(); index++) {
                var cosmetic = products.get(offset + index);
                boolean owned = account.owned().contains(cosmetic.id);
                boolean active = cosmetic.id.equals(account.active());
                String action = active ? "Нажми, чтобы снять" : owned ? "Нажми, чтобы включить" : "Купить за " + QuestAdmin.price(cosmetic) + " монет";
                slots[SHOP_SLOTS[index]] = icon(cosmetic.icon, cosmetic.name, ChatFormatting.LIGHT_PURPLE,
                    line(cosmetic.description, ChatFormatting.GRAY),
                    line(action, owned || account.coins() >= QuestAdmin.price(cosmetic) ? ChatFormatting.GREEN : ChatFormatting.RED),
                    line("Постоянный эффект для лобби и матча Бинго.", ChatFormatting.GRAY));
            }
            if (page > 0) slots[PREVIOUS] = icon(Items.ARROW, "Предыдущая страница", ChatFormatting.AQUA);
            if (offset + SHOP_SLOTS.length < products.size()) slots[NEXT] = icon(Items.ARROW, "Следующая страница", ChatFormatting.AQUA);
            return;
        }
        if (service != null && !QuestAdmin.productEnabled(service.id)) selectSection(section);
        if (service == null) {
            var services = services();
            for (int i = 0; i < services.size(); i++) {
                var item = services.get(i);
                if (!QuestAdmin.productEnabled(item.id)) continue;
                String blocked = QuestShop.blocked(player, item);
                slots[SHOP_SLOTS[i]] = describedServiceIcon(item, item.title,
                    line(QuestAdmin.price(item) + " монет", ChatFormatting.GOLD),
                    line(blocked.isEmpty() ? "Нажми, чтобы открыть" : blocked, ChatFormatting.YELLOW));
            }
            return;
        }
        slots[BACK] = icon(Items.ARROW, "Назад", ChatFormatting.AQUA);
        var candidates = candidates(player);
        if (service.needsTarget() && target == null) {
            if (candidates.isEmpty()) slots[22] = icon(Items.PAPER, "Здесь нет доступных целей", ChatFormatting.RED);
            int start = page * TARGET_SLOTS.length;
            for (int i = 0; i < TARGET_SLOTS.length && start + i < candidates.size(); i++) {
                slots[TARGET_SLOTS[i]] = icon(service.icon, candidates.get(start + i).title(), ChatFormatting.AQUA);
            }
            if (page > 0) slots[PREVIOUS] = icon(Items.ARROW, "Предыдущая страница", ChatFormatting.AQUA);
            if (start + TARGET_SLOTS.length < candidates.size()) {
                slots[NEXT] = icon(Items.ARROW, "Следующая страница", ChatFormatting.AQUA);
            }
            return;
        }
        slots[22] = describedServiceIcon(service, target == null ? service.title : target.title());
        String blocked = QuestShop.blocked(player, service);
        slots[PURCHASE] = blocked.isEmpty() && account.coins() >= QuestAdmin.price(service)
            ? icon(Items.DYE.lime(), "Подтвердить за " + QuestAdmin.price(service) + " монет", ChatFormatting.GREEN)
            : icon(Items.BARRIER, blocked.isEmpty() ? "Не хватает монет" : blocked, ChatFormatting.RED);
    }

    private void setIcon(int slot, ItemStack icon) {
        if (!ItemStack.matches(icons.getItem(slot), icon)) icons.setItem(slot, icon);
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player owner) {
        if (!(owner instanceof ServerPlayer player) || input != ContainerInput.PICKUP
                || button != 0 || !getCarried().isEmpty()) return;
        if (slot == NAVIGATION) {
            open(player, !shop);
            return;
        }
        if (!shop) return;
        var area = QuestShop.area(player);
        if (area == QuestShop.Area.CLOSED) return;
        // Ignore a click from the previous catalog if the match state changed before the inventory refreshed.
        if (alignSection(area)) {
            refresh(player);
            return;
        }
        for (int i = 0; i < area.sections.size(); i++) {
            if (slot == SECTION_SLOTS[i]) {
                selectSection(area.sections.get(i));
                refresh(player);
                return;
            }
        }
        shopClick(player, slot);
    }

    private boolean alignSection(QuestShop.Area area) {
        if (section != null && area.sections.contains(section)) return false;
        selectSection(area.sections.getFirst());
        return true;
    }

    private void selectSection(ShopSection tab) {
        section = tab;
        customShop = false;
        customProduct = null;
        service = null;
        target = null;
        page = 0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    private void select(ServerPlayer player, Cosmetic cosmetic) {
        QuestAccounts.Account wallet = QuestsMod.session(player).account;
        if (wallet == null) return;
        var action = cosmetic.id.equals(wallet.active()) ? JournalAction.Kind.UNEQUIP
            : wallet.owned().contains(cosmetic.id) ? JournalAction.Kind.EQUIP : JournalAction.Kind.BUY;
        player.sendOverlayMessage(line(QuestShop.cosmetic(player, cosmetic, action), ChatFormatting.AQUA));
    }

    private void shopClick(ServerPlayer player, int slot) {
        if (slot == CUSTOM_TAB && QuestShop.area(player) == QuestShop.Area.MATCH && !customProducts().isEmpty()) {
            customShop = true;
            customProduct = null;
            page = 0;
        } else if (customShop) {
            var products = customProducts();
            if (slot == PREVIOUS && page > 0) page--;
            else if (slot == NEXT && (page + 1) * SHOP_SLOTS.length < products.size()) page++;
            else if (slot == PURCHASE && customProduct != null) {
                player.sendOverlayMessage(line(ServerCatalog.buy(player, customProduct), ChatFormatting.AQUA));
                customProduct = null;
            } else for (int i = 0; i < SHOP_SLOTS.length && page * SHOP_SLOTS.length + i < products.size(); i++) {
                if (slot == SHOP_SLOTS[i]) customProduct = products.get(page * SHOP_SLOTS.length + i);
            }
        } else {
            shopBuiltinClick(player, slot);
        }
        refresh(player);
    }

    private void shopBuiltinClick(ServerPlayer player, int slot) {
        if (section == ShopSection.EFFECTS) {
            var products = cosmeticProducts();
            int offset = page * SHOP_SLOTS.length;
            if (slot == PREVIOUS && page > 0) page--;
            else if (slot == NEXT && offset + SHOP_SLOTS.length < products.size()) page++;
            else for (int i = 0; i < SHOP_SLOTS.length && offset + i < products.size(); i++) {
                if (slot == SHOP_SLOTS[i] && icons.getItem(slot).is(products.get(offset + i).icon)) {
                    select(player, products.get(offset + i));
                    break;
                }
            }
        } else if (service != null && !QuestAdmin.productEnabled(service.id)) {
            selectSection(section);
        } else if (service == null) {
            var choices = services();
            for (int i = 0; i < choices.size(); i++) {
                if (slot == SHOP_SLOTS[i] && QuestAdmin.productEnabled(choices.get(i).id)) service = choices.get(i);
            }
        } else if (slot == BACK) {
            if (target != null) target = null;
            else {
                service = null;
                page = 0;
            }
        } else {
            var choices = candidates(player);
            if (target != null && choices.stream().noneMatch(choice -> choice.id().equals(target.id()))) target = null;
            if (service.needsTarget() && target == null) {
                if (slot == PREVIOUS && page > 0) page--;
                else if (slot == NEXT && (page + 1) * TARGET_SLOTS.length < choices.size()) page++;
                else for (int i = 0; i < TARGET_SLOTS.length && page * TARGET_SLOTS.length + i < choices.size(); i++) {
                    if (slot == TARGET_SLOTS[i]) target = choices.get(page * TARGET_SLOTS.length + i);
                }
            } else if (slot == PURCHASE) {
                String notice = QuestShop.buyService(player, service, target == null ? "" : target.id(), choices);
                player.sendOverlayMessage(line(notice, ChatFormatting.AQUA));
            }
        }
    }

    private List<ShopService> services() {
        return java.util.Arrays.stream(ShopService.values()).filter(item -> item.section == section).toList();
    }

    private List<JournalState.Target> candidates(ServerPlayer player) {
        if (QuestShop.area(player) != QuestShop.Area.MATCH) return List.of();
        if (service == ShopService.TEAMMATE) return QuestShop.helpTargets(player);
        if (service.section != ShopSection.SCAN) return List.of();
        if (targetLevel != player.level()) {
            targetLevel = player.level();
            catalog = SurveyTargets.list(targetLevel);
            page = 0;
            target = null;
        }
        return catalog.stream().filter(choice -> choice.offer().equals(service.id)).toList();
    }

    private static Component line(String message, ChatFormatting color) {
        return Component.literal(message).withStyle(color).withStyle(style -> style.withItalic(false));
    }

    private static ItemStack describedServiceIcon(ShopService service, String name, Component... details) {
        var lore = new java.util.ArrayList<Component>();
        var row = new StringBuilder();
        for (String word : QuestAdmin.shopDescription(service).split(" ")) {
            if (row.length() > 0 && row.length() + word.length() + 1 > 48) {
                lore.add(line(row.toString(), ChatFormatting.GRAY));
                row.setLength(0);
            }
            if (row.length() > 0) row.append(' ');
            row.append(word);
        }
        if (row.length() > 0) lore.add(line(row.toString(), ChatFormatting.GRAY));
        lore.addAll(List.of(details));
        if (service.section == ShopSection.CHAOS) {
            lore.add(line(SabotageRules.PURCHASE_NOTE, ChatFormatting.GRAY));
            lore.add(line(SabotageRules.EFFECT_NOTE, ChatFormatting.GRAY));
        }
        return icon(service.icon, name, ChatFormatting.AQUA, lore.toArray(Component[]::new));
    }

    private static ItemStack icon(Item item, String name, ChatFormatting color, Component... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, line(name, color));
        stack.set(DataComponents.LORE, new ItemLore(List.of(lore)));
        return stack;
    }
}
