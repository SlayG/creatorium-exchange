package dev.curatorium.exchange.net;

import dev.curatorium.exchange.CuratoriumExchange;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server -> one player: their Numismatics bank balance in spurs, or -1 if they have no account. */
public record BankBalance(long balance) implements CustomPacketPayload {
    public static final Type<BankBalance> TYPE = new Type<>(CuratoriumExchange.id("bank_balance"));

    public static final StreamCodec<ByteBuf, BankBalance> STREAM_CODEC =
            ByteBufCodecs.VAR_LONG.map(BankBalance::new, BankBalance::balance);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
