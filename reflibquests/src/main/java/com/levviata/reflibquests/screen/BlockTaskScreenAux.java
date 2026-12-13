/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/**
 * Every block of a wall but the core. As in FTB Quests 26.1.2, breaking one removes the whole screen and drops nothing:
 * only the core block drops the screen item.
 */
public class BlockTaskScreenAux extends BlockTaskScreen {

    BlockTaskScreenAux() {
        super(1);
    }

    @Override
    public TileEntity createTileEntity(World world, IBlockState state) {
        return new TileTaskScreenAux();
    }

    @Override
    public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {}

    @Override
    public void getDrops(NonNullList<ItemStack> drops, IBlockAccess world, BlockPos pos, IBlockState state, int fortune) {}

    @Override
    public ItemStack getPickBlock(IBlockState state, RayTraceResult target, World world, BlockPos pos, EntityPlayer player) {
        TileTaskScreen core = coreAt(world, pos);
        return core == null ? ItemStack.EMPTY : new ItemStack(core.getBlockType());
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
        BlockPos core = world.getTileEntity(pos) instanceof TileTaskScreenAux aux ? aux.corePos() : null;
        world.removeTileEntity(pos);
        if (core != null && world.getBlockState(core).getBlock() instanceof BlockTaskScreen block && block != this) {
            world.setBlockToAir(core);
        }
    }
}
