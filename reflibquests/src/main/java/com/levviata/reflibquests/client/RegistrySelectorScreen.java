/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import net.minecraft.block.Block;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.EntityList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemMonsterPlacer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.EntityEntry;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.model.CellSort;
import com.levviata.reflibquests.model.MatchKind;

/**
 * Picks what a Match value names. The List Mode is the {@link MatchKind}: Block ID, Block Entity ID, Block Entity Class,
 * Entity ID, Entity Class or, for Observation, All Fluids. The header shows the chosen one's resource location, or its class name. Used by the
 * Interaction and Observation tasks' Match rows (every mode) and by the Kill task's Entity Type row (Entity ID only).
 */
@SideOnly(Side.CLIENT)
final class RegistrySelectorScreen extends SelectorBase<RegistrySelectorScreen.Cell> {

    static final int BLOCK = MatchKind.BLOCK.ordinal();
    static final int ENTITY = MatchKind.ENTITY.ordinal();

    /** {@code any} marks the block that means "any block" (air). */
    record Cell(String id, String label, ItemStack icon, boolean any) {}

    /** Called with the interaction type of the chosen List Mode (see {@link MatchKind#interaction()}) and the name picked. */
    interface Choice {
        void accept(String type, String id);
    }

    private static final List<List<Cell>> LISTS = new ArrayList<>(java.util.Collections.nCopies(MatchKind.values().length, null));

    private final Choice picked;
    private final boolean locked;
    /** Whether All Fluids is one of the List Modes. */
    private boolean observation;
    private final Cell[] selected = new Cell[MatchKind.values().length];

    private RegistrySelectorScreen(GuiScreen parent, int startMode, boolean locked, Choice picked) {
        super(parent);
        this.mode = startMode;
        this.locked = locked;
        this.picked = picked;
    }

    /**
     * Match selector of the Interaction and Observation tasks. The List Mode starts on the stored interaction type
     * (an Observation task passes its own type through {@link MatchKind#fromObservation}).
     */
    static RegistrySelectorScreen match(GuiScreen parent, String interactionType, String match, Choice picked) {
        return match(parent, interactionType, match, false, picked);
    }

    /** The same selector for an Observation task, which also has All Fluids. */
    static RegistrySelectorScreen observation(GuiScreen parent, String selectorType, String match, Choice picked) {
        return match(parent, selectorType, match, true, picked);
    }

    private static RegistrySelectorScreen match(GuiScreen parent, String type, String match, boolean observation, Choice picked) {
        MatchKind kind = observation ? MatchKind.fromSelector(type) : MatchKind.fromInteraction(type);
        RegistrySelectorScreen screen = new RegistrySelectorScreen(parent, kind == null ? BLOCK : kind.ordinal(), false, picked);
        screen.observation = observation;
        screen.preselect(screen.mode, match);
        return screen;
    }

    /** Entity-only selector (Kill task). */
    static RegistrySelectorScreen entity(GuiScreen parent, String current, Consumer<String> picked) {
        RegistrySelectorScreen screen = new RegistrySelectorScreen(parent, ENTITY, true, (type, id) -> picked.accept(id));
        screen.preselect(ENTITY, current);
        return screen;
    }

    private void preselect(int which, String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        int bracket = id.indexOf('[');
        String bare = (bracket < 0 ? id : id.substring(0, bracket)).strip();
        if (which == MatchKind.FLUID.ordinal() && bare.startsWith("minecraft:")) {
            bare = bare.substring("minecraft:".length());
        }
        for (Cell c : list(which)) {
            if (c.id().equalsIgnoreCase(bare)) {
                selected[which] = c;
                return;
            }
        }
    }

    private static synchronized List<Cell> list(int which) {
        List<Cell> cached = LISTS.get(which);
        if (cached == null) {
            cached = switch (MatchKind.values()[which]) {
                case BLOCK -> blockCells();
                case BLOCK_ENTITY -> blockEntityCells(false);
                case BLOCK_ENTITY_CLASS -> blockEntityCells(true);
                case ENTITY -> entityCells(false);
                case ENTITY_CLASS -> entityCells(true);
                case FLUID -> fluidCells();
            };
            LISTS.set(which, cached);
        }
        return cached;
    }

