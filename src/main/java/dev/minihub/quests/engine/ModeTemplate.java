package dev.minihub.quests.engine;

import dev.minihub.questwire.MatchModes;
import java.util.LinkedHashMap;
import java.util.Map;

/** A named snapshot of lobby options with a link to a named template from the event workshop. */
record ModeTemplate(String id, String title, Map<String, String> options, String events) {
    static boolean validTitle(String title) {
        return title != null && !title.isBlank() && title.length() <= MatchModes.NAME_LENGTH
            && title.codePoints().noneMatch(c -> Character.isISOControl(c) || c == '§');
    }

    static ModeTemplate capture(String id, String title, EngineConfig config, String events) {
        var options = new LinkedHashMap<String, String>();
        for (String key : MatchModes.OPTIONS) options.put(key, config.get(key));
        return new ModeTemplate(id, title, Map.copyOf(options), events);
    }

    String apply(EngineConfig config) {
        for (String key : MatchModes.OPTIONS) {
            if (!options.containsKey(key)) continue;
            String value = options.get(key);
            if ("teamSize".equals(key) && value.matches("[0-9]{1,2}"))
                value = Integer.toString(Math.min(Integer.parseInt(value), MatchModes.MAX_TEAM_SIZE));
            String error = config.set(key, value);
            if (error != null) return EngineConfig.label(key) + " · " + error;
        }
        config.eventTemplate = events;
        return null;
    }
}
