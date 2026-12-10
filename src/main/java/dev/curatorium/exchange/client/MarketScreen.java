package dev.curatorium.exchange.client;

import dev.curatorium.exchange.market.Stock;
import dev.curatorium.exchange.net.MarketAction;
import dev.curatorium.exchange.net.MarketSnapshot;
import dev.ithundxr.createnumismatics.content.backend.Coin;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The exchange UI. Five tabs - Market, Sell, Listings, Collection, Terminal - plus a Bank button. The market shows
 * every terminal's stock; items can only be bought (or collected) at the terminal holding them,
 * and for anything elsewhere the screen offers a map waypoint to that terminal.
 * All data comes from the server in a {@link MarketSnapshot}; every button sends a
 * {@link MarketAction} and the server replies with a fresh snapshot.
 */
public class MarketScreen extends Screen {
    private static final int W = 280, H = 196, COLS = 9, ROWS = 6, SLOT = 18;
    private static final int TAB_MARKET = 0, TAB_SELL = 1, TAB_LISTINGS = 2, TAB_COLLECTION = 3, TAB_TERMINAL = 4, TAB_BANK = 5;
    /** The last "tab" isn't a page: it opens the Numismatics bank menu, like a Bank Terminal. */
    private static final String[] TAB_KEYS = {"market", "sell", "listings", "collection", "terminal", "bank"};

    private static final int BG = 0xF0201C24, PANEL = 0xFF2C2733, SLOT_BG = 0xFF17141B, SLOT_SEL = 0xFF6A5A2A,
            SLOT_HOVER = 0xFF3D3646, AWAY = 0x99000000, TEXT = 0xFFE8E2D0, DIM = 0xFF9A9282, GOLD = 0xFFE2B64A,
            BAD = 0xFFE06050, GOOD = 0xFF8BD17C;

    private MarketSnapshot data;
    private int tab = TAB_MARKET;
    private boolean sellFromVehicle;
    /** Collection tab: Take / Take all deliver into the linked vehicle instead of the inventory. */
    private boolean collectToVehicle;
    /** Sell tab, OPs at an admin-mode terminal: list with infinite stock. */
    private boolean sellInfinite;
    private int scroll;
    private ItemStack selected = ItemStack.EMPTY;
    private int selectedPlace = Integer.MIN_VALUE; // collection: which terminal the selected stack is at
    private long selectedListing = -1;
    private String searchText = "", qtyText = "1", priceText = "", nameText;
    private String status = "";
    private long statusUntil;

    private int left, top;
    private EditBox search, qty, price, nameBox;
    private final List<Button> tabButtons = new ArrayList<>();
    private Button primary, tertiary, sourceToggle, infiniteToggle, withdraw, deliverToggle;
    /** Compact waypoint buttons (market tab) get a compass drawn on them. */
    private final List<Button> compassButtons = new ArrayList<>();

    record Cell(ItemStack item, int count, Object ref, boolean away) {}

    public MarketScreen(MarketSnapshot data) {
        super(Component.translatable("screen.creatorium_exchange.title"));
        this.data = data;
        this.nameText = data.hereRef().name();
    }

    public void update(MarketSnapshot snapshot) {
        boolean terminalChanged = !snapshot.hereRef().equals(data.hereRef());
        this.data = snapshot;
        if (terminalChanged) nameText = snapshot.hereRef().name();
        if (!snapshot.message().isEmpty()) setStatus(snapshot.message());
        if (!snapshot.vehicleLinked()) { sellFromVehicle = false; collectToVehicle = false; }
        if (!canListInfinite()) sellInfinite = false;
        clampScroll();
        // Rebuilding the widgets drops keyboard focus; keep typing where the player was.
        String focus = getFocused() == search ? "search" : getFocused() == qty ? "qty" : getFocused() == price ? "price"
                : getFocused() == nameBox && nameBox != null ? "name" : "";
        rebuildWidgets();
        EditBox box = switch (focus) {
            case "search" -> search;
            case "qty" -> qty;
            case "price" -> price;
            case "name" -> nameBox;
            default -> null;
        };
        if (box != null && children().contains(box)) setFocused(box);
    }

    private void setStatus(String s) {
        status = s;
        statusUntil = System.currentTimeMillis() + 6000;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        PacketDistributor.sendToServer(MarketAction.simple(MarketAction.Kind.CLOSE));
        super.removed();
    }

    private MarketSnapshot.TerminalRef terminal(int index) {
        return index >= 0 && index < data.terminals().size() ? data.terminals().get(index) : null;
    }

