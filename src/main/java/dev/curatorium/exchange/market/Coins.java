package dev.curatorium.exchange.market;

import dev.ithundxr.createnumismatics.content.backend.Coin;
import dev.ithundxr.createnumismatics.content.coins.CoinItem;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Physical Numismatics coins in a player's inventory. All amounts are in spurs, the smallest
 * coin; larger coins are worth a fixed number of spurs (see {@link Coin#value}).
 */
public final class Coins {
    public static boolean isCoin(ItemStack stack) {
        return stack.getItem() instanceof CoinItem;
    }

    public static long valueOf(ItemStack stack) {
        return stack.getItem() instanceof CoinItem c ? (long) c.coin.value * stack.getCount() : 0;
    }

    /** Total value of the coins in the player's main inventory and offhand. */
    public static long wallet(ServerPlayer player) {
        Inventory inv = player.getInventory();
        long total = 0;
        for (ItemStack s : inv.items) total += valueOf(s);
        for (ItemStack s : inv.offhand) total += valueOf(s);
        return total;
    }

    /**
     * Takes {@code amount} spurs from the player's coins, giving change as needed.
     * Returns false (and changes nothing) if they can't afford it.
     */
    public static boolean pay(ServerPlayer player, long amount) {
        if (amount <= 0) return true;
        if (wallet(player) < amount) return false;
        Inventory inv = player.getInventory();
        long taken = 0;
        // Spend the smallest coins first so players keep their big ones where possible.
        for (Coin coin : Coin.values()) {
            for (int pass = 0; pass < 2 && taken < amount; pass++) {
                var list = pass == 0 ? inv.items : inv.offhand;
                for (int i = 0; i < list.size() && taken < amount; i++) {
                    ItemStack s = list.get(i);
                    if (!(s.getItem() instanceof CoinItem c) || c.coin != coin) continue;
                    long need = amount - taken;
                    int use = (int) Math.min(s.getCount(), (need + coin.value - 1) / coin.value);
                    s.shrink(use);
                    taken += (long) use * coin.value;
                }
            }
        }
        if (taken > amount) give(player, taken - amount);
        inv.setChanged();
        return true;
    }

    /** Gives the player coins worth {@code amount} spurs, using the fewest coins. Drops what doesn't fit. */
    public static void give(ServerPlayer player, long amount) {
        while (amount > 0) {
            int chunk = (int) Math.min(amount, Integer.MAX_VALUE / 2);
            for (Map.Entry<Coin, Integer> e : Coin.getCoinsFromSpurAmount(chunk)) {
                int n = e.getValue();
                while (n > 0) {
                    ItemStack stack = e.getKey().asStack(1);
                    int take = Math.min(n, stack.getMaxStackSize());
                    stack.setCount(take);
                    n -= take;
                    if (!player.getInventory().add(stack) && !stack.isEmpty()) player.drop(stack, false);
                }
            }
            amount -= chunk;
        }
    }

    private Coins() {}
}
