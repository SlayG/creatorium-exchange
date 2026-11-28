package dev.curatorium.exchange.market;

import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

/**
 * An item type plus a count that may exceed a normal stack. The template always has count 1
 * (item stacks can't be saved with counts above 99).
 */
public final class Stock {
    public final ItemStack item;
    public int count;

    public Stock(ItemStack item, int count) {
        this.item = item.copyWithCount(1);
        this.count = count;
    }

    public boolean matches(ItemStack other) {
        return ItemStack.isSameItemSameComponents(item, other);
    }

    public static void addTo(List<Stock> list, ItemStack stack, int count) {
        if (stack.isEmpty() || count <= 0) return;
        for (Stock s : list) {
            if (s.matches(stack)) { s.count += count; return; }
        }
        list.add(new Stock(stack, count));
    }

    public static Stock find(List<Stock> list, ItemStack stack) {
        for (Stock s : list) if (s.matches(stack)) return s;
        return null;
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("Item", item.save(registries));
        tag.putInt("Count", count);
        return tag;
    }

    public static Stock load(CompoundTag tag, HolderLookup.Provider registries) {
        ItemStack stack = ItemStack.parseOptional(registries, tag.getCompound("Item"));
        return stack.isEmpty() ? null : new Stock(stack, tag.getInt("Count"));
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, Stock> STREAM_CODEC = StreamCodec.of(
            (buf, s) -> { ItemStack.STREAM_CODEC.encode(buf, s.item); buf.writeVarInt(s.count); },
            buf -> new Stock(ItemStack.STREAM_CODEC.decode(buf), buf.readVarInt()));
}
