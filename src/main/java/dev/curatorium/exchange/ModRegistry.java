package dev.curatorium.exchange;

import net.minecraft.resources.ResourceLocation;
import dev.curatorium.exchange.block.CargoLinkBlock;
import dev.curatorium.exchange.block.CargoLinkBlockEntity;
import dev.curatorium.exchange.block.TerminalBlock;
import dev.curatorium.exchange.block.TerminalBlockEntity;
import java.util.function.Supplier;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModRegistry {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CuratoriumExchange.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CuratoriumExchange.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CuratoriumExchange.MOD_ID);
    public static final DeferredRegister<ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, CuratoriumExchange.MOD_ID);

    /** The villager trading sparkle, in gold: around Exchange Terminals while they're in use. */
    public static final Supplier<SimpleParticleType> GOLD_SPARKLE = PARTICLES.register("gold_sparkle",
            () -> new SimpleParticleType(false));

    public static final DeferredBlock<TerminalBlock> TERMINAL = BLOCKS.register("exchange_terminal",
            () -> new TerminalBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DIAMOND).strength(3.0F, 1200.0F).lightLevel(s -> 15)
                    .requiresCorrectToolForDrops().noOcclusion().sound(SoundType.GLASS)));
    public static final DeferredBlock<CargoLinkBlock> CARGO_LINK = BLOCKS.register("cargo_link",
            () -> new CargoLinkBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD).strength(2.5F).requiresCorrectToolForDrops().sound(SoundType.METAL)));

    public static final DeferredItem<BlockItem> TERMINAL_ITEM = ITEMS.registerSimpleBlockItem(TERMINAL);
    public static final DeferredItem<BlockItem> CARGO_LINK_ITEM = ITEMS.registerSimpleBlockItem(CARGO_LINK);

    @SuppressWarnings("DataFlowIssue")
    public static final Supplier<BlockEntityType<TerminalBlockEntity>> TERMINAL_BE = BLOCK_ENTITIES.register("exchange_terminal",
            () -> BlockEntityType.Builder.of(TerminalBlockEntity::new, TERMINAL.get()).build(null));
    @SuppressWarnings("DataFlowIssue")
    public static final Supplier<BlockEntityType<CargoLinkBlockEntity>> CARGO_LINK_BE = BLOCK_ENTITIES.register("cargo_link",
            () -> BlockEntityType.Builder.of(CargoLinkBlockEntity::new, CARGO_LINK.get()).build(null));

    static void register(IEventBus modBus) {
        aliasOldIds(BLOCKS);
        aliasOldIds(ITEMS);
        aliasOldIds(BLOCK_ENTITIES);
        aliasOldIds(PARTICLES);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        PARTICLES.register(modBus);
    }

    private ModRegistry() {}

    /** Before 0.6.0 the mod ID was curatorium_exchange; old worlds and items resolve to the new IDs. */
    private static void aliasOldIds(DeferredRegister<?> register) {
        for (var entry : register.getEntries()) {
            register.addAlias(ResourceLocation.fromNamespaceAndPath("curatorium_exchange", entry.getId().getPath()), entry.getId());
        }
    }
}
