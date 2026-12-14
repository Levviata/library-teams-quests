/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.WeightGroup;
import com.levviata.reflibquests.model.Definitions.WeightedReward;
import com.levviata.reflibquests.model.WeightGroups;
import com.levviata.reflibquests.text.RichText;

/** The tooltip listing what a reward table holds, by weight group, which Shift focuses so that it can be scrolled. */
@SideOnly(Side.CLIENT)
final class TableTip {

    /**
     * The tooltip's parts. {@code body} is the scrollable list, of which {@code limit} lines show; {@code entry} says
     * which of its lines are rewards rather than group titles; {@code more} counts the rewards left out.
     */
    record Content(String head, List<String> body, List<Boolean> entry, List<Reward> rewards, List<ItemStack> icons, List<String> foot, int limit,
            String more, List<ItemStack> stacks) {

        boolean scrolls() {
            return body.size() > limit;
        }

        /** How many entries the focused tooltip shows at once: all of them, up to the limit. */
        int rows() {
            return Math.min(limit, body.size());
        }

        /** The lines shown while the tooltip is not focused, each with the sprite that goes in front of it (null for none). */
        Shown collapsed() {
            List<String> lines = new ArrayList<>();
            List<ItemStack> sprites = new ArrayList<>();
            lines.add(head);
            sprites.add(null);
            int shown = Math.min(limit, body.size());
            // A group title with none of its rewards under it says nothing, so it is left out too.
            if (scrolls() && shown > 0 && !entry.get(shown - 1)) {
                shown--;
            }
            lines.addAll(body.subList(0, shown));
            sprites.addAll(icons.subList(0, shown));
            if (scrolls()) {
                int hidden = 0;
                for (int i = shown; i < body.size(); i++) {
                    hidden += entry.get(i) ? 1 : 0;
                }
                lines.add("§7" + String.format(more, hidden));
                sprites.add(null);
            }
            lines.addAll(foot);
            for (int i = 0; i < foot.size(); i++) {
                sprites.add(null);
            }
            if (!scrolls()) {
                // Every table can be inspected, so one that lists everything says so at its bottom.
                lines.add("§7Press Shift to Inspect");
                sprites.add(null);
            }
            return new Shown(lines, sprites);
        }
    }

    record Shown(List<String> lines, List<ItemStack> icons) {}

    private TableTip() {}

    static String percent(double chance) {
        return String.format(Locale.getDefault(), "%.2f", chance) + "%";
    }

    /** A group's heading: its title in its colour, then the chance of each of its entries. */
    static String groupLine(RewardTable t, WeightGroup g) {
        return "§" + Integer.toHexString(g.color() & 15) + RichText.toRainbowAware(g.title())
                + Ui.RAINBOW_END + "§r§7 " + percent(WeightGroups.chance(t, g.weight())) + " Weight";
    }

    private record Named(String name, ItemStack icon, ItemStack stack) {}

    private static final Map<Reward, Named> NAMES = new IdentityHashMap<>();

    static void clearDisplayCache() {
        NAMES.clear();
    }

    /** The reward's name as its item shows it, in the item's own color, behind the amount; other rewards keep their plain text. */
    private static Named named(Reward rw) {
        if (NAMES.size() > 400) {
            NAMES.clear();
        }
        return NAMES.computeIfAbsent(rw, r -> {
            if (!r.type().equals("item")) {
                ItemStack icon = RewardsScreen.rewardIcon(r);
                return new Named("§7" + QuestText.reward(r), icon, null);
            }
            int count = (int) Math.min(Integer.MAX_VALUE, Task.itemCount(r.params()));
            int bonus = Math.max(0, r.params().getInt("random_bonus", 0));
            String amount = bonus > 0 ? count + "-" + (count + bonus) + "x " : count > 1 ? count + "x " : "";
            String prefix = amount.isEmpty() ? "" : "§f" + amount + "§r";
            ItemStack stack = QuestText.stackOf(r.params().get("item"));
            if (stack == null) {
                return new Named(prefix + QuestText.itemName(r.params().get("item")), new ItemStack(Blocks.BARRIER), null);
            }
            List<String> lines = stack.getTooltip(Minecraft.getMinecraft().player, net.minecraft.client.util.ITooltipFlag.TooltipFlags.NORMAL);
            return new Named(prefix + (lines.isEmpty() ? stack.getDisplayName() : lines.get(0)), stack, stack);
        });
    }

