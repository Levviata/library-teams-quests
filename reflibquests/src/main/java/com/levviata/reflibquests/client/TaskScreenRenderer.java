/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import org.lwjgl.opengl.GL11;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;

import com.levviata.reflibquests.game.TaskTracker;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.screen.BlockTaskScreen;
import com.levviata.reflibquests.screen.TileTaskScreen;

/**
 * Draws the face of a whole screen from its core. Drawing happens in a unit square over the wall, x to the viewer's right
 * and y downwards.
 */
final class TaskScreenRenderer extends TileEntitySpecialRenderer<TileTaskScreen> {

    @Override
    public boolean isGlobalRenderer(TileTaskScreen te) {
        return true;
    }

    @Override
    public void render(TileTaskScreen te, double x, double y, double z, float partialTicks, int destroyStage, float alpha) {
        IBlockState state = te.getWorld().getBlockState(te.getPos());
        if (!(state.getBlock() instanceof BlockTaskScreen block)) {
            return;
        }
        Task task = ClientQuests.book() == null ? null : ClientQuests.book().task(te.taskId);
        Quest quest = task == null ? null : ClientQuests.book().questOfTask(te.taskId);
        if (quest == null && te.skin.isEmpty()) {
            return;
        }
        EnumFacing facing = state.getValue(BlockTaskScreen.FACING);
        int size = block.size();
        float lightX = OpenGlHelper.lastBrightnessX;
        float lightY = OpenGlHelper.lastBrightnessY;

        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 0.5, y + 0.5, z + 0.5);
        GlStateManager.rotate(-facing.getHorizontalAngle(), 0, 1, 0);
        GlStateManager.translate(-size / 2.0, size - 0.5, 0.502);
        GlStateManager.scale(size, -size, 1);
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240f, 240f);

        drawSkin(te.skin, facing);
        if (quest != null) {
            if (te.inputOnly) {
                drawItem(te.inputModeIcon, 0.5, 0.5);
                texture(new ResourceLocation("ftbquests", "textures/tasks/input_only.png"), "textures/tasks/input_only.png");
            } else {
                text(QuestText.title(quest), 0.02, 0.15, te.textShadow);
                text(QuestText.task(task), 0.17, 0.07, te.textShadow);
                long max = task.maxProgress();
                String colour = te.progress >= max ? "§a" : te.progress > 0 ? "§e" : "§6";
                text(colour + te.progress + " / " + max, 0.83, 0.15, te.textShadow);
                drawTask(task, Math.max(0f, Math.min(1f, (float) te.progress / max)));
            }
        }

        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
        GlStateManager.enableCull();
        GlStateManager.enableLighting();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.popMatrix();
    }

    private static void drawSkin(ItemStack skin, EnumFacing facing) {
        if (!(skin.getItem() instanceof ItemBlock item)) {
            return;
        }
        Block block = item.getBlock();
        @SuppressWarnings("deprecation")
        IBlockState state = block.getStateFromMeta(item.getMetadata(skin.getMetadata()));
        IBakedModel model = Minecraft.getMinecraft().getBlockRendererDispatcher().getModelForState(state);
        java.util.List<BakedQuad> quads = model.getQuads(state, facing, 0L);
        TextureAtlasSprite s = quads.isEmpty() ? model.getParticleTexture() : quads.get(0).getSprite();
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        quad(0, 0, 1, 1, s.getMinU(), s.getMinV(), s.getMaxU(), s.getMaxV(), 0);
    }

    private void drawTask(Task task, float done) {
        double size = 0.45;
        double left = 0.5 - size / 2;
        double top = 0.54 - size / 2;
        if (task.type().equals("fluid")) {
            Fluid fluid = FluidRegistry.getFluid(TaskTracker.fluidNameOf(task.params()));
            if (fluid != null && done > 0) {
                TextureAtlasSprite s = Minecraft.getMinecraft().getTextureMapBlocks().getAtlasSprite(fluid.getStill().toString());
                Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
                int c = fluid.getColor();
                GlStateManager.color((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, 1f);
                quad(left, top + size * (1 - done), size, size * done, s.getMinU(), s.getInterpolatedV(16 * (1 - done)),
                        s.getMaxU(), s.getMaxV(), 0.001);
                GlStateManager.color(1f, 1f, 1f, 1f);
            }
            if (QuestArt.has("textures/tasks/tank.png")) {
                Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation("ftbquests", "textures/tasks/tank.png"));
                quad(left, top, size, size, 0, 0, 1, 1, 0.002);
            }
        } else if (task.type().equals("forge_energy") && QuestArt.has("textures/tasks/fe_empty.png")
                && QuestArt.has("textures/tasks/fe_full.png")) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation("ftbquests", "textures/tasks/fe_empty.png"));
            quad(left, top, size, size, 0, 0, 1, 1, 0.001);
            if (done > 0) {
                Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation("ftbquests", "textures/tasks/fe_full.png"));
                quad(left, top + size * (1 - done), size, size * done, 0, 1 - done, 1, 1, 0.002);
            }
        } else if (task.type().equals("item")) {
            com.levviata.reflibquests.game.ItemSet.slots(task.params(), ClientQuests.idMap()).stream()
                    .flatMap(slot -> slot.items().stream()).findFirst()
                    .ifPresent(r -> drawItem(r.toStack(1), 0.5, 0.54));
        }
    }

    private void drawItem(ItemStack stack, double cx, double cy) {
        if (stack.isEmpty()) {
            return;
        }
        GlStateManager.pushMatrix();
        GlStateManager.translate(cx, cy, 0.02);
        // Back to y-up for the item model, flattened against the screen.
        GlStateManager.scale(0.45, -0.45, 0.02);
        GlStateManager.enableRescaleNormal();
        RenderHelper.enableStandardItemLighting();
        Minecraft.getMinecraft().getRenderItem().renderItem(stack, ItemCameraTransforms.TransformType.GUI);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableRescaleNormal();
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.popMatrix();
    }

    private void text(String s, double top, double height, boolean shadow) {
        int len = getFontRenderer().getStringWidth(s);
        if (len == 0) {
            return;
        }
        double scale = Math.min(height / 9, 0.9 / len);
        GlStateManager.pushMatrix();
        GlStateManager.translate(0.5, top, 0.01);
        GlStateManager.scale(scale, scale, 1);
        getFontRenderer().drawString(s, -len / 2f, 0, 0xFFD8D8D8, shadow);
        GlStateManager.popMatrix();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private static void texture(ResourceLocation location, String path) {
        if (QuestArt.has(path)) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(location);
            GlStateManager.enableBlend();
            quad(0, 0, 1, 1, 0, 0, 1, 1, 0.03);
        }
    }

    private static void quad(double x, double y, double w, double h, double u0, double v0, double u1, double v1, double z) {
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder bb = tess.getBuffer();
        bb.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        bb.pos(x, y + h, z).tex(u0, v1).endVertex();
        bb.pos(x + w, y + h, z).tex(u1, v1).endVertex();
        bb.pos(x + w, y, z).tex(u1, v0).endVertex();
        bb.pos(x, y, z).tex(u0, v0).endVertex();
        tess.draw();
    }
}
