package dev.minihub.mapslot.devcheck;

import dev.minihub.mapslot.MapSlotWire;
import dev.minihub.mapslot.client.MapPointerOptions;
import dev.minihub.mapslot.client.MapSlotClient;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Predicate;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Dev-only scripted check for the test client. Not part of the release jar. */
public final class DevCheck implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("DEVCHECK");
    private static final String GIVE_MAP = "give @s minecraft:buried_treasure_map[minecraft:map_decorations={t:{type:\"minecraft:red_x\",x:20,z:30,rotation:0}}]";
    private final Deque<Predicate<Minecraft>> steps = new ArrayDeque<>();
    private boolean planned;
    private int waited;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft client) {
        if (client.player == null || client.getConnection() == null) {
            planned = false;
            steps.clear();
            return;
        }
        if (!planned) {
            if (!ClientPlayNetworking.canSend(MapSlotWire.Click.TYPE)) return;
            planned = true;
            once(c -> { if (!c.player.isAlive()) c.player.respawn(); });
            wait(60);
            once(c -> plan(c, !MapSlotClient.storedMap().isEmpty()));
            return;
        }
        while (!steps.isEmpty() && steps.peekFirst().test(client)) steps.removeFirst();
    }

    private void plan(Minecraft client, boolean phaseB) {
        LOG.info("DEVCHECK start, slot on join: {}", phaseB ? "has map" : "empty");
        if (phaseB) check("map still in slot after reconnect/restart", true);
        phaseA();
        phaseB();
    }

    private void phaseA() {
        once(c -> c.getConnection().sendCommand("tp @s 9.5 -60 4.5"));
        once(c -> {
            if (!MapSlotClient.storedMap().isEmpty()) ClientPlayNetworking.send(new MapSlotWire.Click(MapSlotWire.Click.QUICK_MOVE));
        });
        wait(10);
        once(c -> {
            if (find(c, Items.BURIED_TREASURE_MAP) < 0) c.getConnection().sendCommand(GIVE_MAP);
            if (find(c, Items.DIRT) < 0) c.getConnection().sendCommand("give @s minecraft:dirt 5");
        });
        wait(10);
        once(c -> {
            int map = find(c, Items.BURIED_TREASURE_MAP);
            if (map >= 0 && map < 9) c.player.getInventory().setSelectedSlot(map);
        });
        wait(20);
        once(c -> look(c, 30));
        shot("A1-hud-map-in-hand");
        once(c -> c.gui.setScreen(new InventoryScreen(c.player)));
        wait(15);
        shot("A2-inventory-empty-slot");
        // Refusal: dirt must stay on the cursor.
        once(c -> pickUp(c, Items.DIRT));
        once(c -> ClientPlayNetworking.send(new MapSlotWire.Click(MapSlotWire.Click.PUT_OR_TAKE)));
        wait(15);
        once(c -> check("dirt refused", MapSlotClient.storedMap().isEmpty() && carried(c, Items.DIRT)));
        once(c -> putBack(c));
        wait(10);
        // Put the treasure map in.
        once(c -> pickUp(c, Items.BURIED_TREASURE_MAP));
        wait(5);
        once(c -> ClientPlayNetworking.send(new MapSlotWire.Click(MapSlotWire.Click.PUT_OR_TAKE)));
        wait(15);
        once(c -> check("map stored", MapSlotClient.storedMap().is(Items.BURIED_TREASURE_MAP) && c.player.containerMenu.getCarried().isEmpty()
            && find(c, Items.BURIED_TREASURE_MAP) < 0));
        shot("A3-inventory-slot-filled");
        once(c -> c.gui.setScreen(null));
        once(c -> c.player.getInventory().setSelectedSlot(8));
        wait(40);
        once(c -> check("chest found under X", MapSlotClient.foundChest() != null
            && MapSlotClient.foundChest().getX() == 20 && MapSlotClient.foundChest().getY() == -63 && MapSlotClient.foundChest().getZ() == 30));
        once(c -> look(c, 25));
        wait(5);
        shot("A4-hud-from-slot-chest-marker");
        once(c -> c.getConnection().sendCommand("tp @s 20.5 -60 32.5"));
        wait(30);
        once(c -> look(c, 60));
        wait(10);
        shot("A5-dig-here");
        once(c -> { MapPointerOptions.get().reset(); c.gui.setScreen(MapSlotClient.settingsScreen(null)); });
        wait(15);
        shot("A6-settings-screen");
        once(c -> c.gui.setScreen(null));
        once(c -> c.getConnection().sendCommand("tp @s 9.5 -60 4.5"));
        wait(20);
        once(c -> { look(c, 25); var o = MapPointerOptions.get(); o.apply(MapPointerOptions.Preset.RIGHT_BOTTOM); o.twoLines = false; });
        wait(5);
        shot("A7-right-bottom-one-line");
        once(c -> { var o = MapPointerOptions.get(); o.reset(); o.apply(MapPointerOptions.Preset.LEFT_CENTER); o.size = 8; });
        wait(5);
        shot("A8-left-center-150");
        once(c -> MapPointerOptions.get().reset());
        once(c -> LOG.info("DEVCHECK PHASE A DONE"));
    }

    private void phaseB() {
        once(c -> c.gui.setScreen(new InventoryScreen(c.player)));
        wait(15);
        shot("B1-after-restart");
        once(c -> ClientPlayNetworking.send(new MapSlotWire.Click(MapSlotWire.Click.QUICK_MOVE)));
        wait(15);
        once(c -> check("shift-click moves map to inventory", MapSlotClient.storedMap().isEmpty() && find(c, Items.BURIED_TREASURE_MAP) >= 0));
        once(c -> pickUp(c, Items.BURIED_TREASURE_MAP));
        wait(5);
        once(c -> ClientPlayNetworking.send(new MapSlotWire.Click(MapSlotWire.Click.PUT_OR_TAKE)));
        wait(15);
        once(c -> check("map back in slot", MapSlotClient.storedMap().is(Items.BURIED_TREASURE_MAP)));
        once(c -> c.gui.setScreen(null));
        // Death without keepInventory: the map drops.
        once(c -> c.getConnection().sendCommand("gamerule keep_inventory false"));
        once(c -> c.getConnection().sendCommand("clear @s minecraft:buried_treasure_map"));
        once(c -> c.getConnection().sendCommand("kill @e[type=item]"));
        wait(5);
        once(c -> c.getConnection().sendCommand("kill @s"));
        wait(30);
        once(c -> c.getConnection().sendCommand("execute if entity @e[type=item,nbt={Item:{id:\"minecraft:filled_map\"}}] run say DEVCHECK dropped map item present"));
        wait(5);
        once(c -> c.player.respawn());
        wait(40);
        once(c -> check("slot empty after death (map dropped)", MapSlotClient.storedMap().isEmpty()));
        once(c -> c.getConnection().sendCommand("kill @e[type=item]"));
        // Death with keepInventory: the map stays.
        once(c -> c.getConnection().sendCommand("gamerule keep_inventory true"));
        once(c -> c.getConnection().sendCommand(GIVE_MAP));
        wait(10);
        once(c -> c.gui.setScreen(new InventoryScreen(c.player)));
        wait(10);
        once(c -> pickUp(c, Items.BURIED_TREASURE_MAP));
        wait(5);
        once(c -> ClientPlayNetworking.send(new MapSlotWire.Click(MapSlotWire.Click.PUT_OR_TAKE)));
        wait(15);
        once(c -> c.gui.setScreen(null));
        once(c -> c.getConnection().sendCommand("kill @s"));
        wait(30);
        once(c -> c.player.respawn());
        wait(40);
        once(c -> check("slot kept after death with keepInventory", MapSlotClient.storedMap().is(Items.BURIED_TREASURE_MAP)));
        once(c -> LOG.info("DEVCHECK PHASE B DONE (map left in slot for the restart check)"));
    }

    // ---- helpers ----

    private static void look(Minecraft c, float pitch) {
        double dx = 20.5 - c.player.getX();
        double dz = 30.5 - c.player.getZ();
        c.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        c.player.setXRot(pitch);
    }

    private static int find(Minecraft c, Item item) {
        var inventory = c.player.getInventory();
        for (int i = 0; i < 36; i++) if (inventory.getItem(i).is(item)) return i;
        return -1;
    }

    private static int menuSlot(int inventoryIndex) {
        return inventoryIndex < 9 ? 36 + inventoryIndex : inventoryIndex;
    }

    private static int lastPicked = -1;

    private static void pickUp(Minecraft c, Item item) {
        int index = find(c, item);
        if (index < 0) return;
        lastPicked = index;
        c.gameMode.handleContainerInput(c.player.containerMenu.containerId, menuSlot(index), 0, ContainerInput.PICKUP, c.player);
    }

    private static void putBack(Minecraft c) {
        if (lastPicked < 0 || c.player.containerMenu.getCarried().isEmpty()) return;
        c.gameMode.handleContainerInput(c.player.containerMenu.containerId, menuSlot(lastPicked), 0, ContainerInput.PICKUP, c.player);
    }

    private static boolean carried(Minecraft c, Item item) {
        return c.player.containerMenu.getCarried().is(item);
    }

    private static void check(String name, boolean ok) {
        LOG.info("DEVCHECK {} {}", ok ? "PASS" : "FAIL", name);
    }

    private void wait(int ticks) {
        steps.addLast(c -> {
            if (++waited < ticks) return false;
            waited = 0;
            return true;
        });
    }

    private void once(java.util.function.Consumer<Minecraft> action) {
        steps.addLast(c -> {
            action.accept(c);
            return true;
        });
    }

    private void shot(String name) {
        once(c -> {
            Screenshot.grab(c, false);
            LOG.info("DEVCHECK screenshot {}", name);
        });
        wait(5);
    }
}
