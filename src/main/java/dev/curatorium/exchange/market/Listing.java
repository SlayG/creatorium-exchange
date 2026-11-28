package dev.curatorium.exchange.market;

import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/** Items one player has put up for sale at a single price per item (in spurs). */
public final class Listing {
    public final long id;
    public final UUID seller;
    public final String sellerName;
    public final ItemStack item;
    public int remaining;
    public final int pricePerItem;
    public final long createdAt;
    /** Terminal the items are stored at ({@link TerminalInfo#ANYWHERE} for listings from before v0.2). */
    public final String terminal;

    public Listing(long id, UUID seller, String sellerName, ItemStack item, int remaining, int pricePerItem, long createdAt, String terminal) {
        this.id = id;
        this.seller = seller;
        this.sellerName = sellerName;
        this.item = item.copyWithCount(1);
        this.remaining = remaining;
        this.pricePerItem = pricePerItem;
        this.createdAt = createdAt;
        this.terminal = terminal;
    }

    /** Whether these items can be bought at {@code terminalKey}. */
    public boolean buyableAt(String terminalKey) {
        return terminal.equals(TerminalInfo.ANYWHERE) || terminal.equals(terminalKey);
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.putLong("Id", id);
        t.putUUID("Seller", seller);
        t.putString("SellerName", sellerName);
        t.put("Item", item.save(registries));
        t.putInt("Remaining", remaining);
        t.putInt("Price", pricePerItem);
        t.putLong("Created", createdAt);
        t.putString("Terminal", terminal);
        return t;
    }

    public static Listing load(CompoundTag t, HolderLookup.Provider registries) {
        ItemStack stack = ItemStack.parseOptional(registries, t.getCompound("Item"));
        if (stack.isEmpty()) return null;
        return new Listing(t.getLong("Id"), t.getUUID("Seller"), t.getString("SellerName"), stack,
                t.getInt("Remaining"), t.getInt("Price"), t.getLong("Created"), t.getString("Terminal"));
    }
}
