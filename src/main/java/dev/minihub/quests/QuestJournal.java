package dev.minihub.quests;

import dev.minihub.questwire.CatalogDisplay;
import dev.minihub.questwire.CosmeticStyle;
import dev.minihub.questwire.JournalAction;
import dev.minihub.questwire.ShopSection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import dev.minihub.questwire.JournalState;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;

final class QuestJournal {
    private QuestJournal() {}

    static void register() {
        JournalState.registerPayloads();
        CatalogDisplay.register();
        CosmeticStyle.register();
        dev.minihub.questwire.EffectWire.register();
        EffectService.register();
        ServerPlayNetworking.registerGlobalReceiver(CosmeticStyle.Request.TYPE,
            (request, context) -> cosmeticStyle(context.player(), request, false));
        ServerPlayNetworking.registerGlobalReceiver(CosmeticStyle.RequestV2.TYPE,
            (packet, context) -> cosmeticStyle(context.player(), packet.request(), true));
        ServerPlayNetworking.registerGlobalReceiver(JournalAction.TYPE,
            (action, context) -> onAction(context.player(), action));
    }

    private static void cosmeticStyle(ServerPlayer player, CosmeticStyle.Request request, boolean extended) {
        if (extended ? !ServerPlayNetworking.canSend(player, CosmeticStyle.StateV2.TYPE)
                : !ServerPlayNetworking.canSend(player, CosmeticStyle.State.TYPE)) return;
        var session = QuestsMod.session(player);
        var account = session.account;
        var view = session.journal;
        if (account == null || view == null || view.id != request.view()) return;
        if (Cosmetic.byId(request.id()) == null || !account.owned().contains(request.id())) return;
        String message = "";
        if (request.save()) {
            long tick = player.level().getServer().getTickCount();
            if (tick < view.nextCosmeticSave) {
                message = "Повтори сохранение через секунду";
            } else if (!request.style().valid()) {
                message = "Проверь значения эффекта";
            } else {
                view.nextCosmeticSave = tick + 10;
                var style = request.style();
                if (!extended || !request.id().equals(Cosmetic.MUSIC.id)) {
                    var previous = account.cosmeticStyle(request.id());
                    style = style.withNotes(previous.noteCount(), previous.noteColors());
                }
                message = QuestsMod.update(player, account.style(request.id(), style))
                    ? "Эффект сохранён" : "Не удалось сохранить эффект";
            }
        }
        var reply = new CosmeticStyle.State(view.id, request.id(), session.account.cosmeticStyle(request.id()), message);
        ServerPlayNetworking.send(player, extended ? new CosmeticStyle.StateV2(reply) : reply);
    }

    static boolean open(ServerPlayer player, boolean shop) {
        return open(player, shop, false);
    }

    static boolean canOpenSettings(ServerPlayer player) {
        return ServerPlayNetworking.canSend(player, JournalState.TYPE);
    }

