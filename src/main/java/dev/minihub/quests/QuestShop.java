package dev.minihub.quests;

import dev.minihub.questwire.JournalAction;
import dev.minihub.questwire.JournalState;
import dev.minihub.questwire.SabotageRules;
import dev.minihub.questwire.ShopSection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.HashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

final class QuestShop {
    enum Area {
        LOBBY(List.of(ShopSection.EFFECTS)),
        MATCH(List.of(ShopSection.HELP, ShopSection.SCAN, ShopSection.CHAOS)),
        CLOSED(List.of());

        final List<ShopSection> sections;

        Area(List<ShopSection> sections) {
            this.sections = sections;
        }
    }

    private static final int CHAOS_WAIT_TICKS = 2 * 60 * 20;
    private static String chaosRound = "";
    private static long chaosReady;
    private static long locateReady;
    private static ScatterSearch scatterSearch;
    private static boolean chaosCountdown;
    private static final java.util.Set<java.util.UUID> helpCountdowns = new HashSet<>();

    static void resetCountdowns() {
        chaosCountdown = false;
        helpCountdowns.clear();
    }

    private QuestShop() {}

    static void reset() {
        stopSabotages();
        chaosRound = "";
        chaosReady = 0;
        locateReady = 0;
    }

    private static void stopSabotages() {
        var running = scatterSearch;
        scatterSearch = null;
        if (running != null) running.cancel();
        ShopRestrictions.reset();
        WitchAmbush.reset();
    }

    static void tickSabotages(int tick) {
        if (!QuestsMod.ROUNDS.playing()) {
            stopSabotages();
            return;
        }
        try {
            Duration left = QuestsMod.ROUNDS.timeRemaining();
            if (left != null && left.compareTo(SabotageRules.EFFECT_CUTOFF) <= 0) {
                stopSabotages();
                return;
            }
            ShopRestrictions.tick(Integer.toUnsignedLong(tick), left);
            WitchAmbush.discardExpired();
        } catch (ReflectiveOperationException | IllegalStateException | LinkageError unavailable) {
            stopSabotages();
        }
    }

    private static String sabotagePurchaseBlock() {
        try {
            Duration left = QuestsMod.ROUNDS.timeRemaining();
            return left != null && left.compareTo(SabotageRules.PURCHASE_CUTOFF) <= 0
                ? "Саботаж недоступен в последние 8 минут матча" : "";
        } catch (ReflectiveOperationException | IllegalStateException | LinkageError unavailable) {
            return "Таймер матча недоступен";
        }
    }

    static Area area(ServerPlayer player) {
        // The own engine's lobby counts as a lobby (checked first: a lobby player is never in the match shop).
        if (dev.minihub.quests.engine.Engine.inLobby(player)) return Area.LOBBY;
        if (QuestsMod.ROUNDS.playing() && QuestsMod.canOpenQuests(player)) return Area.MATCH;
        return Cosmetic.isLobby(player.level().dimension()) ? Area.LOBBY : Area.CLOSED;
    }

    static List<JournalState.Offer> offers(ServerPlayer player) {
        var account = QuestsMod.session(player).account;
        var offers = new ArrayList<JournalState.Offer>();
        switch (area(player)) {
            case LOBBY -> {
                for (var item : Cosmetic.values()) {
                    if (QuestAdmin.productEnabled(item.id)) offers.add(cosmeticOffer(account, item));
                }
                for (var def : EffectService.STORE.list()) if (def.sold()) offers.add(customOffer(account, def));
            }
            case MATCH -> {
                for (var section : Area.MATCH.sections) for (var item : ShopService.values()) {
                    if (item.section != section) continue;
                    if (!QuestAdmin.productEnabled(item.id)) continue;
                    offers.add(new JournalState.Offer(item.id, item.title, BuiltInRegistries.ITEM.getKey(item.icon).toString(),
                        QuestAdmin.price(item), false, false, item.section, QuestAdmin.shopDescription(item), blocked(player, item)));
                }
            }
            case CLOSED -> {}
        }
        return offers;
    }

    static List<JournalState.Offer> ownedEffects(QuestAccounts.Account account) {
        var owned = new ArrayList<JournalState.Offer>();
        for (var item : Cosmetic.values()) {
            if (account.owned().contains(item.id)) owned.add(cosmeticOffer(account, item));
        }
        for (var def : EffectService.STORE.list()) if (account.owned().contains(def.id())) owned.add(customOffer(account, def));
        return owned;
    }

