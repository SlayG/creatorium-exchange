package dev.curatorium.exchange.market;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Everything the exchange persists, saved with the overworld in
 * data/curatorium_exchange_market.dat: terminals, open listings (each stored at one
 * terminal), and each player's collection - items waiting at specific terminals, items in
 * "lost &amp; found" (collectable anywhere), and unclaimed sale earnings.
 */
public final class MarketData extends SavedData {
    // Saved before the rename to creatorium_exchange; kept so existing worlds load their market.
    public static final String NAME = "curatorium_exchange_market";
    public static final Factory<MarketData> FACTORY = new Factory<>(MarketData::new, MarketData::load, null);

    public final Map<String, TerminalInfo> terminals = new LinkedHashMap<>();
    public final List<Listing> listings = new ArrayList<>();
    public final Map<UUID, Collection> collections = new HashMap<>();
    private long nextId = 1;

    public static final class Collection {
        /** Terminal key -> items waiting there. {@link TerminalInfo#ANYWHERE} = lost &amp; found. */
        public final Map<String, List<Stock>> items = new LinkedHashMap<>();
        public long earnings;

        public List<Stock> at(String terminal) {
            return items.computeIfAbsent(terminal, k -> new ArrayList<>());
        }

        void prune() {
            items.values().removeIf(l -> { l.removeIf(s -> s.count <= 0); return l.isEmpty(); });
        }

        boolean isEmpty() {
            prune();
            return items.isEmpty() && earnings == 0;
        }
    }

    public long nextListingId() {
        setDirty();
        return nextId++;
    }

    public Collection collection(UUID player) {
        return collections.computeIfAbsent(player, k -> new Collection());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", 2);
        tag.putLong("NextId", nextId);
        ListTag ts = new ListTag();
        for (TerminalInfo t : terminals.values()) ts.add(t.save());
        tag.put("Terminals", ts);
        ListTag ls = new ListTag();
        for (Listing l : listings) ls.add(l.save(registries));
        tag.put("Listings", ls);
        ListTag cs = new ListTag();
        collections.forEach((id, c) -> {
            if (c.isEmpty()) return;
            CompoundTag ct = new CompoundTag();
            ct.putUUID("Player", id);
            ct.putLong("Earnings", c.earnings);
            ListTag places = new ListTag();
            c.items.forEach((terminal, stocks) -> {
                CompoundTag pt = new CompoundTag();
                pt.putString("Terminal", terminal);
                ListTag items = new ListTag();
                for (Stock s : stocks) items.add(s.save(registries));
                pt.put("Items", items);
                places.add(pt);
            });
            ct.put("Places", places);
            cs.add(ct);
        });
        tag.put("Collections", cs);
        return tag;
    }

    public static MarketData load(CompoundTag tag, HolderLookup.Provider registries) {
        MarketData d = new MarketData();
        d.nextId = Math.max(1, tag.getLong("NextId"));
        for (Tag t : tag.getList("Terminals", Tag.TAG_COMPOUND)) {
            TerminalInfo info = TerminalInfo.load((CompoundTag) t);
            if (info != null) d.terminals.put(info.key, info);
        }
        for (Tag t : tag.getList("Listings", Tag.TAG_COMPOUND)) {
            Listing l = Listing.load((CompoundTag) t, registries);
            if (l != null && l.remaining > 0) d.listings.add(l);
        }
        for (Tag t : tag.getList("Collections", Tag.TAG_COMPOUND)) {
            CompoundTag ct = (CompoundTag) t;
            Collection c = d.collection(ct.getUUID("Player"));
            c.earnings = ct.getLong("Earnings");
            if (ct.contains("Places")) {
                for (Tag pt : ct.getList("Places", Tag.TAG_COMPOUND)) {
                    CompoundTag place = (CompoundTag) pt;
                    readStocks(place.getList("Items", Tag.TAG_COMPOUND), c.at(place.getString("Terminal")), registries);
                }
            } else {
                // v0.1: one global collection -> lost & found, collectable at any terminal.
                readStocks(ct.getList("Items", Tag.TAG_COMPOUND), c.at(TerminalInfo.ANYWHERE), registries);
            }
            c.prune();
        }
        return d;
    }

    private static void readStocks(ListTag list, List<Stock> into, HolderLookup.Provider registries) {
        for (Tag it : list) {
            Stock s = Stock.load((CompoundTag) it, registries);
            if (s != null && s.count > 0) into.add(s);
        }
    }
}
