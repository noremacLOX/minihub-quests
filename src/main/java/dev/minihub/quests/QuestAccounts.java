package dev.minihub.quests;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.minihub.questwire.CosmeticStyle;
import dev.minihub.questwire.JournalState;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

final class QuestAccounts {
    private static final Gson JSON = new Gson();
    private final Path directory = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/players");
    private String totalsRound;
    private Map<String, Long> totals;

    record Reroll(String round, List<String> quests) {
        Reroll { quests = List.copyOf(quests); }
    }

    record DeathPoint(String round, String dimension, long pos) {}

    record Purchases(String round, Map<String, Integer> counts) {
        Purchases { counts = counts == null ? Map.of() : Map.copyOf(counts); }
    }

    record Account(int coins, Set<String> completed, Set<String> owned, String active, String completedRound,
            Set<String> receipts, Reroll reroll, DeathPoint deathPoint, Map<String, CosmeticStyle> cosmeticStyles, Purchases purchases,
            String title, String nickColor) {
        static final Account EMPTY = new Account(0, Set.of(), Set.of(), "", QuestRounds.STANDALONE, Set.of(), null, null, Map.of(), null, null, "");

        Account {
            if (coins < 0 || active == null) {
                throw new IllegalArgumentException("Invalid quest wallet");
            }
            coins = Math.min(coins, JournalState.COIN_LIMIT);
            completed = Set.copyOf(completed);
            owned = Set.copyOf(owned);
            receipts = receipts == null ? Set.of() : Set.copyOf(receipts);
            cosmeticStyles = cosmeticStyles == null ? Map.of() : Map.copyOf(cosmeticStyles);
            if (nickColor == null) nickColor = "";
            if (completedRound == null) completedRound = QuestRounds.STANDALONE;
            if (!active.isEmpty() && !owned.contains(active)) {
                throw new IllegalArgumentException("Active effect must be owned");
            }
        }

        Set<String> completedIn(String round) {
            return round.equals(completedRound) ? completed : Set.of();
        }

        Account award(Quest quest, String round) {
            Set<String> updated = new LinkedHashSet<>(completedIn(round));
            updated.add(quest.id);
            return new Account(balanceAfterReward(QuestAdmin.reward(quest)), updated, owned, active, round, receipts, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
        }

        Account credit(QuestRounds.Prize prize, String currentRound) {
            if (receipts.contains(prize.receipt())) return this;
            Set<String> paid = new LinkedHashSet<>(receipts);
            paid.add(prize.receipt());
            int balance = balanceAfterReward(prize.coins());
            if (prize.podium() || !currentRound.equals(prize.round())) {
                return new Account(balance, completed, owned, active, completedRound, paid, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
            }
            Set<String> done = new LinkedHashSet<>(completedIn(currentRound));
            done.add(prize.quest());
            return new Account(balance, done, owned, active, currentRound, paid, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
        }

        Account select(Cosmetic cosmetic) {
            if (owned.contains(cosmetic.id)) {
                return new Account(coins, completed, owned, cosmetic.id.equals(active) ? "" : cosmetic.id,
                    completedRound, receipts, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
            }
            Set<String> updated = new LinkedHashSet<>(owned);
            updated.add(cosmetic.id);
            return new Account(coins - QuestAdmin.price(cosmetic), completed, updated, cosmetic.id, completedRound, receipts, reroll, deathPoint, cosmeticStyles, nextPurchase(cosmetic.id), title, nickColor);
        }

        /** Buys (when not owned) and toggles an effect by id; used by custom effects. */
        Account select(String id, int price) {
            if (owned.contains(id)) {
                return new Account(coins, completed, owned, id.equals(active) ? "" : id,
                    completedRound, receipts, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
            }
            Set<String> updated = new LinkedHashSet<>(owned);
            updated.add(id);
            return new Account(coins - price, completed, updated, id, completedRound, receipts, reroll, deathPoint, cosmeticStyles, nextPurchase(id), title, nickColor);
        }

        /** Adds an effect to the collection for free without equipping it. */
        Account grantOwned(String id) {
            if (owned.contains(id)) return this;
            Set<String> updated = new LinkedHashSet<>(owned);
            updated.add(id);
            return new Account(coins, completed, updated, active, completedRound, receipts, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
        }

        Account grant(int amount) {
            return new Account(balanceAfterReward(amount), completed, owned, active, completedRound, receipts, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
        }

        /** Operator command: the balance set outright (clamped to 0..COIN_LIMIT). */
        Account withCoins(int amount) {
            return new Account(Math.max(0, amount), completed, owned, active, completedRound, receipts, reroll, deathPoint, cosmeticStyles, purchases, title, nickColor);
        }

        Account spend(int price, String product) {
            return new Account(coins - price, completed, owned, active, completedRound, receipts, reroll, deathPoint,
                cosmeticStyles, nextPurchase(product), title, nickColor);
        }

        int purchaseCount(String round, String product) {
            return purchases != null && round.equals(purchases.round()) ? purchases.counts().getOrDefault(product, 0) : 0;
        }

        private Purchases nextPurchase(String product) {
            String round = QuestsMod.ROUNDS.current().id();
            var counts = new HashMap<>(purchases != null && round.equals(purchases.round()) ? purchases.counts() : Map.of());
            counts.merge(product, 1, (count, increment) -> count == Integer.MAX_VALUE ? count : count + increment);
            return new Purchases(round, counts);
        }

        Account reroll(int price, String round, List<String> quests) {
            return new Account(coins - price, completed, owned, active, completedRound, receipts, new Reroll(round, quests), deathPoint, cosmeticStyles, nextPurchase(ShopService.REROLL.id), title, nickColor);
        }

        Account withDeath(DeathPoint death) {
            return new Account(coins, completed, owned, active, completedRound, receipts, reroll, death, cosmeticStyles, purchases, title, nickColor);
        }

        CosmeticStyle cosmeticStyle(String id) {
            var style = cosmeticStyles.getOrDefault(id, CosmeticStyle.DEFAULT);
            return style.valid() ? style : CosmeticStyle.DEFAULT;
        }

        Account style(String id, CosmeticStyle style) {
            var styles = new HashMap<>(cosmeticStyles);
            if (style.equals(CosmeticStyle.DEFAULT)) styles.remove(id);
            else styles.put(id, style);
            return new Account(coins, completed, owned, active, completedRound, receipts, reroll, deathPoint, styles, purchases, title, nickColor);
        }

        /** null = automatic, "" = none, else a title id (see {@link Titles}). */
        Account withTitle(String id) {
            return new Account(coins, completed, owned, active, completedRound, receipts, reroll, deathPoint, cosmeticStyles, purchases, id, nickColor);
        }

        Account withNickColor(String id) {
            return new Account(coins, completed, owned, active, completedRound, receipts, reroll, deathPoint, cosmeticStyles, purchases, title, id);
        }

        private int balanceAfterReward(int reward) {
            return coins + Math.min(reward, JournalState.COIN_LIMIT - coins);
        }
    }

    Account load(ServerPlayer player) {
        Path path = file(player);
        try {
            JsonObject stored = readJson(path, JsonObject.class);
            if (stored == null) return Account.EMPTY;
            var balance = stored.get("coins");
            boolean aboveLimit = balance != null && balance.isJsonPrimitive()
                && balance.getAsLong() > JournalState.COIN_LIMIT;
            if (aboveLimit) stored.addProperty("coins", JournalState.COIN_LIMIT);
            Account account = JSON.fromJson(stored, Account.class);
            if (aboveLimit) save(player, account);
            return account;
        } catch (IOException | RuntimeException error) {
            QuestsMod.LOG.error("Could not read quest wallet {}", path, error);
            return null;
        }
    }

    boolean save(ServerPlayer player, Account account) {
        Path path = file(player);
        try {
            writeJson(path, account);
            return true;
        } catch (IOException | RuntimeException error) {
            QuestsMod.LOG.error("Could not save quest wallet {}", path, error);
            return false;
        }
    }

    void resetPurchaseTotals() {
        totalsRound = null;
        totals = null;
    }

    long roundPurchaseCount(String round, String product) {
        if (!round.equals(totalsRound)) {
            totalsRound = round;
            totals = null;
            try {
                var loaded = new HashMap<String, Long>();
                if (Files.exists(directory)) {
                    try (var files = Files.newDirectoryStream(directory, "*.json")) {
                        for (var path : files) {
                            var wallet = readJson(path, JsonObject.class);
                            if (wallet == null) continue;
                            var purchases = JSON.fromJson(wallet.get("purchases"), Purchases.class);
                            if (purchases != null && round.equals(purchases.round())) {
                                purchases.counts().forEach((id, count) -> loaded.merge(id, (long) count, Long::sum));
                            }
                        }
                    }
                }
                totals = loaded;
            } catch (IOException | RuntimeException error) {
                QuestsMod.LOG.error("Could not read shop purchase totals for round {}", round, error);
            }
        }
        return totals == null ? -1 : totals.getOrDefault(product, 0L);
    }

    void updatePurchaseTotals(Account before, Account after) {
        var old = before == null ? null : before.purchases();
        var next = after.purchases();
        if (totals == null || java.util.Objects.equals(old, next)) return;
        if (old != null && totalsRound.equals(old.round())) {
            old.counts().forEach((id, count) -> totals.merge(id, -(long) count, Long::sum));
        }
        if (next != null && totalsRound.equals(next.round())) {
            next.counts().forEach((id, count) -> totals.merge(id, (long) count, Long::sum));
        }
    }

    static <T> T readJson(Path path, Class<T> type) throws IOException {
        if (Files.notExists(path)) return null;
        T value = JSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), type);
        if (value == null) throw new IOException("Empty data file: " + path);
        return value;
    }

    static void writeJson(Path path, Object value) throws IOException {
        Path parent = path.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, "quest-data-", ".tmp");
        try {
            Files.writeString(temporary, JSON.toJson(value), StandardCharsets.UTF_8);
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private Path file(ServerPlayer player) {
        return directory.resolve(player.getUUID() + ".json");
    }
}
