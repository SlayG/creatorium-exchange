package dev.curatorium.exchange;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server config: config/creatorium_exchange-server.toml (per world in serverconfig/). */
public final class ExchangeConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue TERMINAL_RANGE;
    public static final ModConfigSpec.IntValue CARGO_LINK_RANGE;
    public static final ModConfigSpec.IntValue MAX_LISTINGS_PER_PLAYER;
    public static final ModConfigSpec.IntValue MAX_PRICE_PER_ITEM;
    public static final ModConfigSpec.IntValue CLAIM_WIDE_FEE;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        TERMINAL_RANGE = b.comment("Blocks from an Exchange Terminal within which a player can open the exchange from their inventory.")
                .defineInRange("terminalRange", 20, 1, 256);
        CARGO_LINK_RANGE = b.comment("Blocks between the player and one of their Cargo Links for the vehicle inventory to be usable.")
                .defineInRange("cargoLinkRange", 20, 1, 256);
        MAX_LISTINGS_PER_PLAYER = b.comment("Maximum number of separate listings one player may have open.")
                .defineInRange("maxListingsPerPlayer", 54, 1, 10000);
        MAX_PRICE_PER_ITEM = b.comment("Maximum price per single item, in spurs (1 spur = smallest Numismatics coin).")
                .defineInRange("maxPricePerItem", 1_000_000, 1, Integer.MAX_VALUE);
        CLAIM_WIDE_FEE = b.comment("One-time fee in spurs (512 = 1 crown) for a claim owner/manager to let anyone standing",
                        "in their Curatorium claim use a terminal inside it from anywhere in the claim.")
                .defineInRange("claimWideFee", 512, 0, Integer.MAX_VALUE);
        SPEC = b.build();
    }

    private ExchangeConfig() {}
}
