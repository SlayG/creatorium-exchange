package dev.curatorium.exchange.compat;

import dev.curatorium.exchange.net.BankBalance;
import dev.ithundxr.createnumismatics.Numismatics;
import dev.ithundxr.createnumismatics.content.backend.BankAccount;
import dev.ithundxr.createnumismatics.content.bank.CardItem;
import dev.ithundxr.createnumismatics.util.Utils;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Numismatics banking at the Exchange: the terminal works as a Bank Terminal, binds bank cards,
 * and players are kept told their bank balance (shown under their inventory).
 */
public final class BankCompat {
    /** Balance last sent to each online player (-1 = no account). */
    private static final Map<UUID, Long> sent = new HashMap<>();

    /** Opens the bank menu like a Bank Terminal: the held card's account if bound, else the player's own. */
    public static void open(ServerPlayer player) {
        BankAccount account = null;
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack held = player.getItemInHand(hand);
            if (held.getItem() instanceof CardItem && CardItem.isBound(held)) {
                account = Numismatics.BANK.getAccount(CardItem.get(held));
                if (account != null) break;
            }
        }
        if (account == null) account = Numismatics.BANK.getAccount(player);
        if (!account.isAuthorized(player)) {
            player.displayClientMessage(Component.literal("That card's account isn't yours.").withStyle(net.minecraft.ChatFormatting.RED), true);
            return;
        }
        Utils.openScreen(player, account, account::sendToMenu);
    }

    public static boolean isBankCard(ItemStack stack) {
        return stack.getItem() instanceof CardItem;
    }

    /** Shift + right-click on the Exchange with a bank card: binds it to the player's account. */
    public static void bindCard(Player player, ItemStack card) {
        if (CardItem.isBound(card) && player.getUUID().equals(CardItem.get(card))) {
            player.displayClientMessage(Component.literal("This card is already bound to you."), true);
            return;
        }
        CardItem.set(card, player.getUUID());
        Numismatics.BANK.getAccount(player); // make sure the account exists
        player.level().playSound(null, player.blockPosition(), SoundEvents.ARROW_HIT_PLAYER, SoundSource.BLOCKS, 0.5F, 1.0F);
        player.displayClientMessage(Component.translatable("item.numismatics.id_card.tooltip.bound"), true);
    }

    /** Sends each player their bank balance whenever it changes (or they just joined). */
    public static void syncBalances(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            BankAccount account = Numismatics.BANK.getAccount(p.getUUID());
            long balance = account == null ? -1 : account.getBalance();
            Long before = sent.put(p.getUUID(), balance);
            if (before == null || before != balance) PacketDistributor.sendToPlayer(p, new BankBalance(balance));
        }
    }

    public static void forget(UUID player) {
        sent.remove(player);
    }

    public static void clear() {
        sent.clear();
    }

    private BankCompat() {}
}