    // ------------------------------------------------------------------ widgets

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        tabButtons.clear();
        // Tabs are sized to their labels (a button shows width - 4 px of text) and share out the spare room,
        // so no label is clipped, in any language.
        Component[] labels = new Component[TAB_KEYS.length];
        int textTotal = 0;
        for (int i = 0; i < TAB_KEYS.length; i++) {
            labels[i] = Component.translatable("screen.creatorium_exchange.tab." + TAB_KEYS[i]);
            textTotal += font.width(labels[i]) + 6;
        }
        int rowW = W - 10, gap = 1, spare = Math.max(0, rowW - gap * (TAB_KEYS.length - 1) - textTotal);
        int tx = left + 5;
        for (int i = 0; i < TAB_KEYS.length; i++) {
            final int t = i;
            int bw = font.width(labels[i]) + 6 + spare / TAB_KEYS.length + (i < spare % TAB_KEYS.length ? 1 : 0);
            Button b = Button.builder(labels[i],
                            x -> { if (t == TAB_BANK) send(MarketAction.simple(MarketAction.Kind.BANK)); else switchTab(t); })
                    .bounds(tx, top + 4, bw, 18).build();
            tx += bw + gap;
            if (t == TAB_BANK) b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                    "Open your bank account (or the account of the bank card you're holding)")));
            tabButtons.add(addRenderableWidget(b));
        }

        int px = left + 178;
        primary = tertiary = sourceToggle = infiniteToggle = withdraw = deliverToggle = null;
        compassButtons.clear();
        if (tab != TAB_TERMINAL) {
            search = new EditBox(font, left + 8, top + 26, 162, 12, Component.literal("Search"));
            search.setHint(Component.literal("Search...").withStyle(ChatFormatting.DARK_GRAY));
            search.setValue(searchText);
            search.setResponder(s -> { searchText = s; scroll = 0; });
            addRenderableWidget(search);
        }
        qty = new EditBox(font, px, top + 100, 40, 14, Component.literal("Quantity"));
        qty.setFilter(s -> s.matches("\\d{0,7}"));
        qty.setValue(qtyText);
        qty.setResponder(s -> qtyText = s);
        price = new EditBox(font, px, top + 128, 60, 14, Component.literal("Price"));
        price.setFilter(s -> s.matches("\\d{0,10}"));
        price.setValue(priceText);
        price.setResponder(s -> priceText = s);
        price.setHint(Component.literal("spurs").withStyle(ChatFormatting.DARK_GRAY));

        Cell sel = selectedCell();
        switch (tab) {
            case TAB_MARKET -> initMarket(px, sel);
            case TAB_SELL -> {
                boolean admin = canListInfinite();
                sourceToggle = addRenderableWidget(Button.builder(Component.empty(), b -> {
                    sellFromVehicle = !sellFromVehicle && data.vehicleLinked();
                    selected = ItemStack.EMPTY;
                    scroll = 0;
                    rebuildWidgets();
                }).bounds(px, top + 26, admin ? 74 : 96, 14).build());
                if (admin) {
                    infiniteToggle = addRenderableWidget(Button.builder(Component.literal("\u221E"), b -> {
                        sellInfinite = !sellInfinite;
                        rebuildWidgets();
                    }).bounds(px + 76, top + 26, 20, 14).build());
                    infiniteToggle.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                            "Admin: list with infinite stock (your items aren't taken)")));
                }
                // Quantity and price only once something is picked (until then the panel shows hints).
                if (sel != null && !sellInfinite) {
                    addRenderableWidget(qty);
                    addRenderableWidget(Button.builder(Component.literal("Max"), b -> setQty(maxQty())).bounds(px + 42, top + 100, 26, 14).build());
                }
                if (sel != null) addRenderableWidget(price);
                primary = addRenderableWidget(Button.builder(Component.literal("List here"), b -> list()).bounds(px, top + 170, 96, 18).build());
            }
            case TAB_LISTINGS -> primary = addRenderableWidget(Button.builder(Component.literal("Cancel listing"),
                    b -> send(MarketAction.of(MarketAction.Kind.CANCEL, ItemStack.EMPTY, 0, selectedListing, false)))
                    .bounds(px, top + 132, 96, 18).build());
            case TAB_COLLECTION -> initCollection(px, sel);
            case TAB_TERMINAL -> initTerminal();
            default -> {}
        }
    }

    private void initMarket(int px, Cell sel) {
        MarketSnapshot.MarketEntry e = sel == null ? null : (MarketSnapshot.MarketEntry) sel.ref();
        if (e != null && e.availableHere() > 0) {
            addRenderableWidget(qty);
            addRenderableWidget(Button.builder(Component.literal("-"), b -> bumpQty(-1)).bounds(px + 42, top + 100, 14, 14).build());
            addRenderableWidget(Button.builder(Component.literal("+"), b -> bumpQty(1)).bounds(px + 57, top + 100, 14, 14).build());
            addRenderableWidget(Button.builder(Component.literal("Max"), b -> setQty(maxQty())).bounds(px + 72, top + 100, 24, 14).build());
            primary = addRenderableWidget(Button.builder(Component.literal("Buy"), b -> buy()).bounds(px, top + 150, 96, 18).build());
        } else if (e != null) {
            for (int i = 0; i < Math.min(3, e.elsewhere().size()); i++) {
                MarketSnapshot.TerminalRef t = terminal(e.elsewhere().get(i).terminal());
                if (t != null) addCompassButton(t, px + 82, top + 88 + i * 26);
            }
        }
    }

    private void initCollection(int px, Cell sel) {
        MarketSnapshot.CollectionEntry ce = sel == null ? null : (MarketSnapshot.CollectionEntry) sel.ref();
        if (ce != null && collectableHere(ce)) {
            addRenderableWidget(qty);
            addRenderableWidget(Button.builder(Component.literal("Max"), b -> setQty(maxQty())).bounds(px + 42, top + 100, 26, 14).build());
        } else if (ce != null) {
            MarketSnapshot.TerminalRef t = terminal(ce.terminal());
            if (t != null) addWaypointButton(t, px, top + 100);
        }
        // Where Take / Take all deliver: the inventory, or the linked vehicle's storage.
        deliverToggle = addRenderableWidget(Button.builder(Component.empty(), b -> {
            collectToVehicle = !collectToVehicle && data.vehicleLinked();
            rebuildWidgets();
        }).bounds(px, top + 117, 96, 14).tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "Where collected items go. Vehicle: the storage of the vehicle your Cargo Link is on."))).build());
        if (ce == null || collectableHere(ce)) {
            primary = addRenderableWidget(Button.builder(Component.literal("Take"), b -> collect(collectToVehicle, false)).bounds(px, top + 133, 47, 16).build());
        }
        tertiary = addRenderableWidget(Button.builder(Component.literal("Take all"), b -> collect(collectToVehicle, true)).bounds(px + 49, top + 133, 47, 16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Everything waiting at this terminal"))).build());
        withdraw = addRenderableWidget(Button.builder(Component.literal("Withdraw"), b -> send(MarketAction.simple(MarketAction.Kind.WITHDRAW)))
                .bounds(px + 46, top + 153, 50, 14).build());
    }

    private void initTerminal() {
        MarketSnapshot.TerminalPanel p = data.panel();
        if (p.canRename()) {
            nameBox = new EditBox(font, left + 10, top + 40, 190, 16, Component.literal("Terminal name"));
            nameBox.setMaxLength(32);
            nameBox.setValue(nameText);
            nameBox.setResponder(s -> nameText = s);
            addRenderableWidget(nameBox);
            addRenderableWidget(Button.builder(Component.literal("Rename"),
                    b -> send(new MarketAction(MarketAction.Kind.RENAME, ItemStack.EMPTY, 0, 0, false, nameText)))
                    .bounds(left + 204, top + 40, 68, 16).build());
        }
        if (p.canBuyClaimWide()) {
            primary = addRenderableWidget(Button.builder(Component.literal("Open to whole claim"),
                    b -> send(MarketAction.simple(MarketAction.Kind.BUY_CLAIM_WIDE))).bounds(left + 10, top + 140, 130, 18).build());
        }
        if (p.op()) {
            // In the footer between the wallet and the waypoint button.
            addRenderableWidget(Button.builder(Component.literal(p.adminMode() ? "Admin: ON" : "Admin: OFF"),
                    b -> send(MarketAction.simple(MarketAction.Kind.TOGGLE_ADMIN))).bounds(left + 136, top + H - 26, 60, 14)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                            "OP only. Admin mode: can't be broken, only OPs can rename it, claim-wide range is free, "
                                    + "and OPs can list items with infinite stock here.")))
                    .build());
        }
        addWaypointButton(data.hereRef(), left + W - 80, top + H - 26);
    }

    private boolean canListInfinite() {
        return data.panel().adminMode() && data.panel().op();
    }

    private void addWaypointButton(MarketSnapshot.TerminalRef t, int x, int y) {
        addRenderableWidget(Button.builder(Component.literal("Waypoint"), b -> waypoint(t)).bounds(x, y, 50, 14).build());
    }

    /** A 14x14 waypoint button with a compass on it, for tight spots; the tooltip says where it points. */
    private void addCompassButton(MarketSnapshot.TerminalRef t, int x, int y) {
        compassButtons.add(addRenderableWidget(Button.builder(Component.empty(), b -> waypoint(t)).bounds(x, y, 14, 14)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Add a waypoint to " + t.name()))).build()));
    }

    private void waypoint(MarketSnapshot.TerminalRef t) {
        if (ClientHooks.addWaypoint(t)) setStatus("Waypoint added to " + t.name() + ".");
        else setStatus(t.name() + " is at " + t.pos().getX() + ", " + t.pos().getY() + ", " + t.pos().getZ() + ".");
    }

    private void switchTab(int t) {
        if (t == tab) return;
        tab = t;
        scroll = 0;
        selected = ItemStack.EMPTY;
        selectedPlace = Integer.MIN_VALUE;
        selectedListing = -1;
        rebuildWidgets();
    }

    private boolean collectableHere(MarketSnapshot.CollectionEntry ce) {
        return ce.terminal() == data.here() || ce.terminal() == MarketSnapshot.LOST_AND_FOUND;
    }

    private void updateWidgetStates() {
        for (int i = 0; i < tabButtons.size(); i++) tabButtons.get(i).active = i != tab;
        Cell sel = selectedCell();
        int q = parse(qtyText);
        switch (tab) {
            case TAB_MARKET -> {
                if (primary != null) {
                    long cost = sel == null || q <= 0 ? -1 : ((MarketSnapshot.MarketEntry) sel.ref()).costHere(q);
                    primary.active = cost >= 0 && cost <= data.wallet();
                }
            }
            case TAB_SELL -> {
                if (sourceToggle != null) {
                    boolean narrow = infiniteToggle != null;
                    sourceToggle.setMessage(Component.literal(sellFromVehicle ? (narrow ? "Vehicle" : "From: Vehicle")
                            : (narrow ? "Inventory" : "From: Inventory")));
                    sourceToggle.active = data.vehicleLinked() || sellFromVehicle;
                }
                long p = parse(priceText);
                if (sourceToggle != null && sellInfinite) sourceToggle.active = false;
                if (infiniteToggle != null) infiniteToggle.setMessage(Component.literal("\u221E").withStyle(sellInfinite ? ChatFormatting.GOLD : ChatFormatting.GRAY));
                if (primary != null) primary.active = sel != null && (sellInfinite || (q > 0 && q <= sel.count())) && p >= 1 && p <= data.maxPrice();
            }
            case TAB_LISTINGS -> { if (primary != null) primary.active = sel != null; }
            case TAB_COLLECTION -> {
                boolean has = sel != null && q > 0;
                boolean anyHere = data.collection().stream().anyMatch(this::collectableHere);
                if (deliverToggle != null) {
                    deliverToggle.setMessage(Component.literal(collectToVehicle ? "To: Vehicle" : "To: Inventory"));
                    deliverToggle.active = data.vehicleLinked() || collectToVehicle;
                }
                if (primary != null) primary.active = has;
                if (tertiary != null) tertiary.active = anyHere;
                if (withdraw != null) withdraw.active = data.earnings() > 0;
            }
            case TAB_TERMINAL -> { if (primary != null) primary.active = data.wallet() >= data.panel().claimWideCost(); }
            default -> {}
        }
    }

    // ------------------------------------------------------------------ actions

    private void send(MarketAction a) {
        PacketDistributor.sendToServer(a);
    }

    private void buy() {
        Cell sel = selectedCell();
        int q = parse(qtyText);
        if (sel == null || q <= 0) return;
        long cost = ((MarketSnapshot.MarketEntry) sel.ref()).costHere(q);
        if (cost < 0) return;
        send(MarketAction.of(MarketAction.Kind.BUY, sel.item(), q, cost, false));
    }

    private void list() {
        Cell sel = selectedCell();
        int q = parse(qtyText);
        long p = parse(priceText);
        if (sel == null || p <= 0) return;
        if (sellInfinite) { send(MarketAction.of(MarketAction.Kind.LIST_INFINITE, sel.item(), 0, p, false)); return; }
        if (q <= 0) return;
        send(MarketAction.of(MarketAction.Kind.LIST, sel.item(), q, p, sellFromVehicle));
    }

    private void collect(boolean toVehicle, boolean all) {
        Cell sel = selectedCell();
        if (all) send(MarketAction.of(MarketAction.Kind.COLLECT, ItemStack.EMPTY, 0, 0, toVehicle));
        else if (sel != null) send(MarketAction.of(MarketAction.Kind.COLLECT, sel.item(), parse(qtyText), 0, toVehicle));
    }

    private int maxQty() {
        Cell sel = selectedCell();
        if (sel == null) return 0;
        if (tab == TAB_MARKET) {
            // As many as the wallet covers, capped by what's here.
            MarketSnapshot.MarketEntry e = (MarketSnapshot.MarketEntry) sel.ref();
            int lo = 0, hi = Math.min(e.availableHere(), 9_999_999);
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                long c = e.costHere(mid);
                if (c >= 0 && c <= data.wallet()) lo = mid; else hi = mid - 1;
            }
            return Math.max(lo, 1);
        }
        return sel.count();
    }

    private void bumpQty(int d) {
        setQty(Math.max(1, parse(qtyText) + d));
    }

    private void setQty(int q) {
        qtyText = String.valueOf(Math.max(0, q));
        if (qty != null) qty.setValue(qtyText);
    }

    private static int parse(String s) {
        try {
            return s.isEmpty() ? 0 : (int) Math.min(Integer.MAX_VALUE, Long.parseLong(s));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ grid model

    private List<Cell> cells() {
        List<Cell> out = new ArrayList<>();
        switch (tab) {
            case TAB_MARKET -> {
                for (MarketSnapshot.MarketEntry e : data.market()) out.add(new Cell(e.item(), e.availableAnywhere(), e, e.availableHere() == 0));
            }
            case TAB_SELL -> { for (Stock s : sellFromVehicle ? data.vehicle() : data.inventory()) out.add(new Cell(s.item, s.count, s, false)); }
            case TAB_LISTINGS -> {
                for (MarketSnapshot.MyListing l : data.listings()) {
                    boolean away = l.terminal() != data.here() && l.terminal() != MarketSnapshot.LOST_AND_FOUND;
                    out.add(new Cell(l.item(), l.remaining(), l, away));
                }
            }
            case TAB_COLLECTION -> {
                // Collectable here first, then everything waiting elsewhere.
                for (MarketSnapshot.CollectionEntry ce : data.collection()) if (collectableHere(ce)) out.add(new Cell(ce.item(), ce.count(), ce, false));
                for (MarketSnapshot.CollectionEntry ce : data.collection()) if (!collectableHere(ce)) out.add(new Cell(ce.item(), ce.count(), ce, true));
            }
            default -> {}
        }
        String q = searchText.trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty()) out.removeIf(c -> !c.item().getHoverName().getString().toLowerCase(Locale.ROOT).contains(q));
        return out;
    }

    private Cell selectedCell() {
        for (Cell c : cells()) {
            if (tab == TAB_LISTINGS) {
                if (((MarketSnapshot.MyListing) c.ref()).id() == selectedListing) return c;
            } else if (!selected.isEmpty() && ItemStack.isSameItemSameComponents(c.item(), selected)) {
                if (tab != TAB_COLLECTION || ((MarketSnapshot.CollectionEntry) c.ref()).terminal() == selectedPlace) return c;
            }
        }
        return null;
    }

    private void select(Cell c) {
        if (tab == TAB_LISTINGS) selectedListing = ((MarketSnapshot.MyListing) c.ref()).id();
        else selected = c.item().copy();
        if (tab == TAB_COLLECTION) selectedPlace = ((MarketSnapshot.CollectionEntry) c.ref()).terminal();
        qtyText = String.valueOf(tab == TAB_MARKET ? 1 : c.count());
        if (tab == TAB_SELL && priceText.isEmpty()) {
            // Suggest the cheapest current market price for this item, if any.
            for (MarketSnapshot.MarketEntry e : data.market()) {
                if (ItemStack.isSameItemSameComponents(e.item(), c.item()) && e.cheapestAnywhere() < Integer.MAX_VALUE) {
                    priceText = String.valueOf(e.cheapestAnywhere());
                }
            }
        }
        rebuildWidgets(); // detail panel buttons depend on the selection
    }

    private int maxScroll() {
        int rows = (cells().size() + COLS - 1) / COLS;
        return Math.max(0, rows - ROWS);
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    private int cellAt(double mx, double my) {
        if (tab == TAB_TERMINAL) return -1;
        int gx = left + 8, gy = top + 42;
        if (mx < gx || my < gy || mx >= gx + COLS * SLOT || my >= gy + ROWS * SLOT) return -1;
        int col = (int) (mx - gx) / SLOT, row = (int) (my - gy) / SLOT;
        return (row + scroll) * COLS + col;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int i = cellAt(mx, my);
        List<Cell> cells = cells();
        if (i >= 0 && i < cells.size()) {
            select(cells.get(i));
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (tab != TAB_TERMINAL && (cellAt(mx, my) >= 0 || (mx >= left && mx < left + 176))) {
            scroll -= (int) Math.signum(dy);
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt);
        g.fill(left, top, left + W, top + H, BG);
        g.renderOutline(left, top, W, H, 0xFF5A4E36);
        if (tab != TAB_TERMINAL) g.fill(left + 174, top + 24, left + W - 4, top + H - 6, PANEL);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        updateWidgetStates();
        super.render(g, mx, my, pt);

        Cell hovered = null;
        if (tab == TAB_TERMINAL) {
            renderTerminal(g);
        } else {
            hovered = renderGrid(g, mx, my);
            renderDetails(g, selectedCell());
        }

        for (Button b : compassButtons) {
            g.pose().pushPose();
            g.pose().translate(b.getX() + 1, b.getY() + 1, 0);
            g.pose().scale(0.75F, 0.75F, 1F);
            g.renderItem(new ItemStack(net.minecraft.world.item.Items.COMPASS), 0, 0);
            g.pose().popPose();
        }

        // Footer: wallet, where you are, status line.
        g.drawString(font, "Wallet:", left + 8, top + H - 20, DIM, false);
        renderPrice(g, left + 46, top + H - 24, data.wallet(), 84);
        Component tip = null;
        if (tab != TAB_TERMINAL) {
            // Right-aligned to the grid, in whatever room the wallet leaves; the full name shows on hover.
            int room = left + 172 - (left + 46 + priceWidth(data.wallet(), 84) + 6);
            String full = "At: " + data.hereRef().name(), at = fit(full, room);
            int ax = left + 172 - font.width(at), ay = top + H - 20;
            g.drawString(font, at, ax, ay, data.panel().viaClaim() ? GOOD : DIM, false);
            if (!at.equals(full) && mx >= ax && mx < left + 172 && my >= ay - 2 && my < ay + 10) tip = Component.literal(full);
            // The selected item's name may be cut short: its icon and name show the item tooltip.
            Cell sel = selectedCell();
            if (sel != null && hovered == null && mx >= left + 178 && mx < left + 274 && my >= top + 44 && my < top + 62) hovered = sel;
        }
        if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
            if (tab == TAB_TERMINAL) {
                g.drawString(font, fit(status, W - 20), left + 10, top + 161, GOLD, false);
            } else {
                // Under the grid, clear of the detail panel: up to two lines.
                int cut = firstLineLength(status, 162);
                g.drawString(font, status.substring(0, cut).trim(), left + 8, top + 153, GOLD, false);
                String rest = status.substring(cut).trim();
                if (!rest.isEmpty()) g.drawString(font, fit(rest, 162), left + 8, top + 162, GOLD, false);
            }
        }

        if (hovered != null) g.renderTooltip(font, hovered.item(), mx, my);
        else if (tip != null) g.renderTooltip(font, tip, mx, my);
    }

    private Cell renderGrid(GuiGraphics g, int mx, int my) {
        List<Cell> cells = cells();
        clampScroll();
        int gx = left + 8, gy = top + 42;
        Cell sel = selectedCell();
        Cell hovered = null;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int x = gx + c * SLOT, y = gy + r * SLOT;
                int idx = (r + scroll) * COLS + c;
                Cell cell = idx < cells.size() ? cells.get(idx) : null;
                boolean hover = mx >= x && mx < x + SLOT && my >= y && my < y + SLOT;
                int bg = cell != null && cell.equals(sel) ? SLOT_SEL : hover && cell != null ? SLOT_HOVER : SLOT_BG;
                g.fill(x, y, x + SLOT - 1, y + SLOT - 1, bg);
                if (cell != null) {
                    g.renderItem(cell.item(), x + 1, y + 1);
                    g.renderItemDecorations(font, cell.item(), x + 1, y + 1, compact(cell.count()));
                    // Stock that's at another terminal is dimmed.
                    if (cell.away()) {
                        g.pose().pushPose();
                        g.pose().translate(0, 0, 250);
                        g.fill(x, y, x + SLOT - 1, y + SLOT - 1, AWAY);
                        g.pose().popPose();
                    }
                    if (hover) hovered = cell;
                }
            }
        }
        if (cells.isEmpty()) g.drawCenteredString(font, emptyText(), gx + COLS * SLOT / 2, gy + 50, DIM);
        if (maxScroll() > 0) {
            int barH = ROWS * SLOT - 2;
            int knob = Math.max(10, barH * ROWS / (ROWS + maxScroll()));
            int ky = gy + (barH - knob) * scroll / maxScroll();
            g.fill(gx + COLS * SLOT + 1, gy, gx + COLS * SLOT + 3, gy + barH, SLOT_BG);
            g.fill(gx + COLS * SLOT + 1, ky, gx + COLS * SLOT + 3, ky + knob, DIM);
        }
        return hovered;
    }

    private String emptyText() {
        return switch (tab) {
            case TAB_MARKET -> "Nothing for sale yet";
            case TAB_SELL -> sellFromVehicle ? "Vehicle storage is empty" : "Nothing to sell";
            case TAB_LISTINGS -> "You have no listings";
            default -> "Your collection is empty";
        };
    }

    private String placeName(int terminal) {
        if (terminal == MarketSnapshot.LOST_AND_FOUND) return "Lost & found";
        MarketSnapshot.TerminalRef t = terminal(terminal);
        return t == null ? "?" : t.name();
    }

    private void renderDetails(GuiGraphics g, Cell sel) {
        int px = left + 178;
        int y = top + 44;
        if (sel == null) {
            if (tab == TAB_COLLECTION) renderEarnings(g, px);
            g.drawString(font, "Select an item", px, y + 4, DIM, false);
            if (tab == TAB_SELL && !data.vehicleLinked()) {
                g.drawWordWrap(font, Component.literal("Place a Cargo Link on your vehicle to sell from its storage."), px, y + 20, 94, DIM);
            }
            if (tab == TAB_MARKET) {
                g.drawWordWrap(font, Component.literal("Dimmed items are stocked at other terminals."), px, y + 20, 94, DIM);
            }
            return;
        }
        g.renderItem(sel.item(), px, y);
        // The item's name on up to two lines next to its icon, ending in "..." if it's longer.
        String full = sel.item().getHoverName().getString();
        int cut = firstLineLength(full, 76);
        String line1 = full.substring(0, cut).trim(), line2 = full.substring(cut).trim();
        if (line2.isEmpty()) g.drawString(font, line1, px + 19, y + 4, TEXT, false);
        else {
            g.drawString(font, line1, px + 19, y, TEXT, false);
            g.drawString(font, fit(line2, 76), px + 19, y + 9, TEXT, false);
        }
        y += 22;

        switch (tab) {
            case TAB_MARKET -> {
                MarketSnapshot.MarketEntry e = (MarketSnapshot.MarketEntry) sel.ref();
                if (e.availableHere() > 0) {
                    g.drawString(font, "Here: " + qtyString(e.availableHere()), px, y, TEXT, false);
                    g.drawString(font, "From", px, y + 14, DIM, false);
                    renderPrice(g, px + 27, y + 10, e.here().get(0).price(), 69);
                    g.drawString(font, "Quantity", px, top + 90, DIM, false);
                    long cost = e.costHere(parse(qtyText));
                    g.drawString(font, "Total", px, top + 125, DIM, false);
                    if (cost >= 0) renderPrice(g, px + 28, top + 121, cost, 68);
                    else g.drawString(font, "too few here", px + 28, top + 125, BAD, false);
                    if (cost > data.wallet()) g.drawString(font, "Can't afford", px, top + 138, BAD, false);
                    if (!e.elsewhere().isEmpty()) {
                        int away = 0;
                        for (MarketSnapshot.Remote r : e.elsewhere()) away = MarketSnapshot.addQty(away, r.quantity());
                        g.drawString(font, fit("+" + qtyString(away) + " elsewhere", 96), px, top + 172, DIM, false);
                    }
                } else {
                    g.drawString(font, "Not stocked here.", px, y, BAD, false);
                    g.drawString(font, "Available at:", px, y + 11, DIM, false);
                    for (int i = 0; i < Math.min(3, e.elsewhere().size()); i++) {
                        MarketSnapshot.Remote r = e.elsewhere().get(i);
                        int ry = top + 91 + i * 26; // below the "Available at:" heading
                        g.drawString(font, fit(placeName(r.terminal()), 80), px, ry, GOLD, false); // the compass button sits after it
                        String from = qtyString(r.quantity()) + " from";
                        g.drawString(font, from, px, ry + 15, DIM, false);
                        renderPrice(g, px + 3 + font.width(from), ry + 11, r.price(), 93 - font.width(from));
                    }
                    if (e.elsewhere().size() > 3) g.drawString(font, "+" + (e.elsewhere().size() - 3) + " more", px, top + 172, DIM, false);
                }
            }
            case TAB_SELL -> {
                g.drawString(font, "You have: " + sel.count(), px, y, TEXT, false);
                g.drawString(font, sellInfinite ? "Infinite stock" : "Quantity", px, top + 90, sellInfinite ? GOLD : DIM, false);
                g.drawString(font, "Price each (spurs)", px, top + 118, DIM, false);
                long p = parse(priceText);
                if (p > 0) {
                    renderPrice(g, px, top + 143, p, 96);
                    if (!sellInfinite) {
                        long total = p * Math.max(0, parse(qtyText));
                        g.drawString(font, "Total", px, top + 160, DIM, false);
                        renderPrice(g, px + 28, top + 156, total, 68);
                    }
                }
            }
            case TAB_LISTINGS -> {
                MarketSnapshot.MyListing l = (MarketSnapshot.MyListing) sel.ref();
                g.drawString(font, "Remaining: " + qtyString(l.remaining()), px, y, TEXT, false);
                g.drawString(font, "Each", px, y + 14, DIM, false);
                renderPrice(g, px + 27, y + 10, l.price(), 69);
                g.drawString(font, "At:", px, y + 30, DIM, false);
                if (l.terminal() == MarketSnapshot.LOST_AND_FOUND) {
                    g.drawString(font, "Any terminal", px, y + 40, GOLD, false);
                    g.drawString(font, "(old listing)", px, y + 49, DIM, false);
                } else {
                    // Long names get a second line.
                    String at = placeName(l.terminal());
                    int atCut = firstLineLength(at, 96);
                    g.drawString(font, at.substring(0, atCut).trim(), px, y + 40, GOLD, false);
                    if (atCut < at.length()) g.drawString(font, fit(at.substring(atCut).trim(), 96), px, y + 49, GOLD, false);
                }
            }
            case TAB_COLLECTION -> {
                MarketSnapshot.CollectionEntry ce = (MarketSnapshot.CollectionEntry) sel.ref();
                g.drawString(font, "Stored: " + sel.count(), px, y, TEXT, false);
                if (collectableHere(ce)) {
                    g.drawString(font, ce.terminal() == MarketSnapshot.LOST_AND_FOUND ? "Lost & found" : "Here", px, y + 11, GOOD, false);
                    g.drawString(font, "Quantity", px, top + 90, DIM, false);
                } else {
                    g.drawString(font, "Waiting at:", px, y + 11, DIM, false);
                    g.drawString(font, fit(placeName(ce.terminal()), 96), px, y + 22, GOLD, false);
                }
                renderEarnings(g, px);
            }
            default -> {}
        }
    }

    private void renderTerminal(GuiGraphics g) {
        MarketSnapshot.TerminalPanel p = data.panel();
        MarketSnapshot.TerminalRef t = data.hereRef();
        int x = left + 10;
        g.drawString(font, p.canRename() ? "Name" : t.name(), x, top + 28, p.canRename() ? DIM : GOLD, false);
        g.drawString(font, "Location: " + t.pos().getX() + ", " + t.pos().getY() + ", " + t.pos().getZ(), x, top + 64, TEXT, false);
        if (p.viaClaim()) g.drawString(font, "You're using it through its claim-wide range.", x, top + 76, GOOD, false);
        if (p.adminMode()) {
            String label = "Admin exchange";
            g.drawString(font, label, left + W - 10 - font.width(label), top + 64, GOLD, false);
        }

        g.drawString(font, "Claim-wide range", x, top + 96, TEXT, false);
        if (p.claimOwner().isEmpty()) {
            g.drawWordWrap(font, Component.literal("This terminal isn't inside a claim. Inside a claim, its owner can pay once "
                    + "so anyone standing anywhere in the claim can use this terminal."), x, top + 108, W - 20, DIM);
        } else if (p.claimWideActive()) {
            g.drawWordWrap(font, Component.literal("Active: anyone standing in " + p.claimOwner()
                    + "'s claim can use this terminal from anywhere in the claim."), x, top + 108, W - 20, GOOD);
        } else {
            g.drawWordWrap(font, Component.literal("Off. In " + p.claimOwner() + "'s claim - normal range is "
                    + "20 blocks. " + (p.claimWideCost() == 0 ? "It can be opened to the whole claim for free (admin mode)."
                    : "A one-time fee opens it to the whole claim.")), x, top + 108, W - 20, DIM);
            if (p.canBuyClaimWide() && p.claimWideCost() == 0) {
                g.drawString(font, "Free", left + 148, top + 145, GOOD, false);
            } else if (p.canBuyClaimWide()) {
                g.drawString(font, "Fee:", left + 148, top + 145, DIM, false);
                renderPrice(g, left + 172, top + 141, p.claimWideCost(), W - 182);
            } else {
                g.drawString(font, "Only the claim's owner or a manager can buy it.", x, top + 140, DIM, false);
            }
        }
    }

    private void renderEarnings(GuiGraphics g, int px) {
        g.drawString(font, "Earnings", px, top + 156, DIM, false); // the Withdraw button is beside it
        if (data.earnings() > 0) renderPrice(g, px, top + 168, data.earnings(), 96);
        else g.drawString(font, "none", px, top + 172, DIM, false);
    }

    /** s cut to maxWidth pixels, ending in "..." if it had to be cut. */
    private String fit(String s, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(s) <= maxWidth) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxWidth - font.width("..."))).stripTrailing() + "...";
    }

    /** How many characters of s fit on the first line of a word-wrapped block maxWidth pixels wide. */
    private int firstLineLength(String s, int maxWidth) {
        List<net.minecraft.network.chat.FormattedText> lines = font.getSplitter().splitLines(s, maxWidth, net.minecraft.network.chat.Style.EMPTY);
        return lines.isEmpty() ? s.length() : Math.min(s.length(), lines.get(0).getString().length());
    }

    /**
     * Draws an amount of spurs as Numismatics coin icons with counts, largest coin first, within maxWidth pixels:
     * the icons (12 px) are 14 px apart, closer together when there are many coin types.
     */
    private void renderPrice(GuiGraphics g, int x, int y, long spurs, int maxWidth) {
        if (spurs <= 0) {
            g.drawString(font, "0", x, y + 4, TEXT, false);
            return;
        }
        List<Map.Entry<Coin, Integer>> list = coins(spurs);
        int step = coinStep(list.size(), maxWidth);
        for (Map.Entry<Coin, Integer> e : list) {
            ItemStack icon = e.getKey().asStack(1);
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(0.75F, 0.75F, 1F);
            g.renderItem(icon, 0, 0);
            g.renderItemDecorations(font, icon, 0, 0, compact(e.getValue()));
            g.pose().popPose();
            x += step;
        }
    }

    private static int coinStep(int n, int maxWidth) {
        return n <= 1 ? 14 : Math.max(10, Math.min(14, (maxWidth - 13) / (n - 1)));
    }

    private int priceWidth(long spurs, int maxWidth) {
        if (spurs <= 0) return 6;
        int n = coins(spurs).size();
        return (n - 1) * coinStep(n, maxWidth) + 13;
    }

    private static List<Map.Entry<Coin, Integer>> coins(long spurs) {
        List<Map.Entry<Coin, Integer>> out = new ArrayList<>();
        long sunValue = Coin.SUN.value;
        long suns = spurs > Integer.MAX_VALUE ? spurs / sunValue : 0;
        long rest = spurs - suns * sunValue;
        if (suns > 0) out.add(Map.entry(Coin.SUN, (int) Math.min(Integer.MAX_VALUE, suns)));
        for (Map.Entry<Coin, Integer> e : Coin.getCoinsFromSpurAmount((int) rest)) {
            if (e.getValue() > 0) out.add(e);
        }
        return out;
    }

    private static String qtyString(int n) {
        return n >= MarketSnapshot.INFINITE ? "\u221E" : String.valueOf(n);
    }

    private static String compact(long n) {
        if (n >= MarketSnapshot.INFINITE) return "\u221E";
        if (n < 1000) return String.valueOf(n);
        if (n < 1_000_000) return (n / 100) / 10.0 + "k";
        return (n / 100_000) / 10.0 + "M";
    }
}