    static Content content(RewardTable t, String head, int limit, String more) {
        List<String> body = new ArrayList<>();
        List<Boolean> entry = new ArrayList<>();
        List<Reward> rewards = new ArrayList<>();
        List<ItemStack> icons = new ArrayList<>();
        for (WeightGroup g : t.groups) {
            List<WeightedReward> members = WeightGroups.members(t, g);
            if (members.isEmpty()) {
                continue;
            }
            body.add(groupLine(t, g));
            entry.add(false);
            rewards.add(null);
            icons.add(null);
            // Every member sits the same distance in from the group's title, first, middle and last alike: the sprite is the indent.
            for (WeightedReward w : members) {
                Named n = named(w.reward());
                body.add(n.name());
                entry.add(true);
                rewards.add(w.reward());
                icons.add(n.icon());
            }
        }
        for (WeightedReward w : WeightGroups.loose(t)) {
            Named n = named(w.reward());
            body.add(n.name() + " §8[" + percent(WeightGroups.chance(t, w.weight())) + "]");
            entry.add(true);
            rewards.add(w.reward());
            icons.add(n.icon());
        }
        List<String> foot = new ArrayList<>();
        if (t.emptyWeight > 0 && WeightGroups.totalWeight(t) > 0) {
            foot.add("§7- Nothing §8[" + percent(WeightGroups.chance(t, t.emptyWeight)) + "]");
        }
        return new Content(head, body, entry, rewards, icons, foot, limit, more, null);
    }

    /** The tooltip of an ore dictionary name: the items it holds, each with its sprite and its name in the item's own color. */
    static Content ore(String name, List<ItemStack> members, int limit, String more) {
        return ore(name, members, limit, more, List.of());
    }

    /** The tooltip of an ore dictionary name, with {@code foot} lines under its items. */
    static Content ore(String name, List<ItemStack> members, int limit, String more, List<String> foot) {
        List<String> body = new ArrayList<>();
        List<Boolean> entry = new ArrayList<>();
        List<Reward> rewards = new ArrayList<>();
        List<ItemStack> icons = new ArrayList<>();
        for (ItemStack stack : members) {
            List<String> lines = stack.getTooltip(Minecraft.getMinecraft().player, net.minecraft.client.util.ITooltipFlag.TooltipFlags.NORMAL);
            body.add(lines.isEmpty() ? stack.getDisplayName() : lines.get(0));
            entry.add(true);
            rewards.add(null);
            icons.add(stack);
        }
        return new Content(name, body, entry, rewards, icons, foot, limit, more, members);
    }

    /**
     * One screen's tooltip focus. The screen calls {@link #draw} every frame with what the mouse is over, and offers its
     * mouse events first; they are taken while the tooltip is focused. A drag or the wheel scrolls, a click anywhere
     * ends the focus, and the owner calls {@link #cancel} for Escape.
     */
    static final class Focus {

        private static final int BAR = com.levviata.reflib.gui.Metrics.SCROLL_W;

        private Content focused;
        private int anchorX;
        private int anchorY;
        private int offset;
        private boolean shiftWasDown = true;
        private final DragScroll contentDrag = new DragScroll();
        private boolean pressed;
        private boolean barDrag;
        private Rect bar;
        private int thumb;
        private ItemStack hoverStack = ItemStack.EMPTY;
        private boolean recipeClicks = true;

        /** Whether a plain click on an entry of the focused tooltip shows its recipe; a screen that uses clicks itself turns it off. */
        Focus recipeClicks(boolean on) {
            recipeClicks = on;
            return this;
        }

        boolean focused() {
            return focused != null;
        }

        void cancel() {
            focused = null;
            pressed = false;
            barDrag = false;
            bar = null;
            hoverStack = ItemStack.EMPTY;
            contentDrag.release();
        }

