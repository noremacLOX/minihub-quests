package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record JournalState(long view, boolean open, boolean shop, String round, String mode, boolean questsAvailable, boolean playing,
        int coins, List<Card> quests, List<Offer> offers, List<Target> targets, List<Offer> ownedEffects, boolean settingsView,
        String notice) implements CustomPacketPayload {
    public static final int COIN_LIMIT = 500;
    private static final int CATALOG_LIMIT = 128;
    public static final int TARGET_LIMIT = 512;
    public static final Type<JournalState> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "journal_v5"));
    public static final StreamCodec<RegistryFriendlyByteBuf, JournalState> CODEC =
        StreamCodec.of(JournalState::write, JournalState::read);

    public JournalState {
        quests = List.copyOf(quests);
        offers = List.copyOf(offers);
        targets = List.copyOf(targets);
        ownedEffects = List.copyOf(ownedEffects);
    }

    public JournalState(long view, boolean open, boolean shop, String round, String mode, boolean questsAvailable,
            boolean playing, int coins, List<Card> quests, List<Offer> offers, List<Target> targets, String notice) {
        this(view, open, shop, round, mode, questsAvailable, playing, coins, quests, offers, targets, List.of(), false, notice);
    }

    public JournalState(long view, boolean open, boolean shop, String round, String mode, boolean questsAvailable,
            boolean playing, int coins, List<Card> quests, List<Offer> offers, List<Target> targets,
            List<Offer> ownedEffects, String notice) {
        this(view, open, shop, round, mode, questsAvailable, playing, coins, quests, offers, targets, ownedEffects, false, notice);
    }

    public record Card(String id, String title, String hint, String icon, String unit,
            int reward, int progress, int goal, boolean done, String winner) {}
    public record Offer(String id, String title, String icon, int price, boolean owned, boolean active,
            ShopSection section, String description, String blocked) {}
    public record Target(String offer, String id, String title) {}

    public JournalState withNotice(String message) {
        return new JournalState(view, open, shop, round, mode, questsAvailable, playing, coins, quests, offers,
            targets, ownedEffects, settingsView, message);
    }

    public static void registerPayloads() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
        PayloadTypeRegistry.clientboundPlay().register(QuestRewardSound.TYPE, QuestRewardSound.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(JournalAction.TYPE, JournalAction.CODEC);
    }

    private static void write(RegistryFriendlyByteBuf buf, JournalState state) {
        buf.writeVarLong(state.view);
        buf.writeBoolean(state.open);
        buf.writeBoolean(state.shop);
        buf.writeUtf(state.round, 64);
        buf.writeUtf(state.mode, 40);
        buf.writeBoolean(state.questsAvailable);
        buf.writeBoolean(state.playing);
        buf.writeVarInt(state.coins);
        buf.writeVarInt(state.quests.size());
        for (Card card : state.quests) {
            buf.writeUtf(card.id, 64);
            buf.writeUtf(card.title, 96);
            buf.writeUtf(card.hint, 320);
            buf.writeUtf(card.icon, 128);
            buf.writeUtf(card.unit, 32);
            buf.writeVarInt(card.reward);
            buf.writeVarInt(card.progress);
            buf.writeVarInt(card.goal);
            buf.writeBoolean(card.done);
            buf.writeUtf(card.winner, 40);
        }
        writeOffers(buf, state.offers);
        buf.writeVarInt(state.targets.size());
        for (Target target : state.targets) {
            buf.writeUtf(target.offer, 64);
            buf.writeUtf(target.id, 160);
            buf.writeUtf(target.title, 120);
        }
        writeOffers(buf, state.ownedEffects);
        buf.writeBoolean(state.settingsView);
        buf.writeUtf(state.notice, 160);
    }

    private static JournalState read(RegistryFriendlyByteBuf buf) {
        long view = buf.readVarLong();
        boolean open = buf.readBoolean();
        boolean shop = buf.readBoolean();
        String round = buf.readUtf(64);
        String mode = buf.readUtf(40);
        boolean questsAvailable = buf.readBoolean();
        boolean playing = buf.readBoolean();
        int coins = buf.readVarInt();
        List<Card> quests = new ArrayList<>();
        for (int i = 0, size = readSize(buf); i < size; i++) {
            quests.add(new Card(buf.readUtf(64), buf.readUtf(96), buf.readUtf(320), buf.readUtf(128), buf.readUtf(32),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readUtf(40)));
        }
        List<Offer> offers = readOffers(buf);
        int targetCount = buf.readVarInt();
        if (targetCount < 0 || targetCount > TARGET_LIMIT) throw new DecoderException("Invalid shop target count");
        List<Target> targets = new ArrayList<>(targetCount);
        for (int i = 0; i < targetCount; i++) {
            targets.add(new Target(buf.readUtf(64), buf.readUtf(160), buf.readUtf(120)));
        }
        return new JournalState(view, open, shop, round, mode, questsAvailable, playing, coins, quests, offers, targets,
            readOffers(buf), buf.readBoolean(),
            buf.readUtf(160));
    }

    private static void writeOffers(RegistryFriendlyByteBuf buf, List<Offer> offers) {
        buf.writeVarInt(offers.size());
        for (Offer offer : offers) {
            buf.writeUtf(offer.id, 64);
            buf.writeUtf(offer.title, 96);
            buf.writeUtf(offer.icon, 128);
            buf.writeVarInt(offer.price);
            buf.writeBoolean(offer.owned);
            buf.writeBoolean(offer.active);
            buf.writeEnum(offer.section);
            buf.writeUtf(offer.description, 240);
            buf.writeUtf(offer.blocked, 120);
        }
    }

    private static List<Offer> readOffers(RegistryFriendlyByteBuf buf) {
        int size = readSize(buf);
        List<Offer> offers = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            offers.add(new Offer(buf.readUtf(64), buf.readUtf(96), buf.readUtf(128),
                buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readEnum(ShopSection.class),
                buf.readUtf(240), buf.readUtf(120)));
        }
        return offers;
    }

    private static int readSize(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > CATALOG_LIMIT) throw new DecoderException("Invalid journal catalog length");
        return count;
    }

    @Override
    public Type<JournalState> type() {
        return TYPE;
    }
}
