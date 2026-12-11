package dev.curatorium.exchange.compat;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** Creatorium Claims integration. Safe to call without the mod: everything reports "no claim". */
public final class ClaimsCompat {
    private static Boolean loaded;

    public static boolean isLoaded() {
        if (loaded == null) loaded = ModList.get().isLoaded("creatorium_claims");
        return loaded;
    }

    /** Id of the claim covering {@code pos}, or null. */
    public static @Nullable UUID claimAt(ServerLevel level, BlockPos pos) {
        return isLoaded() ? Inner.claimAt(level, pos) : null;
    }

    public static @Nullable String ownerNameAt(ServerLevel level, BlockPos pos) {
        return isLoaded() ? Inner.ownerNameAt(level, pos) : null;
    }

    /** Whether the player owns or manages (or is an admin of) the claim covering {@code pos}. */
    public static boolean canManageAt(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return isLoaded() && Inner.canManageAt(player, level, pos);
    }

    /** The player Creatorium Claims credits with assembling this ship, or null if unknown / Claims isn't installed. */
    public static @Nullable UUID shipOwner(ServerLevel level, UUID ship) {
        return isLoaded() ? Inner.shipOwner(level, ship) : null;
    }

    /** Only touched when Creatorium Claims is present. */
    private static final class Inner {
        private static dev.curatorium.claims.data.Claim claim(ServerLevel level, BlockPos pos) {
            return dev.curatorium.claims.ClaimManager.get(level.getServer()).claimAt(level, pos);
        }

        static UUID claimAt(ServerLevel level, BlockPos pos) {
            var c = claim(level, pos);
            return c == null ? null : c.id;
        }

        static String ownerNameAt(ServerLevel level, BlockPos pos) {
            var c = claim(level, pos);
            return c == null ? null : c.ownerName;
        }

        static UUID shipOwner(ServerLevel level, UUID ship) {
            var o = dev.curatorium.claims.ClaimManager.get(level.getServer()).shipOwner(ship);
            return o == null ? null : o.player();
        }

        static boolean canManageAt(ServerPlayer player, ServerLevel level, BlockPos pos) {
            var c = claim(level, pos);
            return c != null && dev.curatorium.claims.ClaimManager.get(level.getServer()).canManage(player, c);
        }
    }

    private ClaimsCompat() {}
}
