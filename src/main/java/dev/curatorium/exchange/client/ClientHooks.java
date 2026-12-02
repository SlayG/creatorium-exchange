package dev.curatorium.exchange.client;

import dev.curatorium.exchange.CuratoriumExchange;
import dev.curatorium.exchange.net.MarketAction;
import dev.curatorium.exchange.net.MarketSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = CuratoriumExchange.MOD_ID, value = Dist.CLIENT)
public final class ClientHooks {

    /** Called on the client thread when the server sends exchange data. */
    public static void onSnapshot(MarketSnapshot snapshot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof MarketScreen screen) {
            screen.update(snapshot);
        } else if (snapshot.openScreen()) {
            mc.setScreen(new MarketScreen(snapshot));
        }
    }

    /** Whether the server says we can open the Exchange from here (drives the button's badge). */
    private static boolean accessAvailable;

    /** Called on the client thread when our access to the Exchange changes. */
    public static void onAccessStatus(boolean available) {
        accessAvailable = available;
    }

    @SubscribeEvent
    public static void onLoggedOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        accessAvailable = false;
        bankBalance = -1;
    }

    private static Boolean diorama;

    static boolean dioramaLoaded() {
        if (diorama == null) diorama = net.neoforged.fml.ModList.get().isLoaded("diorama");
        return diorama;
    }

    /** Called on the client thread with every terminal's position (for map markers). */
    public static void onTerminals(dev.curatorium.exchange.net.TerminalsSync sync) {
        if (dioramaLoaded()) DioramaExchanges.sync(sync.terminals());
    }

    /** Adds a temporary map waypoint to a terminal; false if no supported map mod is installed. */
    static boolean addWaypoint(MarketSnapshot.TerminalRef terminal) {
        return dioramaLoaded() && DioramaExchanges.addTemporary(terminal);
    }

    @SubscribeEvent
    public static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getGameTime() % 20 == 0 && dioramaLoaded()) DioramaExchanges.tryApply();
    }

    /** Adds the "open exchange" button to the survival inventory screen. */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof InventoryScreen inv && !(event.getScreen() instanceof CreativeModeInventoryScreen)) {
            event.addListener(new OpenButton(inv));
        }
    }

    /**
     * Slot-sized button in the inventory, in the free spot right of the player model and above the
     * offhand column (where a slot at x 77, y 26 would sit). Drawn like a vanilla slot so it lines up
     * with the armor slots; follows the recipe book shifting the inventory.
     */
    private static final class OpenButton extends Button {
        /** Top-left of the 18x18 slot frame, relative to the inventory's top-left. */
        private static final int SLOT_X = 76, SLOT_Y = 25, SIZE = 18;
        private final AbstractContainerScreen<?> screen;
        private static final ItemStack ICON = new ItemStack(dev.curatorium.exchange.ModRegistry.TERMINAL_ITEM.get());
        private static final Tooltip OPEN_TIP = Tooltip.create(Component.translatable("screen.creatorium_exchange.open_button"));
        private static final Tooltip CLOSED_TIP = Tooltip.create(Component.translatable("screen.creatorium_exchange.open_button")
                .append("\n").append(Component.translatable("screen.creatorium_exchange.open_button.unavailable")
                        .withStyle(net.minecraft.ChatFormatting.RED)));
        /** Pixel art for the corner badge: a green tick when the Exchange can be opened, a red cross when it can't. */
        private static final String[] TICK = {
                "......#",
                ".....##",
                "#...##.",
                "##.##..",
                ".###...",
                "..#...."};
        private static final String[] CROSS = {
                "#...#",
                "##.##",
                ".###.",
                "##.##",
                "#...#"};

        OpenButton(AbstractContainerScreen<?> screen) {
            super(0, 0, SIZE, SIZE, Component.empty(),
                    b -> PacketDistributor.sendToServer(MarketAction.simple(MarketAction.Kind.OPEN)), DEFAULT_NARRATION);
            this.screen = screen;
            setTooltip(OPEN_TIP);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            setPosition(screen.getGuiLeft() + SLOT_X, screen.getGuiTop() + SLOT_Y);
            int x = getX(), y = getY();
            // Vanilla slot frame: dark top/left edge, white bottom/right edge, grey inside.
            g.fill(x, y, x + SIZE, y + SIZE, 0xFF8B8B8B);
            g.fill(x, y, x + SIZE - 1, y + 1, 0xFF373737);
            g.fill(x, y, x + 1, y + SIZE - 1, 0xFF373737);
            g.fill(x + 1, y + SIZE - 1, x + SIZE, y + SIZE, 0xFFFFFFFF);
            g.fill(x + SIZE - 1, y + 1, x + SIZE, y + SIZE, 0xFFFFFFFF);
            g.renderItem(ICON, x + 1, y + 1);
            setTooltip(accessAvailable ? OPEN_TIP : CLOSED_TIP);
            // Badge in the bottom-right corner, drawn above the item.
            String[] art = accessAvailable ? TICK : CROSS;
            int bx = x + SIZE - 2 - art[0].length(), by = y + SIZE - 2 - art.length;
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            drawBadge(g, art, bx, by, accessAvailable ? 0xFF3FD03F : 0xFFE03A3A);
            g.pose().popPose();
            // Same white hover highlight a slot gets.
            if (isHoveredOrFocused()) g.fill(net.minecraft.client.renderer.RenderType.guiOverlay(), x + 1, y + 1, x + SIZE - 1, y + SIZE - 1, 0x80FFFFFF);
        }

        /** Draws pixel art with a one-pixel dark outline so it reads over the item and the grey slot. */
        private static void drawBadge(GuiGraphics g, String[] art, int x, int y, int color) {
            for (int row = 0; row < art.length; row++) {
                for (int col = 0; col < art[row].length(); col++) {
                    if (art[row].charAt(col) != '#') continue;
                    int px = x + col, py = y + row;
                    g.fill(px - 1, py - 1, px + 2, py + 2, 0xFF1E1E1E);
                }
            }
            for (int row = 0; row < art.length; row++) {
                for (int col = 0; col < art[row].length(); col++) {
                    if (art[row].charAt(col) == '#') g.fill(x + col, y + row, x + col + 1, y + row + 1, color);
                }
            }
        }
    }

    // ------------------------------------------------------------------ bank balance tab

    /** Our Numismatics bank balance in spurs, as last sent by the server (-1 = no account). */
    private static long bankBalance = -1;

    public static void onBankBalance(long balance) {
        bankBalance = balance;
    }

    /** Where the balance tab is on this inventory screen, or null when it isn't shown. */
    private static int[] bankTab(AbstractContainerScreen<?> screen) {
        if (bankBalance <= 0 || !(screen instanceof InventoryScreen)) return null;
        Minecraft mc = Minecraft.getInstance();
        int coins = BankTab.coins(bankBalance).size();
        int w = 5 + mc.font.width(BankTab.LABEL) + 3 + coins * 16 + 3;
        int x = screen.getGuiLeft(), y = screen.getGuiTop() + screen.getYSize() - 4;
        return new int[]{x, y, w, BankTab.H};
    }

    /** A tab hanging under the inventory showing the bank balance; drawn with the background so items and tooltips go on top. */
    @SubscribeEvent
    public static void onInventoryBackground(net.neoforged.neoforge.client.event.ContainerScreenEvent.Render.Background event) {
        int[] r = bankTab(event.getContainerScreen());
        if (r != null) BankTab.draw(event.getGuiGraphics(), r[0], r[1], r[2], bankBalance);
    }

    @SubscribeEvent
    public static void onInventoryRendered(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        int[] r = bankTab(screen);
        if (r == null || !inside(r, event.getMouseX(), event.getMouseY())) return;
        event.getGuiGraphics().renderTooltip(Minecraft.getInstance().font,
                Component.literal("Bank balance: " + bankBalance + " spurs"), event.getMouseX(), event.getMouseY());
    }

    /** Clicking the tab mustn't count as clicking outside the inventory (which throws the held item). */
    @SubscribeEvent
    public static void onInventoryClicked(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen) {
            int[] r = bankTab(screen);
            if (r != null && inside(r, event.getMouseX(), event.getMouseY()) && event.getMouseY() >= screen.getGuiTop() + screen.getYSize()) {
                event.setCanceled(true);
            }
        }
    }

    private static boolean inside(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    private static final class BankTab {
        static final String LABEL = "Bank";
        static final int H = 22;

        static void draw(GuiGraphics g, int x, int y, int w, long spurs) {
            int x1 = x + w, y1 = y + H;
            // Vanilla panel colours: black outline, white top-left bevel, grey bottom-right bevel.
            g.fill(x + 1, y, x1 - 1, y1 - 1, 0xFF000000);
            g.fill(x, y, x + 1, y1 - 2, 0xFF000000);
            g.fill(x1 - 1, y, x1, y1 - 2, 0xFF000000);
            g.fill(x + 1, y, x1 - 1, y1 - 2, 0xFFFFFFFF);
            g.fill(x + 3, y, x1 - 1, y1 - 2, 0xFF555555);
            g.fill(x + 3, y, x1 - 3, y1 - 4, 0xFFC6C6C6);
            g.fill(x + 1, y1 - 2, x + 2, y1 - 1, 0xFF000000);
            g.fill(x + 2, y1 - 4, x + 3, y1 - 2, 0xFF555555);
            // Join the inventory: cover its bottom edge above the tab.
            g.fill(x + 3, y, x1 - 3, y + 4, 0xFFC6C6C6);
            Minecraft mc = Minecraft.getInstance();
            int cx = x + 5, cy = y + 8;
            g.drawString(mc.font, LABEL, cx, cy, 0xFF404040, false);
            cx += mc.font.width(LABEL) + 3;
            for (java.util.Map.Entry<dev.ithundxr.createnumismatics.content.backend.Coin, Integer> e : coins(spurs)) {
                ItemStack icon = e.getKey().asStack(1);
                g.pose().pushPose();
                g.pose().translate(cx, cy - 4, 0);
                g.pose().scale(0.75F, 0.75F, 1F);
                g.renderItem(icon, 0, 0);
                g.renderItemDecorations(mc.font, icon, 0, 0, compact(e.getValue()));
                g.pose().popPose();
                cx += 16;
            }
        }

        static java.util.List<java.util.Map.Entry<dev.ithundxr.createnumismatics.content.backend.Coin, Integer>> coins(long spurs) {
            java.util.List<java.util.Map.Entry<dev.ithundxr.createnumismatics.content.backend.Coin, Integer>> out = new java.util.ArrayList<>();
            for (var e : dev.ithundxr.createnumismatics.content.backend.Coin.getCoinsFromSpurAmount((int) Math.min(Integer.MAX_VALUE, spurs))) {
                if (e.getValue() > 0) out.add(e);
            }
            return out;
        }

        static String compact(long n) {
            if (n < 1000) return String.valueOf(n);
            if (n < 1_000_000) return (n / 100) / 10.0 + "k";
            return (n / 100_000) / 10.0 + "M";
        }
    }

    private ClientHooks() {}
}
