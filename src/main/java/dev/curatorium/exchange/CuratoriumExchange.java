package dev.curatorium.exchange;

import dev.curatorium.exchange.market.MarketService;
import dev.curatorium.exchange.net.ExchangeNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(CuratoriumExchange.MOD_ID)
public final class CuratoriumExchange {
    public static final String MOD_ID = "creatorium_exchange";
    public static final Logger LOGGER = LoggerFactory.getLogger("Creatorium Exchange");

    public CuratoriumExchange(IEventBus modBus, ModContainer container) {
        ModRegistry.register(modBus);
        container.registerConfig(ModConfig.Type.SERVER, ExchangeConfig.SPEC);
        modBus.addListener(ExchangeNetwork::register);
        modBus.addListener(CuratoriumExchange::addToCreativeTabs);
        MarketService.registerEvents(NeoForge.EVENT_BUS);
        dev.curatorium.exchange.block.TerminalBlock.registerEvents(NeoForge.EVENT_BUS);
    }

    private static void addToCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(ModRegistry.TERMINAL_ITEM.get());
            event.accept(ModRegistry.CARGO_LINK_ITEM.get());
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
