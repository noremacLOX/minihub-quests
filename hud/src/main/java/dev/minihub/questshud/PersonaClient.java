package dev.minihub.questshud;

import dev.minihub.questwire.PersonaWire;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;

/** Titles ("титулы") and nick colours: the last State for the settings page, the Tags of online players for name tags. */
public final class PersonaClient {
    private PersonaClient() {}

    /** Gold of the "[Титул]" text. */
    static final int TITLE_RGB = 0xFFC15A;

    private static volatile PersonaWire.State state;
    private static volatile Map<UUID, PersonaWire.Tag> tags = Map.of();

    static void register() {
        PersonaWire.register();
        SettingsHooks.registerPage(PersonaPage.ID, "Персона", "medal", new PersonaPage());
        ClientPlayNetworking.registerGlobalReceiver(PersonaWire.State.TYPE, (payload, context) -> state = payload);
        ClientPlayNetworking.registerGlobalReceiver(PersonaWire.Tags.TYPE, (payload, context) -> {
            var map = new HashMap<UUID, PersonaWire.Tag>();
            for (var tag : payload.tags()) map.put(tag.player(), tag);
            tags = map;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { state = null; tags = Map.of(); });
    }

    static PersonaWire.State state() { return state; }

    /** The server has this feature (it registered the receivers for our packets). */
    static boolean supported() { return ClientPlayNetworking.canSend(PersonaWire.Request.TYPE); }

    static void request() {
        if (supported()) ClientPlayNetworking.send(new PersonaWire.Request());
    }

    /** title: "" none, {@link PersonaWire#AUTO} automatic, else an id. color: "" default. */
    static void choose(String title, String color) {
        if (!supported()) return;
        ClientPlayNetworking.send(new PersonaWire.Choose(title, color));
        request();
    }

    /** Name tag text with the title and the nick colour; the same component when the player has neither. */
    public static Component decorate(UUID player, Component name) {
        var tag = tags.get(player);
        if (tag == null) return name;
        boolean titled = !tag.title().isEmpty() && !name.getString().startsWith("[" + tag.title() + "] ");
        // A team colour stays: the nick colour only fills in when the name has no colour of its own.
        boolean tinted = tag.rgb() >= 0 && name.getStyle().getColor() == null;
        if (!titled && !tinted) return name;
        var body = tinted ? name.copy().withColor(tag.rgb()) : name;
        if (!titled) return body;
        // An empty root: appended to the gold literal the name would inherit its colour.
        return Component.empty().append(Component.literal("[" + tag.title() + "] ").withColor(TITLE_RGB)).append(body);
    }
}