    private static JournalState.Offer customOffer(QuestAccounts.Account account, dev.minihub.questwire.EffectDef def) {
        String icon = def.kind() == dev.minihub.questwire.EffectDef.Kind.TEXTURE
            ? "minihub_quests:effect/" + def.hash() + "/" + def.frames() + "/" + def.fps() : "minecraft:nether_star";
        return new JournalState.Offer(def.id(), def.name(), icon, def.price(), account.owned().contains(def.id()),
            def.id().equals(account.active()), ShopSection.EFFECTS,
            def.author().isEmpty() ? "Эффект-аура вокруг тебя" : "Эффект-аура. Автор: " + def.author(), "");
    }

    private static JournalState.Offer cosmeticOffer(QuestAccounts.Account account, Cosmetic item) {
        return new JournalState.Offer(item.id, item.name, BuiltInRegistries.ITEM.getKey(item.icon).toString(),
            QuestAdmin.price(item), account.owned().contains(item.id), item.id.equals(account.active()), ShopSection.EFFECTS,
            item.description, limitBlock(account, item.id));
    }

    static String limitBlock(ServerPlayer player, String id) {
        return limitBlock(QuestsMod.session(player).account, id);
    }

    private static String limitBlock(QuestAccounts.Account account, String id) {
        int limit = QuestAdmin.purchaseLimit(id);
        var round = QuestsMod.ROUNDS.current().id();
        if (account != null && limit > 0 && account.purchaseCount(round, id) >= limit) {
            return "Личный лимит за раунд исчерпан (" + limit + ")";
        }
        int global = QuestAdmin.roundPurchaseLimit(id);
        if (global == 0) return "";
        long count = QuestsMod.roundPurchaseCount(round, id);
        if (count < 0) return "Общий счётчик покупок недоступен";
        return count >= global ? "Общий лимит за раунд исчерпан (" + global + ")" : "";
    }

    static String cosmetic(ServerPlayer player, Cosmetic item, JournalAction.Kind action) {
        var account = QuestsMod.session(player).account;
        if (account == null) return "Кошелёк недоступен";
        boolean owned = account.owned().contains(item.id);
        boolean active = item.id.equals(account.active());
        return switch (action) {
            case BUY -> {
                if (area(player) != Area.LOBBY) yield "Эффекты можно покупать в лобби";
                if (!QuestAdmin.productEnabled(item.id)) yield "Товар отключён оператором";
                if (owned) yield "Этот эффект уже куплен";
                String limit = limitBlock(player, item.id);
                if (!limit.isEmpty()) yield limit;
                if (account.coins() < QuestAdmin.price(item)) yield "Не хватает монет";
                if (!QuestsMod.update(player, account.select(item))) yield "Покупка не сохранилась";
                announcePurchase(player, item.name);
                yield "Куплено и включено";
            }
            case EQUIP -> owned && !active
                ? (QuestsMod.update(player, account.select(item)) ? "Эффект включён" : "Эффект не сохранился")
                : owned ? "" : "Сначала купи этот эффект";
            case UNEQUIP -> active
                ? (QuestsMod.update(player, account.select(item)) ? "Эффект снят" : "Эффект не сохранился") : "";
            case CLOSE -> "";
        };
    }

    static String blocked(ServerPlayer player, ShopService service) {
        if (area(player) != Area.MATCH || !playing(player)) return "Доступно во время матча Бинго";
        if (!QuestAdmin.serviceEnabled(service)) return "Раздел «" + service.section.title + "» отключён";
        if (!QuestAdmin.productEnabled(service.id)) return "Товар отключён оператором";
        String limit = limitBlock(player, service.id);
        if (!limit.isEmpty()) return limit;
        if (service.section == ShopSection.SCAN) return "";
        if ((service == ShopService.TEAMMATE || service == ShopService.DEATH_POINT) && helpCountdowns.contains(player.getUUID())) {
            return "Телепортация уже запланирована";
        }
        if (service.section == ShopSection.HELP) return switch (service) {
            case TEAMMATE -> teammates(player).isEmpty() ? "Нет тиммейтов в игре" : "";
            case DEATH_POINT -> deathPoint(player) == null ? "В этом матче ещё не было точки смерти" : "";
            case REROLL -> rerollBlock(player);
            case TRADER, DUNGEON_CHEST -> "";
            default -> "Неизвестная услуга";
        };
        String timeBlock = sabotagePurchaseBlock();
        if (!timeBlock.isEmpty()) return timeBlock;
        if (scatterSearch != null) return "Ищем безопасные точки";
        if (chaosCountdown) return "Телепортация уже запланирована";
        if (service.restriction() && ShopRestrictions.active(player, service)) return "Эта порча уже действует";
        if (service == ShopService.WITCHES && player.level().getDifficulty() == Difficulty.PEACEFUL) {
            return "На мирной сложности ведьмы исчезают";
        }
        if (chaosRound.equals(QuestsMod.ROUNDS.current().id()) && ticks(player) < chaosReady) {
            return "До следующего переполоха " + ((chaosReady - ticks(player) + 19) / 20) + " с";
        }
        return !service.restriction() && service != ShopService.WITCHES && participants(player).size() < 2
            ? "Нужно минимум два участника" : "";
    }

