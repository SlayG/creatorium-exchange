package dev.curatorium.exchange.compat;

import dev.curatorium.exchange.CuratoriumExchange;
import dev.curatorium.exchange.net.MarketSnapshot;
import dev.diorama.web.WebMap;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Puts every Exchange Terminal on Diorama's web map (server side, only used when Diorama is
 * installed and its web map runs).
 * <ul>
 *   <li>Each terminal is a web marker named "$ &lt;terminal name&gt;", kept in sync as terminals
 *       are placed, renamed and broken. Markers an operator made by hand are left alone, as long
 *       as their names don't start with "$ ".</li>
 *   <li>The page's marker drawing is patched so "$ " markers show as a gold $ coin with the
 *       name underneath. If the page changes in a Diorama update, they stay ordinary pins.</li>
 * </ul>
 * Diorama has no API for markers, so this reaches its marker store by reflection; if that
 * fails it logs once and switches off.
 */
public final class DioramaWebMarkers {
    private static final Logger LOG = LoggerFactory.getLogger(CuratoriumExchange.MOD_ID);
    static final String PREFIX = "$ ";
    private static final int LONGEST_NAME = 48; // Diorama's limit
    private static final int MOST = 500;        // Diorama's limit
    private static final String PATCHED = "/*creatorium-exchange*/";
    private static final String HOOK = "function drawMarker(x, y, dpr, name) {";
    private static final String DRAW_EXCHANGE = PATCHED + """

            // Creatorium Exchange: an exchange is a gold $ coin with its name underneath.
            function drawExchangeMarker(x, y, dpr, name) {
            	ctx.save();
            	ctx.translate(x, y);
            	ctx.scale(dpr, dpr);
            	ctx.beginPath();
            	ctx.arc(0, 0, 10, 0, 2 * Math.PI);
            	ctx.lineWidth = 3;
            	ctx.strokeStyle = "rgba(0, 0, 0, 0.75)";
            	ctx.stroke();
            	ctx.fillStyle = "#e2b64a";
            	ctx.fill();
            	ctx.beginPath();
            	ctx.arc(0, 0, 7.5, 0, 2 * Math.PI);
            	ctx.lineWidth = 1.5;
            	ctx.strokeStyle = "#a87a1c";
            	ctx.stroke();
            	ctx.font = "800 13px system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif";
            	ctx.textAlign = "center";
            	ctx.textBaseline = "middle";
            	ctx.fillStyle = "#5a3c00";
            	ctx.fillText("$", 0, 1);
            	ctx.font = "600 13px system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif";
            	ctx.textBaseline = "top";
            	ctx.lineJoin = "round";
            	ctx.lineWidth = 4;
            	ctx.strokeStyle = "rgba(0, 0, 0, 0.8)";
            	ctx.strokeText(name, 0, 14);
            	ctx.fillStyle = "#ffd65c";
            	ctx.fillText(name, 0, 14);
            	ctx.restore();
            }

            """;

    private static boolean broken;
    private static boolean pageUnpatchable;
    private static List<MarketSnapshot.TerminalRef> latest = List.of();
    private static Object syncedMap;
    private static List<MarketSnapshot.TerminalRef> syncedRefs;
    private static Object patchedMap;

    // Reflection handles, looked up once.
    private static Field markersField, folderField;
    private static Method all, put, remove, writable, leftOut;
    private static Method markerName, markerDimension, markerX, markerY, markerZ;
    private static Constructor<?> markerNew;

    /** The terminals changed: update the web map now (if it's running). */
    public static void sync(List<MarketSnapshot.TerminalRef> terminals) {
        latest = List.copyOf(terminals);
        tick();
    }

    /**
     * Called every so often from the server tick: catches the web map starting (or restarting)
     * after the terminals were last synced, and re-patches its page, which Diorama rewrites on start.
     */
    public static void tick() {
        if (broken) return;
        try {
            WebMap map = WebMap.get();
            if (map == null) return;
            if (markersField == null) lookUp();
            if (map != syncedMap || !latest.equals(syncedRefs)) {
                if (apply(map, latest)) {
                    syncedMap = map;
                    syncedRefs = latest;
                }
            }
            if (map != patchedMap && !pageUnpatchable) {
                patchPage((Path) folderField.get(map));
                patchedMap = map;
            }
        } catch (Throwable t) {
            broken = true;
            LOG.warn("Diorama web map markers for exchanges disabled - this Diorama version isn't compatible", t);
        }
    }

