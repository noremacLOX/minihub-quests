package dev.minihub.questwire;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Minimal PNG codec with no AWT: decodes 8-bit gray/RGB/palette/alpha images and always writes one canonical
 * RGBA8 file, so equal pictures give equal bytes and equal hashes and nothing hidden survives a re-encode.
 */
public final class EffectPng {
    public static final int WIDTH = 16;
    public static final int MAX_BYTES = 6144;
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};

    private EffectPng() {}

    /** Decoded picture: ARGB ints, row-major. */
    public record Raw(int width, int height, int[] argb) {}

    /** Strip of 1..4 frames, 16 px wide. */
    public record Strip(int frames, int[] argb) {
        public int pixel(int frame, int x, int y) { return argb[(frame * WIDTH + y) * WIDTH + x]; }
    }

    public static Raw decodeRaw(byte[] png, int maxBytes, int maxDim) throws IOException {
        if (png == null || png.length < 33 || png.length > maxBytes) throw new IOException("Файл PNG слишком большой");
        for (int i = 0; i < 8; i++) if (png[i] != SIGNATURE[i]) throw new IOException("Это не PNG");
        var buf = ByteBuffer.wrap(png);
        buf.position(8);
        int width = 0, height = 0, depth = 0, type = -1;
        byte[] palette = null, trns = null;
        var idat = new ByteArrayOutputStream();
        boolean ended = false;
        while (buf.remaining() >= 12 && !ended) {
            int len = buf.getInt();
            if (len < 0 || len > buf.remaining() - 8) throw new IOException("Повреждённый PNG");
            byte[] tag = new byte[4];
            buf.get(tag);
            byte[] data = new byte[len];
            buf.get(data);
            buf.getInt();
            switch (new String(tag, StandardCharsets.ISO_8859_1)) {
                case "IHDR" -> {
                    if (len != 13) throw new IOException("Повреждённый PNG");
                    var h = ByteBuffer.wrap(data);
                    width = h.getInt();
                    height = h.getInt();
                    depth = h.get() & 255;
                    type = h.get() & 255;
                    if ((h.get() & 255) != 0 || (h.get() & 255) != 0 || (h.get() & 255) != 0) throw new IOException("Нужен PNG без чересстрочности");
                }
                case "PLTE" -> palette = data;
                case "tRNS" -> trns = data;
                case "IDAT" -> idat.writeBytes(data);
                case "IEND" -> ended = true;
                default -> { }
            }
        }
        if (type < 0 || width < 1 || height < 1 || width > maxDim || height > maxDim) throw new IOException("Неподходящий размер картинки");
        if (depth != 8 || !(type == 0 || type == 2 || type == 3 || type == 4 || type == 6)) throw new IOException("Нужен 8-битный PNG");
        if (type == 3 && palette == null) throw new IOException("Повреждённый PNG");
        int channels = switch (type) { case 0, 3 -> 1; case 2 -> 3; case 4 -> 2; default -> 4; };
        int stride = width * channels;
        byte[] raw = new byte[(stride + 1) * height];
        var inflater = new Inflater();
        try {
            inflater.setInput(idat.toByteArray());
            int got = 0;
            while (got < raw.length && !inflater.finished()) {
                int n = inflater.inflate(raw, got, raw.length - got);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break;
                got += n;
            }
            if (got != raw.length) throw new IOException("Повреждённый PNG");
        } catch (DataFormatException failure) {
            throw new IOException("Повреждённый PNG", failure);
        } finally {
            inflater.end();
        }
        byte[] prev = new byte[stride];
        byte[] cur = new byte[stride];
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            int filter = raw[y * (stride + 1)];
            System.arraycopy(raw, y * (stride + 1) + 1, cur, 0, stride);
            for (int i = 0; i < stride; i++) {
                int a = i >= channels ? cur[i - channels] & 255 : 0;
                int b = prev[i] & 255;
                int c = i >= channels ? prev[i - channels] & 255 : 0;
                int add = switch (filter) {
                    case 0 -> 0;
                    case 1 -> a;
                    case 2 -> b;
                    case 3 -> (a + b) / 2;
                    case 4 -> paeth(a, b, c);
                    default -> throw new IOException("Повреждённый PNG");
                };
                cur[i] = (byte) ((cur[i] & 255) + add);
            }
            for (int x = 0; x < width; x++) {
                int o = x * channels;
                int argb = switch (type) {
                    case 0 -> 0xFF000000 | (cur[o] & 255) * 0x010101;
                    case 2 -> 0xFF000000 | (cur[o] & 255) << 16 | (cur[o + 1] & 255) << 8 | (cur[o + 2] & 255);
                    case 3 -> {
                        int p = cur[o] & 255;
                        if (p * 3 + 2 >= palette.length) throw new IOException("Повреждённый PNG");
                        int alpha = trns != null && p < trns.length ? trns[p] & 255 : 255;
                        yield alpha << 24 | (palette[p * 3] & 255) << 16 | (palette[p * 3 + 1] & 255) << 8 | (palette[p * 3 + 2] & 255);
                    }
                    case 4 -> (cur[o + 1] & 255) << 24 | (cur[o] & 255) * 0x010101;
                    default -> (cur[o + 3] & 255) << 24 | (cur[o] & 255) << 16 | (cur[o + 1] & 255) << 8 | (cur[o + 2] & 255);
                };
                out[y * width + x] = argb;
            }
            var swap = prev;
            prev = cur;
            cur = swap;
        }
        return new Raw(width, height, out);
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
        return pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
    }

    /** Exact 16 x (16 n) picture, n in 1..4, every frame with at least one visible pixel. */
    public static Strip decode(byte[] png) throws IOException {
        var raw = decodeRaw(png, MAX_BYTES, 64);
        if (raw.width() != WIDTH || raw.height() % WIDTH != 0 || raw.height() > WIDTH * 4) {
            throw new IOException("Нужна картинка 16 на 16, до 4 кадров друг под другом");
        }
        var strip = new Strip(raw.height() / WIDTH, raw.argb());
        for (int f = 0; f < strip.frames(); f++) {
            boolean visible = false;
            for (int i = 0; i < WIDTH * WIDTH && !visible; i++) visible = (strip.argb()[f * WIDTH * WIDTH + i] >>> 24) != 0;
            if (!visible) throw new IOException("Пустой кадр " + (f + 1));
        }
        return strip;
    }

    public static byte[] encode(Strip strip) {
        int height = strip.frames() * WIDTH;
        byte[] raw = new byte[(WIDTH * 4 + 1) * height];
        for (int y = 0; y < height; y++) {
            int base = y * (WIDTH * 4 + 1);
            for (int x = 0; x < WIDTH; x++) {
                int argb = strip.argb()[y * WIDTH + x];
                boolean clear = (argb >>> 24) == 0;
                raw[base + 1 + x * 4] = (byte) (clear ? 0 : argb >> 16);
                raw[base + 2 + x * 4] = (byte) (clear ? 0 : argb >> 8);
                raw[base + 3 + x * 4] = (byte) (clear ? 0 : argb);
                raw[base + 4 + x * 4] = (byte) (argb >>> 24);
            }
        }
        var deflater = new Deflater(9);
        deflater.setInput(raw);
        deflater.finish();
        var packed = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        while (!deflater.finished()) packed.write(chunk, 0, deflater.deflate(chunk));
        deflater.end();
        var out = new ByteArrayOutputStream();
        out.writeBytes(SIGNATURE);
        var header = ByteBuffer.allocate(13).putInt(WIDTH).putInt(height).put((byte) 8).put((byte) 6).put((byte) 0).put((byte) 0).put((byte) 0);
        writeChunk(out, "IHDR", header.array());
        writeChunk(out, "IDAT", packed.toByteArray());
        writeChunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream out, String tag, byte[] data) {
        out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        byte[] name = tag.getBytes(StandardCharsets.ISO_8859_1);
        out.writeBytes(name);
        out.writeBytes(data);
        var crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    /** Decodes, validates and re-encodes; the result is what gets stored, hashed and sent. */
    public static byte[] canonical(byte[] png) throws IOException {
        byte[] out = encode(decode(png));
        if (out.length > MAX_BYTES) throw new IOException("Рисунок слишком сложный (больше 6 КБ)");
        return out;
    }

    public static String hash(byte[] canonicalPng) {
        try {
            var sum = MessageDigest.getInstance("SHA-256").digest(canonicalPng);
            var hex = new StringBuilder();
            for (int i = 0; i < 8; i++) hex.append(String.format("%02x", sum[i] & 255));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Fits an arbitrary square or frame-stacked picture into 16 px frames with nearest-neighbour sampling. */
    public static Strip fit(Raw raw) throws IOException {
        int w = raw.width();
        int frames;
        int frameH;
        if (w == raw.height()) { frames = 1; frameH = w; }
        else if (raw.height() % w == 0 && raw.height() / w <= 4) { frames = raw.height() / w; frameH = w; }
        else throw new IOException("Нужна квадратная картинка или до 4 квадратных кадров друг под другом");
        int[] out = new int[frames * WIDTH * WIDTH];
        for (int f = 0; f < frames; f++) for (int y = 0; y < WIDTH; y++) for (int x = 0; x < WIDTH; x++) {
            int sx = Math.min(w - 1, (x * 2 + 1) * w / 32);
            int sy = Math.min(frameH - 1, (y * 2 + 1) * frameH / 32);
            out[(f * WIDTH + y) * WIDTH + x] = raw.argb()[(f * frameH + sy) * w + sx];
        }
        return new Strip(frames, out);
    }
}
