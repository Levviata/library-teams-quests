/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.model.CellSort;

/** The item, fluid and image selector; the shared frame lives in {@link SelectorBase}. */
@SideOnly(Side.CLIENT)
final class SelectorScreen extends SelectorBase<SelectorScreen.Cell> {

    private static final Rect COUNT = new Rect(48, 27 + GAP, 46, 16);
    private static final Rect PLUS = new Rect(94, 23 + GAP, 12, 12);
    private static final Rect MINUS = new Rect(94, 35 + GAP, 12, 12);
    private static final Rect NBT0 = new Rect(110, 25 + GAP, 20, 20);
    private static final Rect NBT_NO_COUNT = new Rect(44, 25 + GAP, 20, 20);

    private Rect nbtR() {
        return askCount ? NBT0 : NBT_NO_COUNT;
    }

    /** The three-dots button sits right of the NBT button, with the same gap the count controls have to it. */
    private Rect dotsR() {
        Rect nbt = nbtR();
        return new Rect(nbt.x() + nbt.width() + 4, nbt.y(), nbt.width(), nbt.height());
    }

    @Override
    protected String titleText() {
        if (images) {
            return selectedImage == null ? "\u00a7oNothing Selected" : idTitle(selectedImage.id());
        }
        return selectedItem.isEmpty() ? "\u00a7oNothing Selected" : selectedItem.getDisplayName();
    }

    private static List<ItemStack> allItems;

    record Cell(ItemStack stack, ImageCatalog.Entry image, String fluid) {}

    private final boolean images;
    private final boolean askCount;
    private final BiConsumer<ItemStack, Integer> itemPicked;
    private final Consumer<String> imagePicked;

    interface FluidChoice {
        void accept(String name, long amount, String nbt);
    }

    private FluidChoice fluidPicked;
    private String selectedNbt = "";
    private boolean hoverNbt;
    private boolean hoverDots;
    private boolean hoverPreview;
    private boolean fluidMode;
    private String selectedFluid;

    private boolean allowEmpty;
    private final TextEditor countText = new TextEditor("1", 10);
    private long count = 1;
    private ItemStack selectedItem = ItemStack.EMPTY;
    private ImageCatalog.Entry selectedImage;
    /** The extra cell of a stored image value that is not in the catalog. */
    private ImageCatalog.Entry unknownImage;

    private SelectorScreen(GuiScreen parent, boolean images, boolean askCount, BiConsumer<ItemStack, Integer> itemPicked, Consumer<String> imagePicked) {
        super(parent);
        this.images = images;
        this.askCount = askCount;
        this.itemPicked = itemPicked;
        this.imagePicked = imagePicked;
    }

    static SelectorScreen items(GuiScreen parent, Consumer<ItemStack> picked) {
        return new SelectorScreen(parent, false, false, (stack, n) -> picked.accept(stack), null);
    }

    static SelectorScreen items(GuiScreen parent, boolean askCount, BiConsumer<ItemStack, Integer> picked) {
        return new SelectorScreen(parent, false, askCount, picked, null);
    }

    static SelectorScreen fluids(GuiScreen parent, boolean askCount, FluidChoice picked) {
        SelectorScreen screen = new SelectorScreen(parent, false, askCount, null, null);
        screen.fluidMode = true;
        screen.fluidPicked = picked;
        screen.count = 1000;
        screen.countText.replaceAllText("1000");
        return screen;
    }