    static String buyService(ServerPlayer player, ShopService item, String targetId, List<JournalState.Target> targets) {
        var session = QuestsMod.session(player);
        if (session.account == null) return "Кошелёк недоступен";
        String unavailable = blocked(player, item);
        if (!unavailable.isEmpty()) return unavailable;
        if (session.account.coins() < QuestAdmin.price(item)) return "Не хватает монет";
        if (item.section == ShopSection.HELP) {
            if (item == ShopService.TEAMMATE) {
                var teammate = teammates(player).stream().filter(other -> other.getUUID().toString().equals(targetId)).findFirst();
                return teammate.map(other -> scheduleTeleport(player, item, List.of(player), () -> helpTeleport(player, item,
                    teammates(player).contains(other) ? new QuestWorld.Site(other.level(), other.blockPosition()) : null)))
                    .orElse("Выбери тиммейта в игре");
            }
            if (!targetId.isEmpty()) return "Некорректная покупка";
            return switch (item) {
                case REROLL -> reroll(player, QuestAdmin.price(item));
                case TRADER -> ShopDeliveries.trader(player);
                case DUNGEON_CHEST -> ShopDeliveries.chest(player);
                case DEATH_POINT -> scheduleTeleport(player, item, List.of(player),
                    () -> helpTeleport(player, item, deathPoint(player)));
                default -> "Неизвестная услуга";
            };
        }
        if (item.section == ShopSection.CHAOS) {
            if (!targetId.isEmpty()) return "Некорректная покупка";
            if (item.restriction()) return applyRestriction(player, item);
            if (item == ShopService.WITCHES) return spawnWitches(player);
            return teleportMatch(player, item);
        }
        var target = targets.stream().filter(entry -> entry.offer().equals(item.id) && entry.id().equals(targetId))
            .findFirst().orElse(null);
        if (target == null) return "Выбери доступную цель для поиска";
        long now = ticks(player);
        if (now < locateReady || now < session.scanReady) return "Повтори поиск через несколько секунд";
        locateReady = now + 20;
        session.scanReady = now + 60;
        return locate(player, item, target);
    }

    static List<JournalState.Target> helpTargets(ServerPlayer player) {
        if (!QuestAdmin.productEnabled(ShopService.TEAMMATE.id)) return List.of();
        return teammates(player).stream().map(other -> new JournalState.Target(ShopService.TEAMMATE.id,
            other.getUUID().toString(), other.getGameProfile().name())).limit(JournalState.TARGET_LIMIT).toList();
    }

    private static List<ServerPlayer> teammates(ServerPlayer buyer) {
        var team = QuestsMod.ROUNDS.team(buyer.getUUID());
        if (team == null) return List.of();
        return participants(buyer).stream().filter(other -> other != buyer && team.members().contains(other.getUUID())).toList();
    }

    private static QuestWorld.Site deathPoint(ServerPlayer player) {
        var account = QuestsMod.session(player).account;
        var death = account == null ? null : account.deathPoint();
        if (death == null || !QuestsMod.ROUNDS.current().id().equals(death.round())) return null;
        for (var level : player.level().getServer().getAllLevels()) {
            if (level.dimension().identifier().toString().equals(death.dimension())) {
                return new QuestWorld.Site(level, BlockPos.of(death.pos()));
            }
        }
        return null;
    }

