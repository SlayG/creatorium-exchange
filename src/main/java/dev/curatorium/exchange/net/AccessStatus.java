package dev.curatorium.exchange.net;

import dev.curatorium.exchange.CuratoriumExchange;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server -> one player: whether they can open the Exchange from where they stand right now. */
public record AccessStatus(boolean available) implements CustomPacketPayload {
    public static final Type<AccessStatus> TYPE = new Type<>(CuratoriumExchange.id("access_status"));

    public static final StreamCodec<ByteBuf, AccessStatus> STREAM_CODEC =
            ByteBufCodecs.BOOL.map(AccessStatus::new, AccessStatus::available);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
