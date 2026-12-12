package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Draws the "share the results" picture (idea 15) with plain Java2D. No game classes: safe off the render thread. */
final class ExportPicture {
    static final int W = 960, H = 540;
    private ExportPicture() {}

    private static String family;
    /** First installed family that has Cyrillic, pixel-ish monospace preferred; Dialog is the logical fallback. */
    private static synchronized String family() {
        if (family == null) {
            family = "Dialog";
            for (String f : new String[]{"Consolas", "DejaVu Sans Mono", "Courier New", "Monospaced"}) {
                if (new Font(f, Font.PLAIN, 12).canDisplayUpTo("Победа") < 0 && !new Font(f, Font.PLAIN, 12).getFamily().equals("Dialog")) { family = f; break; }
            }
        }
        return family;
    }

    static BufferedImage render(ItogiData.Match m) { return render(m, null); }

    /** With a summary the picture grows downwards by a block with the match facts and the key moments. */
    static BufferedImage render(ItogiData.Match m, SummaryCore.Result summary) {
        var base = render0(m);
        if (summary == null) return base;
        int rows = 3 + summary.moments().size();
        int extra = 24 + rows * 26 + 10;
        var img = new BufferedImage(W, H + extra, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0x16171B));
            g.fillRect(0, 0, W, H + extra);
            g.drawImage(base, 0, 0, null);
            g.setColor(Color.BLACK);
            g.fillRect(14, H - 20, W - 28, extra + 6);
            g.setColor(new Color(0x292B31));
            g.fillRect(17, H - 17, W - 34, extra);
            int y = H + 8;
            g.setFont(new Font(family(), Font.BOLD, 20));
            g.setColor(new Color(0xF1F2F5));
            g.drawString("Сводка", 40, y);
            y += 28;
            g.setFont(new Font(family(), Font.PLAIN, 17));
            var sb = new StringBuilder();
            for (var f : summary.facts()) {
                if (f.label().equals("Победитель") || f.label().equals("Как победили")) continue;
                if (sb.length() > 0) sb.append(" · ");
                sb.append(f.label()).append(": ").append(f.value());
            }
            g.setColor(new Color(0xBBBFCA));
            g.drawString(clip(g, sb.toString(), W - 80), 40, y);
            y += 26;
            for (var f : summary.facts()) {
                if (!f.label().equals("Как победили")) continue;
                g.setColor(new Color(0xF1F2F5));
                g.drawString(clip(g, "Победа: " + summary.winnerName() + " · " + f.value(), W - 80), 40, y);
                y += 26;
            }
            for (var mo : summary.moments()) {
                String head = mo.title() + " · ";
                g.setColor(new Color(0xF5C542));
                g.drawString(head, 40, y);
                g.setColor(new Color(0xF1F2F5));
                int hw = g.getFontMetrics().stringWidth(head);
                g.drawString(clip(g, mo.text() + " · " + NominationsCore.clock(mo.t()), W - 80 - hw), 40 + hw, y);
                y += 26;
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    private static BufferedImage render0(ItogiData.Match m) {
        var img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            paint(g, m);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static void paint(Graphics2D g, ItogiData.Match m) {
        g.setColor(new Color(0x16171B));
        g.fillRect(0, 0, W, H);
        g.setColor(Color.BLACK);
        g.fillRect(14, 14, W - 28, H - 28);
        g.setColor(new Color(0x292B31));
        g.fillRect(17, 17, W - 34, H - 34);

        var all = NominationsCore.entries(m, false);
        boolean teamMatch = m.teams() != null && m.players().stream().anyMatch(p -> p.teamId() != null && !p.teamId().isEmpty())
            && m.teams().size() < m.players().size();
        var podium = NominationsCore.podium(teamMatch ? NominationsCore.entries(m, true) : all);
        String date = DateTimeFormatter.ofPattern("dd.MM").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(m.startedAt()));
        Font title = new Font(family(), Font.BOLD, 30);
        g.setFont(title);
        g.setColor(new Color(0xF1F2F5));
        g.drawString("MiniHub Бинго · " + date, 40, 66);
        if (!podium.isEmpty()) {
            String win = "Победа · " + podium.get(0).name();
            g.setColor(new Color(podium.get(0).color()));
            g.drawString(win, W - 40 - g.getFontMetrics().stringWidth(win), 66);
        }

        int mapX = 40, mapY = 88, mapSize = 400;
        drawMap(g, m, mapX, mapY, mapSize);

        int rx = mapX + mapSize + 36, ry = mapY + 8;
        g.setFont(new Font(family(), Font.BOLD, 22));
        Color[] medal = {new Color(0xF5C542), new Color(0xC9CED8), new Color(0xCD7F32)};
        for (int i = 0; i < podium.size(); i++) {
            var e = podium.get(i);
            int cy = ry + 28 + i * 40;
            g.setColor(medal[i]);
            g.fillOval(rx, cy - 20, 26, 26);
            g.setColor(new Color(0x22242A));
            g.setFont(new Font(family(), Font.BOLD, 16));
            g.drawString(Integer.toString(i + 1), rx + 8, cy - 1);
            g.setFont(new Font(family(), Font.BOLD, 22));
            g.setColor(new Color(e.color()));
            g.drawString(clip(g, e.name(), W - 40 - (rx + 38)), rx + 38, cy);
        }
        int ly = ry + 28 + 3 * 40 + 20;
        g.setFont(new Font(family(), Font.BOLD, 20));
        List<String[]> lines = new ArrayList<>();
        for (var n : NominationsCore.nominations(all)) {
            if (lines.size() >= 4) break;
            lines.add(new String[]{n.title(), NominationsCore.names(n.winners()), Integer.toString(n.winners().get(0).color())});
        }
        for (var l : lines) {
            g.setColor(new Color(0xF1F2F5));
            String s = l[0] + " · ";
            g.drawString(s, rx, ly);
            g.setColor(new Color(Integer.parseInt(l[2])));
            g.drawString(clip(g, l[1], W - 40 - rx - g.getFontMetrics().stringWidth(s)), rx + g.getFontMetrics().stringWidth(s), ly);
            ly += 34;
        }
        int cells = podium.isEmpty() ? 0 : podium.get(0).cells();
        if (m.goal() != null && m.goal().matches("\\d+")) cells = Integer.parseInt(m.goal());
        g.setFont(new Font(family(), Font.PLAIN, 19));
        g.setColor(new Color(0xBBBFCA));
        String foot = NominationsCore.clock(m.durationSec()) + " · " + m.players().size() + " "
            + NominationsCore.plural(m.players().size(), "игрок", "игрока", "игроков") + " · " + cells + " "
            + NominationsCore.plural(cells, "клетка", "клетки", "клеток");
        g.drawString(foot, rx, mapY + mapSize - 6);
    }

    private static String clip(Graphics2D g, String s, int max) {
        FontMetrics fm = g.getFontMetrics();
        if (fm.stringWidth(s) <= max) return s;
        int n = s.length();
        while (n > 0 && fm.stringWidth(s.substring(0, n) + "…") > max) n--;
        return s.substring(0, Math.max(0, n)) + "…";
    }

    private static void drawMap(Graphics2D g, ItogiData.Match m, int x, int y, int size) {
        g.setColor(Color.BLACK);
        g.fillRect(x - 2, y - 2, size + 4, size + 4);
        g.setColor(new Color(0x1D1F24));
        g.fillRect(x, y, size, size);
        g.setColor(new Color(0x2C2F36));
        for (int i = 1; i < 10; i++) {
            g.drawLine(x + size * i / 10, y, x + size * i / 10, y + size);
            g.drawLine(x, y + size * i / 10, x + size, y + size * i / 10);
        }
        boolean overworld = m.tracks().stream().anyMatch(t -> t.dimension() != null && t.dimension().endsWith("overworld"));
        double minX = m.spawnX(), maxX = m.spawnX(), minZ = m.spawnZ(), maxZ = m.spawnZ();
        for (var t : m.tracks()) {
            if (overworld && !(t.dimension() != null && t.dimension().endsWith("overworld"))) continue;
            for (int i = 0; i < t.x().length; i++) {
                minX = Math.min(minX, t.x()[i]); maxX = Math.max(maxX, t.x()[i]);
                minZ = Math.min(minZ, t.z()[i]); maxZ = Math.max(maxZ, t.z()[i]);
            }
        }
        double span = Math.max(32, Math.max(maxX - minX, maxZ - minZ));
        double scale = (size - 24) / span;
        double cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2;
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (var t : m.tracks()) {
            if (overworld && !(t.dimension() != null && t.dimension().endsWith("overworld"))) continue;
            int color = 0xAAAAAA;
            for (var p : m.players()) if (p.id().equals(t.player())) color = p.color();
            g.setColor(new Color(color));
            for (int i = 1; i < t.x().length; i++) {
                g.drawLine(px(x, size, scale, t.x()[i - 1], cx), px(y, size, scale, t.z()[i - 1], cz),
                    px(x, size, scale, t.x()[i], cx), px(y, size, scale, t.z()[i], cz));
            }
        }
        g.setColor(Color.WHITE);
        int sx = px(x, size, scale, m.spawnX(), cx), sy = px(y, size, scale, m.spawnZ(), cz);
        g.fillRect(sx - 3, sy - 3, 6, 6);
    }

    private static int px(int origin, int size, double scale, double v, double centre) {
        return (int) Math.round(origin + size / 2.0 + (v - centre) * scale);
    }
}
