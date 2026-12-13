/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.NonNullList;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.net.QuestNet;
import com.levviata.reflibquests.screen.TileTaskScreen;

/** The six settings of a Task Screen, as FTB Quests 26.1.2 lists them. */
final class TaskScreenConfigScreen extends GuiScreen {

    private final TileTaskScreen tile;
    private String task;
    private ItemStack skin;
    private ItemStack icon;
    private boolean shadow;
    private boolean indestructible;
    private boolean inputOnly;

    TaskScreenConfigScreen(TileTaskScreen tile) {
        this.tile = tile;
        task = tile.taskId;
        skin = tile.skin.copy();
        icon = tile.inputModeIcon.copy();
        shadow = tile.textShadow;
        indestructible = tile.indestructible;
        inputOnly = tile.inputOnly;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int x = width / 2 - 150;
        int y = height / 2 - 90;
        Task t = ClientQuests.book() == null ? null : ClientQuests.book().task(task);
        buttonList.add(new GuiButton(0, x, y, 300, 20, "Task: " + (t == null ? "-" : QuestText.task(t))));
        buttonList.add(new GuiButton(1, x, y + 22, 300, 20, "Skin: " + name(skin)));
        buttonList.add(new GuiButton(2, x, y + 44, 300, 20, "Text Shadow: " + yes(shadow)));
        buttonList.add(new GuiButton(3, x, y + 66, 300, 20, "Indestructible: " + yes(indestructible)));
        buttonList.add(new GuiButton(4, x, y + 88, 300, 20, "Input Only: " + yes(inputOnly)));
        buttonList.add(new GuiButton(5, x, y + 110, 300, 20, "Input Mode Icon: " + name(icon)));
        buttonList.add(new GuiButton(6, x, y + 140, 148, 20, I18n.format("gui.done")));
        buttonList.add(new GuiButton(7, x + 152, y + 140, 148, 20, I18n.format("gui.cancel")));
    }

    private static String yes(boolean b) {
        return I18n.format(b ? "gui.yes" : "gui.no");
    }

    private static String name(ItemStack stack) {
        return stack.isEmpty() ? "-" : stack.getDisplayName();
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        switch (button.id) {
            case 0 -> pickTask();
            case 1 -> pickItem("Skin", true, s -> skin = s);
            case 2 -> shadow = !shadow;
            case 3 -> indestructible = !indestructible;
            case 4 -> inputOnly = !inputOnly;
            case 5 -> pickItem("Input Mode Icon", false, s -> icon = s);
            case 6 -> save();
            default -> mc.displayGuiScreen(null);
        }
        if (button.id >= 2 && button.id <= 4) {
            initGui();
        }
    }

    /** Only tasks that consume something, and outside edit mode only those the team can start. */
    private void pickTask() {
        if (!ClientQuests.ready()) {
            return;
        }
        List<ListPickerScreen.Option> options = new ArrayList<>();
        options.add(new ListPickerScreen.Option("-", "", ""));
        for (Quest q : ClientQuests.book().allQuests()) {
            boolean startable = QuestRules.canProgress(ClientQuests.book(), ClientQuests.progress(), q)
                    && QuestRules.dependenciesMet(ClientQuests.book(), ClientQuests.progress(), q);
            if (!ClientQuests.canEdit() && !startable) {
                continue;
            }
            for (Task t : q.tasks) {
                if (consumes(q, t)) {
                    options.add(new ListPickerScreen.Option(QuestText.task(t) + " §a[" + QuestText.title(q) + "]", t.id(), t.id()));
                }
            }
        }
        mc.displayGuiScreen(new ListPickerScreen(this, "Task", options, v -> task = v));
    }

    private static boolean consumes(Quest q, Task t) {
        if (t.type().equals("fluid") || t.type().equals("forge_energy") || t.type().equals("xp")) {
            return true;
        }
        if (!t.type().equals("item")) {
            return false;
        }
        if (t.params().has("consume_items")) {
            return t.params().getBool("consume_items", false);
        }
        boolean fallback = ClientQuests.book().settings.getBool("default_consume_items", false);
        var chapter = ClientQuests.book().chapterOf(q.id);
        return chapter == null ? fallback : chapter.defaultConsumeItems.resolve(fallback);
    }

    private void pickItem(String title, boolean blocksOnly, java.util.function.Consumer<ItemStack> done) {
        List<ListPickerScreen.Option> options = new ArrayList<>();
        List<ItemStack> stacks = new ArrayList<>();
        options.add(new ListPickerScreen.Option("-", "-1", ""));
        for (Item item : ForgeRegistries.ITEMS) {
            if (blocksOnly && !(item instanceof ItemBlock)) {
                continue;
            }
            NonNullList<ItemStack> variants = NonNullList.create();
            item.getSubItems(CreativeTabs.SEARCH, variants);
            for (ItemStack stack : variants) {
                options.add(new ListPickerScreen.Option(stack.getDisplayName(), String.valueOf(stacks.size()),
                        String.valueOf(item.getRegistryName())));
                stacks.add(stack);
            }
        }
        mc.displayGuiScreen(new ListPickerScreen(this, title, options, v -> {
            int i = Integer.parseInt(v);
            done.accept(i < 0 ? ItemStack.EMPTY : stacks.get(i).copy());
        }));
    }

    private void save() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Task", task);
        tag.setTag("Skin", skin.writeToNBT(new NBTTagCompound()));
        tag.setTag("InputIcon", icon.writeToNBT(new NBTTagCompound()));
        tag.setBoolean("Indestructible", indestructible);
        tag.setBoolean("InputOnly", inputOnly);
        tag.setBoolean("TextShadow", shadow);
        QuestNet.saveScreenConfig(tile.getPos(), tag);
        mc.displayGuiScreen(null);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRenderer, tile.getBlockType().getLocalizedName(), width / 2, height / 2 - 106, 0xFFFFFF);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
