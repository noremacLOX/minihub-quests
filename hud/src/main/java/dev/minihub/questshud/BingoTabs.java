package dev.minihub.questshud;

import dev.minihub.questshud.BingoData.Phase;
import java.util.List;

/** Tab sets of the Bingo-mode window per game phase, and the icon keys (switching to the new atlas icons is one constant). */
final class BingoTabs {
    private BingoTabs() {}

    // Atlas keys that exist today; "teams" and "feed" get appended to PullTabs.ATLAS_KEYS later, then change these two.
    static final String ICON_CARD = "bingo";
    static final String ICON_TEAMS = "teams";
    static final String ICON_FEED = "feed";
    static final String ICON_SCORES = "podium";
    static final String ICON_QUESTS = "tasks";
    static final String ICON_SHOP = "shop";

    /**
     * Tab ids in order for a phase. Ids of the old itogi panels are unchanged; "quests" / "shop" are actions (the journal
     * screen draws them in the same frame). LOBBY: no quests, the shop shows effects only. OVER: results tabs only.
     */
    static List<String> ids(Phase phase) {
        return switch (phase) {
            case LOBBY -> List.of(ItogiScreen.TAB_CARD, "stats", "history", ItogiScreen.TAB_SHOP);
            case LIVE -> List.of(ItogiScreen.TAB_CARD, ItogiScreen.TAB_TEAMS, ItogiScreen.TAB_FEED, ItogiScreen.TAB_QUESTS,
                ItogiScreen.TAB_SHOP);
            case OVER -> List.of(ItogiScreen.TAB_SCORES, "map", "stats", "nominations", ItogiScreen.TAB_CARDS, "race", "chaos");
        };
    }

    /** Window title stage, the first part of "Этап · Вкладка". */
    static String stage(Phase phase) {
        return switch (phase) {
            case LOBBY -> "Лобби";
            case LIVE -> "Идёт матч";
            case OVER -> "Матч закончен";
        };
    }

    /** Pull tab name of a tab id (used by the journal screen to draw the same strip). */
    static String label(String id) {
        return switch (id) {
            case ItogiScreen.TAB_CARD -> "Карточка";
            case ItogiScreen.TAB_TEAMS -> "Команды";
            case ItogiScreen.TAB_FEED -> "Лента";
            case ItogiScreen.TAB_SCORES -> "Очки";
            case ItogiScreen.TAB_CARDS -> "Карточки";
            case ItogiScreen.TAB_QUESTS -> "Квесты";
            case ItogiScreen.TAB_SHOP -> "Магазин";
            case "map" -> "Карта";
            case "stats" -> "Статистика";
            case "nominations" -> "Номинации";
            case "race" -> "Лента"; // the same event timeline as the LIVE Лента
            case "chaos" -> "Переполох";
            case "cells" -> "Клетки Бинго";
            case "history" -> "История матчей";
            default -> id;
        };
    }

    // ---- night theme: the prototype's sections (NightSections) and the old panels they fall back to ----

    /**
     * Old tab id shown when a night section has no page (or it is not available); null = the entry is hidden.
     * "quests" / "shop" / "settings" / "admin" are actions. history = the results of a stored match.
     */
    static String nightLegacy(String section, boolean history) {
        return switch (section) {
            case NightSections.TABLE, NightSections.CARD -> ItogiScreen.TAB_CARD;
            case NightSections.PROFILE, NightSections.STATS -> "stats";
            case NightSections.HISTORY -> "history";
            case NightSections.TEAMS -> ItogiScreen.TAB_TEAMS;
            case NightSections.FEED -> ItogiScreen.TAB_FEED;
            case NightSections.QUESTS -> ItogiScreen.TAB_QUESTS;
            // the lobby shop sells the effects: without the persona page Персонализация opens it
            case NightSections.SHOP, NightSections.COLLECTION -> ItogiScreen.TAB_SHOP;
            case NightSections.RESULTS -> history ? "summary" : ItogiScreen.TAB_SCORES;
            case NightSections.AWARDS -> "nominations";
            case NightSections.MAP -> "map";
            case NightSections.CHRONICLE -> history ? "chronicle" : "race";
            case NightSections.SETTINGS -> "settings";
            case NightSections.HOST -> "admin";
            default -> null; // GUIDE: no old page
        };
    }