    private static String helpTeleport(ServerPlayer player, ShopService item, QuestWorld.Site site) {
        if (site == null) return "Точка телепорта недоступна";
        var level = site.level();
        BlockPos origin = site.pos();
        if (!QuestsMod.isBingoGameWorld(level.dimension()) || level.getServer().getLevel(level.dimension()) != level) {
            return "Мир точки телепорта недоступен";
        }
        // Load the small landing area at the recorded position even if no player is nearby.
        for (int x = (origin.getX() - 3) >> 4; x <= (origin.getX() + 3) >> 4; x++) {
            for (int z = (origin.getZ() - 3) >> 4; z <= (origin.getZ() + 3) >> 4; z++) level.getChunk(x, z);
        }
        Destination landing = null;
        for (BlockPos pos : BlockPos.withinManhattan(origin, 5)) {
            if (Math.abs(pos.getX() - origin.getX()) > 3 || Math.abs(pos.getZ() - origin.getZ()) > 3
                    || !safe(level, pos)) continue;
            landing = new Destination(level, Vec3.atBottomCenterOf(pos));
            break;
        }
        if (landing == null) return "Рядом нет безопасной точки. Монеты сохранены.";
        var before = QuestsMod.session(player).account;
        if (!QuestsMod.update(player, before.spend(QuestAdmin.price(item), item.id))) return "Покупка не сохранилась";
        MatchRecorder.spent(player, QuestAdmin.price(item), item.id);
        if (landing.teleport(player)) {
            MatchRecorder.teleported(player, item.title);
            announcePurchase(player, item.title);
            return "Телепорт выполнен";
        }
        return QuestsMod.update(player, before) ? "Телепорт не удался. Монеты возвращены."
            : "Телепорт не удался. Не удалось вернуть монеты.";
    }

    private static String scheduleTeleport(ServerPlayer buyer, ShopService item, List<ServerPlayer> affected,
            java.util.function.Supplier<String> execute) {
        int delay = QuestAdmin.teleportSeconds();
        if (delay == 0 || affected.isEmpty()) return execute.get();
        var round = QuestsMod.ROUNDS.current().id();
        var server = buyer.level().getServer();
        int price = QuestAdmin.price(item);
        boolean chaos = item.section == ShopSection.CHAOS;
        if (chaos) chaosCountdown = true;
        else helpCountdowns.add(buyer.getUUID());
        Runnable release = () -> {
            if (chaos) chaosCountdown = false;
            else helpCountdowns.remove(buyer.getUUID());
        };
        TeleportCountdown.start(affected, item.title, delay,
            () -> round.equals(QuestsMod.ROUNDS.current().id()) && affected.stream().allMatch(player ->
                playing(player) && server.getPlayerList().getPlayer(player.getUUID()) == player), () -> {
                release.run();
                String result = blocked(buyer, item);
                var account = QuestsMod.session(buyer).account;
                if (result.isEmpty() && price != QuestAdmin.price(item)) result = "Цена изменилась. Монеты сохранены.";
                if (result.isEmpty() && (account == null || account.coins() < price)) result = "Не хватает монет";
                if (result.isEmpty() && chaos && item != ShopService.SWAP
                        && !new HashSet<>(participants(buyer)).equals(new HashSet<>(affected))) {
                    result = "Состав матча изменился. Монеты сохранены.";
                }
                if (result.isEmpty()) result = execute.get();
                buyer.sendSystemMessage(Component.literal(result));
            }, () -> {
                release.run();
                if (server.getPlayerList().getPlayer(buyer.getUUID()) == buyer) {
                    buyer.sendSystemMessage(Component.literal("Телепортация отменена. Монеты сохранены."));
                }
            });
        return "Телепортация через " + delay + " с";
    }

    private static String rerollBlock(ServerPlayer player) {
        if (!QuestsMod.ROUNDS.scope(player).startsWith("player:")) return "Доступно для личной карточки";
        var round = QuestsMod.ROUNDS.current();
        var card = QuestsMod.entries(player);
        var done = QuestsMod.session(player).account.completedIn(round.id());
        if (card.stream().allMatch(quest -> done.contains(quest.id))) return "Все квесты уже выполнены";
        long unfinished = card.stream().filter(quest -> !done.contains(quest.id)).count();
        long available = round.pool().stream().filter(id -> Quest.byId(id) != null && !done.contains(id)
            && !card.contains(Quest.byId(id))).count();
        if (available < unfinished) return "В наборе мало новых квестов для замены";
        return "";
    }

