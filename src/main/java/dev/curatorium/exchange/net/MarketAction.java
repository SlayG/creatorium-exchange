package dev.curatorium.exchange.net;

import dev.curatorium.exchange.CuratoriumExchange;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

/**
 * Client -> server: one thing the player did in the exchange screen. Every action is
 * re-validated on the server (range, items, coins); the client is never trusted.
 */
public record MarketAction(Kind kind, ItemStack item, int amount, long value, boolean toVehicle, String text) implements CustomPacketPayload {
    public enum Kind {
        /** Open from the inventory button (range-checked). */
        OPEN,
        REFRESH,
        /** Screen closed; stop sending live updates. */
        CLOSE,
        /** Buy {@code amount} of {@code item} at this terminal; {@code value} = most the player agreed to pay. */
        BUY,
        /** List {@code amount} of {@code item} at {@code value} spurs each, stored at this terminal. */
        LIST,
        /** Cancel listing with id {@code value}; unsold items go to the collection at its terminal. */
        CANCEL,
        /** Take {@code amount} of {@code item} from what's collectable here (empty item = everything). */
        COLLECT,
        /** Pay out unclaimed sale earnings as coins. */
        WITHDRAW,
        /** Rename this terminal to {@code text}. */
        RENAME,
        /** Pay to make this terminal usable from anywhere in its claim. */
        BUY_CLAIM_WIDE,
        /** OP at an admin-mode terminal: list {@code item} at {@code value} spurs each with infinite stock (no items taken). */
        LIST_INFINITE,
        /** OP: switch this terminal's admin mode on or off. */
        TOGGLE_ADMIN,
        /** Open the Numismatics bank (the held bank card's account, else the player's own). */
        BANK
    }

    public static MarketAction simple(Kind kind) {
        return new MarketAction(kind, ItemStack.EMPTY, 0, 0, false, "");
    }

    public static MarketAction of(Kind kind, ItemStack item, int amount, long value, boolean toVehicle) {
        return new MarketAction(kind, item, amount, value, toVehicle, "");
    }

    public static final Type<MarketAction> TYPE = new Type<>(CuratoriumExchange.id("action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MarketAction> STREAM_CODEC = StreamCodec.of(
            (buf, a) -> {
                buf.writeEnum(a.kind);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, a.item);
                buf.writeVarInt(a.amount);
                buf.writeVarLong(a.value);
                buf.writeBoolean(a.toVehicle);
                buf.writeUtf(a.text, 48);
            },
            buf -> new MarketAction(buf.readEnum(Kind.class), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf),
                    buf.readVarInt(), buf.readVarLong(), buf.readBoolean(), buf.readUtf(48)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