    /** Rail label of a night section (the prototype's names). */
    static String nightLabel(String section) {
        return switch (section) {
            case NightSections.TABLE -> "Стол";
            case NightSections.PROFILE -> "Профиль";
            case NightSections.COLLECTION -> "Персонализация";
            case NightSections.HISTORY -> "История";
            case NightSections.CARD -> "Карточка";
            case NightSections.TEAMS -> "Команды";
            case NightSections.FEED -> "Лента";
            case NightSections.QUESTS -> "Задания";
            case NightSections.SHOP -> "Магазин";
            case NightSections.RESULTS -> "Итоги";
            case NightSections.AWARDS -> "Награды";
            case NightSections.MAP -> "Карта";
            case NightSections.STATS -> "Статистика";
            case NightSections.CHRONICLE -> "Хроника";
            case NightSections.GUIDE -> "Справочник";
            case NightSections.SETTINGS -> "Настройки";
            case NightSections.HOST -> "Пульт ведущего";
            default -> section;
        };
    }

    /** Rail icon of a night section without its own page. */
    static String nightIcon(String section) {
        return switch (section) {
            case NightSections.TABLE, NightSections.CARD -> ICON_CARD;
            case NightSections.PROFILE -> "medal";
            case NightSections.COLLECTION -> "effects";
            case NightSections.HISTORY -> "history";
            case NightSections.TEAMS -> ICON_TEAMS;
            case NightSections.FEED -> ICON_FEED;
            case NightSections.QUESTS -> ICON_QUESTS;
            case NightSections.SHOP -> ICON_SHOP;
            case NightSections.RESULTS -> ICON_SCORES;
            case NightSections.AWARDS -> "nominations";
            case NightSections.MAP -> "map";
            case NightSections.STATS -> "stats";
            case NightSections.CHRONICLE -> "race";
            case NightSections.GUIDE -> "recipe";
            case NightSections.SETTINGS -> "settings";
            case NightSections.HOST -> "admin";
            default -> "bingo";
        };
    }

    /** Night section that shows an old tab id in the given stage, null = none (the tab opens as an extra page). */
    static String nightSectionFor(String tab, NightSections.Stage stage) {
        if (tab == null) return null;
        if (tab.startsWith("n:")) return tab;
        return switch (tab) {
            case ItogiScreen.TAB_CARD -> stage == NightSections.Stage.MATCH ? NightSections.CARD
                : stage == NightSections.Stage.LOBBY ? NightSections.TABLE : NightSections.RESULTS;
            case ItogiScreen.TAB_TEAMS -> NightSections.TEAMS;
            case ItogiScreen.TAB_FEED -> NightSections.FEED;
            case ItogiScreen.TAB_SCORES, ItogiScreen.TAB_CARDS, "summary" -> NightSections.RESULTS;
            case "history" -> NightSections.HISTORY;
            case "map" -> NightSections.MAP;
            case "nominations" -> NightSections.AWARDS;
            case "race", "chronicle" -> NightSections.CHRONICLE;
            case "stats" -> stage == NightSections.Stage.AFTER ? NightSections.STATS : null;
            default -> null;
        };
    }

    static String icon(String id) {
        return switch (id) {
            case ItogiScreen.TAB_CARD, ItogiScreen.TAB_CARDS -> ICON_CARD;
            case ItogiScreen.TAB_TEAMS -> ICON_TEAMS;
            case ItogiScreen.TAB_FEED -> ICON_FEED;
            case ItogiScreen.TAB_SCORES -> ICON_SCORES;
            case ItogiScreen.TAB_QUESTS -> ICON_QUESTS;
            case ItogiScreen.TAB_SHOP -> ICON_SHOP;
            case "race" -> ICON_FEED;
            default -> id; // "map", "stats", "nominations", "race", "chaos", "history", "cells" are atlas keys too
        };
    }
}
