package dev.curatorium.exchange.client;

import dev.curatorium.exchange.CuratoriumExchange;
import dev.curatorium.exchange.ModRegistry;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/**
 * Create Ponder scenes for Exchange Terminals and Cargo Links (hold W over the item).
 * Scene text lives in en_us.json under creatorium_exchange.ponder.&lt;scene&gt;.* and is generated
 * from the strings below, in order.
 */
public final class ExchangePonder implements PonderPlugin {
    @Override
    public String getModId() {
        return CuratoriumExchange.MOD_ID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(ModRegistry.TERMINAL.getId()).addStoryBoard("exchange_terminal", ExchangePonder::terminal);
        helper.forComponents(ModRegistry.CARGO_LINK.getId()).addStoryBoard("cargo_link", ExchangePonder::cargoLink);
    }

    static void terminal(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("exchange_terminal", "Trading at Exchange Terminals");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos terminal = util.grid().at(2, 1, 2);
        scene.world().showSection(util.select().position(terminal), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(80)
                .text("Exchange Terminals share one market: you can browse every terminal's stock from any of them")
                .pointAt(util.vector().topOf(terminal)).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.overlay().showControls(util.vector().topOf(terminal), Pointing.DOWN, 50).rightClick();
        scene.overlay().showText(90)
                .text("List items with a price per item. Buyers always get the cheapest units first, paid in Numismatics coins")
                .pointAt(util.vector().topOf(terminal)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showText(100)
                .text("Listed items are stored at that terminal and can only be bought there. The map offers a waypoint to wherever they are")
                .pointAt(util.vector().centerOf(terminal)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.overlay().showText(90)
                .text("Purchases wait in your Collection at the terminal you bought them from. Sale earnings can be withdrawn anywhere")
                .independent(40);
        scene.idle(100);

        scene.overlay().showOutline(PonderPalette.GREEN, "range", util.select().fromTo(0, 1, 0, 4, 1, 4), 80);
        scene.overlay().showText(80)
                .text("Within 20 blocks of a terminal, you can also open it from the button above your inventory")
                .pointAt(util.vector().topOf(terminal)).placeNearTarget();
        scene.idle(90);
        scene.markAsFinished();
    }

    static void cargoLink(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("cargo_link", "Loading Vehicles with Cargo Links");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos terminal = util.grid().at(1, 1, 3);
        BlockPos link = util.grid().at(4, 2, 3);
        BlockPos chest = util.grid().at(5, 2, 3);
        scene.world().showSection(util.select().position(terminal), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(4, 1, 2, 5, 1, 4).add(util.select().position(chest)), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(70)
                .text("Freight usually travels in a vehicle's own storage")
                .pointAt(util.vector().topOf(chest)).placeNearTarget().attachKeyFrame();
        scene.idle(80);

        scene.world().showSection(util.select().position(link), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(80)
                .text("Place a Cargo Link on the vehicle, touching its chests or vaults")
                .pointAt(util.vector().topOf(link)).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.overlay().showBigLine(PonderPalette.GREEN, util.vector().topOf(terminal), util.vector().topOf(link), 100);
        scene.overlay().showText(100)
                .text("Within 20 blocks of it, the link's owner can list items straight from that storage, and send purchases into it")
                .pointAt(util.vector().topOf(terminal)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.markAsFinished();
    }
}
