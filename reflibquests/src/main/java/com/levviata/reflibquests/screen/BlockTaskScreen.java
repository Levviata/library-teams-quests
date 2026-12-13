/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.material.EnumPushReaction;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/** The core of a screen: the bottom middle block of an upright wall {@code size} wide and high. */
public class BlockTaskScreen extends Block {

    public static final PropertyDirection FACING = BlockHorizontal.FACING;

    private final int size;

    BlockTaskScreen(int size) {
        super(Material.IRON);
        this.size = size;
        setHardness(0.3f);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH));
    }

    public int size() {
        return size;
    }

    /** Every position of the wall, the core included. */
    static Iterable<BlockPos> wall(BlockPos core, int size, EnumFacing facing) {
        EnumFacing side = facing.rotateYCCW();
        int half = size / 2;
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        for (int y = 0; y < size; y++) {
            for (int x = -half; x <= half; x++) {
                out.add(core.offset(side, x).up(y));
            }
        }
        return out;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, FACING);
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta));
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex();
    }

    @Override
    public IBlockState getStateForPlacement(World world, BlockPos pos, EnumFacing side, float hitX, float hitY, float hitZ,
                                            int meta, EntityLivingBase placer, EnumHand hand) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Override
    public TileEntity createTileEntity(World world, IBlockState state) {
        return new TileTaskScreen();
    }

    @Override
    public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        if (world.isRemote || !(world.getTileEntity(pos) instanceof TileTaskScreen core)) {
            return;
        }
        core.placedBy(placer, stack);
        EnumFacing facing = state.getValue(FACING);
        for (BlockPos p : wall(pos, size, facing)) {
            if (!p.equals(pos)) {
                world.setBlockState(p, TaskScreens.AUX.getDefaultState().withProperty(FACING, facing), 3);
                if (world.getTileEntity(p) instanceof TileTaskScreenAux aux) {
                    aux.setCore(pos);
                }
            }
        }
    }

    /** The core tile behind any block of a wall, or null. */
    @Nullable
    static TileTaskScreen coreAt(IBlockAccess world, BlockPos pos) {
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileTaskScreenAux aux) {
            return aux.core();
        }
        return tile instanceof TileTaskScreen core ? core : null;
    }

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player, EnumHand hand,
                                    EnumFacing side, float hitX, float hitY, float hitZ) {
        TileTaskScreen core = coreAt(world, pos);
        if (player instanceof EntityPlayerMP mp && core != null) {
            core.openConfig(mp);
        }
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getPlayerRelativeBlockHardness(IBlockState state, EntityPlayer player, World world, BlockPos pos) {
        TileTaskScreen core = coreAt(world, pos);
        return core != null && core.indestructible ? 0f : super.getPlayerRelativeBlockHardness(state, player, world, pos);
    }

    @Override
    public boolean removedByPlayer(IBlockState state, World world, BlockPos pos, EntityPlayer player, boolean willHarvest) {
        // Keep the tile until harvestBlock has copied its settings onto the dropped item.
        return willHarvest || super.removedByPlayer(state, world, pos, player, willHarvest);
    }

    @Override
    public void harvestBlock(World world, EntityPlayer player, BlockPos pos, IBlockState state, @Nullable TileEntity te, ItemStack tool) {
        super.harvestBlock(world, player, pos, state, te, tool);
        world.setBlockToAir(pos);
    }

    @Override
    public void getDrops(net.minecraft.util.NonNullList<ItemStack> drops, IBlockAccess world, BlockPos pos, IBlockState state, int fortune) {
        drops.add(stackWithSettings(world, pos));
    }

    private ItemStack stackWithSettings(IBlockAccess world, BlockPos pos) {
        ItemStack stack = new ItemStack(Item.getItemFromBlock(this));
        if (world.getTileEntity(pos) instanceof TileTaskScreen core) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setTag(ItemTaskScreen.SETTINGS, core.writeSettings(new NBTTagCompound()));
            stack.setTagCompound(tag);
        }
        return stack;
    }

    @Override
    public ItemStack getPickBlock(IBlockState state, RayTraceResult target, World world, BlockPos pos, EntityPlayer player) {
        return new ItemStack(this);
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
        for (BlockPos p : wall(pos, size, state.getValue(FACING))) {
            if (world.getBlockState(p).getBlock() == TaskScreens.AUX
                    && world.getTileEntity(p) instanceof TileTaskScreenAux aux && pos.equals(aux.corePos())) {
                world.setBlockToAir(p);
            }
        }
        super.breakBlock(world, pos, state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public EnumPushReaction getPushReaction(IBlockState state) {
        return EnumPushReaction.BLOCK;
    }
}
