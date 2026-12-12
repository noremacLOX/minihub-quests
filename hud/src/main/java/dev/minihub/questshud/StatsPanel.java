package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** Statistics tab: per-player tiles, team mode, compare and the all-time profile (ideas 6, 8, 9, 17). Owner: task C. */
public final class StatsPanel implements ItogiPanel {
    private final StatsCore core = new StatsCore();

    @Override public String icon() { return "📊"; }
    @Override public String title() { return "Статистика"; }

    /** Called by ItogiScreen.openProfile (task B) after switching to this tab: show the all-time profile (idea 9). */
    public void showProfile(UUID player) { core.showProfile(player); }

    /** Opens the coin ledger of this player (journal coin box); the match comes from the view (the last stored one by default). */
    void showCoins(ItogiView view, UUID player) {
        var match = view.match();
        if (player != null && match != null) for (var p : match.players()) if (p.id().equals(player)) { view.setTeamMode(false); view.selectPlayer(player); }
        core.detail("coins");
    }

    @Override public void reset(ItogiView view) { core.reset(); }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        core.draw(StatsCanvasMc.of(g, view.font()), new ViewHost(view), x, y, w, h, mouseX, mouseY);
    }

    @Override public boolean click(ItogiView view, double mouseX, double mouseY, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && core.click(mouseX, mouseY);
    }

    @Override public boolean scroll(ItogiView view, double mouseX, double mouseY, double amount) { return core.scroll(amount); }

    @Override public boolean key(ItogiView view, KeyEvent event) {
        return event.key() == InputConstants.KEY_ESCAPE && core.escape();
    }

    /** Adapts the screen view and the client store to the core. */
    static final class ViewHost implements StatsCore.Host {
        private final ItogiView view;

        ViewHost(ItogiView view) { this.view = view; }

        @Override public ItogiData.Match match() { return view.match(); }
        @Override public boolean lobby() { return view instanceof ItogiScreen s && s.lobbyStats(); }
        @Override public boolean teamMode() { return !lobby() && view.teamMode(); }
        @Override public void setTeamMode(boolean teams) { view.setTeamMode(teams); }
        @Override public UUID selectedPlayer() { return view.selectedPlayer(); }
        @Override public void selectPlayer(UUID id) { view.selectPlayer(id); }
        @Override public String selectedTeam() { return view.selectedTeam(); }
        @Override public void selectTeam(String id) { view.selectTeam(id); }
        @Override public ItogiData.Profile profile(UUID player) { return ItogiStore.profile(player); }
        @Override public String profileError(UUID player) { return ItogiStore.error(ItogiWire.Kind.PROFILE, player.toString()); }

        @Override public String itemName(String id) { return ObjectiveLabels.name(id); }

        @Override public int warning() { return view.theme().shade(0xFF8B442E, MenuTheme.Tone.WARNING); }

        @Override public boolean night() { return view.theme() != null && view.theme().night(); }

        @Override public String detailName(String kind, String id) {
            String bare = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
            String path = id.replace(':', '.');
            String[] prefixes = kind.equals("blocks_mined") ? new String[] {"block."}
                : kind.equals("mob_kills") ? new String[] {"entity."} : new String[] {"entity.", "block.", "item."};
            for (String prefix : prefixes) {
                String text = Component.translatable(prefix + path).getString();
                if (!text.equals(prefix + path)) return text;
            }
            return switch (bare) {
                case "fall" -> "Падение";
                case "drown" -> "Утопление";
                case "lava" -> "Лава";
                case "in_fire", "on_fire", "campfire" -> "Огонь";
                case "explosion", "player_explosion" -> "Взрыв";
                case "starve" -> "Голод";
                case "cactus" -> "Кактус";
                case "out_of_world" -> "Бездна";
                case "magic" -> "Магия";
                case "freeze" -> "Холод";
                case "fall_block", "anvil" -> "Падающий блок";
                case "arrow" -> "Стрела";
                case "mob_attack", "mob_attack_no_aggro" -> "Атака моба";
                case "player_attack" -> "Игрок";
                case "thrown", "indirect_magic" -> "Метательное";
                case "fireball", "unattributed_fireball" -> "Огненный шар";
                case "lightning_bolt" -> "Молния";
                case "wither" -> "Иссушение";
                case "sting" -> "Жало";
                case "generic" -> "Прочее";
                default -> bare.replace('_', ' ');
            };
        }

        @Override public void tooltip(String text) { view.tooltip(text); }
        @Override public boolean cellsLink() { return view instanceof ItogiScreen s && s.cellsLinkAllowed(); }
        @Override public void openCells() { view.openTab("cells"); }
        @Override public void showOnMap(java.util.List<UUID> players) {
            view.setTeamMode(false);
            MapPanel.focus(players);
            view.openTab("map");
        }
        @Override public int ink() { return view.ink(); }
        @Override public int muted() { return view.muted(); }
        @Override public int accent() { return view.accent(); }
        @Override public int card() { return view.card(); }
        @Override public int line() { return view.line(); }
        @Override public int paper() { return view.paper(); }
    }
}
