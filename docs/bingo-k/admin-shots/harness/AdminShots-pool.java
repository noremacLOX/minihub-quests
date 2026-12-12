package dev.minihub.questshud;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

public final class AdminShots implements ClientModInitializer {
    private int tick;
    private int step;
    private int wait;
    private final Path log = Path.of("admin-shots.log");
    private final List<String[]> script = new ArrayList<>();

    private void say(String line) {
        System.out.println("[SHOTS] " + line);
        try { Files.writeString(log, line + System.lineSeparator(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); } catch (Exception ignored) { }
    }

    private void add(String... parts) { script.add(parts); }

    @Override public void onInitializeClient() {
        try { Files.deleteIfExists(log); } catch (Exception ignored) { }
        add("command");
        add("open"); add("click", "224", "59");
        add("shot", "50-items-S-recent");                          // moved/recent markers, strength row
        add("click", "400", "137");                                // first row: move to tier A (S->A)
        add("shot", "51-items-S-after-move");
        add("click", "130", "91");                                 // tier A
        add("shot", "52-items-A-moved-marker");
        add("click", "487", "91"); add("type", "маяк");
        add("shot", "52b-items-A-moved-from-S-marker");
        add("click", "473", "137");                                // reset arrow of the moved row
        add("shot", "53-items-A-after-row-reset");
        add("key", "41");
        add("click", "196", "279");                                // strength: rarer
        add("shot", "60-variety-rarer");
        add("click", "466", "279");                                // reset history
        add("shot", "61-variety-history-reset");
        add("theme", "DARK");
        add("click", "50", "91");                                  // tier S
        add("shot", "62-dark-items-S");
        add("click", "130", "91");
        add("shot", "54-dark-items-A");
        add("quit");
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try { run(mc); } catch (Throwable t) { t.printStackTrace(); say("EXCEPTION " + t); mc.stop(); }
        });
    }

    private static double field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return ((Number) f.get(o)).doubleValue();
    }

    private void click(Minecraft mc, double cx, double cy) throws Exception {
        var screen = mc.gui.screen();
        double sx = field(screen, "left") + cx * field(screen, "scale");
        Field off = screen.getClass().getDeclaredField("CONTENT_OFFSET"); off.setAccessible(true);
        double sy = field(screen, "top") + (cy + ((Number) off.get(null)).doubleValue()) * field(screen, "scale");
        boolean used = screen.mouseClicked(new MouseButtonEvent(sx, sy, new MouseButtonInfo(1, 0)), false);
        screen.mouseReleased(new MouseButtonEvent(sx, sy, new MouseButtonInfo(1, 0)));
        say("click " + cx + "," + cy + " used=" + used);
    }

    private void run(Minecraft mc) throws Exception {
        tick++;
        if (wait > 0) { wait--; return; }
        if (mc.player == null || mc.level == null || step >= script.size()) return;
        var cmd = script.get(step);
        switch (cmd[0]) {
            case "command" -> { if (tick < 200) return; mc.getConnection().sendCommand("minihubquests admin"); wait = 60; }
            case "open" -> { var s = mc.gui.screen(); if (s == null || !s.getClass().getSimpleName().equals("AdminPanel")) { if (tick > 900) { say("panel never opened"); mc.stop(); } return; } say("panel open"); wait = 10; }
            case "click" -> { click(mc, Double.parseDouble(cmd[1]), Double.parseDouble(cmd[2])); wait = 40; }
            case "shot" -> { Screenshot.grab(mc.gameDirectory, cmd[1] + ".png", mc.gameRenderer.mainRenderTarget(), 1, c -> { }); say("shot " + cmd[1]); wait = 15; }
            case "theme" -> {
                var screen = mc.gui.screen();
                Field o = screen.getClass().getDeclaredField("options"); o.setAccessible(true);
                Object options = o.get(screen);
                Field t = options.getClass().getDeclaredField("theme"); t.setAccessible(true);
                Object dark = null;
                for (Object c : t.getType().getEnumConstants()) if (c.toString().equals(cmd[1])) dark = c;
                t.set(options, dark);
                say("theme " + dark); wait = 10;
            }
            case "type" -> { for (int cp : cmd[1].codePoints().toArray()) mc.gui.screen().charTyped(new net.minecraft.client.input.CharacterEvent(cp)); wait = 10; }
            case "key" -> { mc.gui.screen().keyPressed(new net.minecraft.client.input.KeyEvent(Integer.parseInt(cmd[1]), 0, 0)); wait = 10; }
            case "quit" -> { say("done"); mc.stop(); }
            default -> { }
        }
        step++;
    }
}