    private static String reroll(ServerPlayer player, int price) {
        var round = QuestsMod.ROUNDS.current();
        var session = QuestsMod.session(player);
        var done = session.account.completedIn(round.id());
        var old = QuestsMod.entries(player).stream().map(quest -> quest.id).toList();
        var excluded = new HashSet<>(old);
        var candidates = new ArrayList<>(round.pool().stream().filter(id -> !excluded.contains(id) && !done.contains(id) && Quest.byId(id) != null).toList());
        Collections.shuffle(candidates);
        var entries = new ArrayList<>(old);
        for (int slot = 0; slot < entries.size() && !candidates.isEmpty(); slot++) {
            if (!done.contains(old.get(slot))) entries.set(slot, candidates.removeLast());
        }
        if (!QuestsMod.update(player, session.account.reroll(price, round.id(), entries))) return "Реролл не сохранился";
        session.handRound = "";
        session.tracker.clearRound();
        session.activity = new QuestActivity();
        session.pufferPoison = null;
        announcePurchase(player, ShopService.REROLL.title);
        return "Невыполненные квесты обновлены";
    }

    private static String locate(ServerPlayer player, ShopService item, JournalState.Target target) {
        var level = player.level();
        BlockPos found = SurveyTargets.locate(level, player.blockPosition(), target);
        if (found == null || !level.getWorldBorder().isWithinBounds(found)) {
            return "Рядом ничего не найдено. Монеты сохранены.";
        }
        if (!QuestsMod.update(player, QuestsMod.session(player).account.spend(QuestAdmin.price(item), item.id))) return "Покупка не сохранилась";
        MatchRecorder.spent(player, QuestAdmin.price(item), item.id);
        String coords = coordinates(item, found);
        MatchRecorder.scan(player, item.id, target.title(), QuestAdmin.price(item));
        ScanMarkers.add(player, target, found, item == ShopService.BIOME);
        if (item == ShopService.BIOME) {
            var viewers = level.getServer().getPlayerList().getPlayers().stream()
                .filter(QuestsMod::canOpenQuests).toList();
            announce(viewers, biomePurchaseMessage(player, target.title()));
        } else announcePurchase(player, item.title);
        player.sendSystemMessage(coordinateMessage(target, coords));
        return "Координаты " + coords + " · метка у команды";
    }

    private static String coordinates(ShopService item, BlockPos found) {
        return found.getX() + " " + (item == ShopService.BIOME ? found.getY() : "~") + " " + found.getZ();
    }

    private static Component coordinateMessage(JournalState.Target target, String coords) {
        return Component.literal(target.title() + " ").withStyle(ChatFormatting.AQUA)
            .append(copyableCoordinates(coords, ChatFormatting.AQUA));
    }

    private static Component copyableCoordinates(String coords, ChatFormatting color) {
        return Component.literal("[" + coords + "]").withStyle(color).withStyle(style -> style.withUnderlined(true)
            .withClickEvent(new ClickEvent.CopyToClipboard(coords)));
    }

    private static Component biomePurchaseMessage(ServerPlayer buyer, String biome) {
        return purchaseMessage(buyer, ShopService.BIOME.title).append(" · ")
            .append(Component.literal(biome).withStyle(ChatFormatting.RED));
    }

    static void randomSurvey(ShopService item, List<ServerPlayer> players) {
        var groups = players.stream().collect(java.util.stream.Collectors.groupingBy(ServerPlayer::level));
        for (var group : groups.entrySet()) {
            var level = group.getKey();
            var recipients = group.getValue();
            var anchor = recipients.getFirst();
            var candidates = SurveyTargets.list(level).stream().filter(target -> target.offer().equals(item.id)).toList();
            Component message = Component.literal(item.title + ": в этом измерении ничего не найдено.");
            if (!candidates.isEmpty()) {
                var target = candidates.get(anchor.getRandom().nextInt(candidates.size()));
                var found = SurveyTargets.locate(level, anchor.blockPosition(), target);
                if (found != null && level.getWorldBorder().isWithinBounds(found)) {
                    message = coordinateMessage(target, coordinates(item, found));
                }
            }
            for (var recipient : recipients) recipient.sendSystemMessage(message);
        }
    }

