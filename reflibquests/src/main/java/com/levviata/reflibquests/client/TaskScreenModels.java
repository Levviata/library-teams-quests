/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.block.statemap.StateMapperBase;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.item.Item;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.ModelBakeEvent;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.client.model.IModel;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.client.model.ModelLoaderRegistry;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;

import com.levviata.reflibquests.ReflibQuestsMod;
import com.levviata.reflibquests.screen.TaskScreens;
import com.levviata.reflibquests.screen.TileTaskScreen;

/** Item and block models. They ship with vanilla textures and are retextured when the FTB Quests art is supplied. */
@Mod.EventBusSubscriber(modid = ReflibQuestsMod.ID, value = Side.CLIENT)
public final class TaskScreenModels {

    private static final String FRONT = "ftbquests:block/screen_front";
    private static final String SIDE = "ftbquests:block/screen_side";
    private static final String CONFIGURATOR = "ftbquests:item/task_screen_configurator";

    private TaskScreenModels() {}

    @SubscribeEvent
    public static void models(ModelRegistryEvent event) {
        ClientRegistry.bindTileEntitySpecialRenderer(TileTaskScreen.class, new TaskScreenRenderer());
        for (Item item : TaskScreens.SCREEN_ITEMS) {
            ModelLoader.setCustomModelResourceLocation(item, 0, new ModelResourceLocation(item.getRegistryName(), "inventory"));
        }
        ModelLoader.setCustomModelResourceLocation(TaskScreens.CONFIGURATOR, 0,
                new ModelResourceLocation(TaskScreens.CONFIGURATOR.getRegistryName(), "inventory"));
        // The aux block looks like the others.
        ModelLoader.setCustomStateMapper(TaskScreens.AUX, new StateMapperBase() {
            @Override
            protected ModelResourceLocation getModelResourceLocation(net.minecraft.block.state.IBlockState state) {
                return new ModelResourceLocation(new ResourceLocation(ReflibQuestsMod.ID, "screen_1"), getPropertyString(state.getProperties()));
            }
        });
    }

    private static boolean supplied(String sprite) {
        String path = "textures/" + sprite.substring(sprite.indexOf(':') + 1) + ".png";
        return QuestArt.available() && QuestArt.has(path);
    }

    @SubscribeEvent
    public static void stitch(TextureStitchEvent.Pre event) {
        for (String sprite : new String[] {FRONT, SIDE, CONFIGURATOR}) {
            if (supplied(sprite)) {
                event.getMap().registerSprite(new ResourceLocation(sprite));
            }
        }
    }

    @SubscribeEvent
    public static void bake(ModelBakeEvent event) throws Exception {
        Map<String, String> screen = new HashMap<>();
        if (supplied(FRONT) && supplied(SIDE)) {
            screen.put("front", FRONT);
            screen.put("side", SIDE);
            screen.put("particle", FRONT);
            for (Item item : TaskScreens.SCREEN_ITEMS) {
                for (EnumFacing facing : EnumFacing.HORIZONTALS) {
                    int yaw = (facing.getHorizontalIndex() + 2) % 4 * 90;
                    replace(event, new ModelResourceLocation(item.getRegistryName(), "facing=" + facing.getName()), "block/task_screen",
                            screen, net.minecraft.client.renderer.block.model.ModelRotation.getModelRotation(0, yaw));
                }
                replace(event, new ModelResourceLocation(item.getRegistryName(), "inventory"), "item/" + item.getRegistryName().getPath(),
                        screen, null);
            }
        }
        if (supplied(CONFIGURATOR)) {
            replace(event, new ModelResourceLocation(TaskScreens.CONFIGURATOR.getRegistryName(), "inventory"),
                    "item/task_screen_configurator", Map.of("layer0", CONFIGURATOR), null);
        }
    }

    private static void replace(ModelBakeEvent event, ModelResourceLocation key, String model, Map<String, String> textures,
                                net.minecraftforge.common.model.IModelState rotation) throws Exception {
        IModel m = ModelLoaderRegistry.getModel(new ResourceLocation(ReflibQuestsMod.ID, model))
                .retexture(com.google.common.collect.ImmutableMap.copyOf(textures));
        event.getModelRegistry().putObject(key, m.bake(rotation == null ? m.getDefaultState() : rotation,
                rotation == null ? DefaultVertexFormats.ITEM : DefaultVertexFormats.BLOCK, ModelLoader.defaultTextureGetter()));
    }
}
