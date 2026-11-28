package dev.curatorium.exchange.net;

import dev.curatorium.exchange.CuratoriumExchange;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server -> every client: where every terminal is and what it's called (for map markers). */
public record TerminalsSync(List<MarketSnapshot.TerminalRef> terminals) implements CustomPacketPayload {
    public static final Type<TerminalsSync> TYPE = new Type<>(CuratoriumExchange.id("terminals"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalsSync> STREAM_CODEC =
            MarketSnapshot.TerminalRef.CODEC.apply(ByteBufCodecs.list()).map(TerminalsSync::new, TerminalsSync::terminals);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