    private static String teleportMatch(ServerPlayer buyer, ShopService item) {
        var players = participants(buyer);
        if (item == ShopService.SCATTER || item == ShopService.SCATTER_SHORT || item == ShopService.GATHER) {
            var round = QuestsMod.ROUNDS.current().id();
            int price = QuestAdmin.price(item);
            var range = QuestAdmin.shopSettings(item);
            java.util.function.BiConsumer<ScatterSearch, List<Move>> completion =
                (request, moves) -> completeScatter(request, buyer, players, item, round, price, moves);
            scatterSearch = QuestAdmin.hasCustomDistance(item)
                ? new ScatterSearch(buyer, players, item, range.minDistance(), range.maxDistance(), true, true, completion)
                : new ScatterSearch(buyer, players, item, completion);
            scatterSearch.start();
            return item == ShopService.GATHER ? "Ищем безопасную общую точку" : "Ищем безопасные места для участников";
        }
        var positions = item == ShopService.SWAP_ALL ? swapAll(players) : swap(buyer, players);
        if (positions.isEmpty()) return movePlayers(buyer, item, players, positions);
        var affected = positions.stream().map(Move::player).toList();
        return scheduleTeleport(buyer, item, affected, () ->
            movePlayers(buyer, item, players, item == ShopService.SWAP_ALL ? swapAll(affected) : swap(buyer, affected)));
    }

    private static void completeScatter(ScatterSearch request, ServerPlayer buyer, List<ServerPlayer> players,
            ShopService item, String round, int price, List<Move> moves) {
        if (request != scatterSearch) return;
        scatterSearch = null;
        var server = buyer.level().getServer();
        if (server.getPlayerList().getPlayer(buyer.getUUID()) != buyer || !round.equals(QuestsMod.ROUNDS.current().id())) return;
        String result = blocked(buyer, item);
        if (result.isEmpty() && price != QuestAdmin.price(item)) {
            result = "Цена изменилась. Монеты сохранены.";
        }
        var current = participants(buyer);
        if (result.isEmpty() && (current.size() != players.size() || !current.containsAll(players))) {
            result = "Состав матча изменился. Монеты сохранены.";
        }
        if (result.isEmpty()) result = scheduleTeleport(buyer, item, moves.stream().map(Move::player).toList(),
            () -> movePlayers(buyer, item, players, request.stillSafe(moves) ? moves : List.of()));
        buyer.sendSystemMessage(Component.literal(result));
    }

    private static String applyRestriction(ServerPlayer buyer, ShopService item) {
        var wallet = QuestsMod.session(buyer).account;
        if (!QuestsMod.update(buyer, wallet.spend(QuestAdmin.price(item), item.id))) return "Покупка не сохранилась";
        MatchRecorder.spent(buyer, QuestAdmin.price(item), item.id);
        int seconds = ShopRestrictions.start(buyer, item);
        MatchRecorder.sabotage(buyer, null, item.id, item.title, QuestAdmin.price(item));
        String time = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        recordChaos(buyer);
        announce(participants(buyer), purchaseMessage(buyer, item.title).append(" на " + time + "."));
        return item.title + " · " + time;
    }

    private static String spawnWitches(ServerPlayer buyer) {
        var players = participants(buyer);
        int count = QuestAdmin.shopSettings(ShopService.WITCHES).witches();
        var witches = WitchAmbush.prepareAll(players, count);
        if (witches.isEmpty()) return "Не для всех ведьм нашлось безопасное место. Монеты сохранены.";
        int price = QuestAdmin.price(ShopService.WITCHES);
        var wallet = QuestsMod.session(buyer).account;
        if (!QuestsMod.update(buyer, wallet.spend(price, ShopService.WITCHES.id))) return "Покупка не сохранилась";
        MatchRecorder.spent(buyer, price, ShopService.WITCHES.id);
        var spawned = new ArrayList<Witch>();
        try {
            for (var witch : witches) {
                if (!WitchAmbush.spawn(witch)) return abortAmbush(buyer, wallet, spawned);
                spawned.add(witch);
            }
        } catch (RuntimeException failure) {
            QuestsMod.LOG.error("Could not spawn shop witches", failure);
            return abortAmbush(buyer, wallet, spawned);
        }
        recordChaos(buyer);
        MatchRecorder.sabotage(buyer, null, ShopService.WITCHES.id, ShopService.WITCHES.title, price);
        announce(players, purchaseMessage(buyer, ShopService.WITCHES.title).append(" · по " + count + " на игрока."));
        return "Ведьма за спиной · появилось ведьм: " + spawned.size();
    }

    private static String abortAmbush(ServerPlayer buyer, QuestAccounts.Account wallet, List<Witch> spawned) {
        spawned.forEach(WitchAmbush::discard);
        return QuestsMod.update(buyer, wallet) ? "Ведьмы не появились. Монеты возвращены."
            : "Не удалось сохранить возврат монет.";
    }

