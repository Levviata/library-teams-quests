/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;

/** Binds to a screen and configures it from afar, in the same dimension and while the screen is loaded. */
public class ItemScreenConfigurator extends Item {

    @Override
    public EnumActionResult onItemUseFirst(EntityPlayer player, World world, BlockPos pos, EnumFacing side,
                                           float hitX, float hitY, float hitZ, EnumHand hand) {
        if (!(world.getBlockState(pos).getBlock() instanceof BlockTaskScreen)) {
            return EnumActionResult.PASS;
        }
        if (!world.isRemote) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("Pos", pos.toLong());
            tag.setInteger("Dim", world.provider.getDimension());
            player.getHeldItem(hand).setTagCompound(tag);
            world.playSound(null, pos, SoundEvents.BLOCK_NOTE_CHIME, SoundCategory.BLOCKS, 1f, 1f);
            player.sendStatusMessage(new TextComponentTranslation("message.reflibquests.configurator.bound",
                    pos.getX(), pos.getY(), pos.getZ()), true);
        }
        return EnumActionResult.SUCCESS;
    }

    @Override
    public ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player, EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey("Pos")) {
            return new ActionResult<>(EnumActionResult.FAIL, stack);
        }
        if (player instanceof EntityPlayerMP mp) {
            BlockPos pos = BlockPos.fromLong(tag.getLong("Pos"));
            if (tag.getInteger("Dim") != world.provider.getDimension() || !world.isBlockLoaded(pos)) {
                player.sendStatusMessage(new TextComponentTranslation("message.reflibquests.configurator.inaccessible"), true);
            } else {
                TileTaskScreen core = BlockTaskScreen.coreAt(world, pos);
                if (core == null) {
                    player.sendStatusMessage(new TextComponentTranslation("message.reflibquests.configurator.missing"), true);
                } else {
                    core.openConfig(mp);
                }
            }
        }
        return new ActionResult<>(EnumActionResult.SUCCESS, stack);
    }

    @Override
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, net.minecraft.client.util.ITooltipFlag flag) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null && tag.hasKey("Pos")) {
            BlockPos pos = BlockPos.fromLong(tag.getLong("Pos"));
            tooltip.add("§3Bound: " + tag.getInteger("Dim") + " / " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
        }
    }
}
