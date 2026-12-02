package dev.curatorium.exchange.block;

import com.mojang.serialization.MapCodec;
import dev.curatorium.exchange.market.MarketService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import dev.curatorium.exchange.market.TerminalInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import javax.annotation.Nullable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import dev.curatorium.exchange.ModRegistry;
import dev.curatorium.exchange.compat.BankCompat;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

public class TerminalBlock extends BaseEntityBlock {
    public static final MapCodec<TerminalBlock> CODEC = simpleCodec(TerminalBlock::new);
    /** The Frogport's outline: a base plate with the frog on top. */
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(0, 0, 0, 16, 4, 16),
            Block.box(2, 2, 2, 14, 14, 14));

    public TerminalBlock(Properties props) {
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
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TerminalBlockEntity(pos, state);
    }

    @Override
    public @Nullable <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        // Only the client animates; the server just tracks who's using the terminal.
        return level.isClientSide ? createTickerHelper(type, ModRegistry.TERMINAL_BE.get(), TerminalBlockEntity::clientTick) : null;
    }

    /** Admin-mode terminals can't be mined (the server also refuses the break, creative included). */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof TerminalBlockEntity be && be.isAdmin()) return 0;
        return super.getDestroyProgress(state, player, level, pos);
    }

    public static void registerEvents(IEventBus bus) {
        bus.addListener(BlockEvent.BreakEvent.class, e -> {
            if (!e.getState().is(ModRegistry.TERMINAL.get()) || !(e.getLevel() instanceof ServerLevel sl)) return;
            if (!MarketService.get(sl.getServer()).isAdmin(TerminalInfo.keyOf(sl, e.getPos()))) return;
            e.setCanceled(true);
            e.getPlayer().displayClientMessage(Component.literal("This Exchange is in admin mode and can't be broken."), true);
        });
        // Shift + right-click with a bank card binds it to you, like using the card on its own.
        bus.addListener(PlayerInteractEvent.RightClickBlock.class, e -> {
            if (!e.getEntity().isSecondaryUseActive() || !BankCompat.isBankCard(e.getItemStack())) return;
            if (!e.getLevel().getBlockState(e.getPos()).is(ModRegistry.TERMINAL.get())) return;
            if (!e.getLevel().isClientSide) BankCompat.bindCard(e.getEntity(), e.getItemStack());
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide));
        });
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) MarketService.get(sp.server).openAt(sp, TerminalInfo.keyOf(level, pos));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer != null && level.getBlockEntity(pos) instanceof TerminalBlockEntity be) be.faceTowards(placer.getX(), placer.getZ());
        if (level instanceof ServerLevel sl) {
            MarketService.get(sl.getServer()).ensureTerminal(sl, pos, placer instanceof ServerPlayer sp ? sp : null);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            MarketService.get(sl.getServer()).terminalRemoved(sl, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