    private static String movePlayers(ServerPlayer buyer, ShopService item, List<ServerPlayer> players, List<Move> moves) {
        if (moves.isEmpty()) {
            return item == ShopService.SWAP || item == ShopService.SWAP_ALL ? "Нет подходящих позиций для обмена. Монеты сохранены."
                : "Безопасные места не найдены. Монеты сохранены.";
        }
        var wallet = QuestsMod.session(buyer).account;
        int price = QuestAdmin.price(item);
        if (wallet == null || wallet.coins() < price) return "Не хватает монет";
        if (!QuestsMod.update(buyer, wallet.spend(price, item.id))) return "Покупка не сохранилась";
        MatchRecorder.spent(buyer, price, item.id);
        if (!applyMoves(moves, true)) {
            return QuestsMod.update(buyer, wallet) ? "Телепортация не завершилась. Монеты возвращены."
                : "Телепортация не завершилась. Возврат монет не сохранился.";
        }
        recordChaos(buyer);
        MatchRecorder.sabotage(buyer, item == ShopService.SWAP ? moves.getLast().player() : null, item.id, item.title, price);
        for (var move : moves) MatchRecorder.teleported(move.player(), item.title);
        var announcement = purchaseMessage(buyer, item.title);
        String result = item.title + " · перемещено " + moves.size();
        if (item == ShopService.SWAP) {
            var partner = moves.getLast().player();
            announcement.append(" · обмен с ").append(playerName(partner));
            result = item.title + " · обмен с " + partner.getGameProfile().name();
        }
        announce(players, announcement);
        return result;
    }

    private static void recordChaos(ServerPlayer buyer) {
        chaosRound = QuestsMod.ROUNDS.current().id();
        chaosReady = ticks(buyer) + CHAOS_WAIT_TICKS;
    }

    static void announcePurchase(ServerPlayer buyer, String title) {
        var recipients = area(buyer) == Area.LOBBY ? buyer.level().players() : participants(buyer);
        announce(recipients.isEmpty() ? List.of(buyer) : recipients, purchaseMessage(buyer, title));
    }

    static net.minecraft.network.chat.MutableComponent playerName(ServerPlayer player) {
        var name = Component.literal(player.getGameProfile().name());
        var team = QuestsMod.ROUNDS.team(player.getUUID());
        if (team != null && team.color() != null) return name.withStyle(style -> style.withColor(team.color()));
        var scoreboardTeam = player.getTeam();
        if (scoreboardTeam != null) scoreboardTeam.getColor().ifPresent(color -> name.withStyle(style -> style.withColor(color.textColor())));
        return name;
    }

    static net.minecraft.network.chat.MutableComponent purchaseMessage(ServerPlayer buyer, String title) {
        return Component.empty().append(playerName(buyer)).append(" купил «")
            .append(Component.literal(title).withStyle(ChatFormatting.RED)).append("»");
    }

    static void announce(List<ServerPlayer> players, Component message) {
        players.forEach(player -> player.sendSystemMessage(message));
    }

    static List<Move> swap(ServerPlayer buyer, List<ServerPlayer> players) {
        var buyerPosition = currentPosition(buyer);
        var options = new ArrayList<>(players);
        options.remove(buyer);
        Collections.shuffle(options);
        for (var partner : options) {
            var partnerPosition = currentPosition(partner);
            if (!buyerPosition.equals(partnerPosition)
                    && buyerPosition.canArrive(partner) && partnerPosition.canArrive(buyer)) {
                return List.of(new Move(buyer, partnerPosition), new Move(partner, buyerPosition));
            }
        }
        return List.of();
    }

    static boolean applyMoves(List<Move> moves) {
        return applyMoves(moves, false);
    }

    private static boolean applyMoves(List<Move> moves, boolean showDeparture) {
        if (moves.isEmpty()) return false;
        var originals = moves.stream().map(move -> new Move(move.player(), currentPosition(move.player()))).toList();
        for (int i = 0; i < moves.size(); i++) {
            var move = moves.get(i);
            if (move.destination().teleport(move.player())) continue;
            for (var original : originals.subList(0, i + 1)) {
                if (!original.destination().equals(currentPosition(original.player()))) {
                    original.destination().teleport(original.player());
                }
            }
            return false;
        }
        if (showDeparture) {
            for (var original : originals) {
                original.player().sendSystemMessage(departureMessage(original.destination()));
            }
        }
        return true;
    }

