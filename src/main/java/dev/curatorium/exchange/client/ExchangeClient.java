package dev.curatorium.exchange.client;

import dev.curatorium.exchange.CuratoriumExchange;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Client setup on the mod bus. */
@EventBusSubscriber(modid = CuratoriumExchange.MOD_ID, value = Dist.CLIENT)
public final class ExchangeClient {
    @SubscribeEvent
    public static void clientSetup(FMLClientSetupEvent event) {
        // Ponder comes with Create; register our scenes when it's there.
        if (ModList.get().isLoaded("ponder")) {
            event.enqueueWork(() -> net.createmod.ponder.foundation.PonderIndex.addPlugin(new ExchangePonder()));
        }
    }

    @SubscribeEvent
    public static void registerModels(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event) {
        event.register(TerminalRenderer.BODY);
        event.register(TerminalRenderer.HEAD);
        event.register(TerminalRenderer.TONGUE);
    }

    @SubscribeEvent
    public static void registerRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(dev.curatorium.exchange.ModRegistry.TERMINAL_BE.get(), TerminalRenderer::new);
    }

    @SubscribeEvent
    public static void registerParticles(net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(dev.curatorium.exchange.ModRegistry.GOLD_SPARKLE.get(), GoldSparkleParticle.Provider::new);
    }

    private ExchangeClient() {}
}
