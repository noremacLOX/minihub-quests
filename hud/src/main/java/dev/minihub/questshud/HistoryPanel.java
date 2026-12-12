package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** History tab: all stored matches, open one to see its results (idea 7). Owner: task C. */
public final class HistoryPanel implements ItogiPanel {
    private final StatsHistoryCore core = new StatsHistoryCore();

    @Override public String icon() { return "📜"; }
    @Override public String title() { return "История"; }

    @Override public void reset(ItogiView view) { core.reset(); ItogiStore.refreshIndex(); }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        core.draw(StatsCanvasMc.of(g, view.font()), new StatsHistoryCore.Host() {
            @Override public ItogiData.Index index() { return ItogiStore.index(); }
            @Override public String error() { return ItogiStore.error(ItogiWire.Kind.INDEX, ""); }
            @Override public void open(String matchId) { view.openHistoryMatch(matchId); }
            @Override public String currentMatchId() { var m = view.match(); return m == null ? "" : m.id(); }
            @Override public void tooltip(String text) { view.tooltip(text); }
            @Override public int ink() { return view.ink(); }
            @Override public int muted() { return view.muted(); }
            @Override public int accent() { return view.accent(); }
            @Override public int card() { return view.card(); }
            @Override public int line() { return view.line(); }
            @Override public int paper() { return view.paper(); }
            @Override public boolean night() { return view.theme() != null && view.theme().night(); }
        }, x, y, w, h, mouseX, mouseY);
    }

    @Override public boolean click(ItogiView view, double mouseX, double mouseY, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && core.click(mouseX, mouseY);
    }

    @Override public boolean scroll(ItogiView view, double mouseX, double mouseY, double amount) { return core.scroll(amount); }
}
