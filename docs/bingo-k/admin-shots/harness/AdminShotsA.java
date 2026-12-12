package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

/** Scripted driver for the rebuilt admin panel: reads admin-script-a.txt (one command per line) from the run directory. */
public final class AdminShotsA implements ClientModInitializer {
    private int tick;
    private int step;
    private int wait;
    private List<String> script = List.of();
    private final Path log = Path.of("admin-shots-a.log");

    private void say(String line) {
        System.out.println("[SHOTS] " + line);
        try { Files.writeString(log, line + System.lineSeparator(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); } catch (Exception ignored) { }
    }

    @Override public void onInitializeClient() {
        try { Files.deleteIfExists(log); script = Files.readAllLines(Path.of("admin-script-a.txt")); } catch (Exception e) { script = List.of("quit"); }
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try { run(mc); } catch (Throwable t) { t.printStackTrace(); say("EXCEPTION " + t); mc.stop(); }
        });
    }

    private static Object get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static double num(Object o, String name) throws Exception { return ((Number) get(o, name)).doubleValue(); }

    private boolean click(Minecraft mc, double cx, double cy) throws Exception {
        var screen = mc.gui.screen();
        double scale = num(screen, "scale");
        Field off = screen.getClass().getDeclaredField("CONTENT_OFFSET"); off.setAccessible(true);
        double sx = num(screen, "left") + cx * scale;
        double sy = num(screen, "top") + (cy + ((Number) off.get(null)).doubleValue()) * scale;
        boolean used = screen.mouseClicked(new MouseButtonEvent(sx, sy, new MouseButtonInfo(1, 0)), false);
        screen.mouseReleased(new MouseButtonEvent(sx, sy, new MouseButtonInfo(1, 0)));
        say("click " + cx + "," + cy + " used=" + used);
        return used;
    }

    private void run(Minecraft mc) throws Exception {
        tick++;
        if (wait > 0) { wait--; return; }
        if (mc.player == null || mc.level == null || step >= script.size()) return;
        String line = script.get(step).strip();
        if (line.isEmpty() || line.startsWith("#")) { step++; return; }
        String[] cmd = line.split("\\s+", 3);
        switch (cmd[0]) {
            case "login" -> { if (tick < 200) return; wait = 20; }
            case "command" -> { mc.getConnection().sendCommand("minihubquests admin"); wait = 60; }
            case "open" -> {
                var s = mc.gui.screen();
                if (s == null || !s.getClass().getSimpleName().equals("AdminPanel")) { if (tick > 900) { say("panel never opened"); mc.stop(); } return; }
                say("panel open"); wait = 10;
            }
            case "close" -> { mc.gui.setScreen(null); wait = 10; }
            case "click" -> { var xy = cmd[1].split(","); click(mc, Double.parseDouble(xy[0]), Double.parseDouble(xy[1])); wait = 8; }
            case "section" -> {
                var screen = mc.gui.screen();
                Field kf = screen.getClass().getDeclaredField("kind"); kf.setAccessible(true);
                for (Object c : kf.getType().getEnumConstants()) if (c.toString().equals(cmd[1])) kf.set(screen, c);
                wait = 6;
            }
            case "key" -> { // key NAME [ctrl]
                var screen = mc.gui.screen();
                int code = (int) InputConstants.class.getField(cmd[1]).get(null);
                int mods = cmd.length > 2 && cmd[2].equals("ctrl") ? 64 : 0;
                boolean used = screen.keyPressed(new KeyEvent(code, 0, mods));
                say("key " + cmd[1] + " " + (cmd.length > 2 ? cmd[2] : "") + " used=" + used); wait = 10;
            }
            case "type" -> { // type text...
                var screen = mc.gui.screen();
                String text = line.substring(5);
                for (int cp : text.codePoints().toArray()) screen.charTyped(new CharacterEvent(cp));
                say("typed " + text); wait = 6;
            }
            case "wait" -> wait = Integer.parseInt(cmd[1]);
            case "shot" -> { Screenshot.grab(mc.gameDirectory, cmd[1] + ".png", mc.gameRenderer.mainRenderTarget(), 1, c -> { }); say("shot " + cmd[1]); wait = 15; }
            case "theme" -> {
                Class<?> hud = Class.forName("dev.minihub.questshud.QuestHud", true, mc.gui.screen().getClass().getClassLoader());
                Field sf = hud.getDeclaredField("sharedOptions"); sf.setAccessible(true);
                Object options = sf.get(null);
                Field t = options.getClass().getDeclaredField("theme"); t.setAccessible(true);
                Object pick = null;
                for (Object c : t.getType().getEnumConstants()) if (c.toString().equals(cmd[1])) pick = c;
                t.set(options, pick);
                say("theme " + pick); wait = 10;
            }
            case "dump" -> { // dump draft|saved|notice|modal
                var screen = mc.gui.screen();
                Object v = get(screen, cmd[1]);
                if (v != null && v.getClass().getSimpleName().equals("AdminDraft")) {
                    var m = v.getClass().getDeclaredMethod("json"); m.setAccessible(true);
                    v = m.invoke(v);
                }
                say("dump " + cmd[1] + " = " + v); wait = 2;
            }
            case "file" -> {
                Path p = Path.of("../../run/config/minihub-quests/" + cmd[1]);
                say("file " + cmd[1] + " = " + (Files.exists(p) ? Files.readString(p).replaceAll("\\s+", " ") : "MISSING")); wait = 2;
            }
            case "scroll" -> { // scroll x,y amount (positive = wheel up)
                var screen = mc.gui.screen();
                var xy = cmd[1].split(",");
                double scale = num(screen, "scale");
                Field off = screen.getClass().getDeclaredField("CONTENT_OFFSET"); off.setAccessible(true);
                double sx = num(screen, "left") + Double.parseDouble(xy[0]) * scale;
                double sy = num(screen, "top") + (Double.parseDouble(xy[1]) + ((Number) off.get(null)).doubleValue()) * scale;
                boolean used = screen.mouseScrolled(sx, sy, 0, Double.parseDouble(cmd[2]));
                say("scroll " + cmd[1] + " " + cmd[2] + " used=" + used); wait = 6;
            }
            case "drag" -> { // drag x,y x2,y2
                var screen = mc.gui.screen();
                double scale = num(screen, "scale");
                Field off = screen.getClass().getDeclaredField("CONTENT_OFFSET"); off.setAccessible(true);
                double o = ((Number) off.get(null)).doubleValue();
                var a = cmd[1].split(","); var b = cmd[2].split(",");
                double ax = num(screen, "left") + Double.parseDouble(a[0]) * scale, ay = num(screen, "top") + (Double.parseDouble(a[1]) + o) * scale;
                double bx = num(screen, "left") + Double.parseDouble(b[0]) * scale, by = num(screen, "top") + (Double.parseDouble(b[1]) + o) * scale;
                boolean down = screen.mouseClicked(new MouseButtonEvent(ax, ay, new MouseButtonInfo(1, 0)), false);
                boolean moved = screen.mouseDragged(new MouseButtonEvent(bx, by, new MouseButtonInfo(1, 0)), bx - ax, by - ay);
                screen.mouseReleased(new MouseButtonEvent(bx, by, new MouseButtonInfo(1, 0)));
                say("drag down=" + down + " moved=" + moved); wait = 6;
            }
            case "chat" -> { mc.getConnection().sendCommand(line.substring(5)); wait = 30; }
            case "inv" -> {
                for (var st : mc.player.getInventory()) {
                    if (st.isEmpty()) continue;
                    say("item " + st.getItem() + " x" + st.getCount() + (st.is(net.minecraft.world.item.Items.FILLED_MAP) ? " DECO=" + st.get(net.minecraft.core.component.DataComponents.MAP_DECORATIONS) + " ID=" + st.get(net.minecraft.core.component.DataComponents.MAP_ID) : ""));
                }
                wait = 2;
            }
            case "quit" -> { say("done"); mc.stop(); }
            default -> say("unknown command " + line);
        }
        step++;
    }
}
