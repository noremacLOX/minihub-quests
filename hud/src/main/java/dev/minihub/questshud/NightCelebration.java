package dev.minihub.questshud;

import dev.minihub.questwire.EngineWire;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Client-only celebration. Never changes the ranking or pays rewards. */
final class NightCelebration {
    private NightCelebration() {}
    private record Step(String label, int color, int place) {}
    private static List<Step> podium = List.of();
    private static long born;
    private static int fanfare;

    static void clear() {
        podium = List.of();
        fanfare = 0;
    }

    static void play(int sound) {
        fanfare = sound == 2 ? 6 : 0;
        var event = switch (sound) {
            case 1 -> SoundEvents.BELL_BLOCK;
            case 2 -> SoundEvents.NOTE_BLOCK_BELL.value();
            case 3 -> SoundEvents.CAT_AMBIENT_BABY.value();
            default -> SoundEvents.EXPERIENCE_ORB_PICKUP;
        };
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, sound == 2 ? .75f : 1f, .65f));
    }

    static void tick(Minecraft client) {
        if (fanfare == 0) return;
        if (--fanfare % 3 == 0) client.getSoundManager().play(SimpleSoundInstance.forUI(
            SoundEvents.NOTE_BLOCK_BELL.value(), fanfare == 0 ? 1.5f : 1f, .65f));
    }

    static void finish(EngineWire.State state) {
        var list = new ArrayList<Step>();
        for (var p : state.places()) {
            if (p.place() < 1 || p.place() > 3) continue;
            for (var t : state.teams()) if (t.key().equals(p.team()))
                list.add(new Step(t.name(), 0xFF000000 | t.rgb(), p.place()));
        }
        list.sort(Comparator.comparingInt(Step::place));
        podium = List.copyOf(list);
        born = System.nanoTime();
    }

    static boolean dismiss() {
        if (podium.isEmpty() || System.nanoTime() - born >= 4_000_000_000L || !EngineClient.phase(EngineWire.PHASE_OVER)) return false;
        podium = List.of();
        return true;
    }

    static boolean draw(GuiGraphicsExtractor g, Minecraft client, int fx) {
        if (podium.isEmpty()) return false;
        float age = (System.nanoTime() - born) / 1e9f;
        if (age >= 4 || !EngineClient.phase(EngineWire.PHASE_OVER)) {
            podium = List.of();
            return false;
        }
        int w = client.getWindow().getGuiScaledWidth(), h = client.getWindow().getGuiScaledHeight();
        int x = w / 2, y = h / 2;
        g.pose().pushMatrix();
        float scale = Math.min(1, Math.min(w / 294f, h / 172f));
        g.pose().translate(x, y).scale(scale).translate(-x, -y);
        NightKit.card(g, x - 139, y - 70, 278, 140, NightShell.NIGHT_BG);
        var first = podium.getFirst();
        String caption = first.label() + " победили!";
        g.text(client.font, caption, x - client.font.width(caption) / 2, y - 57, first.color(), false);
        particles(g, x, y - 8, first.color(), fx, age);
        for (var step : podium) {
            int dx = step.place() == 1 ? 0 : step.place() == 2 ? -86 : 86;
            int top = y + 3 + (step.place() - 1) * 11;
            NightKit.card(g, x + dx - 41, top, 82, y + 59 - top, NightShell.RAISE);
            g.fill(x + dx - 39, top + 2, x + dx + 39, top + 5, step.color());
            String label = NightKit.fit(client.font, step.label(), 76);
            int jump = fx == 0 ? (int) (9 * Math.abs(Math.sin(age * 5 + step.place()))) : 0;
            g.text(client.font, label, x + dx - client.font.width(label) / 2, top - 13 - jump, step.color(), false);
            g.text(client.font, "#" + step.place(), x + dx - 6, top + 12, NightShell.INK, false);
        }
        if (client.gui.screen() != null) {
            String hint = "Нажми, чтобы перейти к итогам";
            g.text(client.font, hint, x - client.font.width(hint) / 2, y + 72, NightShell.INK, true);
        }
        g.pose().popMatrix();
        return true;
    }

    static void preview(GuiGraphicsExtractor g, Font f, int x, int y, int fx) {
        float age = (System.nanoTime() / 1_000_000L % 4000) / 1000f;
        NightKit.card(g, x - 90, y - 60, 180, 90, NightShell.NIGHT_BG);
        particles(g, x, y - 8, NightShell.SKY, fx, age);
        int jump = fx == 0 ? (int) (9 * Math.abs(Math.sin(age * 5))) : 0;
        g.text(f, "БИНГО!", x - f.width("БИНГО!") / 2, y - jump, NightShell.GOLD, false);
        g.fill(x - 30, y + 13, x + 30, y + 24, NightShell.SKY);
    }

    private static void particles(GuiGraphicsExtractor g, int x, int y, int color, int fx, float age) {
        if (fx == 1) {
            for (int i = 0; i < 36; i++) {
                float t = (age + i / 12 * .31f) % 1;
                double angle = i * Math.PI / 6;
                int px = x + (i / 12 - 1) * 50 + (int) (23 * t * Math.cos(angle));
                int py = y - 22 + (int) (23 * t * Math.sin(angle) + 10 * t * t);
                g.fill(px, py, px + 2, py + 2, i % 3 == 0 ? NightShell.INK : color);
            }
        } else if (fx == 2) {
            for (int i = 0; i < 26; i++) {
                int px = x - 78 + i * 41 % 155, py = y - 46 + (int) (65 * (age + i * .73f)) % 75;
                g.fill(px, py, px + 4, py + 5, NightShell.GOLD);
                g.fill(px + 1, py + 1, px + 2, py + 3, NightShell.INK);
            }
        } else if (fx == 3 && age % .85f < .38f) {
            for (int i = 0; i < 36; i++) {
                int px = x + 10 - i + (i >= 16 ? 12 : 0);
                g.fill(px - 1, y - 45 + i, px + 5, y - 43 + i, NightShell.SKY);
                g.fill(px, y - 45 + i, px + 3, y - 44 + i, NightShell.INK);
            }
        }
    }
}
