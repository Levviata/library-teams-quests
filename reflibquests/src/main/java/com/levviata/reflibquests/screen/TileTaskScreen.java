/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.items.CapabilityItemHandler;

import com.levviata.reflibquests.game.QuestServer;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.net.QuestNet;

public class TileTaskScreen extends TileEntity implements ITickable {

    public String taskId = "";
    public ItemStack skin = ItemStack.EMPTY;
    public ItemStack inputModeIcon = ItemStack.EMPTY;
    public boolean indestructible;
    public boolean inputOnly;
    /** Off on a newly placed screen, as in FTB Quests 26.1.2. */
    public boolean textShadow;
    public UUID team = new UUID(0L, 0L);
    /** Synced to clients, which only hold their own team's progress. */
    public long progress;

    /** An item this screen took in, so that a pipe gets exactly it back. {@code entry} is the Item List entry. */
    static final class Held {
        final ItemStack stack;
        final int entry;

        Held(ItemStack stack, int entry) {
            this.stack = stack;
            this.entry = entry;
        }
    }

    final List<Held> held = new ArrayList<>();

    private final ScreenHandlers handlers = new ScreenHandlers(this);

    void placedBy(EntityLivingBase placer, ItemStack stack) {
        QuestServer qs = QuestServer.get();
        if (qs != null && placer instanceof EntityPlayerMP) {
            team = qs.teamIdOf(placer.getUniqueID());
        }
        NBTTagCompound tag = stack.getSubCompound(ItemTaskScreen.SETTINGS);
        if (tag != null) {
            readSettings(tag);
        }
        changed();
    }

    public boolean mayConfigure(EntityPlayerMP player) {
        QuestServer qs = QuestServer.get();
        return qs != null && qs.teamIdOf(player.getUniqueID()).equals(team);
    }

    void openConfig(EntityPlayerMP player) {
        if (mayConfigure(player)) {
            QuestNet.openScreenConfig(player, pos);
        } else {
            player.sendStatusMessage(new TextComponentTranslation("message.reflibquests.screen.no_permission"), true);
        }
    }

    /** Applies what the configuration screen sent, after the permission checks of the caller. */
    public void configure(EntityPlayerMP player, NBTTagCompound tag) {
        QuestServer qs = QuestServer.get();
        if (qs == null || !mayConfigure(player)) {
            return;
        }
        String wanted = tag.getString("Task");
        if (!wanted.equals(taskId) && !wanted.isEmpty()) {
            Task t = qs.book().task(wanted);
            if (t == null || !ScreenHandlers.consumes(qs, t) || !qs.canEdit(player) && !ScreenHandlers.startable(qs, team, t)) {
                tag.setString("Task", taskId);
            }
        }
        String before = taskId;
        readSettings(tag);
        if (!before.equals(taskId)) {
            held.clear();
            progress = 0;
        }
        changed();
    }

    public NBTTagCompound writeSettings(NBTTagCompound tag) {
        tag.setString("Task", taskId);
        tag.setTag("Skin", skin.writeToNBT(new NBTTagCompound()));
        tag.setTag("InputIcon", inputModeIcon.writeToNBT(new NBTTagCompound()));
        tag.setBoolean("Indestructible", indestructible);
        tag.setBoolean("InputOnly", inputOnly);
        tag.setBoolean("TextShadow", textShadow);
        return tag;
    }

    private void readSettings(NBTTagCompound tag) {
        taskId = tag.getString("Task");
        skin = new ItemStack(tag.getCompoundTag("Skin"));
        inputModeIcon = new ItemStack(tag.getCompoundTag("InputIcon"));
        indestructible = tag.getBoolean("Indestructible");
        inputOnly = tag.getBoolean("InputOnly");
        textShadow = tag.getBoolean("TextShadow");
    }

    void changed() {
        markDirty();
        if (world != null && !world.isRemote) {
            net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 3);
        }
    }

    @Override
    public void update() {
        if (world.isRemote || world.getTotalWorldTime() % 10 != 0) {
            return;
        }
        long now = handlers.currentProgress();
        if (now != progress) {
            progress = now;
            changed();
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        readSettings(tag);
        if (tag.hasUniqueId("Team")) {
            team = tag.getUniqueId("Team");
        }
        progress = tag.getLong("Progress");
        held.clear();
        NBTTagList list = tag.getTagList("Held", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound c = list.getCompoundTagAt(i);
            ItemStack stack = new ItemStack(c);
            if (!stack.isEmpty()) {
                held.add(new Held(stack, c.getInteger("Entry")));
            }
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        writeSettings(tag);
        tag.setUniqueId("Team", team);
        tag.setLong("Progress", progress);
        NBTTagList list = new NBTTagList();
        for (Held h : held) {
            NBTTagCompound c = h.stack.writeToNBT(new NBTTagCompound());
            c.setInteger("Entry", h.entry);
            list.appendTag(c);
        }
        tag.setTag("Held", list);
        return tag;
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        NBTTagCompound tag = writeToNBT(new NBTTagCompound());
        tag.removeTag("Held");
        return tag;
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
        return capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY
                || capability == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY
                || capability == CapabilityEnergy.ENERGY || super.hasCapability(capability, side);
    }

    @Override
    @Nullable
    public <T> T getCapability(Capability<T> capability, @Nullable EnumFacing side) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(handlers.items);
        }
        if (capability == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY) {
            return CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY.cast(handlers.fluids);
        }
        if (capability == CapabilityEnergy.ENERGY) {
            return CapabilityEnergy.ENERGY.cast(handlers.energy);
        }
        return super.getCapability(capability, side);
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return new AxisAlignedBB(pos).grow(7);
    }
}
