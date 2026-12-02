package dev.curatorium.exchange.net;

import dev.curatorium.exchange.market.MarketService;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ExchangeNetwork {
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("4");
        r.playToServer(MarketAction.TYPE, MarketAction.STREAM_CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) MarketService.get(sp.server).handle(sp, payload);
        });
        // Lambdas (not method references) so client classes are only loaded on the client.
        r.playToClient(MarketSnapshot.TYPE, MarketSnapshot.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.exchange.client.ClientHooks.onSnapshot(payload));
        r.playToClient(AccessStatus.TYPE, AccessStatus.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.exchange.client.ClientHooks.onAccessStatus(payload.available()));
        r.playToClient(BankBalance.TYPE, BankBalance.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.exchange.client.ClientHooks.onBankBalance(payload.balance()));
        r.playToClient(TerminalsSync.TYPE, TerminalsSync.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.exchange.client.ClientHooks.onTerminals(payload));
    }

    private ExchangeNetwork() {}
}
