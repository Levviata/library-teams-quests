/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.screen;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.FluidTankProperties;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.oredict.OreDictionary;

import com.levviata.reflibquests.game.ItemResolver;
import com.levviata.reflibquests.game.ItemSet;
import com.levviata.reflibquests.game.MatchRules;
import com.levviata.reflibquests.game.NbtMode;
import com.levviata.reflibquests.game.QuestServer;
import com.levviata.reflibquests.game.TaskTracker;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.ItemEntries;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.model.TeamProgress;

/** What pipes see of one screen. */
final class ScreenHandlers {

    private final TileTaskScreen tile;

    ScreenHandlers(TileTaskScreen tile) {
        this.tile = tile;
    }

    static boolean consumes(QuestServer qs, Task t) {
        return switch (t.type()) {
            case "fluid", "forge_energy", "xp" -> true;
            case "item" -> qs.tracker().consumes(t);
            default -> false;
        };
    }

    static boolean startable(QuestServer qs, UUID teamId, Task t) {
        TeamProgress team = qs.progressOf(teamId);
        Quest q = qs.book().questOfTask(t.id());
        return q != null && QuestRules.canProgress(qs.book(), team, q) && QuestRules.dependenciesMet(qs.book(), team, q);
    }

    /** The task, when it has this type and the team can put something into it or take it out now. */
    @Nullable
    private Task open(String type) {
        QuestServer qs = QuestServer.get();
        if (qs == null || tile.getWorld().isRemote || tile.taskId.isEmpty()) {
            return null;
        }
        Task t = qs.book().task(tile.taskId);
        if (t == null || !t.type().equals(type) || !consumes(qs, t) || !startable(qs, tile.team, t)) {
            return null;
        }
        TeamProgress team = qs.progressOf(tile.team);
        Quest q = qs.book().questOfTask(t.id());
        Task next = QuestRules.requiredNextTask(qs.book(), team, q);
        if (team.isCompleted(q.id) || QuestRules.taskDone(team, t) || next != null && !next.id().equals(t.id())) {
            return null;
        }
        return t;
    }

    long currentProgress() {
        QuestServer qs = QuestServer.get();
        Task t = qs == null ? null : qs.book().task(tile.taskId);
        if (t == null) {
            return 0;
        }
        TeamProgress team = qs.progressOf(tile.team);
        Quest q = qs.book().questOfTask(t.id());
        long now = team.isCompleted(q.id) ? t.maxProgress() : team.taskProgress(t.id());
        // Nothing can be taken back once the task is done or has been reset. An Item List counts full entries, so its
        // reset shows in the entry an item went into, not in the task's progress.
        if (now >= t.maxProgress()) {
            tile.held.clear();
        } else if (!ItemEntries.multi(t.params())) {
            if (now == 0) {
                tile.held.clear();
            }
        } else {
            long sig = ItemEntries.signature(t.params());
            tile.held.removeIf(h -> team.entryProgress(t.id(), h.entry, sig) == 0);
        }
        return now;
    }

    private void add(Task t, long amount) {
        QuestServer qs = QuestServer.get();
        TeamProgress team = qs.progressOf(tile.team);
        qs.apply(team, qs.engine().addTaskProgress(team, t.id(), amount, System.currentTimeMillis()));
    }

    private void take(Task t, long amount) {
        QuestServer qs = QuestServer.get();
        TeamProgress team = qs.progressOf(tile.team);
        qs.apply(team, qs.engine().withdrawTaskProgress(team, t.id(), amount));
    }

    private static List<ItemSet.Slot> slots(Task t) {
        return ItemSet.slots(t.params(), QuestServer.get().idMap());
    }

    private static int fullEntries(List<ItemSet.Slot> slots, TeamProgress team, Task t, long sig) {
        int full = 0;
        for (int i = 0; i < slots.size(); i++) {
            if (team.entryProgress(t.id(), i, sig) >= slots.get(i).required()) {
                full++;
            }
        }
        return full;
    }

