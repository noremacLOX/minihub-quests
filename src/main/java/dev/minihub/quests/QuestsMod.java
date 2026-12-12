package dev.minihub.quests;

import dev.minihub.questwire.MatchEventStatus;
import dev.minihub.questwire.TeammatePositions;
import dev.minihub.questwire.SabotageStatus;
import dev.minihub.questwire.QuestRewardSound;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class QuestsMod implements DedicatedServerModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests");
    static final QuestRounds ROUNDS = new QuestRounds();
    private static final QuestAccounts ACCOUNTS = new QuestAccounts();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    @Override
    public void onInitializeServer() {
        QuestJournal.register();
        QuestEvents.register();
        QuestAdmin.register();
        MatchEventStatus.register();
        TeammatePositions.register();
        ScanMarkers.register();
        SabotageStatus.register();
        WitchAmbush.register();
        ItogiArchive.register();
        Titles.register();
        BingoCellTracker.register();
        dev.minihub.quests.engine.Engine.register();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            ACCOUNTS.resetPurchaseTotals();
            ServerCatalog.load();
            QuestAdmin.load();
            ShopTeleportRanges.load();
            BingoMatchEvents.load();
            dev.minihub.quests.engine.Engine.load(server);
            ROUNDS.load();
            ROUNDS.server(server);
            ROUNDS.startListening();
            Titles.reset();
            ItogiArchive.load(server);
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> Cosmetic.loadRooms());
        // All chat commands (/bn, /bingo, the old /minihubquests) live in BingoCommands.
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> BingoCommands.register(dispatcher));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            settlePrizes(handler.player);
            Titles.join(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            QuestAdmin.disconnect(handler.player);
            BingoMatchEvents.disconnect(handler.player);
            ItogiArchive.disconnect(handler.player);
            Titles.disconnect(handler.player);
            MatchRecorder.left(handler.player);
            Session session = SESSIONS.get(handler.player.getUUID());
            if (session != null) {
                session.journal = null;
                session.eventStatus = MatchEventStatus.Combo.HIDDEN;
                session.teammatePositions = TeammatePositions.EMPTY;
                session.sabotageStatus = SabotageStatus.HIDDEN;
                session.tracker.clearTrip();
                session.activity.clearMovement();
                session.activity.clearMilkSprint();
                session.pufferPoison = null;
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            TeleportCountdown.clear();
            QuestShop.resetCountdowns();
            BingoMatchEvents.reset();
            QuestShop.reset();
            ItogiArchive.shutdown();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ROUNDS.close();
            SESSIONS.clear();
            QuestWorld.clear();
        });
        ServerTickEvents.START_SERVER_TICK.register(server -> QuestShop.tickSabotages(server.getTickCount()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            dev.minihub.quests.engine.Engine.tick(server);
            boolean newRound = ROUNDS.sync(server.getTickCount());
            MatchRecorder.tick(server);
            ItogiArchive.tick(server);
            Titles.tick(server);
            QuestAdmin.sync(server);
            ROUNDS.publishReport(server);
            BingoMatchEvents.tick(server, newRound, Integer.toUnsignedLong(server.getTickCount()));
            TeleportCountdown.tick(Integer.toUnsignedLong(server.getTickCount()));
            if (newRound) {
                QuestWorld.clear();
                QuestShop.reset();
                SESSIONS.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
                for (Session session : SESSIONS.values()) {
                    session.tracker.clearRound();
                    session.activity = new QuestActivity();
                    session.pufferPoison = null;
                    session.retryAwardAt = Long.MIN_VALUE;
                }
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                ROUNDS.observeParticipant(player);
                Session session = session(player);
                BingoMatchEvents.push(player, session);
                if (newRound || server.getTickCount() % 5 == 0) TeammateMarkers.push(server, player, session);
                ShopRestrictions.push(player, session);
                boolean canRead = canOpenQuests(player);
                boolean canShop = QuestShop.area(player) != QuestShop.Area.CLOSED;
                if (canRead != session.journalAvailable || canShop != session.shopAvailable) {
                    session.journalAvailable = canRead;
                    session.shopAvailable = canShop;
                    server.getCommands().sendCommands(player);
                }
                if (player.containerMenu instanceof QuestMenu menu) {
                    if (menu.shop() ? !canShop : !canRead) player.closeContainer();
                }
                if (session.account == null) continue;
                if (server.getTickCount() % 20 == 0 && !ROUNDS.current().pending().isEmpty()) settlePrizes(player);
                session.tracker.tick(player);
                session.activity.tick(player, server.getTickCount());
                if (server.getTickCount() % 5 == 0) {
                    if (player.containerMenu instanceof QuestMenu menu) menu.refresh(player);
                    ServerCatalog.inventory(player);
                    QuestJournal.refresh(player);
                }
                if (player.isAlive() && !player.isSpectator() && Cosmetic.visibleFor(player)) {
                    Cosmetic effect = Cosmetic.byId(session.account.active());
                    if (effect != null) {
                        var style = session.account.cosmeticStyle(effect.id);
                        if (server.getTickCount() % style.interval() == 0) effect.show(player, style);
                    }
                }
            }
        });
    }

    static boolean canProgress(ServerPlayer player) {
        // With the own engine only the match roster plays: the overworld may hold other people.
        if (dev.minihub.quests.engine.Engine.active() && !dev.minihub.quests.engine.Engine.onRoster(player.getUUID())) return false;
        return player.gameMode() == GameType.SURVIVAL && ROUNDS.playing() && canOpenQuests(player);
    }

    public static void recordBingoStat(ServerPlayer player, net.minecraft.stats.Stat<?> stat, int amount) {
        ROUNDS.recordStat(player, stat, amount);
    }

    public static void replaceEventEffect(ServerPlayer player, MobEffectInstance incoming) {
        BingoMatchEvents.replaceWithPotion(player, incoming);
    }

    static boolean canOpenQuests(ServerPlayer player) {
        return isBingoGameWorld(player.level().dimension());
    }

    static boolean isBingoGameWorld(ResourceKey<Level> dimension) {
        return ROUNDS.gameWorldsOpen()
            && (dimension.equals(Level.OVERWORLD) || dimension.equals(Level.NETHER) || dimension.equals(Level.END));
    }

    static Session session(ServerPlayer player) {
        return SESSIONS.computeIfAbsent(player.getUUID(), ignored -> new Session(ACCOUNTS.load(player)));
    }

    static boolean pending(ServerPlayer player, Quest quest) {
        Session session = session(player);
        QuestAccounts.Account account = session.account;
        var round = ROUNDS.current();
        if (account == null || !selected(quest)) return false;
        entries(player);
        return session.hand.contains(quest) && ROUNDS.otherWinner(player, quest) == null
            && !account.completedIn(round.id()).contains(quest.id);
    }

    static boolean selected(Quest quest) {
        return ROUNDS.includes(quest);
    }

    static List<Quest> entries(ServerPlayer player) {
        Session session = session(player);
        var round = ROUNDS.current();
        String scope = ROUNDS.scope(player);
        if (!round.id().equals(session.handRound) || !scope.equals(session.handScope)) {
            session.handRound = round.id();
            session.handScope = scope;
            var reroll = session.account == null ? null : session.account.reroll();
            session.entries = scope.startsWith("player:") && reroll != null && round.id().equals(reroll.round())
                ? QuestRounds.resolveCard(reroll.quests(), round.entries(scope).stream().map(quest -> quest.id).toList())
                : round.entries(scope);
            session.hand = Set.copyOf(session.entries);
        }
        return session.entries;
    }

    static boolean extraActive(ServerPlayer player, Quest quest) {
        return selected(quest) && canProgress(player) && pending(player, quest);
    }

    static int progress(Session session, Quest quest) {
        return Math.max(session.tracker.progress(quest), session.activity.progress(quest));
    }

    static void forgetSite(QuestWorld.Site site) {
        for (Session session : SESSIONS.values()) {
            session.activity.cooked.remove(site);
            session.activity.records.remove(site);
        }
    }

    static void award(ServerPlayer player, Quest quest) {
        if (!canProgress(player) || !pending(player, quest)) return;
        Session session = session(player);
        if (player.level().getGameTime() < session.retryAwardAt) return;
        if (ROUNDS.race(ROUNDS.scope(player))) {
            if (ROUNDS.reserve(player, quest)) settlePrizes(player);
            else session.retryAwardAt = player.level().getGameTime() + 100;
            return;
        }
        QuestAccounts.Account before = session.account;
        QuestAccounts.Account after = before.award(quest, ROUNDS.current().id());
        if (!update(player, after)) {
            session.retryAwardAt = player.level().getGameTime() + 100;
            return;
        }
        notifyReward(player, quest.id, after.coins() - before.coins());
    }

    private static void settlePrizes(ServerPlayer player) {
        Session session = session(player);
        if (session.account == null) return;
        List<QuestRounds.Prize> prizes = ROUNDS.prizes(player.getUUID());
        if (prizes.isEmpty()) return;
        QuestAccounts.Account account = session.account;
        var rewards = new ArrayList<RewardNotice>();
        for (var prize : prizes) {
            QuestAccounts.Account paid = account.credit(prize, ROUNDS.current().id());
            if (paid != account) rewards.add(new RewardNotice(prize.quest(), paid.coins() - account.coins()));
            account = paid;
        }
        if (!rewards.isEmpty()) {
            if (!update(player, account)) {
                session.retryAwardAt = player.level().getGameTime() + 100;
                return;
            }
            for (var reward : rewards) notifyReward(player, reward.quest(), reward.coins());
        }
        ROUNDS.acknowledge(prizes);
    }

    private record RewardNotice(String quest, int coins) {}

    private static void notifyReward(ServerPlayer player, String id, int coins) {
        if (id.equals(QuestRounds.PARTICIPATION)) {
            MatchRecorder.coins(player, coins, "bingo", "За участие");
            return;
        }
        if (id.equals(QuestRounds.MOST_CELLS)) {
            MatchRecorder.coins(player, coins, "bingo", "Больше всего клеток");
            player.sendSystemMessage(Component.literal("Бинго • Больше всего клеток • +" + coins + " монет")
                .withStyle(ChatFormatting.GOLD));
            return;
        }
        if (id.startsWith("bingo-place-")) {
            MatchRecorder.coins(player, coins, "bingo", id.substring("bingo-place-".length()) + "-е место");
            player.sendSystemMessage(Component.literal("Бинго • " + id.substring("bingo-place-".length())
                + "-е место • +" + coins + " монет").withStyle(ChatFormatting.GOLD));
            return;
        }
        Quest quest = Quest.byId(id);
        String name = quest == null ? id : quest.name;
        MatchRecorder.quest(player, id, name, coins);
        player.sendSystemMessage(Component.literal("Квест выполнен: " + name).withStyle(ChatFormatting.GREEN)
            .append(Component.literal(coins > 0 ? "  +" + coins + " к балансу" : "  Кошелёк заполнен")
                .withStyle(ChatFormatting.GOLD)));
        QuestAdmin.announce(player, name);
        if (ServerPlayNetworking.canSend(player, QuestRewardSound.TYPE)) {
            ServerPlayNetworking.send(player, QuestRewardSound.INSTANCE);
        } else {
            player.connection.send(new ClientboundSoundPacket(Holder.direct(SoundEvents.EXPERIENCE_ORB_PICKUP),
                SoundSource.PLAYERS, player.getX(), player.getEyeY(), player.getZ(), 0.42f, 1.25f,
                player.getRandom().nextLong()));
        }
    }

    static boolean canConfigure(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player == null ? Commands.<CommandSourceStack>hasPermission(Commands.LEVEL_OWNERS).test(source)
            : source.getServer().getPlayerList().isOp(new NameAndId(player.getGameProfile()))
                && Commands.<CommandSourceStack>hasPermission(Commands.LEVEL_GAMEMASTERS).test(source);
    }

    static long roundPurchaseCount(String round, String product) {
        return ACCOUNTS.roundPurchaseCount(round, product);
    }

    static boolean update(ServerPlayer player, QuestAccounts.Account account) {
        var session = session(player);
        if (!ACCOUNTS.save(player, account)) {
            player.sendSystemMessage(Component.literal("Не удалось сохранить монеты. Попробуй снова позже.")
                .withStyle(ChatFormatting.RED));
            return false;
        }
        ACCOUNTS.updatePurchaseTotals(session.account, account);
        session.account = account;
        return true;
    }

    public static void hayLanding(ServerPlayer player, double distance) {
        if (distance >= 30.0 - 1e-5) award(player, Quest.HAY);
    }

    public static void slimeLanding(ServerPlayer player, double distance) {
        if (canProgress(player) && pending(player, Quest.SLIME)
                && !player.isSuppressingBounce() && distance >= 8.0 - 1e-5) {
            session(player).tracker.slimeLanding(player);
        }
    }

    public static void slept(ServerPlayer player, BlockPos bed) {
        if (canProgress(player) && pending(player, Quest.HORSE)) session(player).tracker.slept(player, bed);
        QuestEvents.riverBed(player, bed);
    }

    public static void tiedHorse(ServerPlayer player, Horse horse, LeashFenceKnotEntity knot) {
        if (canProgress(player) && pending(player, Quest.HORSE)) session(player).tracker.tiedHorse(player, horse, knot);
    }

    public static void clearTrip(ServerPlayer player) {
        MatchRecorder.teleported(player, null);
        Session session = SESSIONS.get(player.getUUID());
        if (session != null) {
            session.tracker.clearTrip();
            session.activity.clearMovement();
        }
    }

    public static void mounted(ServerPlayer player, Entity vehicle) {
        if (canProgress(player)) session(player).tracker.mount(player, vehicle);
    }

    static final class Session {
        MatchEventStatus.Combo eventStatus = MatchEventStatus.Combo.HIDDEN;
        TeammatePositions teammatePositions = TeammatePositions.EMPTY;
        SabotageStatus sabotageStatus = SabotageStatus.HIDDEN;
        QuestAccounts.Account account;
        final QuestTracker tracker = new QuestTracker();
        QuestActivity activity = new QuestActivity();
        MobEffectInstance pufferPoison;
        long retryAwardAt = Long.MIN_VALUE;
        long viewCounter;
        QuestJournal.View journal;
        boolean journalAvailable;
        boolean shopAvailable;
        long scanReady;
        String handRound = "";
        String handScope = "";
        List<Quest> entries = List.of();
        Set<Quest> hand = Set.of();

        Session(QuestAccounts.Account account) {
            this.account = account;
        }
    }
}
