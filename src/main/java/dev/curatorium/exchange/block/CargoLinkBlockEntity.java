package dev.curatorium.exchange.block;

import dev.curatorium.exchange.ModRegistry;
import dev.curatorium.exchange.market.Stock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import javax.annotation.Nullable;

/** Exposes the item storage touching this block (on any side) to its owner's exchange. */
public class CargoLinkBlockEntity extends BlockEntity {
    private @Nullable UUID owner;
    private String ownerName = "";

    public CargoLinkBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.CARGO_LINK_BE.get(), pos, state);
    }

    public @Nullable UUID getOwner() { return owner; }
    public String getOwnerName() { return ownerName; }

    public void setOwner(UUID id, String name) {
        owner = id;
        ownerName = name;
        setChanged();
    }

    /** Item handlers of every adjacent block that has one. */
    public List<IItemHandler> handlers() {
        List<IItemHandler> out = new ArrayList<>();
        if (level == null) return out;
        for (Direction d : Direction.values()) {
            BlockPos n = worldPosition.relative(d);
            if (level.getBlockEntity(n) instanceof CargoLinkBlockEntity) continue;
            IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, n, d.getOpposite());
            if (h != null && !out.contains(h)) out.add(h);
        }
        return out;
    }

    public List<Stock> contents() {
        List<Stock> out = new ArrayList<>();
        for (IItemHandler h : handlers()) {
            for (int i = 0; i < h.getSlots(); i++) Stock.addTo(out, h.getStackInSlot(i), h.getStackInSlot(i).getCount());
        }
        return out;
    }

    /** Removes up to {@code amount} items matching {@code template}; returns how many were removed. */
    public int extract(ItemStack template, int amount) {
        int removed = 0;
        for (IItemHandler h : handlers()) {
            for (int i = 0; i < h.getSlots() && removed < amount; i++) {
                if (!ItemStack.isSameItemSameComponents(h.getStackInSlot(i), template)) continue;
                removed += h.extractItem(i, amount - removed, false).getCount();
            }
        }
        return removed;
    }

    /** Inserts up to {@code amount} copies of {@code template}; returns how many fit. */
    public int insert(ItemStack template, int amount) {
        int inserted = 0;
        int max = template.getMaxStackSize();
        for (IItemHandler h : handlers()) {
            // Fill matching stacks first, then empty slots.
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < h.getSlots() && inserted < amount; i++) {
                    ItemStack in = h.getStackInSlot(i);
                    if (pass == 0 ? in.isEmpty() || !ItemStack.isSameItemSameComponents(in, template) : !in.isEmpty()) continue;
                    ItemStack offer = template.copyWithCount(Math.min(max, amount - inserted));
                    ItemStack rest = h.insertItem(i, offer, false);
                    inserted += offer.getCount() - rest.getCount();
                }
            }
        }
        return inserted;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID("Owner", owner);
        tag.putString("OwnerName", ownerName);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        ownerName = tag.getString("OwnerName");
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) AccessPoints.add(this);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        AccessPoints.remove(this);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        AccessPoints.remove(this);
    }
}
