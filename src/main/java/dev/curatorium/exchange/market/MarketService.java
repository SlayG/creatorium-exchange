package dev.curatorium.exchange.market;

import dev.curatorium.exchange.ExchangeConfig;
import dev.curatorium.exchange.block.AccessPoints;
import dev.curatorium.exchange.block.CargoLinkBlockEntity;
import dev.curatorium.exchange.block.TerminalBlockEntity;
import dev.curatorium.exchange.compat.BankCompat;
import dev.curatorium.exchange.compat.ClaimsCompat;
import dev.curatorium.exchange.net.MarketAction;
import dev.curatorium.exchange.net.MarketSnapshot;
import dev.curatorium.exchange.net.AccessStatus;
import dev.curatorium.exchange.net.TerminalsSync;
import dev.curatorium.exchange.compat.DioramaWebMarkers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * All exchange rules live here. Runs on the server thread only.
 *
 * <p>Each terminal stores its own listings and its own pickups; the market can be browsed
 * from any terminal, but items can only be bought - or collected - at the terminal holding them.
 */
public final class MarketService {
    private static MarketService instance;
    private static final boolean DIORAMA = net.neoforged.fml.ModList.get().isLoaded("diorama");

    private final MinecraftServer server;
    /** Players with the screen open -> the terminal they're using. */
    private final Map<UUID, String> sessions = new HashMap<>();
    /** Viewer counts last sent to each terminal, so its frog opens while anyone is using it. */
    private final Map<String, Integer> viewers = new HashMap<>();
    /** Whether each online player could open the Exchange, as last told to them. */
    private final Map<UUID, Boolean> access = new HashMap<>();

    private MarketService(MinecraftServer server) {
        this.server = server;
    }

    public static MarketService get(MinecraftServer server) {
        if (instance == null || instance.server != server) instance = new MarketService(server);
        return instance;
    }

