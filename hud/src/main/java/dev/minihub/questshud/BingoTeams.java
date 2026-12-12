package dev.minihub.questshud;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Team choice in the lobby. Bingo joins a player with the command {@code /join <team>} (the same command its chat message
 * "click on a team to join" runs); team ids come from Bingo's team presets (data/.../teams/*.json in its jar), the member counts and the
 * player's current team from the vanilla scoreboard teams Bingo keeps in sync on the client. With our own engine the teams, the counts
 * and the own team come from its State and joining is its Action.
 */
final class BingoTeams {
    private BingoTeams() {}

    record Preset(String key, String name, int color) {}

    /** A preset with its live member count; mine = the local player is in it. */
    record Chip(Preset preset, int players, boolean mine) {}

    private static List<Preset> presets;

    static synchronized List<Preset> presets() {
        var engine = EngineClient.state();
        if (engine != null) {
            List<Preset> own = new ArrayList<>();
            for (var team : engine.teams()) own.add(new Preset(team.key(), team.name(), team.rgb() & 0xFFFFFF));
            return own;
        }
        if (presets != null) return presets;
        List<Preset> list = new ArrayList<>();
        try {
            var container = FabricLoader.getInstance().getModContainer(BingoBridge.MOD_ID);
            var root = container.flatMap(c -> c.findPath("data/yet-another-minecraft-bingo/yet-another-minecraft-bingo/teams"));
            if (root.isPresent()) {
                try (Stream<java.nio.file.Path> files = Files.list(root.get())) {
                    for (var file : (Iterable<java.nio.file.Path>) files.filter(f -> f.toString().endsWith(".json")).sorted()::iterator) {
                        String name = file.getFileName().toString();
                        String key = name.substring(0, name.length() - 5);
                        var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                        var nameObj = json.has("name") && json.get("name").isJsonObject() ? json.getAsJsonObject("name") : null;
                        String label = key;
                        if (nameObj != null) {
                            String fallback = nameObj.has("fallback") ? nameObj.get("fallback").getAsString() : key;
                            label = nameObj.has("translate")
                                ? Component.translatableWithFallback(nameObj.get("translate").getAsString(), fallback).getString() : fallback;
                        }
                        int color = 0xAAAAAA;
                        if (json.has("color")) {
                            color = rgb(json.get("color").getAsString(), color);
                        }
                        list.add(new Preset(key, label, color));
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // no presets: the picker stays hidden
        }
        presets = list;
        return list;
    }

    /** Minecraft chat colour names used by Bingo's team presets. */
    private static int rgb(String name, int fallback) {
        return switch (name.toUpperCase()) {
            case "BLACK" -> 0x000000; case "DARK_BLUE" -> 0x0000AA; case "DARK_GREEN" -> 0x00AA00; case "DARK_AQUA" -> 0x00AAAA;
            case "DARK_RED" -> 0xAA0000; case "DARK_PURPLE" -> 0xAA00AA; case "GOLD" -> 0xFFAA00; case "GRAY" -> 0xAAAAAA;
            case "DARK_GRAY" -> 0x555555; case "BLUE" -> 0x5555FF; case "GREEN" -> 0x55FF55; case "AQUA" -> 0x55FFFF;
            case "RED" -> 0xFF5555; case "LIGHT_PURPLE" -> 0xFF55FF; case "YELLOW" -> 0xFFFF55; case "WHITE" -> 0xFFFFFF;
            default -> fallback;
        };
    }

    static List<Chip> chips() {
        var engine = EngineClient.state();
        if (engine != null) {
            List<Chip> own = new ArrayList<>();
            for (var team : engine.teams()) {
                own.add(new Chip(new Preset(team.key(), team.name(), team.rgb() & 0xFFFFFF), team.members().size(), team.key().equals(engine.myTeam())));
            }
            return own;
        }
        var mc = Minecraft.getInstance();
        List<Chip> out = new ArrayList<>();
        if (mc.level == null || mc.player == null) return out;
        var board = mc.level.getScoreboard();
        var mineTeam = board.getPlayersTeam(mc.player.getScoreboardName());
        for (var preset : presets()) {
            var team = board.getPlayerTeam(preset.key());
            out.add(new Chip(preset, team == null ? 0 : team.getPlayers().size(), mineTeam != null && mineTeam.getName().equals(preset.key())));
        }
        return out;
    }

    /** Our engine: leaves the team. Bingo has no such action. */
    static void leave() { EngineClient.leave(); }

    /** Runs Bingo's /join (what clicking a team in Bingo's chat message does); with our engine sends its join action. */
    static void join(String key) {
        if (EngineClient.active()) {
            EngineClient.join(key);
            return;
        }
        var connection = Minecraft.getInstance().getConnection();
        // the command argument is the preset name without the "bingo_" prefix of the scoreboard team id ("bingo_red" -> "red")
        if (connection != null) connection.sendCommand("join " + (key.startsWith("bingo_") ? key.substring(6) : key));
    }
}
