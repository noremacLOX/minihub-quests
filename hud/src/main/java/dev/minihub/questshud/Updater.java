package dev.minihub.questshud;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-game updater for the two MiniHub client mods (HUD and Map Slot). Looks for the latest GitHub release, downloads
 * the jars of the mods that are installed and outdated, and (on Windows) lets a detached PowerShell script swap the
 * jars after the game has exited and start the instance again. See docs/updater.md.
 */
final class Updater {
    /** Default repository "OWNER/REPO"; empty = updater disabled (no network) unless config/minihub-update.json sets it. */
    static final String DEFAULT_REPO = "noremacLOX/minihub-quests";

    enum State { DISABLED, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, ERROR, DONE_MANUAL }

    private record Target(String modId, String prefix) {}

    private static final List<Target> TARGETS = List.of(
        new Target("minihub_quests_hud", "minihub-quests-hud-"),
        new Target("minihub_mapslot", "minihub-mapslot-"));
    private static final Logger LOG = LoggerFactory.getLogger("MiniHub Updater");
    private static final Gson JSON = new Gson();
    private static final Pattern ASSET_NAME =
        Pattern.compile("^(minihub-quests-hud-|minihub-mapslot-)(\\d+(?:\\.\\d+)*)([0-9A-Za-z._+-]*)\\.jar$");
    private static final Pattern NUMBERS = Pattern.compile("\\d+(?:\\.\\d+)*");
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /** One jar to install: where it is now and what to download. */
    private record Item(String modId, String name, String version, String url, String digest, long size, Path oldJar) {}

    private static volatile State state = State.DISABLED;
    private static volatile String error = "";
    private static volatile String newVersion = "";
    private static volatile int percent;
    private static volatile List<Item> items = List.of();
    private static volatile boolean chatShown;
    private static volatile boolean running;

    private Updater() {}

    static State state() { return state; }
    static String error() { return error; }
    static int percent() { return percent; }
    static String newVersion() { return newVersion; }

    /** Installed version of the HUD mod, e.g. "1.4.21". */
    static String installedVersion() {
        return FabricLoader.getInstance().getModContainer("minihub_quests_hud")
            .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    static void init() {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return;
        ClientTickEvents.END_CLIENT_TICK.register(Updater::tick);
        check();
    }

    // ------------------------------------------------------------ settings

    /** Google Drive folder with the same jars, for players who cannot reach GitHub; "" = no button. */
    static final String DEFAULT_MIRROR = "";

    /** Manual download link (config "mirror" overrides the default); only https Google Drive/Docs links. */
    static String mirror() {
        String mirror = DEFAULT_MIRROR;
        Path file = FabricLoader.getInstance().getConfigDir().resolve("minihub-update.json");
        if (Files.isRegularFile(file)) {
            try {
                JsonObject obj = JSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
                if (obj != null && obj.has("mirror") && obj.get("mirror").isJsonPrimitive()) mirror = obj.get("mirror").getAsString().trim();
            } catch (Exception e) {
                LOG.warn("minihub-update.json: {}", e.toString());
            }
        }
        try {
            URI uri = URI.create(mirror);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if ("https".equalsIgnoreCase(uri.getScheme()) && (host.equals("drive.google.com") || host.equals("docs.google.com"))) return mirror;
        } catch (IllegalArgumentException ignored) {
        }
        return "";
    }

    /** Opens the manual download link through the vanilla «open this link?» prompt. */
    static void openMirror() {
        String mirror = mirror();
        if (mirror.isEmpty()) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(mc.gui.screen(), URI.create(mirror));
    }

    private static String repo() {
        String repo = DEFAULT_REPO;
        Path file = FabricLoader.getInstance().getConfigDir().resolve("minihub-update.json");
        if (Files.isRegularFile(file)) {
            try {
                JsonObject obj = JSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
                if (obj != null) {
                    if (obj.has("enabled") && !obj.get("enabled").getAsBoolean()) return "";
                    if (obj.has("repo") && obj.get("repo").isJsonPrimitive()) repo = obj.get("repo").getAsString().trim();
                }
            } catch (Exception e) {
                LOG.warn("minihub-update.json: {}", e.toString());
            }
        }
        return repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+") ? repo : "";
    }

    // ------------------------------------------------------------ check

    /** Looks for a newer release in the background; safe to call again (retry). */
    static synchronized void check() {
        if (running) return;
        String repo = repo();
        if (repo.isEmpty()) {
            state = State.DISABLED;
            return;
        }
        running = true;
        state = State.CHECKING;
        error = "";
        Thread thread = new Thread(() -> {
            try {
                doCheck(repo);
            } catch (Exception e) {
                LOG.warn("update check failed: {}", e.toString());
                fail("Не удалось проверить обновление");
            } finally {
                running = false;
            }
        }, "minihub-updater-check");
        thread.setDaemon(true);
        thread.start();
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).header("User-Agent", "minihub-updater")
            .header("Accept", "application/vnd.github+json");
    }

