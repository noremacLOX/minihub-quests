package dev.minihub.questshud;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Russian number, distance and time formatting for the post-match panels (task C). */
final class StatsFormat {
    private StatsFormat() {}

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM HH:mm");

    /** Blocks as "640 бл." below 1000 blocks, else "2,7 км"; 0 stays "0". */
    static String distance(long blocks) {
        if (blocks <= 0) return "0";
        if (blocks < 1000) return grouped(blocks) + " бл.";
        return decimal(blocks / 1000.0) + " км";
    }

    static String decimal(double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value).replace('.', ',');
    }

    /** 1840 -> "1 840". */
    static String grouped(long value) {
        String digits = Long.toString(Math.abs(value));
        var out = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) out.append(' ');
            out.append(digits.charAt(i));
        }
        return (value < 0 ? "-" : "") + out;
    }

    /** 47:12, or 1:15:00 from an hour up. */
    static String duration(int seconds) {
        int s = Math.max(0, seconds);
        if (s >= 3600) return String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    static String date(long epochMillis) {
        return DATE.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()));
    }

    /** "1-й" style place badge. */
    static String place(int place) { return place + "-й"; }

    /** Team place as in the mockup: "1-е". */
    static String teamPlace(int place) { return place + "-е"; }

    /** Lighter (positive) or darker (negative) shade of an RGB colour, amount -1..1. */
    static int shade(int rgb, double amount) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        if (amount >= 0) { r += (int) ((255 - r) * amount); g += (int) ((255 - g) * amount); b += (int) ((255 - b) * amount); }
        else { r += (int) (r * amount); g += (int) (g * amount); b += (int) (b * amount); }
        return (Math.clamp(r, 0, 255) << 16) | (Math.clamp(g, 0, 255) << 8) | Math.clamp(b, 0, 255);
    }
}
