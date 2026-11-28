package dev.curatorium.exchange.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import javax.annotation.Nullable;

/**
 * Placed on a vehicle next to its storage (chests, vaults, ...). The owner can then load and
 * unload that storage from an Exchange Terminal while within range.
 */
public class CargoLinkBlock extends BaseEntityBlock {
    public static final MapCodec<CargoLinkBlock> CODEC = simpleCodec(CargoLinkBlock::new);

    public CargoLinkBlock(Properties props) {
        super(props);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CargoLinkBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof CargoLinkBlockEntity link) {
            link.setOwner(player.getUUID(), player.getGameProfile().getName());
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CargoLinkBlockEntity link) {
            if (link.getOwner() == null) link.setOwner(player.getUUID(), player.getGameProfile().getName());
            boolean mine = player.getUUID().equals(link.getOwner());
            player.displayClientMessage(mine
                    ? Component.translatable("message.creatorium_exchange.cargo_link_owner", link.getOwnerName())
                    : Component.translatable("message.creatorium_exchange.not_owner"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