    private static void doCheck(String repo) throws Exception {
        String url = "https://api.github.com/repos/" + repo + "/releases/latest";
        if (!allowed(url)) throw new IOException("bad url");
        HttpResponse<String> response = client().send(request(url).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            LOG.warn("releases/latest: HTTP {}", response.statusCode());
            fail(response.statusCode() == 404 ? "Релиз не найден" : "Сервер обновлений ответил ошибкой " + response.statusCode());
            return;
        }
        JsonObject release = JSON.fromJson(response.body(), JsonObject.class);
        String tag = release.has("tag_name") ? release.get("tag_name").getAsString() : "";
        JsonArray assets = release.has("assets") ? release.getAsJsonArray("assets") : new JsonArray();
        LOG.info("latest release {} with {} assets", tag, assets.size());
        List<Item> found = new ArrayList<>();
        for (JsonElement element : assets) {
            JsonObject asset = element.getAsJsonObject();
            String name = asset.has("name") ? asset.get("name").getAsString() : "";
            Matcher matcher = ASSET_NAME.matcher(name);
            if (!matcher.matches()) { LOG.info("skip asset {}: name", name); continue; }
            Target target = TARGETS.stream().filter(t -> t.prefix.equals(matcher.group(1))).findFirst().orElse(null);
            if (target == null) continue;
            String link = asset.has("browser_download_url") ? asset.get("browser_download_url").getAsString() : "";
            if (!allowed(link)) continue;
            Optional<ModContainer> mod = FabricLoader.getInstance().getModContainer(target.modId);
            if (mod.isEmpty()) { LOG.info("skip asset {}: mod {} not installed", name, target.modId); continue; }
            String installed = mod.get().getMetadata().getVersion().getFriendlyString();
            if (compare(matcher.group(2), installed) <= 0) { LOG.info("skip asset {}: installed {} is not older", name, installed); continue; }
            Path old = jarOf(mod.get());
            if (old == null) { LOG.info("skip asset {}: jar not in {} (origin {})", name, modsDir(), mod.get().getOrigin().getPaths()); continue; } // dev environment or unusual install: never touch
            String digest = asset.has("digest") && !asset.get("digest").isJsonNull() ? asset.get("digest").getAsString() : "";
            long size = asset.has("size") ? asset.get("size").getAsLong() : 0;
            found.add(new Item(target.modId, name, matcher.group(2), link, digest, size, old));
        }
        if (found.isEmpty()) {
            items = List.of();
            state = State.UP_TO_DATE;
            LOG.info("up to date");
            return;
        }
        items = List.copyOf(found);
        newVersion = found.stream().filter(i -> i.modId.equals("minihub_quests_hud")).findFirst()
            .orElse(found.getFirst()).version;
        if (newVersion.isEmpty()) newVersion = tag.replaceFirst("^[vV]", "");
        state = State.AVAILABLE;
        LOG.info("update available: {}", newVersion);
    }

    /** Jar of a mod inside the game's mods folder, or null. */
    private static Path jarOf(ModContainer mod) {
        Path mods = real(modsDir());
        for (Path path : mod.getOrigin().getPaths()) {
            Path abs = path.toAbsolutePath().normalize();
            // Instances are often links (AppData -> another drive): compare real locations, not spellings.
            if (Files.isRegularFile(abs) && abs.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")
                && mods.equals(real(abs.getParent()))) return abs;
        }
        return null;
    }