    SelectorScreen preselectItem(ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            selectedItem = stack.copy();
            selectedItem.setCount(1);
        }
        return this;
    }

    SelectorScreen preselectCount(long amount) {
        count = Math.max(1, amount);
        countText.replaceAllText(String.valueOf(count));
        return this;
    }

    SelectorScreen preselectFluid(String fluidName, long amount, String nbt) {
        selectedNbt = nbt == null ? "" : nbt;
        return preselectFluid(fluidName, amount);
    }

    SelectorScreen preselectFluid(String fluidName, long amount) {
        String bare = fluidName.startsWith("minecraft:") ? fluidName.substring("minecraft:".length()) : fluidName;
        ItemStack bucket = bucketOf(bare);
        if (!bucket.isEmpty()) {
            selectedFluid = bare;
            selectedItem = bucket;
        }
        count = Math.max(1, Math.min(Integer.MAX_VALUE, amount));
        countText.replaceAllText(String.valueOf(count));
        return this;
    }

    static String fluidLabel(String fluidName, long amount) {
        String bare = fluidName.startsWith("minecraft:") ? fluidName.substring("minecraft:".length()) : fluidName;
        ItemStack bucket = bucketOf(bare);
        return amount + "mB " + (bucket.isEmpty() ? bare : bucket.getDisplayName());
    }

    static ItemStack bucketOf(String fluidName) {
        net.minecraftforge.fluids.Fluid f = net.minecraftforge.fluids.FluidRegistry.getFluid(fluidName);
        if (f == null) {
            return ItemStack.EMPTY;
        }
        ItemStack bucket = net.minecraftforge.fluids.FluidUtil.getFilledBucket(new net.minecraftforge.fluids.FluidStack(f, 1000));
        if (bucket.isEmpty()) {
            bucket = new ItemStack(Items.BUCKET);
        }
        bucket.setStackDisplayName(f.getLocalizedName(new net.minecraftforge.fluids.FluidStack(f, 1000)));
        return bucket;
    }

    static void drawFluid(net.minecraft.client.Minecraft mc,String fluidName, double x, double y, double size) {
        net.minecraftforge.fluids.Fluid f = net.minecraftforge.fluids.FluidRegistry.getFluid(fluidName);
        if (f != null && QuestArt.fluid(f.getStill(), x, y, size, 0xFFFFFFFF)) {
            return;
        }
        String tex = fluidTexture(fluidName);
        if (tex != null) {
            ImageCatalog.draw(mc, tex, x, y, size);
        }
    }

    private static String fluidTexture(String fluidName) {
        net.minecraftforge.fluids.Fluid f = net.minecraftforge.fluids.FluidRegistry.getFluid(fluidName);
        ResourceLocation still = f == null ? null : f.getStill();
        return still == null ? null : still.getNamespace() + ":textures/" + still.getPath() + ".png";
    }

    static String fluidMod(String fluidName) {
        String tex = fluidTexture(fluidName);
        String domain = tex == null ? "minecraft" : tex.substring(0, tex.indexOf(':'));
        if (domain.equals("minecraft")) {
            return "Minecraft";
        }
        net.minecraftforge.fml.common.ModContainer mod = net.minecraftforge.fml.common.Loader.instance().getIndexedModList().get(domain);
        return mod != null ? mod.getName() : domain;
    }

    /** The List Mode name of the fluid list, in the fluid selector and in the Observation selector's fluid mode. */
    static final String FLUIDS_MODE = "All Fluids";

    /** A fluid cell of either selector: its texture, 16 px, inside the grid slot at {@code cx, cy}. */
    static void drawFluidCell(net.minecraft.client.Minecraft mc, String fluidName, int cx, int cy) {
        if (fluidTexture(fluidName) != null) {
            drawFluid(mc, fluidName, cx + 1, cy + 1, 16);
        }
    }

    /** The chosen fluid in a preview box; false when it has no texture to draw. */
    static boolean drawFluidPreview(net.minecraft.client.Minecraft mc, String fluidName, Rect p) {
        if (fluidName == null || fluidTexture(fluidName) == null) {
            return false;
        }
        drawFluid(mc, fluidName, p.x() + 2, p.y() + 2, 28);
        return true;
    }

    /** What a fluid cell says when hovered: its name, then the mod its texture comes from. */
    static List<String> fluidTooltip(String displayName, String fluidName) {
        return List.of(displayName, "\u00a79\u00a7o" + fluidMod(fluidName));
    }

    /** How a fluid cell sorts: by name, ID and the mod its texture comes from. */
    static CellSort.Key fluidSortKey(String displayName, String fluidName) {
        String texture = fluidTexture(fluidName);
        return CellSort.Key.of(displayName, fluidName, texture == null ? "" : CellSort.modOf(texture));
    }

    static List<String> allFluids() {
        List<String> names = new ArrayList<>(net.minecraftforge.fluids.FluidRegistry.getRegisteredFluids().keySet());
        java.util.Collections.sort(names);

        for (String first : new String[] {"lava", "water"}) {
            if (names.remove(first)) {
                names.add(0, first);
            }
        }
        return names;
    }

    static SelectorScreen images(GuiScreen parent, Consumer<String> picked) {
        return new SelectorScreen(parent, true, false, null, picked);
    }

    /** Opens with the image whose id is {@code id} already selected; one the catalog lacks gets an extra cell of its own. */
    SelectorScreen preselectImage(String id) {
        if (id != null && !id.isBlank()) {
            for (ImageCatalog.Entry entry : ImageCatalog.all()) {
                if (entry.id().equalsIgnoreCase(id.trim())) {
                    selectedImage = entry;
                    break;
                }
            }
            if (selectedImage == null) {
                int colon = id.indexOf(':');
                unknownImage = new ImageCatalog.Entry(id, colon < 0 ? "minecraft" : id.substring(0, colon), null, null);
                selectedImage = unknownImage;
            }
        }
        return this;
    }

    SelectorScreen allowEmpty() {
        this.allowEmpty = true;
        return this;
    }

    /**
     * Every item the item selector offers, built once and kept. There is no cap on the count: a cap cut off whatever mods come last in the
     * registry in a big pack. {@link #warmItems} builds it when the game has loaded, so opening the selector does not have to.
     */
    private static synchronized List<ItemStack> everything() {
        if (allItems == null) {
            allItems = buildItems(null);
        }
        return allItems;
    }

    /** Builds the item list at the end of loading. A list that had an item fail is dropped, to be built again in a world, where that item may work. */
    public static synchronized void warmItems() {
        boolean[] failed = {false};
        List<ItemStack> out = buildItems(failed);
        allItems = failed[0] ? null : out;
    }

    private static List<ItemStack> buildItems(boolean[] failed) {
        List<ItemStack> out = new ArrayList<>();
        for (Item item : ForgeRegistries.ITEMS) {
            NonNullList<ItemStack> subs = NonNullList.create();
            try {
                item.getSubItems(CreativeTabs.SEARCH, subs);
            } catch (RuntimeException ex) {
                subs.clear();
                if (failed != null) {
                    failed[0] = true;
                }
            }
            if (subs.isEmpty() && item.getCreativeTab() != null) {
                subs.add(new ItemStack(item));
            }
            for (ItemStack s : subs) {
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    @Override
    protected List<Cell> buildCells(String needle) {
        List<Cell> out = new ArrayList<>();
        if (fluidMode) {
            for (String name : allFluids()) {
                ItemStack bucket = bucketOf(name);
                if (!bucket.isEmpty() && (needle.isEmpty() || name.contains(needle) || bucket.getDisplayName().toLowerCase(Locale.ROOT).contains(needle))) {
                    out.add(new Cell(bucket, null, name));
                }
            }
        } else if (images) {
            out.add(new Cell(ItemStack.EMPTY, null, null));
            for (ImageCatalog.Entry e : ImageCatalog.all()) {
                if (needle.isEmpty() || e.id().contains(needle) || e.modName().toLowerCase(Locale.ROOT).contains(needle)) {
                    out.add(new Cell(ItemStack.EMPTY, e, null));
                }
            }
            if (unknownImage != null && (needle.isEmpty() || unknownImage.id().toLowerCase(Locale.ROOT).contains(needle)
                    || unknownImage.modName().toLowerCase(Locale.ROOT).contains(needle))) {
                out.add(new Cell(ItemStack.EMPTY, unknownImage, null));
            }
        } else if (mode == 0) {
            out.add(new Cell(ItemStack.EMPTY, null, null));
            for (ItemStack s : everything()) {
                if (matches(s, needle)) {
                    out.add(new Cell(s, null, null));
                }
            }
        } else if (mc.player != null) {
            List<ItemStack> inv = new ArrayList<>(mc.player.inventory.mainInventory);
            inv.addAll(mc.player.inventory.offHandInventory);
            for (ItemStack s : inv) {
                if (!s.isEmpty() && matches(s, needle)) {
                    out.add(new Cell(s, null, null));
                }
            }
        }
        return out;
    }

    private static boolean matches(ItemStack s, String needle) {
        return needle.isEmpty() || s.getDisplayName().toLowerCase(Locale.ROOT).contains(needle)
                || String.valueOf(s.getItem().getRegistryName()).toLowerCase(Locale.ROOT).contains(needle);
    }

    @Override
    protected boolean takesId() {
        return images;
    }

    @Override
    protected boolean pickId(String typed) {
        ImageCatalog.Entry found = findId(ImageCatalog.all(), ImageCatalog.Entry::id, typed);
        if (found == null) {
            return false;
        }
        selectedImage = found;
        return true;
    }

    @Override
    protected String sortName() {
        return fluidMode ? "fluids" : images ? "images" : "items";
    }

    @Override
    protected CellSort.Key sortKey(Cell cell) {
        if (cell.fluid() != null) {
            return fluidSortKey(cell.stack().getDisplayName(), cell.fluid());
        }
        if (cell.image() != null) {
            if (cell.image() == unknownImage) {
                return CellSort.Key.LAST;
            }
            return CellSort.Key.of("", cell.image().id(), cell.image().domain());
        }
        if (cell.stack().isEmpty()) {
            return CellSort.Key.FIRST;
        }
        String id = String.valueOf(cell.stack().getItem().getRegistryName());
        return CellSort.Key.of(cell.stack().getDisplayName(), id, CellSort.modOf(id));
    }

    @Override
    protected int totalCount() {
        if (fluidMode) {
            return allFluids().size();
        }
        if (images) {
            return ImageCatalog.all().size() + (unknownImage == null ? 0 : 1);
        }
        if (mode == 0) {
            return everything().size();
        }
        int n = 0;
        if (mc.player != null) {
            for (ItemStack s : mc.player.inventory.mainInventory) {
                n += s.isEmpty() ? 0 : 1;
            }
            for (ItemStack s : mc.player.inventory.offHandInventory) {
                n += s.isEmpty() ? 0 : 1;
            }
        }
        return n;
    }

    @Override
    protected String modeName() {
        return fluidMode ? FLUIDS_MODE : images ? "All Images" : mode == 0 ? "All Items" : "Inventory";
    }

    @Override
    protected int modeCount() {
        return images || fluidMode ? 1 : 2;
    }

    @Override
    protected boolean searchOnly() {
        return images;
    }

    private void drawImage(ImageCatalog.Entry e, double x, double y, double size) {
        if (e == unknownImage) {
            GlStateManager.pushMatrix();
            GlStateManager.translate(x, y, 0);
            GlStateManager.scale(size / 16, size / 16, 1);
            renderItem(new ItemStack(net.minecraft.init.Blocks.END_PORTAL_FRAME), 0, 0);
            GlStateManager.popMatrix();
            return;
        }
        ImageCatalog.draw(mc, e.id(), x, y, size);
    }

    @Override
    protected boolean showPreview() {
        return images ? selectedImage != null : !selectedItem.isEmpty();
    }

    @Override
    protected void drawPreview(Rect p) {
        if (images) {
            if (selectedImage != null) {
                drawImage(selectedImage, p.x() + 2, p.y() + 2, 28);
            }
        } else if (fluidMode && drawFluidPreview(mc, selectedFluid, p)) {
            return;
        } else {
            renderItemBig(p, selectedItem);
        }
    }

    @Override
    protected void drawExtras(Rect win, int mouseX, int mouseY) {
        hoverNbt = false;
        hoverDots = false;
        hoverPreview = false;
        if (!images && !fluidMode && !selectedItem.isEmpty()) {
            Rect preview = at(win, PREVIEW);
            hoverPreview = preview.contains(mouseX, mouseY);
            if (hoverPreview) {
                Ui.slotHoverFull(preview);
            }
        }
        if (!images && !selectedItem.isEmpty() && askCount) {
            fontRenderer.drawString("×", win.x() + 41, win.y() + 31 + GAP, text());
            field(at(win, COUNT), countText, !searchFocused, null);
            for (Rect r : new Rect[] {PLUS, MINUS}) {
                Rect b = at(win, r);
                button(b, b.contains(mouseX, mouseY));
                int cx = b.x() + b.width() / 2;
                int cy = b.y() + b.height() / 2;
                Gui.drawRect(cx - 2, cy, cx + 3, cy + 1, text());
                if (r == PLUS) {
                    Gui.drawRect(cx, cy - 2, cx + 1, cy + 3, text());
                }
            }
        }

        if (!images && !selectedItem.isEmpty()) {
            Rect nb = at(win, nbtR());
            hoverNbt = nb.contains(mouseX, mouseY);
            button(nb, hoverNbt);
            renderItem(new ItemStack(Items.NAME_TAG), nb.x() + 2, nb.y() + 2);
            if (!fluidMode) {
                Rect db = at(win, dotsR());
                hoverDots = db.contains(mouseX, mouseY);
                button(db, hoverDots);
                int cx = db.x() + db.width() / 2;
                int cy = db.y() + db.height() / 2;
                for (int dx : new int[] {-5, -1, 3}) {
                    Gui.drawRect(cx + dx, cy - 1, cx + dx + 2, cy + 1, text());
                }
            }
        }
    }

    @Override
    protected boolean drawExtraTooltip(int mouseX, int mouseY) {
        if (hoverNbt) {
            drawHoveringText(List.of("Edit NBT", "§7Left-click: quick string editor"), mouseX, mouseY);
            return true;
        }
        if (hoverDots) {
            drawHoveringText(List.of("Item Options", "§7Metadata, display name and capabilities"), mouseX, mouseY);
            return true;
        }
        if (hoverPreview) {
            drawHoveringText(List.of("Item Data", "§7Click to see everything this item holds"), mouseX, mouseY);
            return true;
        }
        return false;
    }

    @Override
    protected void drawModeIcon(Rect mb) {
        if (images) {
            if (!Ui.icon(Ui.LIBRARY, "textures/icons/art.png", mb.x() + 2, mb.y() + 2, 16, 16, 0xFFFFFFFF)) {
                renderItem(new ItemStack(Items.PAINTING), mb.x() + 2, mb.y() + 2);
            }
        } else {
            renderItem(new ItemStack(mode == 0 ? Items.COMPASS : Item.getItemFromBlock(net.minecraft.init.Blocks.CHEST)), mb.x() + 2, mb.y() + 2);
        }
    }

    @Override
    protected void drawCell(Cell cell, int cx, int cy) {
        if (cell.fluid() != null) {
            drawFluidCell(mc, cell.fluid(), cx, cy);
        } else if (cell.image() != null) {
            drawImage(cell.image(), cx + 1, cy + 1, 16);
        } else if (!cell.stack().isEmpty()) {
            renderItem(cell.stack(), cx + 1, cy + 1);
            if (mode == 1) {
                itemRender.renderItemOverlayIntoGUI(fontRenderer, cell.stack(), cx + 1, cy + 1, null);
                GlStateManager.disableLighting();
            }
        }
    }

    @Override
    protected void drawCellTooltip(Cell hovered, int mouseX, int mouseY) {
        if (hovered.fluid() != null) {
            drawHoveringText(fluidTooltip(hovered.stack().getDisplayName(), hovered.fluid()), mouseX, mouseY);
        } else if (hovered.image() != null) {
            drawHoveringText(List.of(idTitle(hovered.image().id()), "§9§o" + hovered.image().modName()), mouseX, mouseY);
        } else if (!hovered.stack().isEmpty()) {
            renderToolTip(hovered.stack(), mouseX, mouseY);
        }
    }

    @Override
    protected void select(Cell hovered) {
        if (images) {
            selectedImage = hovered.image();
            searchFocused = false;
        } else {
            selectedFluid = hovered.fluid();
            selectedNbt = "";
            selectedItem = hovered.stack().isEmpty() ? ItemStack.EMPTY : hovered.stack().copy();
            if (!selectedItem.isEmpty() && mode == 1) {
                selectedItem.setCount(1);
            }
        }
    }

    @Override
    protected boolean clickExtras(Rect win, int mouseX, int mouseY) {
        if (images || selectedItem.isEmpty()) {
            return false;
        }
        if (at(win, nbtR()).contains(mouseX, mouseY)) {
            openNbtEditor();
            return true;
        }
        if (!fluidMode && at(win, dotsR()).contains(mouseX, mouseY)) {
            mc.displayGuiScreen(new ItemOptionsScreen(this, selectedItem, changed -> selectedItem = changed));
            return true;
        }
        if (!fluidMode && at(win, PREVIEW).contains(mouseX, mouseY)) {
            mc.displayGuiScreen(new ItemDataScreen(this, selectedItem, askCount ? count : 1));
            return true;
        }
        if (!askCount) {
            return false;
        }
        if (at(win, COUNT).contains(mouseX, mouseY)) {
            searchFocused = false;
            return true;
        }
        if (at(win, PLUS).contains(mouseX, mouseY)) {
            setCount(count > countCap() - 1000 ? countCap() : count + (isShiftKeyDown() ? (fluidMode ? 1000 : 10) : 1));
            return true;
        }
        if (at(win, MINUS).contains(mouseX, mouseY)) {
            setCount(count - (isShiftKeyDown() ? (fluidMode ? 1000 : 10) : 1));
            return true;
        }
        return false;
    }

    @Override
    protected void typeExtras(char typed, int keyCode) {
        RewardTablesScreen.typeInto(countText, typed, keyCode, true);
        try {
            count = Math.max(1, Math.min(countCap(), Long.parseLong(countText.text().isBlank() ? "1" : countText.text())));
        } catch (NumberFormatException ex) {
            count = countText.text().length() > 18 ? countCap() : 1;
        }
    }

    @Override
    protected void accept() {
        if (images) {
            if (selectedImage != null) {
                mc.displayGuiScreen(parent);
                imagePicked.accept(selectedImage.id());
                return;
            }
        } else if (fluidMode) {
            if (selectedFluid != null) {
                long amount = askCount ? count : 1000;
                mc.displayGuiScreen(parent);
                fluidPicked.accept(selectedFluid, amount, selectedNbt);
                return;
            }
        } else if (!selectedItem.isEmpty()) {
            ItemStack stack = selectedItem.copy();
            int n = (int) Math.min(Integer.MAX_VALUE, askCount ? count : 1);
            mc.displayGuiScreen(parent);
            itemPicked.accept(stack, n);
            return;
        }
        mc.displayGuiScreen(parent);
        if (allowEmpty) {
            if (images) {
                imagePicked.accept("");
            } else {
                itemPicked.accept(ItemStack.EMPTY, 0);
            }
        }
    }

    private long countCap() {
        return Integer.MAX_VALUE;
    }

    private void openNbtEditor() {
        // The capabilities live in the item's tag while it is picked, but they have their own editor, so this one leaves them out.
        net.minecraft.nbt.NBTTagCompound shown = selectedItem.hasTagCompound() ? selectedItem.getTagCompound().copy() : new net.minecraft.nbt.NBTTagCompound();
        final net.minecraft.nbt.NBTTagCompound caps = shown.hasKey(com.levviata.reflibquests.model.ItemCaps.KEY)
                ? shown.getCompoundTag(com.levviata.reflibquests.model.ItemCaps.KEY) : null;
        shown.removeTag(com.levviata.reflibquests.model.ItemCaps.KEY);
        String initial = fluidMode ? (selectedNbt.isEmpty() ? "{}" : selectedNbt) : shown.isEmpty() ? "{}" : shown.toString();
        mc.displayGuiScreen(QuickPromptScreen.nbt(this, initial, tag -> {
            String text = tag.isEmpty() ? "" : tag.toString();
            if (fluidMode) {
                selectedNbt = text;
            } else {
                if (caps != null && !caps.isEmpty()) {
                    tag.setTag(com.levviata.reflibquests.model.ItemCaps.KEY, caps);
                }
                selectedItem.setTagCompound(tag.isEmpty() ? null : tag);
            }
        }));
    }

    private void setCount(long n) {
        count = Math.max(1, Math.min(countCap(), n));
        countText.replaceAllText(String.valueOf(count));
    }
}
