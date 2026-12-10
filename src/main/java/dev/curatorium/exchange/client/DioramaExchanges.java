package dev.curatorium.exchange.client;

import dev.curatorium.exchange.CuratoriumExchange;
import dev.curatorium.exchange.net.MarketSnapshot;
import dev.diorama.waypoint.Waypoint;
import dev.diorama.waypoint.WaypointStore;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Diorama integration (only loaded when Diorama is installed).
 * <ul>
 *   <li>Every Exchange Terminal is a waypoint in an "Exchanges" folder, kept in sync with the
 *       server: added, renamed and removed automatically. Players can hide the folder.</li>
 *   <li>In the world, those waypoints only show within {@link #WORLD_RANGE} blocks of the
 *       terminal (see WaypointStoreMixin); the world map and minimap still show all of them.</li>
 *   <li>"Waypoint" buttons in the exchange screen add a temporary waypoint to a terminal, which
 *       shows in the world at any distance.</li>
 * </ul>
 * Diorama has no public API, so this uses its waypoint store directly; if a Diorama update
 * changes it, the integration logs a warning and switches off instead of crashing.
 */
public final class DioramaExchanges {
    /** How close (in blocks) you must be to an exchange to see its waypoint in the world. */
    public static final double WORLD_RANGE = 150;
    private static final String FOLDER = "Exchanges";
    /** Ids of the waypoints this class keeps in sync with the server's terminals. */
    private static final Set<UUID> synced = new HashSet<>();
    private static final int GOLD = 0xE2B64A;
    private static boolean broken;
    private static List<MarketSnapshot.TerminalRef> pending;

    static UUID idFor(MarketSnapshot.TerminalRef t) {
        String key = "creatorium_exchange:" + t.dimension() + "@" + t.pos().toShortString();
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    /** Remembers the latest terminal list and applies it as soon as Diorama's store is ready. */
    static void sync(List<MarketSnapshot.TerminalRef> terminals) {
        pending = terminals;
        tryApply();
    }

    /** Called every so often from the client tick until the pending list is applied. */
    static void tryApply() {
        if (broken || pending == null) return;
        try {
            WaypointStore store = WaypointStore.get();
            if (store == null) return; // not in a world yet
            if (store.folderName(WaypointStore.customKey(FOLDER)) == null) store.addFolder(FOLDER);
            String folder = WaypointStore.customKey(FOLDER);
            Set<UUID> wanted = new HashSet<>();
            boolean changed = false;
            for (MarketSnapshot.TerminalRef t : pending) {
                UUID id = idFor(t);
                wanted.add(id);
                Waypoint existing = null;
                for (Waypoint w : store.all()) if (id.equals(w.id)) { existing = w; break; }
                if (existing == null) {
                    Waypoint w = new Waypoint(t.name(), t.pos().getX(), t.pos().getY() + 1, t.pos().getZ(), t.dimension(), GOLD);
                    w.id = id;
                    w.folder = folder;
                    w.initials = "$";
                    store.add(w);
                } else if (!t.name().equals(existing.name)) {
                    existing.name = t.name();
                    changed = true;
                }
            }
            for (Waypoint w : List.copyOf(store.all())) {
                if (folder.equals(w.folder) && w.initials != null && w.initials.equals("$") && !wanted.contains(w.id)) {
                    store.remove(w);
                }
            }
            if (changed) store.changed();
            synced.clear();
            synced.addAll(wanted);
            pending = null;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Whether a Diorama waypoint is one of the synced terminal waypoints (not a temporary one). */
    public static boolean isExchange(Waypoint w) {
        if (w == null || w.kind == Waypoint.Kind.TEMPORARY) return false;
        if (w.id != null && synced.contains(w.id)) return true;
        return "$".equals(w.initials) && WaypointStore.customKey(FOLDER).equals(w.folder);
    }

    /** Adds a temporary waypoint pointing at a terminal. Returns false if Diorama couldn't take it. */
    static boolean addTemporary(MarketSnapshot.TerminalRef t) {
        if (broken) return false;
        try {
            WaypointStore store = WaypointStore.get();
            if (store == null) return false;
            Waypoint w = new Waypoint(t.name(), t.pos().getX(), t.pos().getY() + 1, t.pos().getZ(), t.dimension(), GOLD);
            w.kind = Waypoint.Kind.TEMPORARY;
            store.add(w);
            return true;
        } catch (Throwable e) {
            fail(e);
            return false;
        }
    }

    private static void fail(Throwable t) {
        broken = true;
        org.slf4j.LoggerFactory.getLogger(CuratoriumExchange.MOD_ID)
                .warn("Diorama waypoint integration disabled - this Diorama version isn't compatible", t);
    }

    private DioramaExchanges() {}
}
