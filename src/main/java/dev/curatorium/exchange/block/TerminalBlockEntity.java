package dev.curatorium.exchange.block;

import com.simibubi.create.content.logistics.packagePort.frogport.FrogportSounds;
import dev.curatorium.exchange.ModRegistry;
import dev.curatorium.exchange.compat.SableCompat;
import dev.curatorium.exchange.market.MarketService;
import dev.curatorium.exchange.market.TerminalInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Market data lives in MarketData; this holds only what the frog needs to look right: which way
 * it was placed facing, and how many players have the market open here (its mouth opens while
 * anyone does). On the client it also turns to watch the nearest player and sparkles gold.
 */
public class TerminalBlockEntity extends BlockEntity {
    /** Block event id carrying the viewer count, like a chest's open count. */
    static final int VIEWERS_EVENT = 1;
    /** Block event id: a trade just happened here, so the frog sparkles like a trading villager. */
    static final int TRADE_EVENT = 2;
    /** How close a player must be for the frog to turn and watch them. */
    private static final double WATCH_RANGE = 8;
    /** Most the frog turns per tick, in degrees. */
    private static final float MAX_TURN = 15F;
    /** Same speed as the Frogport's manual-open animation: fully open in three ticks. */
    private static final float OPEN_SPEED = 0.35F;

    private String key;
    private float yaw;
    private int viewers;
    /** Copy of the terminal's admin mode, synced to clients so they don't try to break it. */
    private boolean admin;

    // Client-side animation state.
    private float openProgress, prevOpenProgress;
    private FrogportSounds sounds;
    private float renderYaw, prevRenderYaw;
    private boolean yawReady;
    private Boolean onShip;

    public TerminalBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.TERMINAL_BE.get(), pos, state);
    }

    public String key() {
        if (key == null && level != null) key = TerminalInfo.keyOf(level, worldPosition);
        return key;
    }

    public float yaw() {
        return yaw;
    }

    /** Turns the frog to face the placer, snapped to 11.25° steps like the Frogport. */
    void faceTowards(double fromX, double fromZ) {
        double dx = worldPosition.getX() + 0.5 - fromX;
        double dz = worldPosition.getZ() + 0.5 - fromZ;
        yaw = Math.round((float) (Mth.atan2(dx, dz) * Mth.RAD_TO_DEG) / 11.25F) * 11.25F;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /** Server: sets how many players are using this terminal and tells nearby clients. */
    public void setViewers(int count) {
        if (level == null || level.isClientSide || count == viewers) return;
        viewers = count;
        level.blockEvent(worldPosition, getBlockState().getBlock(), VIEWERS_EVENT, count);
    }

    public boolean isAdmin() {
        return admin;
    }

    /** Server: admin mode changed; tell nearby clients. */
    public void setAdmin(boolean admin) {
        if (this.admin == admin) return;
        this.admin = admin;
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /** Server: a purchase or listing went through here; nearby players see a burst of sparkles. */
    public void celebrate() {
        if (level != null && !level.isClientSide) level.blockEvent(worldPosition, getBlockState().getBlock(), TRADE_EVENT, 0);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id == TRADE_EVENT) {
            if (level != null && level.isClientSide) for (int i = 0; i < 7; i++) sparkle(level, worldPosition, level.random, 0.02);
            return true;
        }
        if (id != VIEWERS_EVENT) return super.triggerEvent(id, param);
        if (level != null && level.isClientSide && viewers == 0 && param > 0) sounds().open(level, worldPosition);
        viewers = param;
        return true;
    }

    /** How far open the mouth is (0-1), smoothed for this frame. */
    public float openProgress(float partialTick) {
        return Mth.lerp(partialTick, prevOpenProgress, openProgress);
    }

    /** The frog's current heading for this frame, in degrees. */
    public float renderYaw(float partialTick) {
        return yawReady ? Mth.rotLerp(partialTick, prevRenderYaw, renderYaw) : yaw;
    }

    static void clientTick(Level level, BlockPos pos, BlockState state, TerminalBlockEntity be) {
        be.turnTowardsWatcher(level, pos);
        if (be.viewers > 0 && level.random.nextInt(5) == 0) sparkle(level, pos, level.random, 0);
        be.prevOpenProgress = be.openProgress;
        float target = be.viewers > 0 ? 1 : 0;
        if (be.openProgress == target) return;
        be.openProgress = target > be.openProgress
                ? Math.min(target, be.openProgress + OPEN_SPEED)
                : Math.max(target, be.openProgress - OPEN_SPEED);
        if (be.openProgress == 0) be.sounds().close(level, pos);
    }

    /** Turns smoothly to face the nearest player in range, or back to the placed heading. */
    private void turnTowardsWatcher(Level level, BlockPos pos) {
        if (!yawReady) { renderYaw = prevRenderYaw = yaw; yawReady = true; }
        prevRenderYaw = renderYaw;
        // A frog on a Sable ship lives in the ship's own space, away from the players; leave it be.
        if (onShip == null) onShip = SableCompat.isOnSubLevel(level, pos);
        float target = yaw;
        if (!onShip) {
            double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
            Player p = level.getNearestPlayer(cx, cy, cz, WATCH_RANGE, EntitySelector.NO_SPECTATORS);
            if (p != null) target = (float) (Mth.atan2(cx - p.getX(), cz - p.getZ()) * Mth.RAD_TO_DEG);
        }
        float diff = Mth.wrapDegrees(target - renderYaw);
        renderYaw = Mth.wrapDegrees(renderYaw + Mth.clamp(diff * 0.3F, -MAX_TURN, MAX_TURN));
    }

    /** One gold sparkle somewhere around the frog's head. */
    private static void sparkle(Level level, BlockPos pos, RandomSource r, double speed) {
        level.addParticle(ModRegistry.GOLD_SPARKLE.get(),
                pos.getX() + 0.5 + (r.nextDouble() - 0.5) * 1.1,
                pos.getY() + 0.7 + r.nextDouble() * 0.6,
                pos.getZ() + 0.5 + (r.nextDouble() - 0.5) * 1.1,
                r.nextGaussian() * speed, r.nextGaussian() * speed, r.nextGaussian() * speed);
    }

    private FrogportSounds sounds() {
        if (sounds == null) sounds = new FrogportSounds();
        return sounds;
    }

    // ---------------------------------------------------------------- saving & syncing

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("Yaw", yaw);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        yaw = tag.getFloat("Yaw");
        if (tag.contains("Viewers")) {
            viewers = tag.getInt("Viewers");
            admin = tag.getBoolean("Admin");
            // Joining next to a terminal already in use: show it open straight away.
            openProgress = prevOpenProgress = viewers > 0 ? 1 : 0;
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        tag.putInt("Viewers", viewers);
        tag.putBoolean("Admin", admin);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel sl) {
            AccessPoints.add(this);
            // Terminals placed before v0.2 aren't registered yet.
            MarketService service = MarketService.get(sl.getServer());
            service.ensureTerminal(sl, worldPosition, null);
            viewers = service.viewersAt(key());
            admin = service.isAdmin(key());
        }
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
