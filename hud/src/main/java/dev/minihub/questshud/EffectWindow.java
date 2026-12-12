package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Screen in the shared admin window frame with logical coordinates: close cross and back arrow hang above the corner,
 * controls come from {@link AdminUi}. Subclasses draw in {@link #content} (content space, top y=50) and handle raw input.
 * Night theme: the journal's shell instead ({@link NightShell}): rail with a "‹ parent" back row and the window's own
 * tabs, top bar with chip, title and close, footer with hint and status; same rectangle as the journal.
 */
abstract class EffectWindow extends Screen {
    protected float scale = 1;
    protected float left;
    protected float top;
    protected final AdminUi ui = new AdminUi();
    protected double mx;
    protected double my;

    EffectWindow(String title) { super(Component.literal(title)); }

    protected abstract String heading();
    protected abstract void content(GuiGraphicsExtractor g);
    /** Raw clicks the toolkit did not take (canvas and so on), in content space. */
    protected abstract boolean click(double x, double y, int button);
    /** True when the click is swallowed before the toolkit sees it (modal windows). */
    protected boolean blocks(double x, double y) { return false; }
    protected boolean key(KeyEvent event) { return false; }
    protected boolean released(double x, double y) { return false; }
    protected boolean dragged(double x, double y) { return false; }
    /** Back arrow and Esc. */
    protected void back() { onClose(); }
    /** Close cross. */
    protected void closeAll() { minecraft.gui.setScreen(null); }

    // ---- night shell hooks ----
    protected static final String BACK = NightShell.BACK;
    /** Label of the back row (the window this one returns to). */
    protected String backLabel() { return "Назад"; }
    /** Rail items under the back row (the window's tabs); none by default. */
    protected List<NightShell.Item> railTabs() { return List.of(); }
    protected String railActive() { return null; }
    /** A rail tab was clicked. */
    protected void railClick(String id) { }
    protected NightShell.Chip chip() { return new NightShell.Chip("АДМИНКА", NightShell.GOLD); }
    /** Top bar title; the frame title of the other themes by default. */
    protected String nightTitle() { return heading(); }
    protected String footerHint() { return "Esc: назад"; }
    protected String footerStatus() { return ""; }
    protected int footerColor() { return NightShell.MUTED; }

    protected static boolean night() { return WindowArt.night(); }

    private List<NightShell.Item> railItems() {
        var list = new java.util.ArrayList<NightShell.Item>();
        list.add(NightShell.back(backLabel()));
        list.addAll(railTabs());
        return list;
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        super.removed();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    protected void init() {
        minecraft.textInputManager().startTextInput(this); // 26.3: no chars reach the screen without it
        var frame = WindowFrame.shell(width, height); // night: the journal's rail shell, same rectangle
        scale = (float) frame.scale();
        left = (float) frame.x();
        top = (float) frame.y();
    }

    private double lx(double x) { return (x - left) / scale; }
    private double py(double y) { return (y - top) / scale; }
    private double ly(double y) { return py(y) - EffectUi.CONTENT_OFFSET; }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        var options = QuestHud.options();
        WindowArt.backdrop(g, options == null ? MenuTheme.LIGHT : options.theme(), width, height, 0x59170F0A, 0x80100D09);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        var options = QuestHud.options();
        MenuTheme theme = options == null ? MenuTheme.LIGHT : options.theme();
        double x = lx(mouseX);
        double y = py(mouseY);
        mx = x;
        my = y - EffectUi.CONTENT_OFFSET;
        g.pose().pushMatrix();
        g.pose().translate(left, top).scale(scale);
        ui.begin(g, font, theme, mx, my);
        if (theme.night()) {
            NightShell.window(g, font, EffectUi.WIDTH, WindowFrame.H);
            NightShell.header(g, font, EffectUi.WIDTH, chip(), nightTitle(), false, NightShell.closeBox(EffectUi.WIDTH).x() - 8, (int) x, (int) y);
            NightShell.rail(g, font, WindowFrame.H, railItems(), railActive(), (int) x, (int) y);
            AdminUi.footer(g, font, EffectUi.WIDTH, WindowFrame.H, footerHint(), footerStatus(), footerColor());
            ui.dimX0 = -NightShell.RAIL;
            ui.dimY0 = -EffectUi.CONTENT_OFFSET;
            ui.dimX1 = EffectUi.WIDTH;
            ui.dimY1 = WindowFrame.H + NightShell.FOOT - EffectUi.CONTENT_OFFSET;
        } else {
            EffectUi.frame(g, theme);
            String title = heading();
            int titleLeft = (EffectUi.WIDTH - Math.round(font.width(title) * 1.8f)) / 2;
            ui.text(title, titleLeft + 1, 10, 1.8f, 0xFF301C11);
            ui.text(title, titleLeft, 9, 1.8f, ui.title());
            PullTabs.drawTop(g, theme, 0, 0, EffectUi.WIDTH, "close", (int) x, (int) y);
            PullTabs.drawTopBack(g, theme, 0, 0, EffectUi.WIDTH, (int) x, (int) y);
        }
        g.pose().translate(0, EffectUi.CONTENT_OFFSET);
        content(g);
        g.pose().popMatrix();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT && event.button() != InputConstants.MOUSE_BUTTON_RIGHT) {
            return super.mouseClicked(event, doubleClick);
        }
        double x = lx(event.x());
        double panelY = py(event.y());
        double y = panelY - EffectUi.CONTENT_OFFSET;
        ui.shiftHeld = event.hasShiftDown();
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (night()) {
                if (NightShell.closeBox(EffectUi.WIDTH).contains(x, panelY)) { closeAll(); return true; }
                String hit = NightShell.hitRail(WindowFrame.H, railItems(), x, panelY);
                if (BACK.equals(hit)) { back(); return true; }
                if (hit != null) { railClick(hit); return true; }
            } else {
                if (PullTabs.hitTop(0, 0, EffectUi.WIDTH, x, panelY)) { closeAll(); return true; }
                if (PullTabs.hitTopBack(0, 0, EffectUi.WIDTH, x, panelY)) { back(); return true; }
            }
            if (blocks(x, y)) return true;
            if (ui.click(x, y)) return true;
        }
        if (click(x, y, event.button())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return released(lx(event.x()), ly(event.y())) || super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return dragged(lx(event.x()), ly(event.y())) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (key(event)) return true;
        if (event.key() == InputConstants.KEY_ESCAPE) { back(); return true; }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (ui.focused()) return ui.typed(event.codepoint());
        return super.charTyped(event);
    }
}
