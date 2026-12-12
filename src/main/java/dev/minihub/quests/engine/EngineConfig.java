package dev.minihub.quests.engine;

import dev.minihub.quests.EngineBridge;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;

/** config/minihub-quests/engine.json. Missing or broken fields fall back to the defaults; the file is saved atomically. */
public final class EngineConfig {
    public static final List<String> DIFFICULTIES = List.of("easy", "medium", "hard", "extreme");
    public static final List<String> OPTIONS = List.of("goalLines", "fullCard", "lockout", "timeLimitMin", "difficulty",
        "teamSize", "spawnDistance", "areaStep", "maxTasks", "countdownSec", "overSec", "lobbyRadius");
    /** Options read on every tick (countdown, OVER pause, lobby boundary): a change applies at once, not from the next match. */
    static final java.util.Set<String> LIVE = java.util.Set.of("countdownSec", "overSec", "lobbyRadius");

    /** "auto": run only without the Bingo mod, "own": always, "bingo": never. */
    public String mode = "auto";
    public int goalLines = 1;
    public boolean fullCard;
    public boolean lockout;
    public int timeLimitMin = 60;
    public String difficulty = "medium";
    public int teamSize = 2;
    public int spawnDistance = 400;
    public int areaStep = 4000;
    public int maxTasks = 5;
    public int countdownSec = 5;
    public int overSec = 20;
    /** Matches started so far: the next match area is point n+1 of the spiral. */
    public int matchCounter;
    /** Lobby spot; lobbyDimension "" = the overworld spawn. */
    public String lobbyDimension = "";
    public double lobbyX, lobbyY, lobbyZ;
    public float lobbyYaw;
    /** Lobby players stand within this many blocks (horizontal) of the lobby spot. */
    public int lobbyRadius = 48;
    /**
     * Roster members of a match (from its countdown) who have not been sent back to the lobby yet. Persisted so that a
     * member who was offline when the match ended, or a restart in the middle of a match, still brings him back.
     */
    public Set<UUID> pendingReturn = new LinkedHashSet<>();
    /** Roster members whose inventory the match start really wiped: only they are wiped again on the way back. */
    public Set<UUID> pendingWipe = new LinkedHashSet<>();