    private static Path real(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException | RuntimeException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    private static Path modsDir() {
        return FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().resolve("mods");
    }

    private static Path updateDir() { return modsDir().resolve(".minihub-update"); }

    static boolean allowed(String url) {
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null) return false;
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            return host.equals("api.github.com") || host.equals("github.com") || host.equals("objects.githubusercontent.com")
                || host.endsWith(".githubusercontent.com");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Numeric part compare ("1.4.22-proba10" counts as 1.4.22); missing parts are zeros. */
    static int compare(String a, String b) {
        int[] x = numbers(a), y = numbers(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? x[i] : 0, q = i < y.length ? y[i] : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int[] numbers(String version) {
        Matcher m = NUMBERS.matcher(version == null ? "" : version);
        if (!m.find()) return new int[0];
        String[] parts = m.group().split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                out[i] = Integer.MAX_VALUE;
            }
        }
        return out;
    }

    private static void fail(String message) {
        error = message;
        state = State.ERROR;
    }

    // ------------------------------------------------------------ relaunch environment

    static boolean windows() { return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"); }

    /**
     * The command that starts this very JVM again (java, JVM arguments, class path, main class, program arguments),
     * or null when it cannot be rebuilt reliably. Works with any launcher.
     */
    static List<String> relaunchCommand() {
        try {
            String home = System.getProperty("java.home", "");
            Path javaExe = Path.of(home, "bin", windows() ? "javaw.exe" : "java");
            if (home.isEmpty() || !Files.isRegularFile(javaExe)) return null;
            String cp = System.getProperty("java.class.path", "");
            String sun = System.getProperty("sun.java.command", "");
            if (cp.isEmpty() || sun.isBlank()) return null;
            String[] tokens = sun.trim().split("\\s+");
            // Prism / MultiMC start the game through a wrapper that reads its settings from the launcher on stdin:
            // repeating the java command would hang, so ask the launcher itself to start the instance again.
            if (tokens[0].startsWith("org.prismlauncher.") || tokens[0].startsWith("org.multimc.")) return launcherRelaunch();
            if (tokens[0].toLowerCase(Locale.ROOT).endsWith(".jar")) return null; // -jar start, not rebuilt
            List<String> cmd = new ArrayList<>();
            cmd.add(javaExe.toString());
            cmd.addAll(java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments());
            cmd.add("-cp");
            cmd.add(cp);
            cmd.add(tokens[0]);
            String[] real = ProcessHandle.current().info().arguments().orElse(new String[0]);
            int main = -1;
            for (int i = 0; i < real.length; i++) if (real[i].equals(tokens[0])) main = i;
            if (main >= 0) {
                for (int i = main + 1; i < real.length; i++) cmd.add(real[i]);
            } else {
                // sun.java.command joins arguments with spaces: glue a value that was split by spaces in a path back together
                List<String> args = new ArrayList<>();
                boolean flagOpen = false;
                for (int i = 1; i < tokens.length; i++) {
                    String t = tokens[i];
                    if (t.startsWith("--")) {
                        args.add(t);
                        flagOpen = true;
                    } else if (flagOpen) {
                        args.add(t);
                        flagOpen = false;
                    } else if (args.isEmpty()) {
                        args.add(t);
                    } else {
                        args.set(args.size() - 1, args.getLast() + " " + t);
                    }
                }
                cmd.addAll(args);
            }
            for (String part : cmd) if (part.indexOf('\n') >= 0 || part.indexOf('\r') >= 0) return null;
            return cmd;
        } catch (Exception e) {
            LOG.debug("relaunch command: {}", e.toString());
            return null;
        }
    }

    /** «launcher --launch <instance>» for Prism-style launchers, found among the parent processes; null if unknown. */
    private static List<String> launcherRelaunch() {
        Path game = real(FabricLoader.getInstance().getGameDir());
        Path instance = game.getParent();
        if (instance == null || instance.getFileName() == null) return null;
        var handle = ProcessHandle.current().parent();
        for (int depth = 0; depth < 4 && handle.isPresent(); depth++) {
            String exe = handle.get().info().command().orElse("");
            String name = exe.isEmpty() ? "" : Path.of(exe).getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.contains("prismlauncher") || name.contains("multimc") || name.contains("polymc")) {
                return List.of(exe, "--launch", instance.getFileName().toString());
            }
            handle = handle.get().parent();
        }
        return null;
    }

    /** True when the game will start again by itself after the update. */
    static boolean canRelaunch() { return relaunchCommand() != null; }

    // ------------------------------------------------------------ download and apply

    /** Starts the download of every outdated jar; on success applies it (Windows) or asks for a manual restart. */
    static synchronized void install() {
        if (running || items.isEmpty() || (state != State.AVAILABLE && state != State.ERROR)) return;
        running = true;
        percent = 0;
        error = "";
        state = State.DOWNLOADING;
        List<Item> work = items;
        Thread thread = new Thread(() -> {
            try {
                List<Path> files = download(work);
                apply(work, files);
            } catch (Exception e) {
                LOG.warn("update failed", e);
                fail(e instanceof IOException io && io.getMessage() != null && io.getMessage().startsWith("RU:")
                    ? io.getMessage().substring(3) : "Не удалось скачать обновление");
            } finally {
                running = false;
            }
        }, "minihub-updater-download");
        thread.setDaemon(true);
        thread.start();
    }

    private static List<Path> download(List<Item> work) throws Exception {
        Path dir = updateDir();
        Files.createDirectories(dir);
        try (var old = Files.list(dir)) {
            for (Path p : (Iterable<Path>) old::iterator) {
                String n = p.getFileName().toString();
                if (n.endsWith(".jar") || n.endsWith(".part")) Files.deleteIfExists(p);
            }
        }
        long total = Math.max(1, work.stream().mapToLong(Item::size).sum());
        long[] done = {0};
        List<Path> out = new ArrayList<>();
        HttpClient client = client();
        for (Item item : work) {
            if (!ASSET_NAME.matcher(item.name).matches()) throw new IOException("RU:Недопустимое имя файла");
            Path part = dir.resolve(item.name + ".part");
            Path target = dir.resolve(item.name);
            if (!part.normalize().getParent().equals(dir.normalize())) throw new IOException("RU:Недопустимое имя файла");
            String url = item.url;
            HttpResponse<InputStream> response = null;
            for (int hop = 0; hop < 6; hop++) {
                if (!allowed(url)) throw new IOException("RU:Адрес загрузки не разрешён");
                response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "minihub-updater").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
                int code = response.statusCode();
                if (code >= 300 && code < 400) {
                    String location = response.headers().firstValue("Location").orElse("");
                    response.body().close();
                    if (location.isEmpty()) throw new IOException("RU:Сервер вернул пустое перенаправление");
                    url = URI.create(url).resolve(location).toString();
                    response = null;
                    continue;
                }
                break;
            }
            if (response == null || response.statusCode() != 200) {
                if (response != null) response.body().close();
                throw new IOException("RU:Сервер не отдал файл");
            }
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = response.body(); var outFile = Files.newOutputStream(part)) {
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    outFile.write(buffer, 0, n);
                    sha.update(buffer, 0, n);
                    done[0] += n;
                    percent = (int) Math.min(100, done[0] * 100 / total);
                }
            }
            if (item.digest.toLowerCase(Locale.ROOT).startsWith("sha256:")) {
                String hex = java.util.HexFormat.of().formatHex(sha.digest());
                if (!hex.equalsIgnoreCase(item.digest.substring(7).trim())) {
                    Files.deleteIfExists(part);
                    throw new IOException("RU:Контрольная сумма файла не совпала");
                }
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            out.add(target);
        }
        percent = 100;
        return out;
    }

    private static void apply(List<Item> work, List<Path> files) throws Exception {
        Path dir = updateDir();
        boolean win = windows();
        Path script = dir.resolve(win ? "apply.ps1" : "apply.sh");
        try (var in = Updater.class.getResourceAsStream(win ? "/minihub-update/apply.ps1" : "/minihub-update/apply.sh")) {
            if (in == null) throw new IOException("RU:В моде нет скрипта обновления");
            byte[] body = in.readAllBytes();
            if (win) { // BOM so that Windows PowerShell 5.1 reads Cyrillic paths as UTF-8
                byte[] all = new byte[body.length + 3];
                all[0] = (byte) 0xEF; all[1] = (byte) 0xBB; all[2] = (byte) 0xBF;
                System.arraycopy(body, 0, all, 3, body.length);
                body = all;
            }
            Files.write(script, body);
        }
        // relaunch.txt: line 1 working dir, line 2 program, the rest one argument per line; absent = no relaunch
        Path relaunch = dir.resolve("relaunch.txt");
        Files.deleteIfExists(relaunch);
        List<String> cmd0 = relaunchCommand();
        if (cmd0 != null) {
            List<String> lines = new ArrayList<>();
            lines.add(Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().toString());
            lines.addAll(cmd0);
            Files.write(relaunch, lines, StandardCharsets.UTF_8);
        }
        List<String> olds = new ArrayList<>(), news = new ArrayList<>();
        for (int i = 0; i < work.size(); i++) {
            olds.add(work.get(i).oldJar.toString());
            news.add(files.get(i).toString());
        }
        long pid = ProcessHandle.current().pid();
        List<String> cmd = win
            ? new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden",
                "-File", script.toString(), "-GamePid", Long.toString(pid), "-ModsDir", real(modsDir()).toString(),
                "-OldJars", String.join("|", olds), "-NewJars", String.join("|", news), "-RelaunchFile", relaunch.toString()))
            : new ArrayList<>(List.of("sh", script.toString(), Long.toString(pid), real(modsDir()).toString(),
                String.join("|", olds), String.join("|", news), relaunch.toString()));
        var builder = new ProcessBuilder(cmd).directory(dir.toFile());
        builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.start();
        Minecraft mc = Minecraft.getInstance();
        mc.execute(mc::stop);
    }

    // ------------------------------------------------------------ chat notice

    private static void tick(Minecraft client) {
        if (chatShown || state != State.AVAILABLE || client.player == null) return;
        chatShown = true;
        client.player.sendSystemMessage(Component.literal(
            "MiniHub: вышло обновление " + newVersion + ", открой Журнал → Настройки"));
    }
}
