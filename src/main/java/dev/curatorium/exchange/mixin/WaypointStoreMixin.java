package dev.curatorium.exchange.mixin;

import dev.curatorium.exchange.client.DioramaExchanges;
import dev.diorama.waypoint.Waypoint;
import dev.diorama.waypoint.WaypointStore;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Diorama asks {@code isNear} only when drawing waypoints in the world (pins and beams), so
 * exchange waypoints there are limited to {@link DioramaExchanges#WORLD_RANGE} blocks while
 * the maps keep showing them all. A shorter distance set in Diorama still applies.
 * Optional: if Diorama is missing or changed, the mixin is skipped.
 */
@Mixin(value = WaypointStore.class, remap = false)
abstract class WaypointStoreMixin {
    @Inject(method = "isNear", at = @At("HEAD"), cancellable = true)
    private static void creatorium$exchangeRange(Waypoint waypoint, Entity player, CallbackInfoReturnable<Boolean> cir) {
        if (DioramaExchanges.isExchange(waypoint)
                && waypoint.distanceTo(player.getX(), player.getY(), player.getZ()) > DioramaExchanges.WORLD_RANGE) {
            cir.setReturnValue(false);
        }
    }
}
