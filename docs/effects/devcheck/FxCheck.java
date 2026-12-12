package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.*;

/** Dev-only remote control for the effects feature (copy into hud/src/main/java and add as a client entrypoint; never committed there). */
public final class FxCheck implements ClientModInitializer {
    private Path ctl, out, shots;
    private int cursor, wait;
    private final List<Runnable> later = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        Path dir = Path.of(System.getProperty("user.dir"));
        ctl = dir.resolve("ctl.txt");
        out = dir.resolve("ctl.out");
        shots = Path.of(System.getProperty("fx.shots", dir.resolve("shots").toString()));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((m, overlay) -> log("MSG " + m.getString()));
        log("fxcheck ready dir=" + dir);
    }

    private void log(String s) {
        try { Files.writeString(out, s + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (Exception ignored) {}
    }

    private void tick(Minecraft mc) {
        if (!later.isEmpty()) { var l = new ArrayList<>(later); later.clear(); l.forEach(Runnable::run); }
        if (wait > 0) { wait--; return; }
        try {
            if (!Files.exists(ctl)) return;
            var lines = Files.readAllLines(ctl);
            while (cursor < lines.size()) {
                String line = lines.get(cursor++).trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                try { run(mc, line); } catch (Throwable e) { log("ERR " + line + " : " + e); }
                if (wait > 0) return;
            }
        } catch (Exception e) { log("ERR io " + e); }
    }

    private void run(Minecraft mc, String line) throws Exception {
        String[] p = line.split("\s+", 2);
        String arg = p.length > 1 ? p[1] : "";
        switch (p[0]) {
            case "wait" -> wait = Integer.parseInt(arg);
            case "cmd" -> mc.getConnection().sendCommand(arg);
            case "key" -> {
                int code = arg.equalsIgnoreCase("ESC") ? InputConstants.KEY_ESCAPE : arg.equalsIgnoreCase("K") ? InputConstants.KEY_K : arg.charAt(0);
                long w = mc.getWindow().handle();
                mc.keyboardHandler.keyPress(w, 1, new KeyEvent(code, 0, 0));
                later.add(() -> mc.keyboardHandler.keyPress(w, 0, new KeyEvent(code, 0, 0)));
            }
            // click in logical window coordinates (the 568 x 315 content space of the effect screens)
            case "lclick" -> {
                String[] xy = arg.split(" ");
                var f = WindowFrame.of(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
                double gx = f.x() + Double.parseDouble(xy[0]) * f.scale();
                double gy = f.y() + (Double.parseDouble(xy[1]) + EffectUi.CONTENT_OFFSET) * f.scale();
                var s = mc.gui.screen();
                if (s != null) {
                    boolean r = s.mouseClicked(new MouseButtonEvent(gx, gy, new MouseButtonInfo(1, 0)), false);
                    s.mouseReleased(new MouseButtonEvent(gx, gy, new MouseButtonInfo(1, 0)));
                    log("lclick " + arg + " -> " + r);
                }
            }
            case "ldrag" -> {
                String[] xy = arg.split(" ");
                var f = WindowFrame.of(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
                double gx = f.x() + Double.parseDouble(xy[0]) * f.scale();
                double gy = f.y() + (Double.parseDouble(xy[1]) + EffectUi.CONTENT_OFFSET) * f.scale();
                var s = mc.gui.screen();
                if (s != null) s.mouseDragged(new MouseButtonEvent(gx, gy, new MouseButtonInfo(1, 0)), 1, 1);
            }
            case "click" -> {
                String[] xy = arg.split(" ");
                var s = mc.gui.screen();
                if (s != null) log("click -> " + s.mouseClicked(new MouseButtonEvent(Double.parseDouble(xy[0]), Double.parseDouble(xy[1]), new MouseButtonInfo(1, 0)), false));
            }
            // click at screenshot pixel coordinates
            case "px" -> {
                String[] xy = arg.split(" ");
                double k = mc.getWindow().getGuiScale();
                var s = mc.gui.screen();
                if (s != null) {
                    var ev = new MouseButtonEvent(Double.parseDouble(xy[0]) / k, Double.parseDouble(xy[1]) / k, new MouseButtonInfo(1, 0));
                    log("px -> " + s.mouseClicked(ev, false) + " scale=" + k);
                    s.mouseReleased(ev);
                }
            }
            case "pxb" -> {
                String[] xy = arg.split(" ");
                double k = mc.getWindow().getGuiScale();
                var s = mc.gui.screen();
                if (s != null) {
                    var ev = new MouseButtonEvent(Double.parseDouble(xy[1]) / k, Double.parseDouble(xy[2]) / k, new MouseButtonInfo(Integer.parseInt(xy[0]), 0));
                    log("pxb button=" + ev.button() + " -> " + s.mouseClicked(ev, false));
                    s.mouseReleased(ev);
                }
            }
            case "act" -> {
                String[] a = arg.split(" ");
                var kind = dev.minihub.questwire.JournalAction.Kind.valueOf(a[0]);
                if (mc.gui.screen() instanceof JournalScreen j) {
                    net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.minihub.questwire.JournalAction(j.view(), kind, a[1], ""));
                    log("act sent " + arg);
                } else log("act: no journal");
            }
            case "tryon" -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.minihub.questwire.EffectWire.TryOn(arg.equals("-") ? "" : arg));
            case "submitgen" -> {
                int[] px = new int[256];
                for (int i = 0; i < 256; i++) px[i] = ((i % 16 + i / 16) % 2 == 0) ? 0xFF3FA7D6 : 0xFFFFD35E;
                byte[] png = dev.minihub.questwire.EffectPng.encode(new dev.minihub.questwire.EffectPng.Strip(1, px));
                var def = new dev.minihub.questwire.EffectDef("c_00000000", arg, dev.minihub.questwire.EffectDef.Kind.TEXTURE, 1, 6, "", -1,
                    dev.minihub.questwire.EffectDef.Motion.DEFAULT.with(dev.minihub.questwire.EffectDef.Preset.HALO), dev.minihub.questwire.EffectDef.Sound.NONE, 0, false, "", 1, "");
                net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.minihub.questwire.EffectWire.Submit(def, png));
            }
            case "cam" -> mc.options.setCameraType(net.minecraft.client.CameraType.values()[Integer.parseInt(arg)]);
            case "adm" -> {
                String[] a = arg.split(" ");
                EffectClient.send(new dev.minihub.questwire.EffectWire.AdminEdit(dev.minihub.questwire.EffectWire.Action.valueOf(a[0]), a[1],
                    null, new byte[0], a.length > 4 ? a[4] : "", Integer.parseInt(a[2]), Boolean.parseBoolean(a[3])));
            }
            case "type" -> { var s = mc.gui.screen(); if (s != null) for (char c : arg.toCharArray()) s.charTyped(new CharacterEvent(c)); }
            case "fields" -> {
                var s = mc.gui.screen();
                if (s != null) for (String n : new String[]{"left", "top", "scale"}) {
                    var f = s.getClass().getDeclaredField(n); f.setAccessible(true);
                    log("field " + n + "=" + f.get(s));
                }
            }
            case "state" -> log("state screen=" + (mc.gui.screen() == null ? "null" : mc.gui.screen().getClass().getSimpleName())
                + " defs=" + EffectClient.defs().size() + " auras=" + AuraManager.count() + " tryOn=" + EffectClient.tryOnId
                + " particles=[" + mc.particleEngine.countParticles() + "] pos=" + (mc.player == null ? "-" : mc.player.blockPosition()));
            case "shot" -> {
                final String name = arg;
                Screenshot.grab(mc, false);
                var dir = Path.of(System.getProperty("user.dir"), "screenshots");
                int[] left = {60};
                Runnable[] task = new Runnable[1];
                task[0] = () -> {
                    try {
                        File[] fs = dir.toFile().listFiles((d, n) -> n.endsWith(".png"));
                        if (fs != null && fs.length > 0) {
                            File newest = Arrays.stream(fs).max(Comparator.comparingLong(File::lastModified)).get();
                            if (System.currentTimeMillis() - newest.lastModified() < 6000) {
                                Files.createDirectories(shots);
                                Files.copy(newest.toPath(), shots.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
                                log("shot " + name + " ok");
                                return;
                            }
                        }
                    } catch (Exception e) { log("ERR shot " + e); }
                    if (--left[0] > 0) later.add(task[0]);
                };
                int[] delay = {10};
                Runnable[] d = new Runnable[1];
                d[0] = () -> { if (--delay[0] > 0) later.add(d[0]); else task[0].run(); };
                later.add(d[0]);
                wait = 14;
            }
            default -> log("unknown " + line);
        }
    }
}
