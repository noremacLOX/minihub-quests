package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.util.UUID;
import net.minecraft.client.gui.Font;

/**
 * Shared state of the post-match screen, implemented by ItogiScreen (task B). Contract file.
 * Panels read the match and selection from here and use the helpers so every tab looks the same.
 */
public interface ItogiView {
    /** Currently shown match, null while loading. */
    ItogiData.Match match();
    /** Match id requested ("" = last). */
    String matchId();
    /** Show another match from history (task C calls this from "Открыть"). */
    void showMatch(String id);

    /** true = team mode (idea 17): panels aggregate by team; false = per player. */
    boolean teamMode();
    void setTeamMode(boolean teams);
    /** Selected player (player mode) or null. */
    UUID selectedPlayer();
    void selectPlayer(UUID id);
    /** Selected team id (team mode) or "". */
    String selectedTeam();
    void selectTeam(String id);

    /** Opens a stored match from the history list as its own match page (results tabs, back arrow to the list). */
    default void openHistoryMatch(String id) { showMatch(id); openTab("stats"); }

    /** Switch tab by id: "map", "stats", "nominations", "race", "chaos", "history". */
    void openTab(String id);
    /** Switch to the map tab and move the replay to second t (idea 11 -> 3). */
    void openMapAt(int t);
    /** Open the all-time profile overlay of a player (idea 9). */
    void openProfile(UUID player);

    Font font();
    MenuTheme theme();
    /** Theme colour helpers, same as JournalScreen. */
    int ink();
    int muted();
    int accent();
    int card();
    int line();
    int paper();
    /** Draws a themed button rectangle with centred label (selected = green like the active tab). */
    void button(net.minecraft.client.gui.GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean selected, int mouseX, int mouseY);
    /** Draws a player head (skin face) at x, y with size px; falls back to a coloured square. */
    void head(net.minecraft.client.gui.GuiGraphicsExtractor g, UUID player, int x, int y, int size);
    /** Adds a tooltip line under the mouse for this frame. */
    void tooltip(String text);
}
