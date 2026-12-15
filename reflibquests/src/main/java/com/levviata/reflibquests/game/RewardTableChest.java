/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nullable;

import net.minecraft.command.CommandException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.io.TableChestCodec;
import com.levviata.reflibquests.io.TableChestCodec.Role;
import com.levviata.reflibquests.io.TableChestCodec.Slot;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.WeightedReward;

/**
 * Puts a reward table into an inventory and reads one back. What goes where is {@link TableChestCodec}'s; this class gives each
 * slot an item and keeps the slot's data in the item's {@code reflibquests} tag.
 *
 * <p>An item reward is shown as its own item, so the inventory is readable as it stands. A reward that is not an item, one whose
 * item is not in this game, and the header slot are shown as paper with a name. Everything the table keeps is in the tag, and the
 * tag is what an import reads: change a stack's count or weight in the inventory and nothing changes. An inventory with no tagged
 * stacks is read the way FTB Quests reads one, one item reward of weight 1 for each stack.
 */
final class RewardTableChest {

    private static final String KEY = "reflibquests";
    private static final int VERSION = 1;
    private static final int NAME_LENGTH = 60;

    /**
     * What an import found. {@code plain} is an inventory that was not exported; otherwise {@code expected} is how many entries
     * the header said were written, {@code found} how many were there and {@code ignored} how many other stacks were skipped.
     */
    record Read(RewardTable table, boolean plain, int expected, int found, int ignored) {}

    /** The inventory of the block at {@code given}, or of the one the player is looking at. */
    static IItemHandler inventoryAt(EntityPlayerMP player, @Nullable BlockPos given) throws CommandException {
        BlockPos pos = given;
        if (pos == null) {
            RayTraceResult ray = player.rayTrace(10.0D, 1.0F);
            if (ray == null || ray.typeOfHit != RayTraceResult.Type.BLOCK) {
                throw new CommandException("Look at a chest or another inventory, or give its coordinates.");
            }
            pos = ray.getBlockPos();
        }
        TileEntity tile = player.world.getTileEntity(pos);
        IItemHandler inventory = tile == null ? null : tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.UP);
        if (inventory == null) {
            throw new CommandException("There is no inventory there.");
        }
        return inventory;
    }

    /**
     * Writes the table into the free slots of the inventory, all of it or nothing: when it doesn't fit, or the inventory refuses a
     * stack, whatever was put in is taken out again.
     *
     * @return the number of slots used, the header's included
     */
    static int export(QuestServer qs, RewardTable table, IItemHandler inventory) throws CommandException {
        List<Slot> slots;
        try {
            slots = TableChestCodec.encode(table);
        } catch (IllegalArgumentException ex) {
            throw new CommandException(escaped(ex.getMessage()));
        }
        int free = 0;
        for (int i = 0; i < inventory.getSlots(); i++) {
            if (inventory.getStackInSlot(i).isEmpty()) {
                free++;
            }
        }
        if (free < slots.size()) {
            throw new CommandException("That table needs " + slots.size() + " free slots and the inventory has " + free + ".");
        }
        long session = ThreadLocalRandom.current().nextLong();
        for (Slot slot : slots) {
            ItemStack stack = stackFor(qs, table, slot);
            NBTTagCompound tag = stack.getOrCreateSubCompound(KEY);
            tag.setInteger("v", VERSION);
            tag.setString("role", slot.role() == Role.HEADER ? "header" : "entry");
            tag.setString("table", slot.table());
            tag.setInteger("i", slot.index());
            tag.setString("data", slot.data());
            tag.setLong("s", session);
            if (!ItemHandlerHelper.insertItem(inventory, stack, false).isEmpty()) {
                withdraw(inventory, session);
                throw new CommandException("The inventory wouldn't take every stack, so nothing was exported.");
            }
        }
        return slots.size();
    }

    /** Takes out what one export put in; a stack is the export's own when it carries its session. */
    private static void withdraw(IItemHandler inventory, long session) {
        for (int i = 0; i < inventory.getSlots(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            NBTTagCompound tag = stack.isEmpty() ? null : stack.getSubCompound(KEY);
            if (tag != null && tag.hasKey("s") && tag.getLong("s") == session) {
                inventory.extractItem(i, stack.getCount(), false);
            }
        }
    }

    private static ItemStack stackFor(QuestServer qs, RewardTable table, Slot slot) {
        if (slot.role() == Role.HEADER) {
            return named("Reward table: " + table.title);
        }
        Reward reward = table.entries.get(slot.index()).reward();
        if (reward.type().equals("item")) {
            DataNode.Compound params = reward.params();
            ItemResolver.Resolved resolved = ItemResolver.resolve(params.get("item"), qs.idMap());
            if (resolved != null) {
                ItemStack stack = resolved.toStack(1);
                if (!stack.isEmpty()) {
                    // A reward may be for more than a stack holds; the real count is in the tag.
                    stack.setCount(Math.min(Math.max(1, params.getInt("count", 1)), stack.getMaxStackSize()));
                    return stack;
                }
            }
        }
        return named("Reward " + (slot.index() + 1) + ": " + reward.type());
    }

    private static ItemStack named(String text) {
        ItemStack paper = new ItemStack(Items.PAPER);
        paper.setStackDisplayName(text.length() > NAME_LENGTH ? text.substring(0, NAME_LENGTH) : text);
        return paper;
    }

    /** Reads the table in the inventory, whether it was exported or is a plain set of items. */
    static Read read(IItemHandler inventory) throws CommandException {
        List<ItemStack> all = new ArrayList<>();
        List<Slot> tagged = new ArrayList<>();
        for (int i = 0; i < inventory.getSlots(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            all.add(stack);
            NBTTagCompound tag = stack.getSubCompound(KEY);
            if (tag != null && tag.hasKey("role", 8) && tag.hasKey("data", 8)) {
                tagged.add(new Slot(tag.getString("role").equals("header") ? Role.HEADER : Role.ENTRY, tag.getString("table"), tag.getInteger("i"),
                        tag.getString("data")));
            }
        }
        TableChestCodec.Decoded decoded;
        try {
            decoded = TableChestCodec.decode(tagged);
        } catch (IllegalArgumentException ex) {
            throw new CommandException(escaped(ex.getMessage()));
        }
        if (decoded != null) {
            return new Read(decoded.table(), false, decoded.expected(), decoded.found(), all.size() - tagged.size());
        }
        RewardTable plain = new RewardTable("");
        int number = 0;
        for (ItemStack stack : all) {
            // A stack of an exported table that lost its header is read as the item it shows, without this class's tag.
            ItemStack bare = stack.copy();
            if (bare.hasTagCompound()) {
                bare.getTagCompound().removeTag(KEY);
                if (bare.getTagCompound().isEmpty()) {
                    bare.setTagCompound(null);
                }
            }
            DataNode.Compound params = QuestEdits.itemParams(bare);
            if (params != null) {
                number++;
                plain.entries.add(new WeightedReward(1f, new Reward("plain-" + number, "item", params)));
            }
        }
        return new Read(plain, true, number, number, 0);
    }

    /** Command errors are run through a text formatter, so a percent sign in one has to be doubled. */
    static String escaped(String text) {
        return text.replace("%", "%%");
    }

    private RewardTableChest() {}
}