    private static Component departureMessage(Destination origin) {
        var pos = BlockPos.containing(origin.pos());
        var dimension = origin.level().dimension().identifier().toString();
        String world = switch (dimension) {
            case "minecraft:overworld" -> "Верхний мир";
            case "minecraft:the_nether" -> "Нижний мир";
            case "minecraft:the_end" -> "Край";
            default -> dimension;
        };
        return Component.literal("Точка, откуда тебя телепортировали · " + world + " ")
            .append(copyableCoordinates(pos.getX() + " " + pos.getY() + " " + pos.getZ(), ChatFormatting.GREEN));
    }

    static List<Move> swapAll(List<ServerPlayer> players) {
        if (players.size() < 2) return List.of();
        var order = new ArrayList<>(players);
        for (int attempt = 0; attempt < 32; attempt++) {
            Collections.shuffle(order);
            var moves = new ArrayList<Move>(order.size());
            for (int i = 0; i < order.size(); i++) {
                var player = order.get(i);
                var destination = currentPosition(order.get((i + 1) % order.size()));
                if (destination.equals(currentPosition(player)) || !destination.canArrive(player)) break;
                moves.add(new Move(player, destination));
            }
            if (moves.size() == order.size()) {
                return List.copyOf(moves);
            }
        }
        return List.of();
    }

    static boolean safe(ServerLevel level, BlockPos pos) {
        return safeFooting(level, pos) && clear(level, pos) && clear(level, pos.above());
    }

    static boolean safeFooting(ServerLevel level, BlockPos pos) {
        if (level.getWorldBorder().getDistanceToBorder(pos.getX() + .5, pos.getZ() + .5) < .4
                || level.isOutsideBuildHeight(pos.above())
                || level.isOutsideBuildHeight(pos.below())
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return false;
        var floor = level.getBlockState(pos.below());
        return floor.getFluidState().isEmpty() && floor.isFaceSturdy(level, pos.below(), Direction.UP)
            && !dangerous(floor) && floor.getCollisionShape(level, pos.below()).max(Direction.Axis.Y) <= 1;
    }

    private static boolean clear(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && !dangerous(state) && state.getCollisionShape(level, pos).isEmpty();
    }

    private static boolean dangerous(BlockState state) {
        return state.is(Blocks.POWDER_SNOW) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)
            || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.POINTED_DRIPSTONE)
            || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.NETHER_PORTAL)
            || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY) || state.is(Blocks.SWEET_BERRY_BUSH)
            || state.is(Blocks.COBWEB) || state.is(Blocks.WITHER_ROSE);
    }

    static List<ServerPlayer> participants(ServerPlayer buyer) {
        return buyer.level().getServer().getPlayerList().getPlayers().stream().filter(QuestShop::playing).toList();
    }

    private static boolean playing(ServerPlayer player) {
        return player.isAlive() && QuestsMod.canProgress(player);
    }

    private static long ticks(ServerPlayer player) {
        return player.level().getServer().getTickCount();
    }

    private static Destination currentPosition(ServerPlayer player) {
        return new Destination(player.level(), player.position());
    }

    record Move(ServerPlayer player, Destination destination) {}

    record Destination(ServerLevel level, Vec3 pos, boolean underground) {
        Destination(ServerLevel level, Vec3 pos) { this(level, pos, false); }

        boolean canArrive(ServerPlayer player) {
            var dimensions = player.getDimensions(Pose.STANDING);
            return level.getWorldBorder().getDistanceToBorder(pos.x(), pos.z()) >= dimensions.width() / 2
                && (!underground || TeleportLanding.caveSafe(level, BlockPos.containing(pos)))
                && !level.getBlockCollisions(player, dimensions.makeBoundingBox(pos)).iterator().hasNext();
        }

        boolean teleport(ServerPlayer player) {
            try {
                if (player.isSleeping()) player.stopSleepInBed(true, false);
                boolean moved = player.teleportTo(level, pos.x(), pos.y(), pos.z(), Set.of(), player.getYRot(), player.getXRot(), true);
                if (moved) {
                    player.resetFallDistance();
                    player.setDeltaMovement(Vec3.ZERO);
                }
                return moved;
            } catch (RuntimeException failure) {
                QuestsMod.LOG.error("Quest shop could not teleport {}", player.getGameProfile().name(), failure);
                return false;
            }
        }
    }
}
