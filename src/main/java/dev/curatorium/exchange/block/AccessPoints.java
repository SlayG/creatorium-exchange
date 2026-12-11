package dev.curatorium.exchange.block;

import dev.curatorium.exchange.ExchangeConfig;
import dev.curatorium.exchange.compat.SableCompat;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Tracks the terminals and cargo links currently loaded on the server, so range checks
 * don't have to scan the world. Block entities add themselves on load and remove
 * themselves when unloaded or broken.
 */
public final class AccessPoints {
    private static final Set<TerminalBlockEntity> TERMINALS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<CargoLinkBlockEntity> CARGO_LINKS = Collections.newSetFromMap(new WeakHashMap<>());

    static void add(BlockEntity be) {
        if (be instanceof TerminalBlockEntity t) TERMINALS.add(t);
        else if (be instanceof CargoLinkBlockEntity c) CARGO_LINKS.add(c);
    }

    static void remove(BlockEntity be) {
        TERMINALS.remove(be);
        CARGO_LINKS.remove(be);
    }

    public static void clear() {
        TERMINALS.clear();
        CARGO_LINKS.clear();
    }

    private static double distSq(ServerPlayer player, BlockEntity be) {
        return SableCompat.distanceSq(player.level(), player.position(), Vec3.atCenterOf(be.getBlockPos()));
    }

    /** True if this terminal is within normal range of the player. */
    public static boolean inRange(ServerPlayer player, TerminalBlockEntity t) {
        double r = ExchangeConfig.TERMINAL_RANGE.get();
        return !t.isRemoved() && t.getLevel() == player.level() && distSq(player, t) <= r * r;
    }

    /** The closest loaded terminal within normal range, or null. */
    public static @Nullable TerminalBlockEntity nearestTerminal(ServerPlayer player) {
        TerminalBlockEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (TerminalBlockEntity t : TERMINALS) {
            if (!inRange(player, t)) continue;
            double d = distSq(player, t);
            if (d < bestD) { bestD = d; best = t; }
        }
        return best;
    }

    /** The loaded terminal with this key, if it's in range of the player. */
    public static @Nullable TerminalBlockEntity inRangeByKey(ServerPlayer player, String key) {
        for (TerminalBlockEntity t : TERMINALS) {
            if (t.key().equals(key) && inRange(player, t)) return t;
        }
        return null;
    }

    /** The loaded terminal with this key, wherever it is, or null. */
    public static @Nullable TerminalBlockEntity byKey(String key) {
        for (TerminalBlockEntity t : TERMINALS) if (!t.isRemoved() && key.equals(t.key())) return t;
        return null;
    }

    /** The closest Cargo Link owned by this player within range, or null. */
    public static @Nullable CargoLinkBlockEntity nearestOwnedCargoLink(ServerPlayer player) {
        double r = ExchangeConfig.CARGO_LINK_RANGE.get();
        CargoLinkBlockEntity best = null;
        double bestD = r * r;
        for (CargoLinkBlockEntity c : CARGO_LINKS) {
            if (c.isRemoved() || c.getLevel() != player.level() || !player.getUUID().equals(c.getOwner())) continue;
            double d = distSq(player, c);
            if (d <= bestD) { bestD = d; best = c; }
        }
        return best;
    }

    /**
     * Whether {@code player} may take items out of this link's storage to sell. On a ship, only the
     * player who assembled it (as recorded by Creatorium Claims) may: owning the link itself isn't
     * enough, or anyone could fit a link to someone else's ship. Ships with no recorded owner are
     * off limits. Links on the ground, or a server without Claims, only need the link to be theirs.
     */
    public static boolean maySellFrom(ServerPlayer player, CargoLinkBlockEntity link) {
        if (!player.getUUID().equals(link.getOwner())) return false;
        if (!dev.curatorium.exchange.compat.ClaimsCompat.isLoaded()) return true;
        java.util.UUID ship = SableCompat.shipAt(link.getLevel(), link.getBlockPos());
        if (ship == null) return true;
        return player.getUUID().equals(dev.curatorium.exchange.compat.ClaimsCompat.shipOwner((net.minecraft.server.level.ServerLevel) link.getLevel(), ship));
    }

    private AccessPoints() {}
}