    private static List<Cell> blockCells() {
        List<Cell> out = new ArrayList<>();
        for (Block block : ForgeRegistries.BLOCKS) {
            ResourceLocation key = block.getRegistryName();
            if (key == null) {
                continue;
            }
            Item item = Item.getItemFromBlock(block);
            ItemStack icon = item == Items.AIR ? new ItemStack(Blocks.BARRIER) : new ItemStack(item);
            out.add(new Cell(key.toString(), block.getLocalizedName(), icon, key.toString().equals("minecraft:air")));
        }
        return out;
    }

    /** The fluid selector's list, without the fluids that have no block to look at. */
    private static List<Cell> fluidCells() {
        List<Cell> out = new ArrayList<>();
        for (String name : SelectorScreen.allFluids()) {
            net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(name);
            ItemStack bucket = SelectorScreen.bucketOf(name);
            if (fluid != null && fluid.canBePlacedInWorld() && !bucket.isEmpty()) {
                out.add(new Cell(name, bucket.getDisplayName(), bucket, false));
            }
        }
        return out;
    }

    /** One cell per block entity type that a block can create, by its ID or by its class name; the cell shows the first block that makes it. */
    private static List<Cell> blockEntityCells(boolean byClass) {
        net.minecraft.world.World world = net.minecraft.client.Minecraft.getMinecraft().world;
        java.util.Map<String, Cell> found = new java.util.LinkedHashMap<>();
        if (world != null) {
            for (Block block : ForgeRegistries.BLOCKS) {
                try {
                    net.minecraft.block.state.IBlockState state = block.getDefaultState();
                    if (!block.hasTileEntity(state)) {
                        continue;
                    }
                    TileEntity tile = block.createTileEntity(world, state);
                    if (tile == null) {
                        continue;
                    }
                    ResourceLocation key = TileEntity.getKey(tile.getClass());
                    String id = byClass ? tile.getClass().getName() : key == null ? null : key.toString();
                    if (id == null || found.containsKey(id)) {
                        continue;
                    }
                    Item item = Item.getItemFromBlock(block);
                    ItemStack icon = item == Items.AIR ? new ItemStack(Blocks.BARRIER) : new ItemStack(item);
                    found.put(id, new Cell(id, byClass ? tile.getClass().getSimpleName() : block.getLocalizedName(), icon, false));
                } catch (RuntimeException | LinkageError ex) {
                    // A block whose entity cannot be made outside its world is left out of the list.
                }
            }
        }
        List<Cell> out = new ArrayList<>(found.values());
        out.sort(Comparator.comparing(c -> c.label().toLowerCase(Locale.ROOT)));
        return out;
    }

    private static List<Cell> entityCells(boolean byClass) {
        List<Cell> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (EntityEntry entry : ForgeRegistries.ENTITIES) {
            ResourceLocation key = entry.getRegistryName();
            if (key == null) {
                continue;
            }
            if (!byClass) {
                out.add(new Cell(key.toString(), I18n.format("entity." + entry.getName() + ".name"), egg(key), false));
            } else if (entry.getEntityClass() != null && seen.add(entry.getEntityClass().getName())) {
                out.add(new Cell(entry.getEntityClass().getName(), entry.getEntityClass().getSimpleName(), egg(key), false));
            }
        }
        out.sort(Comparator.comparing(c -> c.label().toLowerCase(Locale.ROOT)));
        return out;
    }

    /** The spawn egg of an entity, or a name tag for entities that have none. */
    private static ItemStack egg(ResourceLocation key) {
        if (EntityList.ENTITY_EGGS.containsKey(key)) {
            ItemStack egg = new ItemStack(Items.SPAWN_EGG);
            ItemMonsterPlacer.applyEntityIdToItemStack(egg, key);
            return egg;
        }
        return new ItemStack(Items.NAME_TAG);
    }

    @Override
    protected String titleText() {
        Cell c = selected[mode];
        return c == null ? "\u00a77None" : idTitle(c.id());
    }

