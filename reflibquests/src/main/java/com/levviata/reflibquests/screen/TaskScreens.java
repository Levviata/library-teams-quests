/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import net.minecraft.block.Block;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;

import com.levviata.reflibquests.ReflibQuestsMod;

/** The Task Screen blocks and items, as FTB Quests has them. */
@Mod.EventBusSubscriber(modid = ReflibQuestsMod.ID)
public final class TaskScreens {

    private static final int[] SIZES = {1, 3, 5, 7};

    public static final BlockTaskScreen[] SCREENS = new BlockTaskScreen[SIZES.length];
    public static final Block AUX = named(new BlockTaskScreenAux(), "aux_task_screen");
    public static final Item[] SCREEN_ITEMS = new Item[SIZES.length];
    public static final Item CONFIGURATOR = new ItemScreenConfigurator()
            .setRegistryName(ReflibQuestsMod.ID, "task_screen_configurator")
            .setTranslationKey(ReflibQuestsMod.ID + ".task_screen_configurator")
            .setCreativeTab(CreativeTabs.MISC).setMaxStackSize(1);

    static {
        for (int i = 0; i < SIZES.length; i++) {
            SCREENS[i] = (BlockTaskScreen) named(new BlockTaskScreen(SIZES[i]), "screen_" + SIZES[i]);
            SCREENS[i].setCreativeTab(CreativeTabs.MISC);
            SCREEN_ITEMS[i] = new ItemTaskScreen(SCREENS[i]).setRegistryName(SCREENS[i].getRegistryName());
        }
    }

    private TaskScreens() {}

    private static Block named(Block block, String name) {
        block.setRegistryName(ReflibQuestsMod.ID, name);
        block.setTranslationKey(ReflibQuestsMod.ID + "." + name);
        return block;
    }

    @SubscribeEvent
    public static void blocks(RegistryEvent.Register<Block> event) {
        event.getRegistry().registerAll(SCREENS);
        event.getRegistry().register(AUX);
        GameRegistry.registerTileEntity(TileTaskScreen.class, new ResourceLocation(ReflibQuestsMod.ID, "task_screen"));
        GameRegistry.registerTileEntity(TileTaskScreenAux.class, new ResourceLocation(ReflibQuestsMod.ID, "aux_task_screen"));
    }

    @SubscribeEvent
    public static void items(RegistryEvent.Register<Item> event) {
        event.getRegistry().registerAll(SCREEN_ITEMS);
        event.getRegistry().register(CONFIGURATOR);
    }
}