    /** Takes what one entry, or the single item task, still needs of the stack; returns how much was taken. */
    private int insertItem(ItemStack stack, boolean simulate) {
        Task t = open("item");
        if (t == null || stack.isEmpty()) {
            return 0;
        }
        List<ItemSet.Slot> slots = slots(t);
        MatchRules rules = MatchRules.of(t.params());
        TeamProgress team = QuestServer.get().progressOf(tile.team);
        boolean multi = ItemEntries.multi(t.params());
        long sig = multi ? ItemEntries.signature(t.params()) : 0;
        for (int i = 0; i < slots.size(); i++) {
            ItemSet.Slot slot = slots.get(i);
            long have = multi ? team.entryProgress(t.id(), i, sig) : team.taskProgress(t.id());
            long need = multi ? slot.required() - have : t.maxProgress() - have;
            if (need <= 0 || !ItemSet.matches(slot.items(), stack, rules)) {
                continue;
            }
            int taken = (int) Math.min(need, stack.getCount());
            if (!simulate) {
                remember(ItemHandlerHelper.copyStackWithSize(stack, taken), i);
                if (multi) {
                    team.setEntryProgress(t.id(), i, have + taken, sig);
                    QuestServer.get().markDirty(team.teamId());
                    add(t, Math.max(0, fullEntries(slots, team, t, sig) - team.taskProgress(t.id())));
                } else {
                    add(t, taken);
                }
                tile.markDirty();
            }
            return taken;
        }
        return 0;
    }

    private void remember(ItemStack stack, int entry) {
        for (TileTaskScreen.Held h : tile.held) {
            if (h.entry == entry && ItemHandlerHelper.canItemStacksStack(h.stack, stack)
                    && h.stack.getCount() + stack.getCount() <= h.stack.getMaxStackSize()) {
                h.stack.grow(stack.getCount());
                return;
            }
        }
        tile.held.add(new TileTaskScreen.Held(stack, entry));
    }

    /**
     * The task's own item, for the one case where handing it back cannot differ from what went in: a single item with no
     * variants. FTB Quests gives this back whatever way it was handed in.
     */
    private static ItemStack plainItem(Task t) {
        if (ItemEntries.multi(t.params())) {
            return ItemStack.EMPTY;
        }
        List<ItemSet.Slot> slots = slots(t);
        if (slots.size() != 1 || slots.get(0).items().size() != 1) {
            return ItemStack.EMPTY;
        }
        ItemResolver.Resolved r = slots.get(0).items().get(0);
        if (r.meta() == OreDictionary.WILDCARD_VALUE || r.item().isDamageable() || r.nbt() != null || r.caps() != null) {
            return ItemStack.EMPTY;
        }
        return r.toStack(1);
    }

    private ItemStack extractItem(int amount, boolean simulate) {
        Task t = tile.inputOnly || amount <= 0 ? null : open("item");
        if (t == null) {
            return ItemStack.EMPTY;
        }
        TeamProgress team = QuestServer.get().progressOf(tile.team);
        boolean multi = ItemEntries.multi(t.params());
        long sig = multi ? ItemEntries.signature(t.params()) : 0;
        for (int i = tile.held.size() - 1; i >= 0; i--) {
            TileTaskScreen.Held h = tile.held.get(i);
            long have = multi ? team.entryProgress(t.id(), h.entry, sig) : team.taskProgress(t.id());
            int n = (int) Math.min(Math.min(amount, h.stack.getCount()), have);
            if (n <= 0) {
                continue;
            }
            ItemStack out = ItemHandlerHelper.copyStackWithSize(h.stack, n);
            if (!simulate) {
                h.stack.shrink(n);
                if (h.stack.isEmpty()) {
                    tile.held.remove(i);
                }
                if (multi) {
                    List<ItemSet.Slot> slots = slots(t);
                    team.setEntryProgress(t.id(), h.entry, have - n, sig);
                    QuestServer.get().markDirty(team.teamId());
                    take(t, Math.max(0, team.taskProgress(t.id()) - fullEntries(slots, team, t, sig)));
                } else {
                    take(t, n);
                }
                tile.markDirty();
            }
            return out;
        }
        ItemStack plain = plainItem(t);
        int n = (int) Math.min(Math.min(amount, plain.getMaxStackSize()), team.taskProgress(t.id()));
        if (plain.isEmpty() || n <= 0) {
            return ItemStack.EMPTY;
        }
        if (!simulate) {
            take(t, n);
        }
        plain.setCount(n);
        return plain;
    }

