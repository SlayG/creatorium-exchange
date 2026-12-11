package dev.curatorium.exchange.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * Distances that stay correct when one side is on a Sable sub-level (an Aeronautics ship).
 * Blocks on a ship live at "plot" coordinates far from where the ship actually is, so a
 * plain distance check would always fail. Sable's companion API projects them back.
 */
public final class SableCompat {
    private static Boolean loaded;

    public static boolean isLoaded() {
        if (loaded == null) loaded = ModList.get().isLoaded("sable");
        return loaded;
    }

    public static double distanceSq(Level level, Vec3 a, Vec3 b) {
        if (isLoaded()) return Inner.distanceSq(level, a, b);
        return a.distanceToSqr(b);
    }

    public static Vec3 toWorld(Level level, Vec3 pos) {
        if (isLoaded()) return Inner.project(level, pos);
        return pos;
    }

    public static boolean isOnSubLevel(Level level, BlockPos pos) {
        return isLoaded() && Inner.onSubLevel(level, pos);
    }

    /** Id of the ship (Sable sub-level) whose block space holds this block, or null if it's on the ground. */
    public static @javax.annotation.Nullable java.util.UUID shipAt(Level level, BlockPos pos) {
        return isLoaded() ? Inner.shipAt(level, pos) : null;
    }

    /** Only touched when Sable is present, so its classes are never loaded otherwise. */
    private static final class Inner {
        static double distanceSq(Level level, Vec3 a, Vec3 b) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, a, b);
        }
        static Vec3 project(Level level, Vec3 pos) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.projectOutOfSubLevel(level, (net.minecraft.core.Position) pos);
        }
        static java.util.UUID shipAt(Level level, BlockPos pos) {
            var sub = dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(level, pos);
            return sub == null ? null : sub.getUniqueId();
        }
        static boolean onSubLevel(Level level, BlockPos pos) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(level, pos) != null;
        }
    }

    private SableCompat() {}
}
