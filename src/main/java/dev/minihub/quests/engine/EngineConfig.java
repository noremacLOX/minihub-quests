package dev.minihub.quests.engine;

import dev.minihub.questwire.CardMix;
import dev.minihub.questwire.MatchModes;
import dev.minihub.questwire.StarterKit;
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
    public static final List<String> DIFFICULTIES = CardMix.PRESETS;
    private static final List<String> MODES = List.of("standard", "lockout", "hidden", "inventory", "consume");
    public static final List<String> OPTIONS = List.of("winGoal", "goalLines", "goalCells", "kit", "playMode", "fullCard", "lockout", "timeLimitMin", "difficulty", "cardMix",
        "teamSize", "spawnDistance", "areaStep", "maxTasks", "countdownSec", "overSec", "lobbyRadius", "questMode");
    /** Options read on every tick (OVER pause, lobby boundary): a change applies at once, not from the next match. */
    static final java.util.Set<String> LIVE = java.util.Set.of("overSec", "lobbyRadius");

    /** "auto": run only without the Bingo mod, "own": always, "bingo": never. */
    public String mode = "auto";
    public int goalLines = 1;
    public int goalCells;
    public String kit = "none";
    public boolean fullCard;
    public boolean lockout;
    public String playMode = "standard";

    String mode() { return lockout ? "lockout" : playMode; }
    public int timeLimitMin = 60;
    public String difficulty = "medium";
    public String cardMix = "auto";
    public int teamSize = 2;
    public int spawnDistance = 400;
    public int areaStep = 4000;
    public int maxTasks = 5;
    public int countdownSec = MatchModes.COUNTDOWN_SECONDS;
    public String eventTemplate = "";
    public String questMode = "auto";
    public List<ModeTemplate> modeTemplates = List.of();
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
        if (playMode == null || !MODES.contains(playMode) || lockout || "lockout".equals(playMode)) playMode = "standard";
        goalCells = Math.clamp(goalCells, 0, 25);
        try { StarterKit.decode(kit); } catch (IllegalArgumentException ex) { kit = "none"; }
        goalLines = Math.clamp(goalLines, 1, 5);
        timeLimitMin = Math.clamp(timeLimitMin, 0, 600);
        try {
            var mix = CardMix.parse(cardMix);
            cardMix = mix == null ? "auto" : mix.code();
        } catch (IllegalArgumentException ex) {
            cardMix = "auto";
        }
        difficulty = difficulty == null || !DIFFICULTIES.contains(difficulty.toLowerCase(Locale.ROOT)) ? "medium"
            : difficulty.toLowerCase(Locale.ROOT);
        teamSize = Math.clamp(teamSize, 1, MatchModes.MAX_TEAM_SIZE);
        spawnDistance = Math.clamp(spawnDistance, 0, 5000);
        areaStep = Math.clamp(areaStep, 500, 100_000);
        maxTasks = Math.clamp(maxTasks, 0, 25);
        countdownSec = MatchModes.COUNTDOWN_SECONDS;
        if (questMode == null || !List.of("auto", "shared", "team", "personal", "legacy").contains(questMode)) questMode = "auto";
        if (eventTemplate == null) eventTemplate = "";
        modeTemplates = modeTemplates == null ? List.of() : modeTemplates.stream()
            .filter(template -> template != null && template.id() != null && ModeTemplate.validTitle(template.title()) && template.options() != null
                && template.events() != null && template.options().entrySet().stream().allMatch(entry -> entry.getValue() != null))
            .limit(MatchModes.LIMIT).toList();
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
        if (goalCells > 0) return goalCells + (goalCells >= 11 && goalCells <= 14 ? " клеток"
            : goalCells % 10 == 1 ? " клетка" : goalCells % 10 >= 2 && goalCells % 10 <= 4 ? " клетки" : " клеток");
        return goalLines + (goalLines == 1 ? " линия" : goalLines < 5 ? " линии" : " линий");
    }

    /** Russian meaning, allowed values and suggested values of every option (the /bingo set table and Tab hints). */
    private record Meta(String label, String allowed, List<String> examples) {}

    private static final Map<String, Meta> META = Map.ofEntries(
        Map.entry("goalCells", new Meta("Клеток для победы", "0-25, 0 для игры по линиям", List.of("0", "8", "13", "18", "25"))),
        Map.entry("playMode", new Meta("Режим карточки", String.join(", ", MODES), MODES)),
        Map.entry("kit", new Meta("Стартовый набор", "none, tools, food, fast или код из пульта", List.of("none", "tools", "food", "fast"))),
        Map.entry("questMode", new Meta("Режим заданий", "auto, shared, team, personal, legacy", List.of("shared", "team", "personal"))),
        Map.entry("winGoal", new Meta("Условие победы", "card, lines:1-5, cells:1-25", List.of("lines:1", "cells:13", "card"))),
        Map.entry("goalLines", new Meta("Линий для победы", "1-5", List.of("1", "2", "3", "5"))),
        Map.entry("fullCard", new Meta("Победа только за всю карточку", "on или off", List.of("on", "off"))),
        Map.entry("lockout", new Meta("Локаут: клетку закрывает только первая команда", "on или off", List.of("on", "off"))),
        Map.entry("timeLimitMin", new Meta("Лимит времени матча, мин (0 = без лимита)", "0-600",
            List.of("0", "30", "45", "60", "90"))),
        Map.entry("cardMix", new Meta("Состав карточки", "auto или фильтр и пять чисел S,A,B,C,D", List.of("auto", "all:1,5,8,8,3"))),
        Map.entry("difficulty", new Meta("Сложность клеток", String.join(", ", DIFFICULTIES), DIFFICULTIES)),
        Map.entry("teamSize", new Meta("Максимум игроков в команде", "1-8", List.of("1", "2", "4", "8"))),
        Map.entry("spawnDistance", new Meta("Расстояние от центра зоны до стартов, блоков", "0-5000",
            List.of("200", "400", "800"))),
        Map.entry("areaStep", new Meta("Шаг между зонами матчей, блоков", "500-100000", List.of("2000", "4000", "8000"))),
        Map.entry("maxTasks", new Meta("Максимум клеток-заданий (не предметов)", "0-25", List.of("0", "3", "5", "8"))),
        Map.entry("countdownSec", new Meta("Отсчёт перед стартом, с", "5", List.of("5"))),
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
            case "kit" -> "позиций " + StarterKit.decode(kit).size();
            case "fullCard" -> fullCard ? "вкл" : "выкл";
            case "lockout" -> lockout ? "вкл" : "выкл";
            case "timeLimitMin" -> timeLimitMin == 0 ? "без лимита" : String.valueOf(timeLimitMin);
            default -> get(option);
        };
    }

    /** Applies one option from a command; returns a Russian error, or null when it was applied. */
    String set(String typed, String value) {
        String raw = value.trim();
        String v = raw.toLowerCase(Locale.ROOT);
        String option = canonical(typed);
        if (option == null) return "Нет такой настройки: " + typed;
        try {
            switch (option) {
                case "kit" -> {
                    String code = v.startsWith("v2:") || v.startsWith("repeat:v2:") ? raw : v;
                    kit = StarterKit.encode(StarterKit.decode(code), StarterKit.repeats(code));
                }
                case "questMode" -> {
                    if (!List.of("auto", "shared", "team", "personal", "legacy").contains(v)) return "Доступно auto, shared, team, personal, legacy";
                    questMode = v;
                }
                case "winGoal" -> setWinGoal(v);
                case "goalCells" -> goalCells = range(v, 0, 25);
                case "goalLines" -> goalLines = range(v, 1, 5);
                case "fullCard" -> fullCard = bool(v);
                case "lockout" -> {
                    lockout = bool(v);
                    playMode = "standard";
                }
                case "playMode" -> {
                    if (!MODES.contains(v)) return "Доступно " + String.join(", ", MODES);
                    lockout = "lockout".equals(v);
                    playMode = lockout ? "standard" : v;
                }
                case "timeLimitMin" -> timeLimitMin = range(v, 0, 600);
                case "difficulty" -> {
                    if (!DIFFICULTIES.contains(v)) return "Сложность бывает: " + String.join(", ", DIFFICULTIES);
                    difficulty = v;
                    cardMix = "auto";
                }
                case "cardMix" -> {
                    var mix = CardMix.parse(v);
                    cardMix = mix == null ? "auto" : mix.code();
                }
                case "teamSize" -> teamSize = range(v, 1, MatchModes.MAX_TEAM_SIZE);
                case "spawnDistance" -> spawnDistance = range(v, 0, 5000);
                case "areaStep" -> areaStep = range(v, 500, 100_000);
                case "maxTasks" -> maxTasks = range(v, 0, 25);
                case "countdownSec" -> countdownSec = range(v, MatchModes.COUNTDOWN_SECONDS, MatchModes.COUNTDOWN_SECONDS);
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
            case "playMode" -> mode();
            case "kit" -> kit;
            case "questMode" -> questMode;
            case "winGoal" -> fullCard ? "card" : goalCells > 0 ? "cells:" + goalCells : "lines:" + goalLines;
            case "goalCells" -> String.valueOf(goalCells);
            case "goalLines" -> String.valueOf(goalLines);
            case "fullCard" -> String.valueOf(fullCard);
            case "lockout" -> String.valueOf(lockout);
            case "timeLimitMin" -> String.valueOf(timeLimitMin);
            case "difficulty" -> difficulty;
            case "cardMix" -> cardMix;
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

    private void setWinGoal(String value) {
        if ("card".equals(value)) {
            fullCard = true;
            return;
        }
        String[] parts = value.split(":", -1);
        if (parts.length == 2 && "lines".equals(parts[0])) {
            goalLines = range(parts[1], 1, 5);
            goalCells = 0;
        } else if (parts.length == 2 && "cells".equals(parts[0])) {
            goalCells = range(parts[1], 1, 25);
        } else {
            throw new IllegalArgumentException("Выбери card, lines:1-5 или cells:1-25");
        }
        fullCard = false;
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