    /** Slot 0 shows what can be pulled out, slot 1 takes what is pushed in. */
    final IItemHandler items = new IItemHandler() {
        @Override
        public int getSlots() {
            return 2;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot == 0 ? ScreenHandlers.this.extractItem(64, true) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot != 1) {
                return stack;
            }
            int taken = ScreenHandlers.this.insertItem(stack, simulate);
            return taken == 0 ? stack : ItemHandlerHelper.copyStackWithSize(stack, stack.getCount() - taken);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot == 0 ? ScreenHandlers.this.extractItem(amount, simulate) : ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }
    };

    @Nullable
    private static FluidStack wanted(Task t, int amount) {
        Fluid fluid = FluidRegistry.getFluid(TaskTracker.fluidNameOf(t.params()));
        if (fluid == null) {
            return null;
        }
        NBTTagCompound nbt = TaskTracker.fluidNbt(t.params());
        return new FluidStack(fluid, amount, nbt == null ? null : nbt.copy());
    }

    /** Input only does not stop draining: FTB Quests 26.1.2 behaves so, and it is copied on purpose. */
    final IFluidHandler fluids = new IFluidHandler() {
        @Override
        public IFluidTankProperties[] getTankProperties() {
            Task t = open("fluid");
            if (t == null) {
                return new IFluidTankProperties[0];
            }
            long have = currentProgress();
            FluidStack stored = have > 0 ? wanted(t, (int) Math.min(Integer.MAX_VALUE, have)) : null;
            return new IFluidTankProperties[] {new FluidTankProperties(stored, (int) Math.min(Integer.MAX_VALUE, t.maxProgress()))};
        }

        @Override
        public int fill(FluidStack resource, boolean doFill) {
            Task t = open("fluid");
            if (t == null || resource == null || resource.getFluid() == null
                    || !resource.getFluid().getName().equals(TaskTracker.fluidNameOf(t.params()))
                    || !NbtMode.of(t.params()).test(TaskTracker.fluidNbt(t.params()), resource.tag)) {
                return 0;
            }
            long space = t.maxProgress() - currentProgress();
            int n = (int) Math.max(0, Math.min(resource.amount, space));
            if (n > 0 && doFill) {
                add(t, n);
            }
            return n;
        }

        @Override
        @Nullable
        public FluidStack drain(FluidStack resource, boolean doDrain) {
            Task t = open("fluid");
            FluidStack mine = t == null || resource == null ? null : wanted(t, resource.amount);
            return mine != null && mine.isFluidEqual(resource) ? drain(resource.amount, doDrain) : null;
        }

        @Override
        @Nullable
        public FluidStack drain(int maxDrain, boolean doDrain) {
            Task t = open("fluid");
            if (t == null) {
                return null;
            }
            int n = (int) Math.min(maxDrain, currentProgress());
            FluidStack out = n > 0 ? wanted(t, n) : null;
            if (out != null && doDrain) {
                take(t, n);
            }
            return out;
        }
    };

    final IEnergyStorage energy = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            Task t = open("forge_energy");
            if (t == null) {
                return 0;
            }
            long space = t.maxProgress() - currentProgress();
            int n = (int) Math.max(0, Math.min(t.maxInput(), Math.min(maxReceive, space)));
            if (n > 0 && !simulate) {
                add(t, n);
            }
            return n;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return 0;
        }

        @Override
        public int getEnergyStored() {
            return open("forge_energy") == null ? 0 : (int) Math.min(Integer.MAX_VALUE, currentProgress());
        }

        @Override
        public int getMaxEnergyStored() {
            Task t = open("forge_energy");
            return t == null ? 0 : (int) Math.min(Integer.MAX_VALUE, t.maxProgress());
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return true;
        }
    };
}
