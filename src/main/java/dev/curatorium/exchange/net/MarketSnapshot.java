package dev.curatorium.exchange.net;

import dev.curatorium.exchange.CuratoriumExchange;
import dev.curatorium.exchange.market.Stock;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

/**
 * Server -> client: everything the exchange screen shows for this player, from the point of
 * view of the terminal they're using ("here"). Opens the screen if needed.
 */
public record MarketSnapshot(
        boolean openScreen,
        /** Index into {@link #terminals} of the terminal being used. */
        int here,
        List<TerminalRef> terminals,
        List<MarketEntry> market,
        List<MyListing> listings,
        List<CollectionEntry> collection,
        long earnings,
        long wallet,
        List<Stock> inventory,
        boolean vehicleLinked,
        List<Stock> vehicle,
        int maxPrice,
        TerminalPanel panel,
        String message) implements CustomPacketPayload {

    /** Collection/listing location codes besides a terminal index. */
    public static final int LOST_AND_FOUND = -2;
    /** Quantity standing for an OP's infinite-stock listing. */
    public static final int INFINITE = Integer.MAX_VALUE;

    /** Adds two quantities, sticking at {@link #INFINITE} instead of overflowing. */
    public static int addQty(int a, int b) {
        long sum = (long) a + b;
        return sum >= INFINITE ? INFINITE : (int) sum;
    }

    public record TerminalRef(String name, String dimension, BlockPos pos) {
        static final StreamCodec<RegistryFriendlyByteBuf, TerminalRef> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, TerminalRef::name, ByteBufCodecs.STRING_UTF8, TerminalRef::dimension,
                BlockPos.STREAM_CODEC, TerminalRef::pos, TerminalRef::new);
    }

    /**
     * One item type on the market. {@code here}: price tiers buyable at this terminal, cheapest
     * first. {@code elsewhere}: other terminals stocking it (cheapest price, total quantity).
     */
    public record MarketEntry(ItemStack item, List<Tier> here, List<Remote> elsewhere) {
        public int availableHere() {
            int n = 0;
            for (Tier t : here) n = addQty(n, t.quantity());
            return n;
        }

        public int availableAnywhere() {
            int n = availableHere();
            for (Remote r : elsewhere) n = addQty(n, r.quantity());
            return n;
        }

        public int cheapestAnywhere() {
            int best = here.isEmpty() ? Integer.MAX_VALUE : here.get(0).price();
            for (Remote r : elsewhere) best = Math.min(best, r.price());
            return best;
        }

        /** Cost of buying {@code qty} here from the cheapest tiers, or -1 if not enough are here. */
        public long costHere(int qty) {
            long total = 0;
            for (Tier t : here) {
                int take = Math.min(qty, t.quantity());
                total += (long) take * t.price();
                qty -= take;
                if (qty == 0) return total;
            }
            return qty == 0 ? total : -1;
        }

        static final StreamCodec<RegistryFriendlyByteBuf, MarketEntry> CODEC = StreamCodec.composite(
                ItemStack.STREAM_CODEC, MarketEntry::item,
                Tier.CODEC.apply(ByteBufCodecs.list()), MarketEntry::here,
                Remote.CODEC.apply(ByteBufCodecs.list()), MarketEntry::elsewhere,
                MarketEntry::new);
    }

    public record Tier(int price, int quantity) {
        static final StreamCodec<RegistryFriendlyByteBuf, Tier> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Tier::price, ByteBufCodecs.VAR_INT, Tier::quantity, Tier::new);
    }

    public record Remote(int terminal, int price, int quantity) {
        static final StreamCodec<RegistryFriendlyByteBuf, Remote> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Remote::terminal, ByteBufCodecs.VAR_INT, Remote::price, ByteBufCodecs.VAR_INT, Remote::quantity,
                Remote::new);
    }

    /** {@code terminal}: index into terminals, or {@link #LOST_AND_FOUND} for pre-v0.2 listings (sold anywhere). */
    public record MyListing(long id, ItemStack item, int remaining, int price, int terminal) {
        static final StreamCodec<RegistryFriendlyByteBuf, MyListing> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, MyListing::id,
                ItemStack.STREAM_CODEC, MyListing::item,
                ByteBufCodecs.VAR_INT, MyListing::remaining,
                ByteBufCodecs.VAR_INT, MyListing::price,
                ByteBufCodecs.VAR_INT, MyListing::terminal,
                MyListing::new);
    }

    /** {@code terminal}: index into terminals, or {@link #LOST_AND_FOUND} (collectable anywhere). */
    public record CollectionEntry(ItemStack item, int count, int terminal) {
        static final StreamCodec<RegistryFriendlyByteBuf, CollectionEntry> CODEC = StreamCodec.composite(
                ItemStack.STREAM_CODEC, CollectionEntry::item, ByteBufCodecs.VAR_INT, CollectionEntry::count,
                ByteBufCodecs.VAR_INT, CollectionEntry::terminal, CollectionEntry::new);
    }

    /** Settings of the terminal being used. */
    public record TerminalPanel(boolean canRename, String claimOwner, boolean claimWideActive, boolean canBuyClaimWide,
                                long claimWideCost, boolean viaClaim, boolean adminMode, boolean op) {
        static final StreamCodec<RegistryFriendlyByteBuf, TerminalPanel> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.canRename);
                    buf.writeUtf(p.claimOwner);
                    buf.writeBoolean(p.claimWideActive);
                    buf.writeBoolean(p.canBuyClaimWide);
                    buf.writeVarLong(p.claimWideCost);
                    buf.writeBoolean(p.viaClaim);
                    buf.writeBoolean(p.adminMode);
                    buf.writeBoolean(p.op);
                },
                buf -> new TerminalPanel(buf.readBoolean(), buf.readUtf(), buf.readBoolean(), buf.readBoolean(), buf.readVarLong(),
                        buf.readBoolean(), buf.readBoolean(), buf.readBoolean()));
    }

    public static final Type<MarketSnapshot> TYPE = new Type<>(CuratoriumExchange.id("snapshot"));

    private static final StreamCodec<RegistryFriendlyByteBuf, List<Stock>> STOCKS = Stock.STREAM_CODEC.apply(ByteBufCodecs.list());

    public static final StreamCodec<RegistryFriendlyByteBuf, MarketSnapshot> STREAM_CODEC = StreamCodec.of(
            (buf, s) -> {
                buf.writeBoolean(s.openScreen);
                buf.writeVarInt(s.here);
                TerminalRef.CODEC.apply(ByteBufCodecs.list()).encode(buf, s.terminals);
                MarketEntry.CODEC.apply(ByteBufCodecs.list()).encode(buf, s.market);
                MyListing.CODEC.apply(ByteBufCodecs.list()).encode(buf, s.listings);
                CollectionEntry.CODEC.apply(ByteBufCodecs.list()).encode(buf, s.collection);
                buf.writeVarLong(s.earnings);
                buf.writeVarLong(s.wallet);
                STOCKS.encode(buf, s.inventory);
                buf.writeBoolean(s.vehicleLinked);
                STOCKS.encode(buf, s.vehicle);
                buf.writeVarInt(s.maxPrice);
                TerminalPanel.CODEC.encode(buf, s.panel);
                buf.writeUtf(s.message);
            },
            buf -> new MarketSnapshot(
                    buf.readBoolean(),
                    buf.readVarInt(),
                    TerminalRef.CODEC.apply(ByteBufCodecs.list()).decode(buf),
                    MarketEntry.CODEC.apply(ByteBufCodecs.list()).decode(buf),
                    MyListing.CODEC.apply(ByteBufCodecs.list()).decode(buf),
                    CollectionEntry.CODEC.apply(ByteBufCodecs.list()).decode(buf),
                    buf.readVarLong(),
                    buf.readVarLong(),
                    STOCKS.decode(buf),
                    buf.readBoolean(),
                    STOCKS.decode(buf),
                    buf.readVarInt(),
                    TerminalPanel.CODEC.decode(buf),
                    buf.readUtf()));

    public TerminalRef hereRef() {
        return terminals.get(here);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
