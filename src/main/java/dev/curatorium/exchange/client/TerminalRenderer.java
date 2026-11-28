package dev.curatorium.exchange.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.curatorium.exchange.CuratoriumExchange;
import dev.curatorium.exchange.block.TerminalBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Draws the gold frog on top of the terminal's base plate, posed like Create's Frogport: it turns to
 * watch the nearest player, and the head tips back on its hinge while someone has the market open.
 */
public class TerminalRenderer implements BlockEntityRenderer<TerminalBlockEntity> {
    static final ModelResourceLocation BODY = part("body");
    static final ModelResourceLocation HEAD = part("head");
    static final ModelResourceLocation TONGUE = part("tongue");

    // The Frogport's head hinge and pose, in block units.
    private static final float HINGE_Y = 0.625F, HINGE_Z = 0.6875F;
    private static final float OPEN_PITCH = 60F;
    private static final float OPEN_TONGUE = 0.25F, FULL_TONGUE = 0.4375F;

    public TerminalRenderer(BlockEntityRendererProvider.Context ctx) {}

    private static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(CuratoriumExchange.id("block/exchange_terminal/" + name));
    }

    @Override
    public void render(TerminalBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        float open = be.openProgress(partialTick);
        VertexConsumer vc = buffers.getBuffer(Sheets.cutoutBlockSheet());

        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(be.renderYaw(partialTick)));
        pose.translate(-0.5, -0.5, -0.5);

        draw(BODY, pose, vc, light, overlay);

        pose.pushPose();
        pose.translate(0.5, HINGE_Y, HINGE_Z);
        pose.mulPose(Axis.XP.rotationDegrees(open * OPEN_PITCH));
        pose.translate(-0.5, -HINGE_Y, -HINGE_Z);
        draw(HEAD, pose, vc, light, overlay);
        pose.popPose();

        if (open > 0) {
            pose.pushPose();
            pose.translate(0.5, HINGE_Y, HINGE_Z);
            pose.scale(1, 1, open * OPEN_TONGUE / FULL_TONGUE);
            pose.translate(-0.5, -HINGE_Y, -HINGE_Z);
            draw(TONGUE, pose, vc, light, overlay);
            pose.popPose();
        }

        pose.popPose();
    }

    private static void draw(ModelResourceLocation id, PoseStack pose, VertexConsumer vc, int light, int overlay) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getModelManager().getModel(id);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), vc, null, model, 1, 1, 1,
                light, overlay, ModelData.EMPTY, null);
    }
}