    private static void lookUp() throws ReflectiveOperationException {
        markersField = WebMap.class.getDeclaredField("markers");
        markersField.setAccessible(true);
        folderField = WebMap.class.getDeclaredField("folder");
        folderField.setAccessible(true);
        leftOut = WebMap.class.getDeclaredMethod("leftOut", String.class);
        leftOut.setAccessible(true);
        Class<?> store = Class.forName("dev.diorama.web.WebMarkers");
        Class<?> marker = Class.forName("dev.diorama.web.WebMarkers$Marker");
        all = store.getDeclaredMethod("all");
        put = store.getDeclaredMethod("put", marker, Predicate.class);
        remove = store.getDeclaredMethod("remove", marker, Predicate.class);
        writable = store.getDeclaredMethod("writable");
        markerNew = marker.getDeclaredConstructor(String.class, String.class, int.class, int.class, int.class);
        markerName = marker.getDeclaredMethod("name");
        markerDimension = marker.getDeclaredMethod("dimension");
        markerX = marker.getDeclaredMethod("x");
        markerY = marker.getDeclaredMethod("y");
        markerZ = marker.getDeclaredMethod("z");
        for (var m : List.of(all, put, remove, writable, markerName, markerDimension, markerX, markerY, markerZ)) m.setAccessible(true);
        markerNew.setAccessible(true);
    }

    private record Wanted(String name, String dimension, int x, int y, int z) {}

    /** Makes the "$ " markers match the terminals. Returns false if the store can't be written now. */
    private static boolean apply(WebMap map, List<MarketSnapshot.TerminalRef> terminals) throws ReflectiveOperationException {
        Object store = markersField.get(map);
        if (!(boolean) writable.invoke(store)) return false;
        Predicate<String> left = dim -> {
            try {
                return (boolean) leftOut.invoke(map, dim);
            } catch (ReflectiveOperationException e) {
                return false;
            }
        };

        List<?> current = (List<?>) all.invoke(store);
        Set<String> taken = new HashSet<>();
        for (Object m : current) {
            String name = (String) markerName.invoke(m);
            if (!name.startsWith(PREFIX)) taken.add(name.toLowerCase(Locale.ROOT));
        }
        List<Wanted> wanted = new ArrayList<>();
        for (MarketSnapshot.TerminalRef t : terminals) {
            String name = uniqueName(t.name(), taken);
            wanted.add(new Wanted(name, t.dimension(), t.pos().getX(), t.pos().getY(), t.pos().getZ()));
        }

        // Remove "$ " markers that no longer match a terminal exactly.
        int count = current.size();
        for (Object m : current) {
            String name = (String) markerName.invoke(m);
            if (!name.startsWith(PREFIX)) continue;
            Wanted as = new Wanted(name, (String) markerDimension.invoke(m),
                    (int) markerX.invoke(m), (int) markerY.invoke(m), (int) markerZ.invoke(m));
            if (!wanted.remove(as)) {
                remove.invoke(store, m, left);
                count--;
            }
        }
        // What's left in "wanted" is new (or moved/renamed).
        for (Wanted w : wanted) {
            if (count >= MOST) {
                LOG.warn("Diorama's web map is full ({} markers); not every exchange is on it", MOST);
                break;
            }
            put.invoke(store, markerNew.newInstance(w.name, w.dimension, w.x, w.y, w.z), left);
            count++;
        }
        return true;
    }

    /** "$ name", cut to Diorama's length limit and numbered if another marker already has it. */
    private static String uniqueName(String terminal, Set<String> taken) {
        String base = PREFIX + terminal.strip();
        for (int n = 1; ; n++) {
            String suffix = n == 1 ? "" : " (" + n + ")";
            String name = base.length() + suffix.length() > LONGEST_NAME
                    ? base.substring(0, LONGEST_NAME - suffix.length()).strip() + suffix
                    : base + suffix;
            if (taken.add(name.toLowerCase(Locale.ROOT))) return name;
        }
    }

    private static void patchPage(Path folder) throws java.io.IOException {
        Path page = folder.resolve("index.html");
        if (!Files.isRegularFile(page)) return;
        String html = Files.readString(page, StandardCharsets.UTF_8);
        if (html.contains(PATCHED)) return;
        int at = html.indexOf(HOOK);
        if (at < 0) {
            pageUnpatchable = true;
            LOG.warn("Diorama's web page changed; exchanges show there as ordinary markers");
            return;
        }
        String patched = html.substring(0, at) + DRAW_EXCHANGE + HOOK
                + "\n\tif (name.startsWith(\"" + PREFIX + "\")) return drawExchangeMarker(x, y, dpr, name.slice(" + PREFIX.length() + "));"
                + html.substring(at + HOOK.length());
        Path part = page.resolveSibling("index.html.part");
        Files.writeString(part, patched, StandardCharsets.UTF_8);
        Files.move(part, page, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }

    /** Forgets everything when the server stops (a new world/server may start in the same JVM). */
    public static void clear() {
        syncedMap = null;
        syncedRefs = null;
        patchedMap = null;
        latest = List.of();
    }

    private DioramaWebMarkers() {}
}