    static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/engine.json");
    }

    static EngineConfig load() {
        EngineConfig config = null;
        try {
            config = EngineBridge.readJson(path(), EngineConfig.class);
        } catch (Exception failure) {
            Engine.LOG.warn("Could not read {}, using the defaults", path(), failure);
        }
        return (config == null ? new EngineConfig() : config).normalize();
    }

    boolean save() {
        try {
            EngineBridge.writeJson(path(), this);
            return true;
        } catch (Exception failure) {
            Engine.LOG.error("Could not save {}", path(), failure);
            return false;
        }
    }

    EngineConfig normalize() {
        mode = mode == null ? "auto" : mode.toLowerCase(Locale.ROOT);
        if (!List.of("auto", "own", "bingo").contains(mode)) mode = "auto";
        goalLines = Math.clamp(goalLines, 1, 5);
        timeLimitMin = Math.clamp(timeLimitMin, 0, 600);
        difficulty = difficulty == null || !DIFFICULTIES.contains(difficulty.toLowerCase(Locale.ROOT)) ? "medium"
            : difficulty.toLowerCase(Locale.ROOT);
        teamSize = Math.clamp(teamSize, 1, 64);
        spawnDistance = Math.clamp(spawnDistance, 0, 5000);
        areaStep = Math.clamp(areaStep, 500, 100_000);
        maxTasks = Math.clamp(maxTasks, 0, 25);
        countdownSec = Math.clamp(countdownSec, 0, 60);
        overSec = Math.clamp(overSec, 0, 300);
        matchCounter = Math.max(0, matchCounter);
        if (lobbyDimension == null) lobbyDimension = "";
        lobbyRadius = Math.clamp(lobbyRadius, 4, 1024);
        pendingReturn = pendingReturn == null ? new LinkedHashSet<>() : new LinkedHashSet<>(pendingReturn);
        pendingReturn.remove(null);
        pendingWipe = pendingWipe == null ? new LinkedHashSet<>() : new LinkedHashSet<>(pendingWipe);
        pendingWipe.remove(null);
        return this;
    }

    /** Russian goal text ("1 линия", "Вся карточка"). */
    public String goalText() {
        if (fullCard) return "Вся карточка";
        return goalLines + (goalLines == 1 ? " линия" : goalLines < 5 ? " линии" : " линий");
    }

    /** Russian meaning, allowed values and suggested values of every option (the /bingo set table and Tab hints). */
    private record Meta(String label, String allowed, List<String> examples) {}

    private static final Map<String, Meta> META = Map.ofEntries(
        Map.entry("goalLines", new Meta("Линий для победы", "1-5", List.of("1", "2", "3", "5"))),
        Map.entry("fullCard", new Meta("Победа только за всю карточку", "on или off", List.of("on", "off"))),
        Map.entry("lockout", new Meta("Локаут: клетку закрывает только первая команда", "on или off", List.of("on", "off"))),
        Map.entry("timeLimitMin", new Meta("Лимит времени матча, мин (0 = без лимита)", "0-600",
            List.of("0", "30", "45", "60", "90"))),
        Map.entry("difficulty", new Meta("Сложность клеток", String.join(", ", DIFFICULTIES), DIFFICULTIES)),
        Map.entry("teamSize", new Meta("Игроков в команде", "1-64", List.of("1", "2", "3", "4"))),
        Map.entry("spawnDistance", new Meta("Расстояние от центра зоны до стартов, блоков", "0-5000",
            List.of("200", "400", "800"))),
        Map.entry("areaStep", new Meta("Шаг между зонами матчей, блоков", "500-100000", List.of("2000", "4000", "8000"))),
        Map.entry("maxTasks", new Meta("Максимум клеток-заданий (не предметов)", "0-25", List.of("0", "3", "5", "8"))),
        Map.entry("countdownSec", new Meta("Отсчёт перед стартом, с", "0-60", List.of("5", "10", "15"))),
        Map.entry("overSec", new Meta("Пауза после матча до возврата в лобби, с", "0-300", List.of("10", "20", "30"))),
        Map.entry("lobbyRadius", new Meta("Радиус лобби, блоков", "4-1024", List.of("24", "48", "96"))));

    /** Option name as written in engine.json for any letter case, null when there is no such option. */
    static String canonical(String typed) {
        for (String option : OPTIONS) if (option.equalsIgnoreCase(typed.trim())) return option;
        return null;
    }

    static String label(String option) { return META.get(option).label(); }

    static String allowed(String option) { return META.get(option).allowed(); }

    static List<String> suggestions(String option) { return META.get(option).examples(); }

    /** Tab tooltip of a suggested value. */
    static String valueHint(String option, String value) {
        return switch (value) {
            case "on" -> "включить";
            case "off" -> "выключить";
            case "easy" -> "лёгкая";
            case "medium" -> "средняя";
            case "hard" -> "сложная";
            case "extreme" -> "очень сложная";
            default -> label(option);
        };
    }

    /** Current value for people: "вкл"/"выкл" for switches, "без лимита" for timeLimitMin 0. */
    String display(String option) {
        return switch (option) {
            case "fullCard" -> fullCard ? "вкл" : "выкл";
            case "lockout" -> lockout ? "вкл" : "выкл";
            case "timeLimitMin" -> timeLimitMin == 0 ? "без лимита" : String.valueOf(timeLimitMin);
            default -> get(option);
        };
    }

    /** Applies one option from a command; returns a Russian error, or null when it was applied. */
    String set(String typed, String value) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        String option = canonical(typed);
        if (option == null) return "Нет такой настройки: " + typed;
        try {
            switch (option) {
                case "goalLines" -> goalLines = range(v, 1, 5);
                case "fullCard" -> fullCard = bool(v);
                case "lockout" -> lockout = bool(v);
                case "timeLimitMin" -> timeLimitMin = range(v, 0, 600);
                case "difficulty" -> {
                    if (!DIFFICULTIES.contains(v)) return "Сложность бывает: " + String.join(", ", DIFFICULTIES);
                    difficulty = v;
                }
                case "teamSize" -> teamSize = range(v, 1, 64);
                case "spawnDistance" -> spawnDistance = range(v, 0, 5000);
                case "areaStep" -> areaStep = range(v, 500, 100_000);
                case "maxTasks" -> maxTasks = range(v, 0, 25);
                case "countdownSec" -> countdownSec = range(v, 0, 60);
                case "overSec" -> overSec = range(v, 0, 300);
                case "lobbyRadius" -> lobbyRadius = range(v, 4, 1024);
                default -> {
                    return "Нет такой настройки: " + typed;
                }
            }
        } catch (IllegalArgumentException wrong) {
            return wrong.getMessage();
        }
        return null;
    }

    String get(String option) {
        return switch (option) {
            case "goalLines" -> String.valueOf(goalLines);
            case "fullCard" -> String.valueOf(fullCard);
            case "lockout" -> String.valueOf(lockout);
            case "timeLimitMin" -> String.valueOf(timeLimitMin);
            case "difficulty" -> difficulty;
            case "teamSize" -> String.valueOf(teamSize);
            case "spawnDistance" -> String.valueOf(spawnDistance);
            case "areaStep" -> String.valueOf(areaStep);
            case "maxTasks" -> String.valueOf(maxTasks);
            case "countdownSec" -> String.valueOf(countdownSec);
            case "overSec" -> String.valueOf(overSec);
            case "lobbyRadius" -> String.valueOf(lobbyRadius);
            default -> "?";
        };
    }

    private static int range(String value, int min, int max) {
        int parsed;
        try {
            parsed = Integer.parseInt(value);
        } catch (NumberFormatException notNumber) {
            throw new IllegalArgumentException("Нужно число от " + min + " до " + max);
        }
        if (parsed < min || parsed > max) throw new IllegalArgumentException("Нужно число от " + min + " до " + max);
        return parsed;
    }

    private static boolean bool(String value) {
        return switch (value) {
            case "true", "on", "1", "да", "вкл" -> true;
            case "false", "off", "0", "нет", "выкл" -> false;
            default -> throw new IllegalArgumentException("Нужно on или off");
        };
    }
}
