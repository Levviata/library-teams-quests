/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import javax.annotation.Nullable;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.capabilities.Capability;

/** Points at its core, and hands pipes the core's handlers. */
public class TileTaskScreenAux extends TileEntity {

    @Nullable
    private BlockPos core;

    void setCore(BlockPos pos) {
        core = pos.toImmutable();
        markDirty();
        net.minecraft.block.state.IBlockState state = world.getBlockState(this.pos);
        world.notifyBlockUpdate(this.pos, state, state, 3);
    }

    @Nullable
    BlockPos corePos() {
        return core;
    }

    @Nullable
    TileTaskScreen core() {
        return core != null && world.isBlockLoaded(core) && world.getTileEntity(core) instanceof TileTaskScreen t ? t : null;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        core = tag.hasKey("CorePos") ? BlockPos.fromLong(tag.getLong("CorePos")) : null;
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (core != null) {
            tag.setLong("CorePos", core.toLong());
        }
        return tag;
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        return writeToNBT(new NBTTagCompound());
    }

    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity packet) {
        readFromNBT(packet.getNbtCompound());
    }

    @Override
    public boolean hasCapability(Capability<?> capability, @Nullable EnumFacing side) {
        TileTaskScreen t = core();
        return t != null && t.hasCapability(capability, side) || super.hasCapability(capability, side);
    }

    @Override
    @Nullable
    public <T> T getCapability(Capability<T> capability, @Nullable EnumFacing side) {
        TileTaskScreen t = core();
        return t != null && t.hasCapability(capability, side) ? t.getCapability(capability, side) : super.getCapability(capability, side);
    }
}
