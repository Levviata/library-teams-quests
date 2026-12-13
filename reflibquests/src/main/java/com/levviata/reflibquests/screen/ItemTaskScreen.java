/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public class ItemTaskScreen extends ItemBlock {

    static final String SETTINGS = "screen";

    ItemTaskScreen(BlockTaskScreen block) {
        super(block);
    }

    @Override
    public boolean placeBlockAt(ItemStack stack, EntityPlayer player, World world, BlockPos pos, EnumFacing side,
                                float hitX, float hitY, float hitZ, IBlockState newState) {
        int size = ((BlockTaskScreen) block).size();
        for (BlockPos p : BlockTaskScreen.wall(pos, size, newState.getValue(BlockTaskScreen.FACING))) {
            if (world.isOutsideBuildHeight(p) || !world.getBlockState(p).getBlock().isReplaceable(world, p)
                    || !player.canPlayerEdit(p, side, stack)) {
                return false;
            }
        }
        return super.placeBlockAt(stack, player, world, pos, side, hitX, hitY, hitZ, newState);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, net.minecraft.client.util.ITooltipFlag flag) {
        NBTTagCompound tag = stack.getSubCompound(SETTINGS);
        if (tag != null) {
            com.levviata.reflibquests.client.TaskScreenClient.tooltip(tag.getString("Task"), tooltip);
        }
    }
}
