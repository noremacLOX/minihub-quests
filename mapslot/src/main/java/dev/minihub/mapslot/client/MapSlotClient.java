package dev.minihub.mapslot.client;

import dev.minihub.mapslot.MapSlotWire;
import dev.minihub.mapslot.MapTarget;
import dev.minihub.mapslot.mixin.ContainerScreenAccess;
import dev.minihub.mapslot.mixin.RecipeBookScreenAccess;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class MapSlotClient implements ClientModInitializer {
    private static final double DIG_HERE = 3.5;
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
    private static ItemStack ghost;
    private static ItemStack chestIcon;
    private static ItemStack slot = ItemStack.EMPTY;
    private static BlockPos chest;
    private static boolean openSettingsNextTick;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(MapSlotWire.State.TYPE, (payload, context) -> {
            slot = payload.slot();
            chest = payload.chest().orElse(null);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            slot = ItemStack.EMPTY;
            chest = null;
        });
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof InventoryScreen inventory)) return;
            ScreenEvents.afterBackground(screen).register((s, g, mouseX, mouseY, delta) -> drawSlot(inventory, g, mouseX, mouseY));
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !clickSlot(inventory, event));
            ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> !overSlot(inventory, event.x(), event.y()));
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
            ClientCommands.literal("mapslot").executes(command -> {
                openSettingsNextTick = true;
                return 1;
            })));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!openSettingsNextTick) return;
            openSettingsNextTick = false;
            client.gui.setScreen(new MapPointerScreen(client.gui.screen()));
        });
        HudSettingsLink.register();
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath(MapSlotWire.MOD_ID, "pointer"), MapSlotClient::drawHud);
    }

    /** The map the server says is in the slot. */
    public static ItemStack storedMap() { return slot; }

    public static BlockPos foundChest() { return chest; }

    /** Settings screen for the pointer (size and position); used by the MiniHub HUD settings button. */
    public static net.minecraft.client.gui.screens.Screen settingsScreen(net.minecraft.client.gui.screens.Screen parent) {
        return new MapPointerScreen(parent);
    }

    // ---- slot in the inventory screen ----

    private static boolean available() {
        return ClientPlayNetworking.canSend(MapSlotWire.Click.TYPE);
    }

    /** Top-left of the 16x16 item area: left of the panel, or under it while the recipe book takes the left side. */
    private static int[] slotPos(InventoryScreen screen) {
        var access = (ContainerScreenAccess) screen;
        boolean book = ((RecipeBookScreenAccess) screen).minihubMapslot$recipeBook().isVisible();
        if (book) return new int[]{access.minihubMapslot$leftPos() + 8, access.minihubMapslot$topPos() + access.minihubMapslot$imageHeight() + 6};
        return new int[]{access.minihubMapslot$leftPos() - 22, access.minihubMapslot$topPos() + 8};
    }

    private static boolean overSlot(InventoryScreen screen, double mouseX, double mouseY) {
        if (!available()) return false;
        int[] p = slotPos(screen);
        return mouseX >= p[0] - 1 && mouseX < p[0] + 17 && mouseY >= p[1] - 1 && mouseY < p[1] + 17;
    }

    private static boolean clickSlot(InventoryScreen screen, MouseButtonEvent event) {
        if (!overSlot(screen, event.x(), event.y())) return false;
        if (event.button() == 0 || event.button() == 1) {
            int action = event.hasShiftDown() ? MapSlotWire.Click.QUICK_MOVE : MapSlotWire.Click.PUT_OR_TAKE;
            ClientPlayNetworking.send(new MapSlotWire.Click(action));
        }
        return true;
    }

    private static void drawSlot(InventoryScreen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (!available()) return;
        Minecraft client = Minecraft.getInstance();
        int[] p = slotPos(screen);
        int x = p[0];
        int y = p[1];
        // Small panel in the vanilla inventory style.
        g.fill(x - 5, y - 5, x + 21, y + 21, 0xFF000000);
        g.fill(x - 4, y - 4, x + 20, y + 20, 0xFFC6C6C6);
        g.fill(x - 4, y - 4, x + 19, y - 3, 0xFFFFFFFF);
        g.fill(x - 4, y - 4, x - 3, y + 19, 0xFFFFFFFF);
        g.fill(x - 3, y + 19, x + 20, y + 20, 0xFF555555);
        g.fill(x + 19, y - 3, x + 20, y + 20, 0xFF555555);
        // Slot well.
        g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF373737);
        g.fill(x, y, x + 17, y + 17, 0xFFFFFFFF);
        g.fill(x, y, x + 16, y + 16, 0xFF8B8B8B);
        if (slot.isEmpty()) {
            if (ghost == null) ghost = new ItemStack(Items.FILLED_MAP);
            g.item(ghost, x, y);
            g.fill(x, y, x + 16, y + 16, 0xB08B8B8B);
        } else {
            g.item(slot, x, y);
            g.itemDecorations(client.font, slot, x, y);
        }
        if (!overSlot(screen, mouseX, mouseY)) return;
        ItemStack carried = screen.getMenu().getCarried();
        boolean refused = !carried.isEmpty() && !MapTarget.accepts(carried, client.level);
        g.fill(x, y, x + 16, y + 16, refused ? 0x80FF4040 : 0x80FFFFFF);
        if (!carried.isEmpty()) {
            if (refused) g.setTooltipForNextFrame(Component.literal("Сюда только карта с целью"), mouseX, mouseY);
        } else if (!slot.isEmpty()) {
            g.setTooltipForNextFrame(client.font, slot, mouseX, mouseY);
        } else {
            List<FormattedCharSequence> lines = List.of(
                Component.literal("Слот для карты").getVisualOrderText(),
                Component.literal("Карта сокровищ или исследователя.").getVisualOrderText(),
                Component.literal("Пока она здесь, над хотбаром видно, куда идти.").getVisualOrderText());
            g.setTooltipForNextFrame(lines, mouseX, mouseY);
        }
    }

    // ---- pointer card (idea and layout after "X Marks the Spot" by Vitral, MIT) ----

    private static void drawHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || player.isSpectator() || client.gui.screen() instanceof MapPointerScreen) return;
        MapTarget target = MapTarget.pick(player, slot);
        if (target == null) return;
        double dx = target.x() + .5 - player.getX();
        double dz = target.z() + .5 - player.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        BlockPos found = target.treasure() ? chest : null;

        String name = name(target.type());
        boolean near = distance < DIG_HERE;
        String arrow = null;
        String first;
        String second;
        String chestLine = found == null ? null : "сундук " + depth(player.getBlockY() - found.getY());
        if (near) {
            first = name;
            second = (target.treasure() ? "копай здесь!" : "ты на месте") + (chestLine == null ? "" : " · " + chestLine);
        } else {
            double bearing = Math.toDegrees(Math.atan2(dx, -dz));
            double facing = player.getYRot() + 180;
            int index = (int) Math.floorMod(Math.round((bearing - facing) / 45.0), 8);
            arrow = ARROWS[index];
            first = name + " · " + Math.round(distance) + " бл.";
            second = chestLine;
        }
        var box = MapPointer.draw(g, client.font, new MapPointer.Card(arrow, first, second, near), MapPointerOptions.get());
        if (found != null) drawChestMarker(g, client, delta, found, box);
    }

    private static String depth(int below) {
        if (below > 0) return "на " + below + " бл. ниже";
        if (below < 0) return "на " + (-below) + " бл. выше";
        return "на твоём уровне";
    }

    /** Chest icon drawn where the buried chest is, visible through the ground. */
    private static void drawChestMarker(GuiGraphicsExtractor g, Minecraft client, DeltaTracker delta, BlockPos pos,
            MapPointer.Box card) {
        if (client.gui.screen() != null) return;
        var camera = client.gameRenderer.mainCamera();
        if (!camera.isInitialized()) return;
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        var projection = camera.getViewRotationProjectionMatrix(new Matrix4f());
        var d = Vec3.atCenterOf(pos).subtract(camera.position());
        var clip = projection.transform(new Vector4f((float) d.x, (float) d.y, (float) d.z, 1));
        if (clip.w <= 0.05f || !Float.isFinite(clip.w)) return;
        int x = Math.round((1 + clip.x / clip.w) * width / 2f);
        int y = Math.round((1 - clip.y / clip.w) * height / 2f);
        if (x < 10 || x > width - 10 || y < 10 || y > height - 24) return;
        // Keep the pointer line readable: skip the icon while it would cover it (icon box plus label).
        if (x + 22 > card.left() && x - 22 < card.right() && y + 22 > card.top() && y - 11 < card.bottom()) return;
        double distance = client.player.getPosition(delta.getGameTimeDeltaPartialTick(false)).distanceTo(Vec3.atCenterOf(pos));
        String label = Math.round(distance) + " бл.";
        g.fill(x - 10, y - 10, x + 10, y + 10, 0x80101018);
        g.outline(x - 10, y - 10, 20, 20, 0xFFFFD84A);
        if (chestIcon == null) chestIcon = new ItemStack(Items.CHEST);
        g.item(chestIcon, x - 8, y - 8);
        int labelWidth = client.font.width(label);
        g.text(client.font, label, x - labelWidth / 2, y + 12, 0xFFFFD84A, true);
    }

    private static String name(String type) {
        return switch (type) {
            case "red_x" -> "Клад";
            case "woodland_mansion", "mansion" -> "Лесной особняк";
            case "ocean_monument", "monument" -> "Подводная крепость";
            case "trial_chambers" -> "Испытательные палаты";
            case "desert_village", "village_desert" -> "Деревня в пустыне";
            case "plains_village", "village_plains" -> "Деревня на равнине";
            case "savanna_village", "village_savanna" -> "Деревня в саванне";
            case "snowy_village", "village_snowy" -> "Снежная деревня";
            case "taiga_village", "village_taiga" -> "Деревня в тайге";
            case "jungle_temple" -> "Храм в джунглях";
            case "swamp_hut" -> "Хижина ведьмы";
            case "ancient_city" -> "Древний город";
            case "desert_pyramid" -> "Пустынный храм";
            case "abandoned_camp" -> "Заброшенный лагерь";
            case "mineshaft" -> "Шахта";
            case "ocean_ruin_warm", "warm_ocean_ruins" -> "Тёплые руины";
            case "red_marker", "blue_marker" -> "Метка";
            default -> "Цель карты";
        };
    }
}