    public static void registerEvents(IEventBus bus) {
        bus.addListener(ServerStoppedEvent.class, e -> {
            instance = null;
            AccessPoints.clear();
            BankCompat.clear();
            if (DIORAMA) DioramaWebMarkers.clear();
        });
        bus.addListener(PlayerEvent.PlayerLoggedOutEvent.class, e -> {
            BankCompat.forget(e.getEntity().getUUID());
            if (instance != null) {
                instance.access.remove(e.getEntity().getUUID());
                instance.sessions.remove(e.getEntity().getUUID());
                instance.syncViewers();
            }
        });
        // Twice a second, tell players whose access changed (the inventory button shows a tick or a cross).
        bus.addListener(ServerTickEvent.Post.class, e -> {
            if (e.getServer().getTickCount() % 10 == 0) {
                get(e.getServer()).syncAccess();
                BankCompat.syncBalances(e.getServer());
            }
            // Every 30 s, keep Diorama's web map markers in step (it may start after us, or restart).
            if (DIORAMA && e.getServer().getTickCount() % 600 == 0) {
                MarketService s = get(e.getServer());
                DioramaWebMarkers.sync(s.terminalRefs());
            }
        });
        bus.addListener(PlayerEvent.PlayerLoggedInEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer sp) get(sp.server).syncTerminalsTo(sp);
        });
    }

    private MarketData cached;

    private MarketData data() {
        if (cached == null) cached = server.overworld().getDataStorage().computeIfAbsent(MarketData.FACTORY, MarketData.NAME);
        return cached;
    }

    // ---------------------------------------------------------------- terminals

    private @Nullable ServerLevel levelOf(TerminalInfo t) {
        ResourceLocation id = ResourceLocation.tryParse(t.dimension);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    /** Registers a terminal if it isn't known yet; records who placed it. */
    public void ensureTerminal(ServerLevel level, BlockPos pos, @Nullable ServerPlayer placer) {
        MarketData d = data();
        String key = TerminalInfo.keyOf(level, pos);
        TerminalInfo info = d.terminals.get(key);
        if (info == null) {
            String owner = ClaimsCompat.ownerNameAt(level, pos);
            String name = owner != null ? owner + "'s Exchange" : "Exchange " + pos.getX() + ", " + pos.getZ();
            info = new TerminalInfo(level.dimension().location().toString(), pos, name);
            d.terminals.put(key, info);
            d.setDirty();
            syncTerminals();
        }
        if (placer != null && info.placer == null) {
            info.placer = placer.getUUID();
            d.setDirty();
        }
    }

    /**
     * A terminal was broken (or replaced). Its listings are cancelled and everything stored
     * there goes to each owner's lost &amp; found, collectable at any terminal.
     */
    public void terminalRemoved(ServerLevel level, BlockPos pos) {
        MarketData d = data();
        String key = TerminalInfo.keyOf(level, pos);
        TerminalInfo info = d.terminals.remove(key);
        if (info == null) return;
        Set<UUID> affected = new HashSet<>();
        for (Iterator<Listing> it = d.listings.iterator(); it.hasNext(); ) {
            Listing l = it.next();
            if (!l.terminal.equals(key)) continue;
            it.remove();
            if (l.infinite) continue; // nothing real was stored
            Stock.addTo(d.collection(l.seller).at(TerminalInfo.ANYWHERE), l.item, l.remaining);
            affected.add(l.seller);
        }
        d.collections.forEach((player, c) -> {
            List<Stock> there = c.items.remove(key);
            if (there == null || there.isEmpty()) return;
            List<Stock> lost = c.at(TerminalInfo.ANYWHERE);
            for (Stock s : there) Stock.addTo(lost, s.item, s.count);
            affected.add(player);
        });
        d.setDirty();
        for (UUID id : affected) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) p.sendSystemMessage(Component.literal("[Exchange] " + info.name
                    + " was removed. Your items there are in your Collection's lost & found - pick them up at any terminal."));
        }
        syncTerminals();
        broadcast(null, "");
    }

    private List<MarketSnapshot.TerminalRef> terminalRefs() {
        List<MarketSnapshot.TerminalRef> out = new ArrayList<>();
        for (TerminalInfo t : data().terminals.values()) out.add(new MarketSnapshot.TerminalRef(t.name, t.dimension, t.pos));
        return out;
    }

    private void syncTerminals() {
        List<MarketSnapshot.TerminalRef> refs = terminalRefs();
        PacketDistributor.sendToAllPlayers(new TerminalsSync(refs));
        if (DIORAMA) DioramaWebMarkers.sync(refs);
    }

    void syncTerminalsTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new TerminalsSync(terminalRefs()));
    }

    // ---------------------------------------------------------------- access

    /** The terminal a player is using, and whether they reach it through claim-wide range. */
    private record Access(TerminalInfo terminal, boolean viaClaim) {}

    /** True while the claim that paid for claim-wide range still covers the terminal. */
    private boolean claimWideActive(TerminalInfo t) {
        if (t.claimWideFor == null) return false;
        ServerLevel level = levelOf(t);
        return level != null && t.claimWideFor.equals(ClaimsCompat.claimAt(level, t.pos));
    }

    private boolean reachesViaClaim(ServerPlayer player, TerminalInfo t) {
        if (!claimWideActive(t) || !player.level().dimension().location().toString().equals(t.dimension)) return false;
        return t.claimWideFor.equals(ClaimsCompat.claimAt(player.serverLevel(), player.blockPosition()));
    }

    /**
     * Works out which terminal the player can use: the preferred one if still reachable, else
     * the nearest within range, else one whose claim-wide range covers where they stand.
     */
    private @Nullable Access resolve(ServerPlayer player, @Nullable String preferred) {
        MarketData d = data();
        if (preferred != null) {
            TerminalInfo t = d.terminals.get(preferred);
            if (t != null) {
                if (AccessPoints.inRangeByKey(player, preferred) != null) return new Access(t, false);
                if (reachesViaClaim(player, t)) return new Access(t, true);
            }
        }
        TerminalBlockEntity near = AccessPoints.nearestTerminal(player);
        if (near != null) {
            ensureTerminal(player.serverLevel(), near.getBlockPos(), null);
            return new Access(d.terminals.get(near.key()), false);
        }
        if (ClaimsCompat.isLoaded()) {
            for (TerminalInfo t : d.terminals.values()) if (reachesViaClaim(player, t)) return new Access(t, true);
        }
        return null;
    }

    /** True if the player could open the Exchange right now: the same test opening it uses. */
    private boolean canAccess(ServerPlayer player) {
        if (AccessPoints.nearestTerminal(player) != null) return true;
        if (ClaimsCompat.isLoaded()) {
            for (TerminalInfo t : data().terminals.values()) if (reachesViaClaim(player, t)) return true;
        }
        return false;
    }

    private void syncAccess() {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean now = canAccess(p);
            if (Boolean.valueOf(now).equals(access.put(p.getUUID(), now))) continue;
            PacketDistributor.sendToPlayer(p, new AccessStatus(now));
        }
    }

    private void noAccess(ServerPlayer player) {
        sessions.remove(player.getUUID());
        syncViewers();
        player.displayClientMessage(Component.translatable("message.creatorium_exchange.no_terminal",
                ExchangeConfig.TERMINAL_RANGE.get()), true);
    }

    // ---------------------------------------------------------------- opening & syncing

    /** Right-clicked a terminal. */
    public void openAt(ServerPlayer player, String terminalKey) {
        ensureTerminal(player.serverLevel(), parsePos(terminalKey, player), null);
        Access a = resolve(player, terminalKey);
        if (a == null) { noAccess(player); return; }
        sessions.put(player.getUUID(), a.terminal().key);
        syncViewers();
        send(player, a, true, "");
    }

    private static BlockPos parsePos(String key, ServerPlayer fallback) {
        try {
            String[] xyz = key.substring(key.lastIndexOf('@') + 1).split(",");
            return new BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
        } catch (RuntimeException e) {
            return fallback.blockPosition();
        }
    }

    /** Opened from the inventory button. */
    private void openRemote(ServerPlayer player) {
        Access a = resolve(player, sessions.get(player.getUUID()));
        if (a == null) { noAccess(player); return; }
        sessions.put(player.getUUID(), a.terminal().key);
        syncViewers();
        send(player, a, true, "");
    }

    /** Sparkles at the terminal where a trade just went through, if it's loaded. */
    private static void celebrate(String terminalKey) {
        TerminalBlockEntity t = AccessPoints.byKey(terminalKey);
        if (t != null) t.celebrate();
    }

    /** Number of players with the market open at this terminal. */
    public int viewersAt(String terminalKey) {
        return viewers.getOrDefault(terminalKey, 0);
    }

    /** Recounts players per terminal and tells any terminal whose count changed. */
    private void syncViewers() {
        Map<String, Integer> counts = new HashMap<>();
        for (String key : sessions.values()) counts.merge(key, 1, Integer::sum);
        Set<String> changed = new HashSet<>(viewers.keySet());
        changed.addAll(counts.keySet());
        for (String key : changed) {
            int n = counts.getOrDefault(key, 0);
            if (viewers.getOrDefault(key, 0) == n) continue;
            TerminalBlockEntity t = AccessPoints.byKey(key);
            if (t != null) t.setViewers(n);
        }
        viewers.clear();
        viewers.putAll(counts);
    }

    private void send(ServerPlayer player, Access a, boolean open, String message) {
        PacketDistributor.sendToPlayer(player, snapshot(player, a, open, message));
    }

    /** Pushes fresh data to everyone with the screen open (prices and stock changed). */
    private void broadcast(@Nullable ServerPlayer actor, String message) {
        for (Map.Entry<UUID, String> e : new ArrayList<>(sessions.entrySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Access a = p == null ? null : resolve(p, e.getValue());
            if (a == null) { sessions.remove(e.getKey()); continue; }
            sessions.put(e.getKey(), a.terminal().key);
            send(p, a, false, p == actor ? message : "");
        }
        syncViewers();
    }

    private MarketSnapshot snapshot(ServerPlayer player, Access access, boolean open, String message) {
        MarketData d = data();
        UUID me = player.getUUID();
        String here = access.terminal().key;

        List<MarketSnapshot.TerminalRef> refs = terminalRefs();
        Map<String, Integer> index = new HashMap<>();
        int i = 0;
        for (String key : d.terminals.keySet()) index.put(key, i++);

        // Group other players' listings by item: tiers buyable here, plus a summary per other terminal.
        List<ItemStack> keys = new ArrayList<>();
        List<List<MarketSnapshot.Tier>> hereTiers = new ArrayList<>();
        List<Map<String, int[]>> remote = new ArrayList<>(); // terminal -> {cheapest, qty}
        for (Listing l : sortedListings(d)) {
            if (l.seller.equals(me)) continue;
            int idx = -1;
            for (int k = 0; k < keys.size(); k++) if (ItemStack.isSameItemSameComponents(keys.get(k), l.item)) { idx = k; break; }
            if (idx < 0) { keys.add(l.item); hereTiers.add(new ArrayList<>()); remote.add(new LinkedHashMap<>()); idx = keys.size() - 1; }
            if (l.buyableAt(here)) {
                List<MarketSnapshot.Tier> t = hereTiers.get(idx);
                if (!t.isEmpty() && t.get(t.size() - 1).price() == l.pricePerItem) {
                    MarketSnapshot.Tier last = t.remove(t.size() - 1);
                    t.add(new MarketSnapshot.Tier(last.price(), MarketSnapshot.addQty(last.quantity(), shownQty(l))));
                } else {
                    t.add(new MarketSnapshot.Tier(l.pricePerItem, shownQty(l)));
                }
            } else if (index.containsKey(l.terminal)) {
                int[] agg = remote.get(idx).computeIfAbsent(l.terminal, k -> new int[]{l.pricePerItem, 0});
                agg[1] = MarketSnapshot.addQty(agg[1], shownQty(l)); // sorted by price, so the first seen is the cheapest
            }
        }
        List<MarketSnapshot.MarketEntry> market = new ArrayList<>();
        for (int k = 0; k < keys.size(); k++) {
            List<MarketSnapshot.Remote> elsewhere = new ArrayList<>();
            remote.get(k).forEach((term, agg) -> elsewhere.add(new MarketSnapshot.Remote(index.get(term), agg[0], agg[1])));
            elsewhere.sort(Comparator.comparingInt(MarketSnapshot.Remote::price));
            market.add(new MarketSnapshot.MarketEntry(keys.get(k), hereTiers.get(k), elsewhere));
        }
        market.sort(Comparator.comparing(e -> e.item().getHoverName().getString()));

        List<MarketSnapshot.MyListing> mine = new ArrayList<>();
        for (Listing l : d.listings) {
            if (!l.seller.equals(me)) continue;
            int term = index.getOrDefault(l.terminal, MarketSnapshot.LOST_AND_FOUND);
            mine.add(new MarketSnapshot.MyListing(l.id, l.item, shownQty(l), l.pricePerItem, term));
        }

        List<MarketSnapshot.CollectionEntry> collection = new ArrayList<>();
        MarketData.Collection c = d.collections.get(me);
        long earnings = 0;
        if (c != null) {
            earnings = c.earnings;
            c.items.forEach((term, stocks) -> {
                int at = term.equals(TerminalInfo.ANYWHERE) ? MarketSnapshot.LOST_AND_FOUND
                        : index.getOrDefault(term, MarketSnapshot.LOST_AND_FOUND);
                for (Stock s : stocks) if (s.count > 0) collection.add(new MarketSnapshot.CollectionEntry(s.item, s.count, at));
            });
        }

        List<Stock> inventory = new ArrayList<>();
        for (ItemStack s : player.getInventory().items) {
            if (!Coins.isCoin(s)) Stock.addTo(inventory, s, s.getCount());
        }
        CargoLinkBlockEntity link = AccessPoints.nearestOwnedCargoLink(player);
        // Collecting into any link of yours is fine; selling out of a ship's storage is for its owner only.
        List<Stock> vehicle = link == null || !AccessPoints.maySellFrom(player, link) ? List.of() : link.contents();

        return new MarketSnapshot(open, index.get(here), refs, market, mine, collection, earnings, Coins.wallet(player),
                inventory, link != null, vehicle, ExchangeConfig.MAX_PRICE_PER_ITEM.get(), panel(player, access), message);
    }

    private MarketSnapshot.TerminalPanel panel(ServerPlayer player, Access access) {
        TerminalInfo t = access.terminal();
        ServerLevel level = levelOf(t);
        boolean admin = player.hasPermissions(2);
        boolean manages = level != null && ClaimsCompat.canManageAt(player, level, t.pos);
        String claimOwner = level == null ? null : ClaimsCompat.ownerNameAt(level, t.pos);
        boolean active = claimWideActive(t);
        // Admin-mode terminals can only be renamed by OPs; their claim-wide range is free.
        boolean canRename = admin || (!t.admin && (manages || player.getUUID().equals(t.placer)));
        return new MarketSnapshot.TerminalPanel(canRename, claimOwner == null ? "" : claimOwner, active,
                claimOwner != null && !active && (manages || admin), claimWideFee(t), access.viaClaim(), t.admin, admin);
    }

    private static long claimWideFee(TerminalInfo t) {
        return t.admin ? 0 : ExchangeConfig.CLAIM_WIDE_FEE.get();
    }

    /** Whether the terminal at this key is in admin mode (and so can't be broken). */
    public boolean isAdmin(String terminalKey) {
        TerminalInfo t = data().terminals.get(terminalKey);
        return t != null && t.admin;
    }

    private static int shownQty(Listing l) {
        return l.infinite ? MarketSnapshot.INFINITE : l.remaining;
    }

    private static List<Listing> sortedListings(MarketData d) {
        List<Listing> sorted = new ArrayList<>(d.listings);
        sorted.sort(Comparator.comparingInt((Listing l) -> l.pricePerItem).thenComparingLong(l -> l.createdAt));
        return sorted;
    }

    // ---------------------------------------------------------------- actions

    /** Most items bought in one go (infinite listings would otherwise allow any amount). */
    private static final int MAX_BUY = 9_999_999;

    public void handle(ServerPlayer player, MarketAction a) {
        switch (a.kind()) {
            case OPEN -> { openRemote(player); return; }
            case CLOSE -> { sessions.remove(player.getUUID()); syncViewers(); return; }
            default -> {}
        }
        Access access = resolve(player, sessions.get(player.getUUID()));
        if (access == null) { noAccess(player); return; }
        sessions.put(player.getUUID(), access.terminal().key);
        syncViewers();
        switch (a.kind()) {
            case REFRESH -> send(player, access, false, "");
            case BUY -> buy(player, access, a.item(), a.amount(), a.value());
            case LIST -> list(player, access, a.item(), a.amount(), a.value(), a.toVehicle(), false);
            case LIST_INFINITE -> list(player, access, a.item(), a.amount(), a.value(), false, true);
            case TOGGLE_ADMIN -> toggleAdmin(player, access);
            case BANK -> BankCompat.open(player);
            case CANCEL -> cancel(player, access, a.value());
            case COLLECT -> collect(player, access, a.item(), a.amount(), a.toVehicle());
            case WITHDRAW -> withdraw(player, access);
            case RENAME -> rename(player, access, a.text());
            case BUY_CLAIM_WIDE -> buyClaimWide(player, access);
            default -> {}
        }
    }

    private void buy(ServerPlayer player, Access access, ItemStack item, int qty, long maxTotal) {
        if (item.isEmpty() || qty <= 0 || qty > MAX_BUY) return;
        MarketData d = data();
        UUID me = player.getUUID();
        String here = access.terminal().key;
        List<Listing> sorted = sortedListings(d);

        long total = 0;
        int need = qty;
        for (Listing l : sorted) {
            if (need == 0) break;
            if (l.seller.equals(me) || !l.buyableAt(here) || !ItemStack.isSameItemSameComponents(l.item, item)) continue;
            int take = l.infinite ? need : Math.min(need, l.remaining);
            total += (long) take * l.pricePerItem;
            need -= take;
        }
        if (need > 0) { send(player, access, false, "Not enough of that here any more."); return; }
        if (total > maxTotal) { send(player, access, false, "Prices changed - check the new total."); return; }
        if (!Coins.pay(player, total)) { send(player, access, false, "You don't have enough coins."); return; }

        need = qty;
        for (Listing l : sorted) {
            if (need == 0) break;
            if (l.seller.equals(me) || !l.buyableAt(here) || !ItemStack.isSameItemSameComponents(l.item, item)) continue;
            int take = l.infinite ? need : Math.min(need, l.remaining);
            if (!l.infinite) l.remaining -= take;
            need -= take;
            // Infinite (server) stock: the coins leave the economy instead of paying the OP.
            if (l.infinite) continue;
            d.collection(l.seller).earnings += (long) take * l.pricePerItem;
            ServerPlayer seller = server.getPlayerList().getPlayer(l.seller);
            if (seller != null) {
                seller.sendSystemMessage(Component.literal("[Exchange] " + player.getGameProfile().getName() + " bought "
                        + take + " x " + l.item.getHoverName().getString() + " at " + access.terminal().name
                        + ". Collect your earnings at any terminal."));
            }
        }
        d.listings.removeIf(l -> !l.infinite && l.remaining <= 0);
        Stock.addTo(d.collection(me).at(here), item, qty);
        d.setDirty();
        celebrate(here);
        broadcast(player, "Bought " + qty + " x " + item.getHoverName().getString() + ". It's waiting in your Collection here.");
    }

    private void list(ServerPlayer player, Access access, ItemStack item, int qty, long price, boolean fromVehicle, boolean infinite) {
        if (item.isEmpty() || (qty <= 0 && !infinite)) return;
        if (infinite && !(access.terminal().admin && player.hasPermissions(2))) {
            send(player, access, false, "Only OPs can list infinite stock, at an admin-mode terminal.");
            return;
        }
        if (Coins.isCoin(item)) { send(player, access, false, "Coins can't be listed."); return; }
        if (price < 1 || price > ExchangeConfig.MAX_PRICE_PER_ITEM.get()) { send(player, access, false, "Invalid price."); return; }
        MarketData d = data();
        UUID me = player.getUUID();
        String here = access.terminal().key;

        Listing existing = null;
        int count = 0;
        for (Listing l : d.listings) {
            if (!l.seller.equals(me)) continue;
            count++;
            if (l.terminal.equals(here) && l.pricePerItem == price && l.infinite == infinite
                    && ItemStack.isSameItemSameComponents(l.item, item)) existing = l;
        }
        if (existing == null && count >= ExchangeConfig.MAX_LISTINGS_PER_PLAYER.get()) {
            send(player, access, false, "You have too many listings open.");
            return;
        }

        if (infinite) {
            // Template only: the OP keeps their items, and the listing never runs out.
            if (existing == null) d.listings.add(new Listing(d.nextListingId(), me, player.getGameProfile().getName(), item, 1,
                    (int) price, server.overworld().getGameTime(), here, true));
            d.setDirty();
            celebrate(here);
            broadcast(player, (existing == null ? "Listed infinite " : "Already listing infinite ")
                    + item.getHoverName().getString() + " at " + access.terminal().name + ".");
            return;
        }

        int taken;
        if (fromVehicle) {
            CargoLinkBlockEntity link = AccessPoints.nearestOwnedCargoLink(player);
            if (link == null) { send(player, access, false, "No Cargo Link of yours in range."); return; }
            if (!AccessPoints.maySellFrom(player, link)) { send(player, access, false, "Only the player who assembled this ship can sell its cargo."); return; }
            taken = link.extract(item, qty);
        } else {
            taken = takeFromInventory(player.getInventory(), item, qty);
        }
        if (taken <= 0) { send(player, access, false, "Those items are gone."); return; }

        if (existing != null) existing.remaining += taken;
        else d.listings.add(new Listing(d.nextListingId(), me, player.getGameProfile().getName(), item, taken,
                (int) price, server.overworld().getGameTime(), here, false));
        d.setDirty();
        celebrate(access.terminal().key);
        broadcast(player, "Listed " + taken + " x " + item.getHoverName().getString() + " at " + access.terminal().name + ".");
    }

    private static int takeFromInventory(Inventory inv, ItemStack template, int qty) {
        int taken = 0;
        for (int i = 0; i < inv.items.size() && taken < qty; i++) {
            ItemStack s = inv.items.get(i);
            if (!ItemStack.isSameItemSameComponents(s, template)) continue;
            int t = Math.min(qty - taken, s.getCount());
            s.shrink(t);
            taken += t;
        }
        inv.setChanged();
        return taken;
    }

    private void cancel(ServerPlayer player, Access access, long id) {
        MarketData d = data();
        for (Iterator<Listing> it = d.listings.iterator(); it.hasNext(); ) {
            Listing l = it.next();
            if (l.id != id || !l.seller.equals(player.getUUID())) continue;
            it.remove();
            if (l.infinite) {
                d.setDirty();
                broadcast(player, "Infinite listing removed.");
                return;
            }
            String where = d.terminals.containsKey(l.terminal) ? l.terminal : TerminalInfo.ANYWHERE;
            Stock.addTo(d.collection(player.getUUID()).at(where), l.item, l.remaining);
            d.setDirty();
            TerminalInfo t = d.terminals.get(where);
            broadcast(player, "Listing cancelled; " + l.remaining + " items are in your Collection"
                    + (t == null ? "." : " at " + t.name + "."));
            return;
        }
    }

    private void collect(ServerPlayer player, Access access, ItemStack item, int qty, boolean toVehicle) {
        MarketData d = data();
        MarketData.Collection c = d.collection(player.getUUID());
        CargoLinkBlockEntity link = null;
        if (toVehicle) {
            link = AccessPoints.nearestOwnedCargoLink(player);
            if (link == null) { send(player, access, false, "No Cargo Link of yours in range."); return; }
        }
        boolean all = item.isEmpty();
        int remaining = all ? Integer.MAX_VALUE : qty;
        int moved = 0;
        // Items stored here first, then lost & found.
        for (String place : List.of(access.terminal().key, TerminalInfo.ANYWHERE)) {
            List<Stock> stocks = c.items.get(place);
            if (stocks == null) continue;
            for (Iterator<Stock> it = stocks.iterator(); it.hasNext() && remaining > 0; ) {
                Stock s = it.next();
                if (!all && !s.matches(item)) continue;
                int want = Math.min(remaining, s.count);
                int done = toVehicle ? link.insert(s.item, want) : giveToInventory(player, s.item, want);
                s.count -= done;
                moved += done;
                if (!all) remaining -= done;
                if (s.count <= 0) it.remove();
                if (done < want) break; // out of room
            }
        }
        c.prune();
        d.setDirty();
        String where = toVehicle ? "your vehicle" : "your inventory";
        send(player, access, false, moved > 0 ? "Moved " + moved + " items to " + where + "." : "Nothing moved - no room in " + where + "?");
    }

    private static int giveToInventory(ServerPlayer player, ItemStack template, int qty) {
        int given = 0;
        while (given < qty) {
            ItemStack stack = template.copyWithCount(Math.min(template.getMaxStackSize(), qty - given));
            int before = stack.getCount();
            player.getInventory().add(stack);
            given += before - stack.getCount();
            if (!stack.isEmpty()) break; // inventory full
        }
        return given;
    }

    private void withdraw(ServerPlayer player, Access access) {
        MarketData d = data();
        MarketData.Collection c = d.collection(player.getUUID());
        long amount = c.earnings;
        if (amount <= 0) return;
        c.earnings = 0;
        d.setDirty();
        Coins.give(player, amount);
        send(player, access, false, "Withdrew your earnings as coins.");
    }

    private void rename(ServerPlayer player, Access access, String text) {
        if (!panel(player, access).canRename()) { send(player, access, false, "You can't rename this terminal."); return; }
        String name = text.trim();
        if (name.isEmpty() || name.length() > 32) { send(player, access, false, "Names must be 1-32 characters."); return; }
        access.terminal().name = name;
        data().setDirty();
        syncTerminals();
        broadcast(player, "Renamed to " + name + ".");
    }

    private void buyClaimWide(ServerPlayer player, Access access) {
        TerminalInfo t = access.terminal();
        MarketSnapshot.TerminalPanel p = panel(player, access);
        if (!p.canBuyClaimWide()) { send(player, access, false, "Only the owner or a manager of this claim can do that."); return; }
        ServerLevel level = levelOf(t);
        UUID claim = level == null ? null : ClaimsCompat.claimAt(level, t.pos);
        if (claim == null) return;
        if (!Coins.pay(player, claimWideFee(t))) { send(player, access, false, "You don't have enough coins."); return; }
        t.claimWideFor = claim;
        data().setDirty();
        send(player, access, false, "Anyone in " + p.claimOwner() + "'s claim can now use " + t.name + " from anywhere in the claim.");
    }

    private void toggleAdmin(ServerPlayer player, Access access) {
        if (!player.hasPermissions(2)) { send(player, access, false, "Only OPs can change admin mode."); return; }
        TerminalInfo t = access.terminal();
        t.admin = !t.admin;
        data().setDirty();
        TerminalBlockEntity be = AccessPoints.byKey(t.key);
        if (be != null) be.setAdmin(t.admin);
        broadcast(player, t.admin ? "Admin mode on." : "Admin mode off.");
    }
}
