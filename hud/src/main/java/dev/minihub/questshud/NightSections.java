package dev.minihub.questshud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Registry of the night theme sections (the prototype's SECT): one {@link Page} per section id, registered by the
 * registrar classes of each group (NightLobbyPages, NightMatchPages, NightAfterPages) which are loaded on demand, so a
 * missing registrar never breaks the build or the game. Hosts: ItogiScreen (Bingo window) and JournalScreen (quests, shop).
 */
public final class NightSections {
    private NightSections() {}

    public static final String TABLE = "n:table", PROFILE = "n:profile", COLLECTION = "n:collection", HISTORY = "n:history",
        CARD = "n:card", TEAMS = "n:teams", FEED = "n:feed", QUESTS = "n:quests", SHOP = "n:shop",
        RESULTS = "n:results", AWARDS = "n:awards", MAP = "n:map", STATS = "n:stats", CHRONICLE = "n:chronicle",
        GUIDE = "n:guide", SETTINGS = "n:settings", HOST = "n:host";

    public enum Stage { LOBBY, MATCH, AFTER }

    private static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests HUD/Night");
    private static final String[] REGISTRARS = {
        "dev.minihub.questshud.NightLobbyPages", "dev.minihub.questshud.NightMatchPages", "dev.minihub.questshud.NightAfterPages"};
    private static final Map<String, Page> PAGES = new HashMap<>();
    private static boolean loaded;
    private static boolean loading;

    private static int focusCell = -1;
    private static String focusItem;
    private static String focusTeam;

    /** The same id registered again replaces the old page. */
    public static synchronized void register(String id, Page page) {
        if (id == null) return;
        if (page == null) PAGES.remove(id);
        else PAGES.put(id, page);
    }

    /** Page of a section, null = none (the host falls back to its old panel). */
    public static synchronized Page page(String id) {
        ensureLoaded();
        return id == null ? null : PAGES.get(id);
    }

    static void ensureLoaded() {
        synchronized (NightSections.class) {
            if (loaded || loading) return;
            loading = true;
        }
        try {
            for (String name : REGISTRARS) {
                try {
                    Class.forName(name, true, NightSections.class.getClassLoader());
                } catch (ClassNotFoundException | LinkageError | RuntimeException e) {
                    LOG.debug("Night pages {} not loaded: {}", name, String.valueOf(e));
                }
            }
        } finally {
            synchronized (NightSections.class) {
                loaded = true;
                loading = false;
            }
        }
    }

    /** BingoBridge.snapshot(): null or LOBBY -> LOBBY, LIVE -> MATCH, OVER -> AFTER. */
    static Stage stage() {
        BingoData.Snapshot s;
        try {
            s = BingoBridge.snapshot();
        } catch (RuntimeException e) {
            s = null;
        }
        if (s == null || s.phase() == null) return Stage.LOBBY;
        return switch (s.phase()) {
            case LOBBY -> Stage.LOBBY;
            case LIVE -> Stage.MATCH;
            case OVER -> Stage.AFTER;
        };
    }

    /** Top rail ids in prototype order; history = the results of a stored match (AFTER ids whatever the stage). */
    static List<String> rail(Stage stage, boolean history) {
        var list = new ArrayList<String>(5);
        if (history || stage == Stage.AFTER) {
            list.add(RESULTS); list.add(AWARDS); list.add(MAP); list.add(STATS); list.add(CHRONICLE);
        } else if (stage == Stage.MATCH) {
            list.add(CARD); list.add(TEAMS); list.add(FEED); list.add(QUESTS); list.add(SHOP);
        } else {
            list.add(TABLE); list.add(PROFILE); list.add(COLLECTION); list.add(HISTORY);
        }
        return List.copyOf(list);
    }

    /** Bottom rail group: GUIDE, SETTINGS and HOST for the host. */
    static List<String> bottom(boolean host) {
        return host ? List.of(GUIDE, SETTINGS, HOST) : List.of(GUIDE, SETTINGS);
    }

    static synchronized void focusCell(int index) { focusCell = index; }

    static synchronized int takeFocusCell() {
        int v = focusCell;
        focusCell = -1;
        return v;
    }

    static synchronized void focusItem(String itemId) { focusItem = itemId; }

    static synchronized String takeFocusItem() {
        String v = focusItem;
        focusItem = null;
        return v;
    }

    static synchronized void focusTeam(String teamKey) { focusTeam = teamKey; }

    static synchronized String takeFocusTeam() {
        String v = focusTeam;
        focusTeam = null;
        return v;
    }

    public interface Page {
        /** Top bar title, Russian ("Стол"). */
        String title();

        /** PullTabs icon key for the rail. */
        String icon();

        /** false: the host uses the old panel / hides the entry. */
        default boolean available(Host host) { return true; }

        void extract(GuiGraphicsExtractor g, Host host, int mouseX, int mouseY, float tick);

        default boolean click(Host host, double mx, double my, int button) { return false; }

        /** amount = vertical wheel, > 0 = up. */
        default boolean scroll(Host host, double mx, double my, double amount) { return false; }

        default boolean drag(Host host, double mx, double my, double dx, double dy) { return false; }

        default boolean release(Host host, double mx, double my) { return false; }

        default boolean key(Host host, net.minecraft.client.input.KeyEvent e) { return false; }

        default boolean chars(Host host, net.minecraft.client.input.CharacterEvent e) { return false; }

        /** The section became active, or the shown match / journal snapshot round changed. */
        default void reset(Host host) {}

        /** Footer hint, null = the host's default (close keys). */
        default String hint(Host host) { return null; }

        /**
         * Sub-sections (categories, tabs) of the page for the drilled rail: with two or more the rail shows them instead
         * of the main sections while the page is open, and the page should skip its own tab strip when host.drilled().
         */
        default List<Sub> subs(Host host) { return List.of(); }

        /** Id of the shown sub-section; null or unknown = the first. */
        default String sub(Host host) { return null; }

        /** Rail click on a sub-section. */
        default void openSub(Host host, String id) {}

        /** Back row / Esc of the drilled rail: true = the page stepped back itself (the host then leaves the rail alone). */
        default boolean back(Host host) { return false; }
    }

    /** One sub-section of a page in the drilled rail. */
    public record Sub(String id, String icon, String label) {}

    public interface Host {
        net.minecraft.client.Minecraft minecraft();

        net.minecraft.client.gui.Font font();

        /** ItogiScreen: the screen itself; JournalScreen: null. */
        ItogiView view();

        /** JournalScreen: non-null; ItogiScreen: null. */
        JournalHost journal();

        Stage stage();

        /** EngineClient.canStart() || AdminPanel.available(minecraft()). */
        boolean host();

        /** Switch section; may change screen (QUESTS/SHOP open the journal, the others the Bingo window); SETTINGS opens settings. */
        void open(String sectionId);

        /** ItogiScreen: show an old ItogiPanel as an extra page with the back arrow; no-op in the journal. */
        void openLegacy(String panelId);

        /** ItogiScreen's own instance of an old panel, null in the journal. */
        ItogiPanel legacy(String panelId);

        /** Gold message at the right of the footer for about 3 s. */
        void toast(String text);

        void head(GuiGraphicsExtractor g, java.util.UUID player, int x, int y, int size);

        void tooltip(String text);

        /** Logical coords. */
        void tooltip(java.util.List<net.minecraft.network.chat.Component> lines, int x, int y);

        /** True while the rail lists the open page's sub-sections (when it has two or more): skip the in-page tab strip. */
        default boolean drilled() { return false; }
    }

    // ---- drill-down rail ----

    /** The sub-sections of an open page as the drilled rail shows them ({@link Page#subs}). */
    interface Drill {
        List<Sub> subs();

        /** Shown sub-section id, never null. */
        String current();

        void open(String id);

        default String label(String id) {
            for (var s : subs()) if (s.id().equals(id)) return s.label();
            return "";
        }
    }

    /** Drill of a page, null = the rail entry does not drill down (fewer than two sub-sections or a failing page). */
    static Drill drill(Page page, Host host) {
        if (page == null || host == null) return null;
        try {
            var subs = page.subs(host);
            return subs != null && subs.size() >= 2 ? new NativeDrill(page, host, List.copyOf(subs)) : null;
        } catch (RuntimeException | LinkageError e) {
            LOG.debug("Night page drill failed: {}", String.valueOf(e));
            return null;
        }
    }

    private record NativeDrill(Page page, Host host, List<Sub> subs) implements Drill {
        @Override
        public String current() {
            String id = page.sub(host);
            for (var s : subs) if (s.id().equals(id)) return id;
            return subs.getFirst().id();
        }

        @Override public void open(String id) { page.openSub(host, id); }
    }

    public interface JournalHost {
        dev.minihub.questwire.JournalState data();

        /** Already filtered: lobby = EFFECTS only. */
        java.util.List<dev.minihub.questwire.JournalState.Offer> offers();

        dev.minihub.questwire.CatalogDisplay catalog();

        /** Parent for EffectEditorScreen. */
        net.minecraft.client.gui.screens.Screen screen();

        /** Checks canSend, 300 ms debounce. */
        void send(dev.minihub.questwire.JournalAction.Kind kind, String offerId, String targetId);

        /** Switch quests <-> shop inside the journal (resets the page). */
        void openShop(boolean shop);
    }
}
