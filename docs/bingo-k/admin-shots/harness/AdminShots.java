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
        add("login");
        add("itogi", "t70new", "stats"); add("drill", "coins"); add("shot", "91-coins-ledger-running-balance-light");
        add("theme", "DARK");
        add("itogi", "t70new", "stats"); add("drill", "coins"); add("shot", "92-coins-ledger-running-balance-dark");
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
            case "dump" -> {
                Class<?> k = Class.forName("dev.minihub.questshud.ObjectiveLabels", true, Class.forName("dev.minihub.questshud.ItogiScreen").getClassLoader());
                var nm = k.getDeclaredMethod("name", String.class); nm.setAccessible(true);
                var ic = k.getDeclaredMethod("icon", String.class); ic.setAccessible(true);
                for (String id : new String[] {"minecraft:coal", "minecraft:story/iron_tools", "minecraft:adventure/adventuring_time", "yet-another-minecraft-bingo:challenge/stat_custom_deaths", "yet-another-minecraft-bingo:challenge/stat_custom_ride_boat", "yet-another-minecraft-bingo:challenge/never_get_kelp", "minecraft:dead_bush", "minihub_test:challenge/waves_300", "yet-another-minecraft-bingo:simplified/one_of_banner", "yet-another-minecraft-bingo:challenge/stat_killed_zombie"})
                    say("fallback (no label) " + id + " -> " + nm.invoke(null, id) + " | " + ic.invoke(null, id));
                wait = 5;
            }
            case "clickrow" -> {
                var screen = mc.gui.screen();
                Field pf = screen.getClass().getDeclaredField("panels"); pf.setAccessible(true);
                Object history = ((Object[]) pf.get(screen))[Integer.parseInt(cmd[1])];
                Field cf = history.getClass().getDeclaredField("core"); cf.setAccessible(true);
                Object core = cf.get(history);
                Field hf = core.getClass().getDeclaredField("hits"); hf.setAccessible(true);
                double fxv = field(screen, "fx"), fyv = field(screen, "fy"), fs = field(screen, "fScale");
                boolean done = false;
                for (Object hit : new ArrayList<>((List<?>) hf.get(core))) {
                    Field wf = hit.getClass().getDeclaredField("w"); wf.setAccessible(true);
                    Field xf = hit.getClass().getDeclaredField("x"); xf.setAccessible(true);
                    Field yf = hit.getClass().getDeclaredField("y"); yf.setAccessible(true);
                    Field hh = hit.getClass().getDeclaredField("h"); hh.setAccessible(true);
                    if (((Number) wf.get(hit)).intValue() > 60 || ((Number) wf.get(hit)).intValue() < 30) continue;
                    double lx = ((Number) xf.get(hit)).doubleValue() - 300, ly = ((Number) yf.get(hit)).doubleValue() + ((Number) hh.get(hit)).doubleValue() / 2;
                    double sx = fxv + lx * fs, sy = fyv + ly * fs;
                    boolean used = screen.mouseClicked(new MouseButtonEvent(sx, sy, new MouseButtonInfo(1, 0)), false);
                    say("history row click at logical " + lx + "," + ly + " screen " + sx + "," + sy + " used=" + used);
                    done = true; break;
                }
                if (!done) say("no history row hit found");
                wait = 80;
            }
            case "report" -> {
                var screen = mc.gui.screen();
                Field af = screen.getClass().getDeclaredField("activeId"); af.setAccessible(true);
                Field bf = screen.getClass().getDeclaredField("backToHistory"); bf.setAccessible(true);
                Field mf = screen.getClass().getDeclaredField("matchId"); mf.setAccessible(true);
                say("after click: activeTab=" + af.get(screen) + " backToHistory=" + bf.get(screen) + " matchId=" + mf.get(screen));
                wait = 5;
            }
            case "login" -> { if (tick < 200) return; wait = 20; }
            case "itogi" -> {
                Class<?> k = Class.forName("dev.minihub.questshud.ItogiScreen");
                java.lang.reflect.Method m = k.getMethod("open", Minecraft.class, String.class, String.class);
                m.invoke(null, mc, cmd[1], cmd[2]);
                wait = 80;
            }
            case "drill" -> {
                String drillKey = cmd.length > 1 ? cmd[1] : "cells";
                var screen = mc.gui.screen();
                Field pf = screen.getClass().getDeclaredField("panels"); pf.setAccessible(true);
                Object stats = ((Object[]) pf.get(screen))[1];
                Field cf = stats.getClass().getDeclaredField("core"); cf.setAccessible(true);
                Object core = cf.get(stats);
                var m = core.getClass().getDeclaredMethod("detail", String.class); m.setAccessible(true);
                m.invoke(core, drillKey);
                say("drill " + drillKey); wait = cmd.length > 1 && cmd[1].equals("average") ? 80 : 20;
            }
            case "command" -> { if (tick < 200) return; mc.getConnection().sendCommand("minihubquests admin"); wait = 60; }
            case "open" -> { var s = mc.gui.screen(); if (s == null || !s.getClass().getSimpleName().equals("AdminPanel")) { if (tick > 900) { say("panel never opened"); mc.stop(); } return; } say("panel open"); wait = 10; }
            case "click" -> { click(mc, Double.parseDouble(cmd[1]), Double.parseDouble(cmd[2])); wait = 40; }
            case "shot" -> { Screenshot.grab(mc.gameDirectory, cmd[1] + ".png", mc.gameRenderer.mainRenderTarget(), 1, c -> { }); say("shot " + cmd[1]); wait = 15; }
            case "theme" -> {
                Class<?> hud = Class.forName("dev.minihub.questshud.QuestHud", true, mc.gui.screen().getClass().getClassLoader());
                Field sf = hud.getDeclaredField("sharedOptions"); sf.setAccessible(true);
                Object options = sf.get(null);
                Field t = options.getClass().getDeclaredField("theme"); t.setAccessible(true);
                Object dark = null;
                for (Object c : t.getType().getEnumConstants()) if (c.toString().equals(cmd[1])) dark = c;
                t.set(options, dark);
                say("theme " + dark); wait = 10;
            }
            case "quit" -> { say("done"); mc.stop(); }
            default -> { }
        }
        step++;
    }
}
