package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;

/** "Save the results picture" (idea 15). ItogiScreen (task B) calls save() from its pull-out tab. */
public final class ItogiExport {
    private ItogiExport() {}

    /**
     * Renders the summary picture into screenshots/bingo-<date>_<time>.png off the render thread.
     * Returns the relative file name, or a Russian error text.
     */
    public static String save(Minecraft minecraft, ItogiData.Match match) { return save(minecraft, match, null); }

    /** Same picture with the Сводка block (facts and key moments) under it; summary null = the plain picture. */
    static String save(Minecraft minecraft, ItogiData.Match match, SummaryCore.Result summary) {
        if (match == null) return "Итоги ещё не загрузились";
        String name = "bingo-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")) + ".png";
        Path dir = minecraft.gameDirectory.toPath().resolve("screenshots");
        Path file = dir.resolve(name);
        CompletableFuture<Void> job = CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(dir);
                var image = ExportPicture.render(match, summary);
                ImageIO.write(image, "png", file.toFile());
            } catch (IOException | RuntimeException e) {
                throw new IllegalStateException(e);
            }
        });
        try {
            job.get(150, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException slow) {
            // still writing on the worker thread; the name is already final
        } catch (Exception failed) {
            return "Не удалось сохранить картинку";
        }
        return "screenshots/" + name;
    }
}
