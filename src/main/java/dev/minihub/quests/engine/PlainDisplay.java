package dev.minihub.quests.engine;

import dev.minihub.quests.EngineBridge;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

/**
 * Bingo display for players WITHOUT the client mod: the card chest menu (/bingo card), a blue boss bar (countdown and live match), a
 * score line in the action bar once a second and a clickable chat line when the match starts. Players with the mod get
 * none of it, their HUD draws everything from EngineWire.State. Only the engine's audience (roster plus lobby players)
 * gets the bar, the score line and the hint; the score line pauses while TeleportCountdown shows its own countdown.
 */
final class PlainDisplay implements EngineListener {
    private static final PlainDisplay INSTANCE = new PlainDisplay();
    private static final int SCORE_TEAMS = 4;
    private ServerBossEvent bar;
    private int countdownTotal = 5;
    private boolean linkPending;

    private PlainDisplay() {}

    static void register() {
        Engine.addListener(INSTANCE);
        ServerLifecycleEvents.SERVER_STOPPING.register(srv -> INSTANCE.dropBar());
    }

    @Override
    public void phaseChanged(MinecraftServer server, Engine.Phase from, Engine.Phase to) {
        if (to == Engine.Phase.COUNTDOWN) countdownTotal = Math.max(1, Engine.view().phaseSecondsLeft());
        if (to == Engine.Phase.LIVE) linkPending = true;
        if (to != Engine.Phase.COUNTDOWN && to != Engine.Phase.LIVE) dropBar();
    }

    @Override
    public void tick(MinecraftServer server, MatchView view) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.containerMenu instanceof CardMenu menu) {
                if (view.cells().isEmpty()) player.closeContainer();
                else if (menu.stale(view)) menu.refresh(player, view);
            }
        }
        if (linkPending) {
            linkPending = false;
            link(server);
        }
        if (server.getTickCount() % 20 != 0) return;
        bossBar(server, view);
        if (view.phase() == Engine.Phase.LIVE) actionBar(server, view);
    }

    private void link(MinecraftServer server) {
        String command = dev.minihub.quests.BingoCommands.root() + " card";
        var open = Component.literal("[Открыть карту]").withStyle(style -> style.withColor(ChatFormatting.AQUA).withBold(true)
            .withClickEvent(new ClickEvent.RunCommand(command))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal("Нажми, чтобы открыть карту бинго"))));
        var message = Component.literal("Карта бинго: ").withStyle(ChatFormatting.GRAY).append(open)
            .append(Component.literal(" или команда " + command).withStyle(ChatFormatting.GRAY));
        for (ServerPlayer player : Engine.audience()) {
            if (!Engine.hasClientMod(player)) player.sendSystemMessage(message);
        }
    }

    // ---------------------------------------------------------------- boss bar

    private void bossBar(MinecraftServer server, MatchView view) {
        boolean show = view.phase() == Engine.Phase.COUNTDOWN || view.phase() == Engine.Phase.LIVE;
        if (!show) {
            dropBar();
            return;
        }
        if (bar == null) bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.BLUE,
            BossEvent.BossBarOverlay.PROGRESS);
        bar.setName(barText(view));
        bar.setProgress(progress(view));
        var present = new HashSet<>(bar.getPlayers());
        // Stale player objects (after a respawn or a quit) go first: removing one after the new object was added would
        // send a remove packet down the same connection and hide the bar.
        for (ServerPlayer player : List.copyOf(present)) {
            if (server.getPlayerList().getPlayer(player.getUUID()) != player) {
                bar.removePlayer(player);
                present.remove(player);
            }
        }
        var audience = new HashSet<>(Engine.audience());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean wanted = audience.contains(player) && !Engine.hasClientMod(player);
            if (wanted && !present.contains(player)) bar.addPlayer(player);
            else if (!wanted && present.contains(player)) bar.removePlayer(player);
        }
    }

    private void dropBar() {
        if (bar != null) bar.removeAllPlayers();
    }

    private static Component barText(MatchView view) {
        String head = view.phase() == Engine.Phase.COUNTDOWN ? "Старт через " + view.phaseSecondsLeft() + " с"
            : view.remainingSec() >= 0 ? "Осталось " + clock(view.remainingSec()) : "Идёт матч " + clock(view.elapsedSec());
        return Component.literal("БИНГО").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(Component.literal(" · " + head + " · " + view.goal()).withStyle(ChatFormatting.WHITE));
    }

    private float progress(MatchView view) {
        float share = 1f;
        if (view.phase() == Engine.Phase.COUNTDOWN) share = view.phaseSecondsLeft() / (float) countdownTotal;
        else if (view.remainingSec() >= 0) share = view.remainingSec() / (float) Math.max(1, view.remainingSec() + view.elapsedSec());
        return Math.clamp(share, 0f, 1f);
    }

    // ---------------------------------------------------------------- action bar

    private static void actionBar(MinecraftServer server, MatchView view) {
        if (view.teams().isEmpty()) return;
        var ranked = new ArrayList<>(view.teams());
        ranked.sort(Engine.standings());
        for (ServerPlayer player : Engine.audience()) {
            if (Engine.hasClientMod(player) || EngineBridge.teleportCountdown(player)) continue;
            player.sendOverlayMessage(score(ranked, view.teamOf(player.getUUID())));
        }
    }

    /** "Красные 2 лин. 7 · Синие 1 лин. 5": own team first; with more than 4 teams only own, the leader and "ещё N". */
    private static Component score(List<MatchView.TeamView> ranked, MatchView.TeamView own) {
        var shown = new ArrayList<MatchView.TeamView>();
        if (own != null) shown.add(own);
        for (var team : ranked) {
            if (ranked.size() > SCORE_TEAMS && shown.size() >= 2) break;
            if (team != own && (own == null || !team.key().equals(own.key()))) shown.add(team);
        }
        MutableComponent text = Component.empty();
        for (int i = 0; i < shown.size(); i++) {
            var team = shown.get(i);
            if (i > 0) text.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
            text.append(Component.literal(team.name()).withColor(team.rgb()))
                .append(Component.literal(" " + team.lines() + " лин. " + team.cells()).withStyle(ChatFormatting.WHITE));
        }
        int hidden = ranked.size() - shown.size();
        if (hidden > 0) text.append(Component.literal(" · ещё " + hidden).withStyle(ChatFormatting.GRAY));
        return text;
    }

    static String clock(int seconds) {
        int total = Math.max(0, seconds);
        return total >= 3600 ? String.format("%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
            : String.format("%d:%02d", total / 60, total % 60);
    }
}