    @Override
    protected List<Cell> buildCells(String needle) {
        List<Cell> out = new ArrayList<>();
        for (Cell c : list(mode)) {
            if (needle.isEmpty() || c.id().contains(needle) || c.label().toLowerCase(Locale.ROOT).contains(needle)) {
                out.add(c);
            }
        }
        return out;
    }

    @Override
    protected boolean takesId() {
        return true;
    }

    @Override
    protected boolean pickId(String typed) {
        // The current List Mode first, then the others; the entity-only selector has just its own.
        int modes = listModes();
        for (int i = 0; i < (locked ? 1 : modes); i++) {
            int which = (mode + i) % modes;
            Cell found = findId(list(which), Cell::id, typed);
            if (found != null) {
                if (which != mode) {
                    mode = which;
                    scroll = 0;
                }
                selected[which] = found;
                return true;
            }
        }
        return false;
    }

    @Override
    protected String sortName() {
        return "blocks_entities";
    }

    @Override
    protected CellSort.Key sortKey(Cell cell) {
            if (mode == MatchKind.FLUID.ordinal()) {
            return SelectorScreen.fluidSortKey(cell.label(), cell.id());
        }
        return CellSort.Key.of(cell.label(), cell.id(), CellSort.modOf(cell.id()));
    }

    @Override
    protected int totalCount() {
        return list(mode).size();
    }

    @Override
    protected String modeName() {
        return mode == MatchKind.FLUID.ordinal() ? SelectorScreen.FLUIDS_MODE : MatchKind.values()[mode].listName();
    }

    @Override
    protected int modeCount() {
        return locked ? 1 : listModes();
    }

    /** All Fluids is the last kind, so leaving it out keeps the other modes' indexes. */
    private int listModes() {
        return MatchKind.values().length - (observation ? 0 : 1);
    }

    @Override
    protected boolean searchOnly() {
        return true;
    }

    @Override
    protected void drawModeIcon(Rect mb) {
        ItemStack icon = switch (MatchKind.values()[mode]) {
            case BLOCK -> new ItemStack(Blocks.GRASS);
            case BLOCK_ENTITY -> new ItemStack(Blocks.CHEST);
            case BLOCK_ENTITY_CLASS -> new ItemStack(Blocks.FURNACE);
            case ENTITY -> egg(new ResourceLocation("minecraft:pig"));
            case ENTITY_CLASS -> egg(new ResourceLocation("minecraft:zombie"));
            case FLUID -> new ItemStack(Items.WATER_BUCKET);
        };
        renderItem(icon, mb.x() + 2, mb.y() + 2);
    }

    @Override
    protected void drawPreview(Rect p) {
        if (selected[mode] == null) {
            return;
        }
        if (mode == MatchKind.FLUID.ordinal()) {
            SelectorScreen.drawFluidPreview(mc, selected[mode].id(), p);
        } else {
            renderItemBig(p, selected[mode].icon());
        }
    }

    @Override
    protected void drawCell(Cell cell, int cx, int cy) {
        if (mode == MatchKind.FLUID.ordinal()) {
            SelectorScreen.drawFluidCell(mc, cell.id(), cx, cy);
        } else {
            renderItem(cell.icon(), cx + 1, cy + 1);
        }
    }

    @Override
    protected void drawCellTooltip(Cell cell, int mouseX, int mouseY) {
        List<String> lines = new ArrayList<>();
        lines.add(cell.label());
        if (mode == MatchKind.FLUID.ordinal()) {
            drawHoveringText(SelectorScreen.fluidTooltip(cell.label(), cell.id()), mouseX, mouseY);
            return;
        }
        lines.add(idTitle(cell.id()));
        if (cell.any()) {
            lines.add("\u00a77Matches any block");
        }
        drawHoveringText(lines, mouseX, mouseY);
    }

    @Override
    protected void select(Cell cell) {
        selected[mode] = cell;
        searchFocused = false;
    }

    @Override
    protected void accept() {
        mc.displayGuiScreen(parent);
        Cell c = selected[mode];
        if (c != null) {
            picked.accept(MatchKind.values()[mode].interaction(), c.id());
        }
    }
}
