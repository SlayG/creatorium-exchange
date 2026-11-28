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

    private ClientHooks() {}
}