    static int openSettings(ServerPlayer player) {
        if (QuestsMod.session(player).account == null) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Кошелёк недоступен."));
            return 0;
        }
        return open(player, false, true) ? 1 : 0;
    }

    private static boolean open(ServerPlayer player, boolean shop, boolean settings) {
        if (!ServerPlayNetworking.canSend(player, JournalState.TYPE)) return false;
        QuestsMod.Session session = QuestsMod.session(player);
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        View view = new View(++session.viewCounter, shop, settings);
        session.journal = view;
        if (ServerPlayNetworking.canSend(player, CatalogDisplay.TYPE)) {
            ServerPlayNetworking.send(player, presentation(view.id));
        }
        ServerPlayNetworking.send(player, snapshot(player, view, true, ""));
        return true;
    }

    static void refresh(ServerPlayer player) {
        View view = QuestsMod.session(player).journal;
        if (view == null) return;
        if (!ServerPlayNetworking.canSend(player, JournalState.TYPE)) {
            QuestsMod.session(player).journal = null;
            return;
        }
        push(player, view, "");
    }

    private static JournalState snapshot(ServerPlayer player, View view, boolean open, String notice) {
        QuestsMod.Session session = QuestsMod.session(player);
        var round = QuestsMod.ROUNDS.current();
        var completed = session.account.completedIn(round.id());
        boolean canRead = QuestsMod.canOpenQuests(player);
        List<JournalState.Card> cards = !canRead ? List.of() : QuestsMod.entries(player).stream().map(quest -> {
            var other = QuestsMod.ROUNDS.otherWinner(player, quest);
            return new JournalState.Card(quest.id, quest.name, quest.hint, BuiltInRegistries.ITEM.getKey(quest.icon).toString(),
                quest.unit(), QuestAdmin.reward(quest), QuestsMod.progress(session, quest),
                quest.distance, completed.contains(quest.id), other == null ? "" : other.name());
        }).toList();
        String mode = round.mode() == QuestRounds.Mode.TEAM && QuestsMod.ROUNDS.team(player.getUUID()) == null
            ? QuestRounds.Mode.PERSONAL.label : round.mode().label;
        return new JournalState(view.id, open, view.shop, round.id(), mode, canRead, QuestsMod.ROUNDS.playing(),
            session.account.coins(), cards, offers(player), view.targets(player),
            QuestShop.ownedEffects(session.account), view.settings, notice);
    }

    private static CatalogDisplay presentation(long view) {
        var offers = new LinkedHashMap<String, CatalogDisplay.OfferView>();
        for (var service : ShopService.values()) {
            boolean scan = service.section == ShopSection.SCAN;
            offers.put(service.id, new CatalogDisplay.OfferView(service.section.name(), service.section.title, "",
                service.needsTarget(), scan ? "Выбери цель поиска" : "Выбери тиммейта",
                scan ? "В этом измерении нет доступных целей" : "Нет тиммейтов в игре",
                service.section == ShopSection.CHAOS || service == ShopService.REROLL));
        }
        for (var product : ServerCatalog.products()) offers.put(product.id(), product.display());
        return new CatalogDisplay(view, offers, ServerCatalog.questArt());
    }

    private static List<JournalState.Offer> offers(ServerPlayer player) {
        var offers = new ArrayList<>(QuestShop.offers(player));
        if (QuestShop.area(player) == QuestShop.Area.MATCH && ServerPlayNetworking.canSend(player, CatalogDisplay.TYPE)) {
            for (var product : ServerCatalog.products()) {
                if (QuestAdmin.productEnabled(product.id())) offers.add(product.offer(player));
            }
        }
        return offers;
    }

    private static void onAction(ServerPlayer player, JournalAction action) {
        QuestsMod.Session session = QuestsMod.session(player);
        View view = session.journal;
        if (view == null || view.id != action.view() || session.account == null) return;
        if (action.kind() == JournalAction.Kind.CLOSE) {
            session.journal = null;
            return;
        }
        if (!ServerPlayNetworking.canSend(player, JournalState.TYPE)) return;
        long time = player.level().getServer().getTickCount();
        if (time < view.nextAction) return;
        view.nextAction = time + 5;
        var custom = EffectService.STORE.get(action.offer());
        if (custom != null && action.target().isEmpty()) {
            push(player, view, EffectService.shop(player, custom, action.kind()));
            return;
        }
        Cosmetic cosmetic = Cosmetic.byId(action.offer());
        if (cosmetic != null && action.target().isEmpty()) {
            push(player, view, QuestShop.cosmetic(player, cosmetic, action.kind()));
            return;
        }
        ShopService service = ShopService.byId(action.offer());
        if (service != null && action.kind() == JournalAction.Kind.BUY) {
            push(player, view, QuestShop.buyService(player, service, action.target(), view.targets(player)));
            return;
        }
        var product = ServerCatalog.product(action.offer());
        if (product != null && action.kind() == JournalAction.Kind.BUY && action.target().isEmpty()
                && ServerPlayNetworking.canSend(player, CatalogDisplay.TYPE)) {
            push(player, view, ServerCatalog.buy(player, product));
        }
    }

    private static void push(ServerPlayer player, View view, String notice) {
        JournalState next = snapshot(player, view, false, "");
        if (!notice.isEmpty() || !next.equals(view.last)) {
            ServerPlayNetworking.send(player, notice.isEmpty() ? next : next.withNotice(notice));
            view.last = next;
        }
    }

    static final class View {
        final long id;
        final boolean shop;
        final boolean settings;
        long nextAction = Long.MIN_VALUE;
        long nextCosmeticSave = Long.MIN_VALUE;
        JournalState last;
        private ServerLevel targetLevel;
        private List<JournalState.Target> targetList = List.of();

        View(long id, boolean shop) {
            this(id, shop, false);
        }

        View(long id, boolean shop, boolean settings) {
            this.id = id;
            this.shop = shop;
            this.settings = settings;
        }

        List<JournalState.Target> targets(ServerPlayer player) {
            if (QuestShop.area(player) != QuestShop.Area.MATCH) return List.of();
            if (targetLevel != player.level()) {
                targetLevel = player.level();
                targetList = SurveyTargets.list(targetLevel);
            }
            var help = QuestShop.helpTargets(player);
            if (help.isEmpty()) return targetList;
            var combined = new java.util.ArrayList<>(help);
            combined.addAll(targetList.subList(0, Math.min(targetList.size(), JournalState.TARGET_LIMIT - help.size())));
            return combined;
        }
    }
}