        /** Draws the focused tooltip, or else the hovered one. False when there is neither. */
        boolean draw(FontRenderer fr, Content hovered, int mouseX, int mouseY, int screenW, int screenH) {
            boolean shift = GuiScreen.isShiftKeyDown();
            if (focused == null && shift && !shiftWasDown && hovered != null) {
                focused = hovered;
                anchorX = mouseX;
                anchorY = mouseY;
                offset = 0;
            }
            shiftWasDown = shift;
            if (focused == null) {
                if (hovered == null) {
                    return false;
                }
                Shown shown = hovered.collapsed();
                Ui.drawTooltip(fr, shown.lines(), shown.icons(), mouseX, mouseY, screenW, screenH);
                return true;
            }
            int width = Ui.width(fr, focused.head());
            for (int i = 0; i < focused.body().size(); i++) {
                width = Math.max(width, Ui.width(fr, focused.body().get(i)) + (Ui.hasSprite(focused.icons(), i) ? Ui.TIP_INDENT : 0));
            }
            for (String line : focused.foot()) {
                width = Math.max(width, Ui.width(fr, line));
            }
            offset = Math.max(0, Math.min(max(), offset));
            List<String> lines = new ArrayList<>();
            List<ItemStack> sprites = new ArrayList<>();
            lines.add(focused.head());
            sprites.add(null);
            lines.addAll(focused.body().subList(offset, offset + focused.rows()));
            sprites.addAll(focused.icons().subList(offset, offset + focused.rows()));
            lines.addAll(focused.foot());
            for (int i = 0; i < focused.foot().size(); i++) {
                sprites.add(null);
            }
            boolean scrolls = focused.scrolls();
            Rect text = Ui.drawTooltipBox(fr, lines, sprites, width + (scrolls ? BAR + 2 : 0), anchorX, anchorY, screenW, screenH);
            // The bar runs beside the scrolled lines, which start under the heading; a table that fits has none.
            int height = focused.rows() * 11;
            if (scrolls) {
                bar = new Rect(text.x() + width + 2, text.y() + 12, BAR, height);
                thumb = com.levviata.reflib.gui.Metrics.thumbHeight(focused.rows(), focused.body().size(), height);
            } else {
                bar = null;
            }

            // Which entry the mouse is on: its row is lit and, once the mouse rests, it shows the item's own tooltip.
            hoverStack = ItemStack.EMPTY;
            Reward hoverReward = null;
            boolean hoverRow = false;
            int hoverY = 0;
            if (!contentDrag.dragging() && !barDrag && mouseX >= text.x() && mouseX < text.x() + width) {
                for (int k = 0; k < focused.rows(); k++) {
                    int ry = text.y() + 12 + k * 11;
                    Reward rw = focused.rewards().get(offset + k);
                    ItemStack own = focused.stacks() == null ? ItemStack.EMPTY : focused.stacks().get(offset + k);
                    if ((rw != null || !own.isEmpty()) && mouseY >= ry - 1 && mouseY < ry + 10) {
                        hoverReward = rw;
                        hoverRow = true;
                        hoverY = ry;
                        hoverStack = rw == null ? own : named(rw).stack() == null ? ItemStack.EMPTY : named(rw).stack();
                        break;
                    }
                }
            }
            net.minecraft.client.renderer.GlStateManager.pushMatrix();
            net.minecraft.client.renderer.GlStateManager.translate(0, 0, 310);
            net.minecraft.client.renderer.GlStateManager.disableDepth();
            if (hoverRow) {
                com.levviata.reflib.gui.Draw.hoverOverlay(new Rect(text.x() - 1, hoverY - 1, width + 2, 11));
            }
            if (bar != null) {
                com.levviata.reflib.gui.Draw.scrollbar(bar, offset, focused.rows(), focused.body().size(), Ui.palette(), barDrag);
            }
            net.minecraft.client.renderer.GlStateManager.enableDepth();
            net.minecraft.client.renderer.GlStateManager.popMatrix();
            if (hoverRow) {
                // The tooltip the item has on an item task: its own lines, the recipe hint and the JEI bookmark hint.
                List<String> tip = new ArrayList<>();
                if (!hoverStack.isEmpty()) {
                    int count = hoverReward == null ? 1 : (int) Math.min(Integer.MAX_VALUE, Task.itemCount(hoverReward.params()));
                    for (String line : QuestBookWidget.itemTip(hoverStack, JeiBridge.available(), count).split("\n")) {
                        tip.add(line);
                    }
                } else if (hoverReward != null) {
                    tip.add(QuestText.reward(hoverReward));
                }
                Ui.drawTooltip(fr, tip, mouseX, mouseY, screenW, screenH);
            }
            return true;
        }

        private int max() {
            return focused == null ? 0 : Math.max(0, focused.body().size() - focused.rows());
        }

        boolean press(int mouseX, int mouseY, int button) {
            if (focused == null) {
                return false;
            }
            pressed = true;
            if (button == 0 && bar != null && bar.contains(mouseX, mouseY)) {
                barDrag = true;
                follow(mouseY);
            } else {
                contentDrag.press(mouseY);
            }
            return true;
        }

        boolean drag(int mouseY) {
            if (focused == null) {
                return false;
            }
            if (barDrag) {
                follow(mouseY);
            } else {
                offset = Math.max(0, Math.min(max(), offset + contentDrag.drag(mouseY, 11)));
            }
            return true;
        }

        boolean release() {
            if (focused == null) {
                return false;
            }
            if (pressed) {
                pressed = false;
                if (barDrag) {
                    barDrag = false;
                } else if (!contentDrag.release()) {
                    // A plain click on an entry shows its recipe; anywhere else it ends the focus.
                    ItemStack clicked = hoverStack;
                    cancel();
                    if (recipeClicks && !clicked.isEmpty() && JeiBridge.available()) {
                        JeiBridge.showRecipes(clicked);
                    }
                }
            }
            return true;
        }

        boolean wheel(int direction) {
            if (focused == null) {
                return false;
            }
            offset = Math.max(0, Math.min(max(), offset - Integer.signum(direction)));
            return true;
        }

        /** JEI's recipe, uses and bookmark keys on the entry under the mouse; taken only while the tooltip is focused. */
        boolean key(int keyCode) {
            if (focused == null || hoverStack.isEmpty() || !JeiBridge.available()) {
                return false;
            }
            if (JeiBridge.matches("showRecipe", keyCode, Keyboard.KEY_R)) {
                JeiBridge.showRecipes(hoverStack);
                return true;
            }
            if (JeiBridge.matches("showUses", keyCode, Keyboard.KEY_U)) {
                JeiBridge.showUses(hoverStack);
                return true;
            }
            if (JeiBridge.matches("bookmark", keyCode, Keyboard.KEY_A)) {
                JeiBridge.bookmark(hoverStack);
                return true;
            }
            return false;
        }

        private void follow(int mouseY) {
            double f = (mouseY - bar.y() - thumb / 2.0) / Math.max(1, bar.height() - thumb);
            offset = (int) Math.round(Math.max(0, Math.min(1, f)) * max());
        }
    }
}
