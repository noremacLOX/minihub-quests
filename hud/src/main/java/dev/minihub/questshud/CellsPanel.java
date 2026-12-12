package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/** All-time Bingo cells over the whole archive (idea 18). Owner: task C. Tab id "cells". */
public final class CellsPanel implements ItogiPanel {
    private final StatsCellsCore core = new StatsCellsCore();

    @Override public String icon() { return "🧩"; }
    @Override public String title() { return "Клетки Бинго"; }

    @Override public void reset(ItogiView view) { core.reset(); }

    private String name(ItogiView view) {
        var id = view.selectedPlayer();
        if (id == null) return null;
        var match = view.match();
        if (match != null) for (var p : match.players()) if (p.id().equals(id)) return p.name();
        return null;
    }

    /** Request arg: selected player's uuid, or "" for the all-players summary. */
    private String arg(ItogiView view) {
        return name(view) == null || core.wantsAll() ? "" : view.selectedPlayer().toString();
    }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        var stats = new StatsPanel.ViewHost(view);
        core.draw(StatsCanvasMc.of(g, view.font()), new StatsCellsCore.Host() {
            @Override public ItogiData.CellStats cells() { return ItogiStore.cells(arg(view)); }
            @Override public String error() { return ItogiStore.error(ItogiWire.Kind.CELLS, arg(view)); }
            @Override public String playerName() { return name(view); }
            @Override public String itemName(String id) { return stats.itemName(id); }
            @Override public void tooltip(String text) { view.tooltip(text); }
            @Override public int ink() { return view.ink(); }
            @Override public int muted() { return view.muted(); }
            @Override public int accent() { return view.accent(); }
            @Override public int card() { return view.card(); }
            @Override public int line() { return view.line(); }
            @Override public int paper() { return view.paper(); }
        }, x, y, w, h, mouseX, mouseY);
    }

    @Override public boolean click(ItogiView view, double mouseX, double mouseY, int button) { return button == InputConstants.MOUSE_BUTTON_LEFT && core.click(mouseX, mouseY); }
    @Override public boolean scroll(ItogiView view, double mouseX, double mouseY, double amount) { return core.scroll(amount); }

    @Override public boolean key(ItogiView view, KeyEvent event) {
        if (event.key() == InputConstants.KEY_BACKSPACE) return core.backspace();
        return event.key() == InputConstants.KEY_ESCAPE && core.clear();
    }

    @Override public boolean chars(ItogiView view, CharacterEvent event) { return core.typed(event.codepoint()); }
}
