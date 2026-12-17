/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.api.QuestEvents;
import com.levviata.reflibquests.io.Names;
import com.levviata.reflibquests.model.Criteria;
import com.levviata.reflibquests.model.ItemEntries;
import com.levviata.reflibquests.model.MatchKind;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.model.Stats;
import com.levviata.reflibquests.model.TeamProgress;

public final class TaskTracker {

    private record Entry(Quest quest, Task task) {}

    private final QuestServer quests;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> observations = new ArrayList<>();

    /**
     * Observation ticks counted but not yet stored, per player and then per task, so progress is not synced every tick.
     * A player's share is dropped when they leave, so a disconnected session's half-counted look cannot come back.
     */
    private final PendingLooks pendingLook = new PendingLooks();

    /** The observation tasks that were open for a player when last worked out, and when. See {@link #openObservations}. */
    private record OpenSet(int tick, int generation, Entry[] tasks) {}

    private final java.util.Map<UUID, OpenSet> openSets = new java.util.HashMap<>();
    /** Bumped whenever the task list is rebuilt, so a cached open set from before it is not used. */
    private int generation;
    /** Task kinds in the order the {@code entries} list uses them, for the per-tick due check. */
    private final List<String> kinds = new ArrayList<>();
    private int[] entryKind = new int[0];

    private static final int LOOK_COMMIT_TICKS = 10;

    private DetectionCadence cadence = DetectionCadence.defaults();

    TaskTracker(QuestServer quests) {
        this.quests = quests;
    }

    /** Reads detection_cadence.properties again. Called when the book is loaded or reloaded, not on every edit. */
    void reloadCadence() {
        cadence = DetectionCadence.load(quests.configDir());
    }

    void rebuild() {
        entries.clear();
        observations.clear();
        pendingLook.clear();
        openSets.clear();
        kinds.clear();
        generation++;
        for (Quest q : quests.book().allQuests()) {
            for (Task t : q.tasks) {
                Entry e = new Entry(q, t);
                entries.add(e);
                if (t.type().equals("observation")) {
                    observations.add(e);
                }
            }
        }
        entryKind = new int[entries.size()];
        for (int i = 0; i < entryKind.length; i++) {
            String type = entries.get(i).task().type();
            int k = kinds.indexOf(type);
            if (k < 0) {
                k = kinds.size();
                kinds.add(type);
            }
            entryKind[i] = k;
        }
    }

    /** Forgets what is kept only for the length of a session. Progress already stored is not touched. */
    void forget(UUID player) {
        pendingLook.forget(player);
        openSets.remove(player);
    }

    /** How many players have something half-counted, for diagnostics. */
    int playersWithPendingLooks() {
        return pendingLook.players();
    }

    /**
     * The observation tasks this player could progress, worked out every few ticks and not on every one: deciding whether
     * a quest can progress walks its dependencies, which for a large book was done for every observation task of every
     * player on every tick. A task that was finished or whose quest was completed since is still skipped at once by the
     * caller; one that has just become available starts counting within the refresh interval.
     */
    private Entry[] openObservations(EntityPlayerMP player, TeamProgress team) {
        UUID id = player.getUniqueID();
        OpenSet have = openSets.get(id);
        int refresh = QuestLimits.current().observationRefreshTicks;
        if (have != null && have.generation() == generation && Math.abs(player.ticksExisted - have.tick()) < refresh) {
            return have.tasks();
        }
        List<Entry> open = new ArrayList<>();
        for (Entry e : observations) {
            if (open(team, e) && MatchKind.fromObservation(e.task().params().getString("observation_type", "block")) != null) {
                open.add(e);
            }
        }
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (Entry e : open) {
            keep.add(e.task().id());
        }
        pendingLook.retainOnly(id, keep);
        Entry[] out = open.toArray(new Entry[0]);
        openSets.put(id, new OpenSet(player.ticksExisted, generation, out));
        return out;
    }

    private int detectionDelay() {
        return Math.max(1, quests.book().settings.getInt("detection_delay", 20));
    }

    private boolean open(TeamProgress team, Entry e) {
        return !team.isCompleted(e.quest().id)
                && !QuestRules.taskDone(team, e.task())
                && QuestRules.canProgress(quests.book(), team, e.quest());
    }

    /** Counts the ticks the player spends looking at an observation target; runs every tick, not every detection delay. */
    private void tickObservations(EntityPlayerMP player) {
        if (observations.isEmpty()) {
            return;
        }
        TeamProgress team = quests.progressOf(player);
        UUID id = player.getUniqueID();
        Entry[] candidates = openObservations(player, team);
        if (candidates.length == 0) {
            return;
        }
        Look seenBlock = null;
        Look seenEntity = null;
        Look seenLiquid = null;
        for (Entry e : candidates) {
            Task t = e.task();
            String key = t.id();
            if (team.isCompleted(e.quest().id) || QuestRules.taskDone(team, t)) {
                pendingLook.remove(id, key);
                continue;
            }
            MatchKind kind = MatchKind.fromObservation(t.params().getString("observation_type", "block"));
            if (kind == null) {
                continue;
            }
            boolean lookEntity = kind.entity();
            String wantedLook = t.params().getString("to_observe", "");
            // A liquid is only seen by a task that names one; other block tasks keep looking through it.
            boolean liquid = kind == MatchKind.FLUID || kind == MatchKind.BLOCK && isLiquidBlock(wantedLook);
            Look seen;
            if (liquid) {
                seenLiquid = seenLiquid == null ? lookedAtLiquid(player) : seenLiquid;
                seen = seenLiquid;
            } else if (lookEntity) {
                seenEntity = seenEntity == null ? lookedAt(player, true) : seenEntity;
                seen = seenEntity;
            } else {
                seenBlock = seenBlock == null ? lookedAt(player, false) : seenBlock;
                seen = seenBlock;
            }
            boolean looking = !seen.id().isEmpty() && switch (kind) {
                case BLOCK -> liquid
                        ? BlockSpec.matchesLiquid(seen.id(), seen.meta(), wantedLook, t.params().getBool(MatchRules.IGNORE_METADATA, false))
                        : BlockSpec.matches(seen.id(), seen.meta(), wantedLook, t.params().getBool(MatchRules.IGNORE_METADATA, false));
                case ENTITY -> seen.id().equals(quests.idMap().entity(wantedLook));
                case FLUID -> fluidName(wantedLook).equals(seen.subject());
                default -> subjectMatches(kind, wantedLook, seen.subject());
            };
            // A liquid has no NBT, so Properties left over from another match type are not checked against it.
            looking = looking && (kind == MatchKind.FLUID || propertiesPass(t, seen.data()));
            int pending = pendingLook.get(id, key) + (looking ? 1 : 0);
            long have = team.taskProgress(t.id());
            boolean reached = have + pending >= t.maxProgress();
            if (pending > 0 && (reached || !looking || pending >= LOOK_COMMIT_TICKS)) {
                quests.setTaskProgress(player, t, have + pending);
                pending = 0;
            }
            pendingLook.put(id, key, pending);
        }
    }

    /** Whether the engine would take progress on this task: in a sequential quest only the first unfinished one counts. */
    private boolean inSequence(TeamProgress team, Quest q, Task t) {
        Task next = QuestRules.requiredNextTask(quests.book(), team, q);
        return next == null || next.id().equals(t.id());
    }

    private static final String PAUSED = "Quest progression is paused.";

    private boolean paused(EntityPlayerMP player) {
        return quests.isProgressionPaused(player.getUniqueID());
    }

    public void tick(EntityPlayerMP player) {
        if (paused(player)) {
            return;
        }
        tickObservations(player);
        TeamProgress team = quests.progressOf(player);
        int bookDelay = detectionDelay();
        // Kinds are polled at different rates; each kind's rate is looked up once per tick, not once per task.
        boolean[] kindDue = new boolean[kinds.size()];
        boolean anyDue = false;
        for (int k = 0; k < kindDue.length; k++) {
            kindDue[k] = player.ticksExisted % cadence.every(kinds.get(k), bookDelay) == 0;
            anyDue |= kindDue[k];
        }
        if (!anyDue) {
            return;
        }
        List<Entry> due = null;
        for (int i = 0; i < entryKind.length; i++) {
            if (kindDue[entryKind[i]]) {
                if (due == null) {
                    due = new ArrayList<>();
                }
                due.add(entries.get(i));
            }
        }
        if (due == null) {
            return;
        }
        for (Entry e : due) {
            if (!open(team, e)) {
                continue;
            }
            Task t = e.task();
            switch (t.type()) {
                case "custom": {
                    long have = team.taskProgress(t.id());
                    QuestEvents.CustomTaskCheck check = new QuestEvents.CustomTaskCheck(team.teamId(), player, t.id(), have, t.maxProgress());
                    MinecraftForge.EVENT_BUS.post(check);
                    if (check.getProgress() != have) {
                        quests.setTaskProgress(player, t, check.getProgress());
                    }
                    break;
                }
                case "item":
                    pollItem(player, t, e);
                    break;
                case "stat": {
                    net.minecraft.stats.StatBase stat = statOf(t.params().getString("stat", ""));
                    if (stat != null) {
                        quests.setTaskProgress(player, t, Math.min(t.maxProgress(), player.getStatFile().readStat(stat)));
                    }
                    break;
                }
                case "advancement": {

                    net.minecraft.server.MinecraftServer server = player.getServer();
                    String id = t.params().getString("advancement", "");
                    net.minecraft.advancements.Advancement adv = server == null || id.isEmpty() ? null
                            : server.getAdvancementManager().getAdvancement(new ResourceLocation(id));
                    if (adv != null) {
                        if (obtained(player.getAdvancements().getProgress(adv), Criteria.of(t.params()))) {
                            quests.setTaskProgress(player, t, 1);
                        }
                    }
                    break;
                }
                case "gamestage": {

                    String stage = t.params().getString("stage", "");
                    if (!stage.isEmpty() && Stages.has(player, stage)) {
                        quests.setTaskProgress(player, t, 1);
                    }
                    break;
                }
                case "dimension": {
                    var id = Names.dimensionId(t.params().getString("dimension", ""));
                    if (id.isPresent() && player.dimension == id.getAsInt()) {
                        quests.setTaskProgress(player, t, 1);
                    }
                    break;
                }
                case "location":
                    if (inLocation(player, t.params())) {
                        quests.setTaskProgress(player, t, 1);
                    }
                    break;
                case "biome": {
                    net.minecraft.world.biome.Biome wanted = net.minecraftforge.fml.common.registry.ForgeRegistries.BIOMES.getValue(
                            new net.minecraft.util.ResourceLocation(t.params().getString("biome", "minecraft:none")));
                    if (wanted != null && player.world.getBiome(player.getPosition()) == wanted) {
                        quests.setTaskProgress(player, t, 1);
                    }
                    break;
                }
                case "structure": {
                    if (player.world instanceof net.minecraft.world.WorldServer ws
                            && StructureProbe.inside(ws, t.params().getString("structure", ""), player.getPosition())) {
                        quests.setTaskProgress(player, t, 1);
                    }
                    break;
                }
                default:
                    break;
            }
        }
    }

    static net.minecraft.stats.StatBase statOf(String id) {
        String canonical = Stats.canonical(id);
        if (canonical == null) {
            return null;
        }
        switch (canonical) {
            case "mob_kills": return net.minecraft.stats.StatList.MOB_KILLS;
            case "player_kills": return net.minecraft.stats.StatList.PLAYER_KILLS;
            case "deaths": return net.minecraft.stats.StatList.DEATHS;
            case "jump": return net.minecraft.stats.StatList.JUMP;
            case "damage_dealt": return net.minecraft.stats.StatList.DAMAGE_DEALT;
            case "damage_taken": return net.minecraft.stats.StatList.DAMAGE_TAKEN;
            case "play_one_minute": return net.minecraft.stats.StatList.PLAY_ONE_MINUTE;
            case "time_since_death": return net.minecraft.stats.StatList.TIME_SINCE_DEATH;
            case "sneak_time": return net.minecraft.stats.StatList.SNEAK_TIME;
            case "leave_game": return net.minecraft.stats.StatList.LEAVE_GAME;
            case "drop": return net.minecraft.stats.StatList.DROP;
            case "walk_one_cm": return net.minecraft.stats.StatList.WALK_ONE_CM;
            case "sprint_one_cm": return net.minecraft.stats.StatList.SPRINT_ONE_CM;
            case "crouch_one_cm": return net.minecraft.stats.StatList.CROUCH_ONE_CM;
            case "swim_one_cm": return net.minecraft.stats.StatList.SWIM_ONE_CM;
            case "dive_one_cm": return net.minecraft.stats.StatList.DIVE_ONE_CM;
            case "fall_one_cm": return net.minecraft.stats.StatList.FALL_ONE_CM;
            case "climb_one_cm": return net.minecraft.stats.StatList.CLIMB_ONE_CM;
            case "fly_one_cm": return net.minecraft.stats.StatList.FLY_ONE_CM;
            case "aviate_one_cm": return net.minecraft.stats.StatList.AVIATE_ONE_CM;
            case "boat_one_cm": return net.minecraft.stats.StatList.BOAT_ONE_CM;
            case "horse_one_cm": return net.minecraft.stats.StatList.HORSE_ONE_CM;
            case "minecart_one_cm": return net.minecraft.stats.StatList.MINECART_ONE_CM;
            case "pig_one_cm": return net.minecraft.stats.StatList.PIG_ONE_CM;
            case "animals_bred": return net.minecraft.stats.StatList.ANIMALS_BRED;
            case "fish_caught": return net.minecraft.stats.StatList.FISH_CAUGHT;
            case "junk_fished": return FishingStats.JUNK_FISHED;
            case "treasure_fished": return FishingStats.TREASURE_FISHED;
            case "talked_to_villager": return net.minecraft.stats.StatList.TALKED_TO_VILLAGER;
            case "traded_with_villager": return net.minecraft.stats.StatList.TRADED_WITH_VILLAGER;
            case "cake_slices_eaten": return net.minecraft.stats.StatList.CAKE_SLICES_EATEN;
            case "cauldron_filled": return net.minecraft.stats.StatList.CAULDRON_FILLED;
            case "cauldron_used": return net.minecraft.stats.StatList.CAULDRON_USED;
            case "armor_cleaned": return net.minecraft.stats.StatList.ARMOR_CLEANED;
            case "banner_cleaned": return net.minecraft.stats.StatList.BANNER_CLEANED;
            case "item_enchanted": return net.minecraft.stats.StatList.ITEM_ENCHANTED;
            case "record_played": return net.minecraft.stats.StatList.RECORD_PLAYED;
            case "noteblock_played": return net.minecraft.stats.StatList.NOTEBLOCK_PLAYED;
            case "noteblock_tuned": return net.minecraft.stats.StatList.NOTEBLOCK_TUNED;
            case "flower_potted": return net.minecraft.stats.StatList.FLOWER_POTTED;
            case "sleep_in_bed": return net.minecraft.stats.StatList.SLEEP_IN_BED;
            case "chest_opened": return net.minecraft.stats.StatList.CHEST_OPENED;
            case "enderchest_opened": return net.minecraft.stats.StatList.ENDERCHEST_OPENED;
            case "shulker_box_opened": return net.minecraft.stats.StatList.OPEN_SHULKER_BOX;
            case "trapped_chest_triggered": return net.minecraft.stats.StatList.TRAPPED_CHEST_TRIGGERED;
            case "furnace_interaction": return net.minecraft.stats.StatList.FURNACE_INTERACTION;
            case "crafting_table_interaction": return net.minecraft.stats.StatList.CRAFTING_TABLE_INTERACTION;
            case "brewingstand_interaction": return net.minecraft.stats.StatList.BREWINGSTAND_INTERACTION;
            case "beacon_interaction": return net.minecraft.stats.StatList.BEACON_INTERACTION;
            case "dropper_inspected": return net.minecraft.stats.StatList.DROPPER_INSPECTED;
            case "hopper_inspected": return net.minecraft.stats.StatList.HOPPER_INSPECTED;
            case "dispenser_inspected": return net.minecraft.stats.StatList.DISPENSER_INSPECTED;
            default: return null;
        }
    }

    public static net.minecraft.nbt.NBTTagCompound fluidNbt(DataNode.Compound p) {
        if (!(p.get("fluid") instanceof DataNode.Compound f) || f.getCompound("nbt").entries().isEmpty()) {
            return null;
        }
        try {
            return net.minecraft.nbt.JsonToNBT.getTagFromJson(com.levviata.reflib.api.data.Snbt.printCompact(f.getCompound("nbt")));
        } catch (net.minecraft.nbt.NBTException | RuntimeException ex) {
            return null;
        }
    }

    public static String fluidNameOf(DataNode.Compound p) {
        DataNode f = p.get("fluid");
        String name = f instanceof DataNode.Compound c ? c.getString("fluid", "") : f instanceof DataNode.Str s ? s.value() : "";
        return name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
    }

    private String submitFluid(EntityPlayerMP player, Task t) {
        TeamProgress team = quests.progressOf(player);
        Quest q = quests.book().questOfTask(t.id());
        if (team.isCompleted(q.id) || QuestRules.taskDone(team, t)) {
            return "Already done.";
        }
        if (!QuestRules.canProgress(quests.book(), team, q) || !QuestRules.dependenciesMet(quests.book(), team, q)) {
            return "That quest isn't available yet.";
        }
        if (!inSequence(team, q, t)) {
            return "Finish the earlier tasks of that quest first.";
        }
        String fluid = fluidNameOf(t.params());
        net.minecraft.nbt.NBTTagCompound wantedNbt = fluidNbt(t.params());
        NbtMode mode = NbtMode.of(t.params());
        long need = t.maxProgress() - team.taskProgress(t.id());
        long taken = 0;
        boolean wouldNotPart = false;
        for (int i = 0; i < player.inventory.mainInventory.size() && taken < need; i++) {
            while (taken < need) {
                ItemStack stack = player.inventory.mainInventory.get(i);
                if (stack.isEmpty()) {
                    break;
                }
                ItemStack one = stack.copy();
                one.setCount(1);
                net.minecraftforge.fluids.capability.IFluidHandlerItem handler = net.minecraftforge.fluids.FluidUtil.getFluidHandler(one);
                net.minecraftforge.fluids.FluidStack contained = handler == null ? null : net.minecraftforge.fluids.FluidUtil.getFluidContained(one);
                if (contained == null || contained.getFluid() == null || !contained.getFluid().getName().equals(fluid)) {
                    break;
                }
                if (!mode.test(wantedNbt, contained.tag)) {
                    break;
                }
                net.minecraftforge.fluids.FluidStack drained = handler.drain((int) Math.min(contained.amount, need - taken), true);
                // A bucket only empties whole: take it all and give back a partly filled one with the rest.
                ItemStack rest = ItemStack.EMPTY;
                int wanted = (int) Math.min(contained.amount, need - taken);
                if ((drained == null || drained.amount <= 0) && contained.amount > wanted
                        && com.levviata.reflibquests.PartialBucketItem.isBucket(one)) {
                    drained = handler.drain(contained.amount, true);
                    if (drained != null && drained.amount == contained.amount) {
                        rest = com.levviata.reflibquests.PartialBucketItem.of(
                                new net.minecraftforge.fluids.FluidStack(contained, contained.amount - wanted));
                    }
                }
                if (drained == null || drained.amount <= 0) {
                    wouldNotPart |= contained.amount > need - taken;
                    break;
                }
                taken += Math.min(drained.amount, need - taken);
                ItemStack result = rest.isEmpty() ? handler.getContainer() : rest;
                if (stack.getCount() == 1) {
                    player.inventory.mainInventory.set(i, result);
                } else {
                    stack.shrink(1);
                    if (!player.inventory.addItemStackToInventory(result)) {
                        player.dropItem(result, false);
                    }
                }
            }
        }
        if (taken == 0) {
            return wouldNotPart ? "Your container holds more than the " + need + " mB still needed and can't be partly emptied."
                    : "You aren't carrying a container with that fluid.";
        }
        quests.addTaskProgress(player, t, taken);
        player.inventoryContainer.detectAndSendChanges();
        return "Handed in " + taken + " mB.";
    }

    /** True when every wanted criterion is obtained; with none wanted, when the whole advancement is done. */
    private static boolean obtained(net.minecraft.advancements.AdvancementProgress progress, List<String> wanted) {
        if (wanted.isEmpty()) {
            return progress.isDone();
        }
        for (String name : wanted) {
            net.minecraft.advancements.CriterionProgress cp = progress.getCriterionProgress(name);
            if (cp == null || !cp.isObtained()) {
                return false;
            }
        }
        return true;
    }

    static String structureName(String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        if (id.contains(":") && !id.startsWith("minecraft:")) {
            return "";
        }
        switch (path) {
            case "village":
                return "Village";
            case "mineshaft":
                return "Mineshaft";
            case "stronghold":
                return "Stronghold";
            case "fortress":
            case "nether_fortress":
                return "Fortress";
            case "mansion":
            case "woodland_mansion":
                return "Mansion";
            case "monument":
            case "ocean_monument":
                return "Monument";
            case "desert_pyramid":
            case "jungle_pyramid":
            case "jungle_temple":
            case "desert_temple":
            case "igloo":
            case "swamp_hut":
                return "Temple";
            case "end_city":
                return "EndCity";
            default:
                return "";
        }
    }

    private static boolean screenOnly(Task t) {
        return t.params().getBool("task_screen_only", false);
    }

    public boolean consumes(Task t) {
        DataNode n = t.params().get("consume_items");
        if (n != null) {
            return t.params().getBool("consume_items", false);
        }
        boolean fallback = quests.book().settings.getBool("default_consume_items", false);
        com.levviata.reflibquests.model.Definitions.Quest owner = quests.book().questOfTask(t.id());
        com.levviata.reflibquests.model.Definitions.Chapter in = owner == null ? null : quests.book().chapterOf(owner.id);
        return in == null ? fallback : in.defaultConsumeItems.resolve(fallback);
    }

    private void pollItem(EntityPlayerMP player, Task t, Entry e) {
        if (screenOnly(t) || consumes(t) || t.params().getBool("only_from_crafting", false)) {
            return;
        }
        if (ItemEntries.multi(t.params())) {
            pollEntries(player, t);
            return;
        }
        List<ItemResolver.Resolved> set = ItemSet.resolveAll(t.params().get("item"), quests.idMap());
        if (set.isEmpty()) {
            return;
        }
        quests.setTaskProgress(player, t, Math.min(t.maxProgress(), countItems(player, set, MatchRules.of(t.params()))));
    }

    /** A task with an Item List that does not consume: an entry is full while the inventory holds what it needs. */
    private void pollEntries(EntityPlayerMP player, Task t) {
        List<ItemSet.Slot> slots = ItemSet.slots(t.params(), quests.idMap());
        TeamProgress team = quests.progressOf(player);
        MatchRules rules = MatchRules.of(t.params());
        long sig = ItemEntries.signature(t.params());
        boolean changed = false;
        int full = 0;
        for (int i = 0; i < slots.size(); i++) {
            ItemSet.Slot slot = slots.get(i);
            long have = slot.items().isEmpty() ? 0 : Math.min(slot.required(), countItems(player, slot.items(), rules));
            changed |= team.setEntryProgress(t.id(), i, have, sig);
            if (have >= slot.required()) {
                full++;
            }
        }
        if (changed) {
            quests.markDirty(team.teamId());
        }
        quests.setTaskProgress(player, t, Math.min(t.maxProgress(), full));
    }

    /** Hands in what a task with an Item List still needs of one entry, or of every entry in turn when {@code only} is -1. */
    private String submitEntries(EntityPlayerMP player, Task t, TeamProgress team, int only) {
        List<ItemSet.Slot> slots = ItemSet.slots(t.params(), quests.idMap());
        if (only >= slots.size()) {
            return "That entry does not exist.";
        }
        MatchRules rules = MatchRules.of(t.params());
        long sig = ItemEntries.signature(t.params());
        long target = t.maxProgress();
        long takenTotal = 0;
        for (int i = 0; i < slots.size(); i++) {
            if (only >= 0 && i != only) {
                continue;
            }
            ItemSet.Slot slot = slots.get(i);
            long have = team.entryProgress(t.id(), i, sig);
            if (slot.items().isEmpty() || have >= slot.required() || fullEntries(slots, team, t, sig) >= target) {
                continue;
            }
            long taken = 0;
            long need = slot.required() - have;
            for (int s = 0; s < player.inventory.mainInventory.size() && taken < need; s++) {
                ItemStack stack = player.inventory.mainInventory.get(s);
                if (ItemSet.matches(slot.items(), stack, rules)) {
                    int take = (int) Math.min(stack.getCount(), need - taken);
                    stack.shrink(take);
                    taken += take;
                }
            }
            if (taken > 0) {
                team.setEntryProgress(t.id(), i, have + taken, sig);
                takenTotal += taken;
            }
        }
        if (takenTotal == 0) {
            return "You don't have the items.";
        }
        quests.markDirty(team.teamId());
        quests.setTaskProgress(player, t, Math.min(target, fullEntries(slots, team, t, sig)));
        return "Handed in " + takenTotal + " item(s).";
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

    private static long countItems(EntityPlayerMP player, List<ItemResolver.Resolved> set, MatchRules rules) {
        long n = 0;
        for (int i = 0; i < player.inventory.mainInventory.size(); i++) {
            ItemStack s = player.inventory.mainInventory.get(i);
            if (ItemSet.matches(set, s, rules)) {
                n += s.getCount();
            }
        }
        return n;
    }

    private static boolean inLocation(EntityPlayerMP player, DataNode.Compound p) {
        var dim = Names.dimensionId(p.getString("dimension", "minecraft:overworld"));
        if (!p.getBool("ignore_dimension", false) && (dim.isEmpty() || dim.getAsInt() != player.dimension)) {
            return false;
        }
        var pos = p.getList("position");
        var size = p.getList("size");
        if (pos.size() != 3 || size.size() != 3) {
            return false;
        }
        double[] min = new double[3];
        double[] max = new double[3];
        for (int i = 0; i < 3; i++) {
            if (!(pos.get(i) instanceof DataNode.Int a) || !(size.get(i) instanceof DataNode.Int s)) {
                return false;
            }
            min[i] = a.value();
            max[i] = a.value() + Math.max(1, s.value());
        }
        return player.posX >= min[0] && player.posX < max[0] && player.posY >= min[1] && player.posY < max[1]
                && player.posZ >= min[2] && player.posZ < max[2];
    }

    /**
     * Registry name of the block, or of the nearest entity when {@code entity} is set, the player is looking at within
     * 6 blocks. An entity behind a block does not count. Empty when there is none.
     */
    private static Look lookedAt(EntityPlayerMP player, boolean entity) {
        net.minecraft.util.math.RayTraceResult hit = solidHit(player);
        boolean blockHit = hit != null && hit.typeOfHit == net.minecraft.util.math.RayTraceResult.Type.BLOCK;
        if (!entity) {
            if (!blockHit) {
                return Look.NONE;
            }
            net.minecraft.block.state.IBlockState state = player.world.getBlockState(hit.getBlockPos());
            net.minecraft.util.ResourceLocation seen = state.getBlock().getRegistryName();
            return seen == null ? Look.NONE
                    : new Look(seen.toString(), state.getBlock().getMetaFromState(state), () -> blockEntityData(player.world, hit.getBlockPos()),
                            player.world.getTileEntity(hit.getBlockPos()));
        }
        net.minecraft.util.math.Vec3d eye = player.getPositionEyes(1.0f);
        net.minecraft.util.math.Vec3d look = player.getLook(1.0f);
        net.minecraft.util.math.Vec3d end = eye.add(look.x * 6.0, look.y * 6.0, look.z * 6.0);
        double nearest = blockHit ? eye.distanceTo(hit.hitVec) : 6.0;
        net.minecraft.entity.Entity best = null;
        for (net.minecraft.entity.Entity e : player.world.getEntitiesWithinAABBExcludingEntity(player,
                player.getEntityBoundingBox().expand(look.x * 6.0, look.y * 6.0, look.z * 6.0).grow(1.0))) {
            if (!e.canBeCollidedWith()) {
                continue;
            }
            net.minecraft.util.math.AxisAlignedBB box = e.getEntityBoundingBox().grow(e.getCollisionBorderSize());
            net.minecraft.util.math.RayTraceResult r = box.calculateIntercept(eye, end);
            double d = box.contains(eye) ? 0.0 : r == null ? -1.0 : eye.distanceTo(r.hitVec);
            if (d >= 0.0 && d < nearest) {
                best = e;
                nearest = d;
            }
        }
        ResourceLocation key = best == null ? null : EntityList.getKey(best);
        if (key == null) {
            return Look.NONE;
        }
        net.minecraft.entity.Entity found = best;
        return new Look(key.toString(), 0, () -> found.writeToNBT(new net.minecraft.nbt.NBTTagCompound()), found);
    }

    /** A fluid's registry name without the {@code minecraft:} some ids carry. */
    static String fluidName(String value) {
        String name = value.strip();
        return name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
    }

    /** The block trace within 6 blocks that passes through liquids. {@code Entity.rayTrace} does the same, on the client only. */
    private static net.minecraft.util.math.RayTraceResult solidHit(EntityPlayerMP player) {
        net.minecraft.util.math.Vec3d eye = player.getPositionEyes(1.0f);
        net.minecraft.util.math.Vec3d look = player.getLook(1.0f);
        return player.world.rayTraceBlocks(eye, eye.add(look.x * 6.0, look.y * 6.0, look.z * 6.0), false, false, true);
    }

    private static boolean isLiquidBlock(String spec) {
        String id = BlockSpec.idOf(spec);
        if (id.isEmpty()) {
            return false;
        }
        net.minecraft.block.Block block = net.minecraftforge.fml.common.registry.ForgeRegistries.BLOCKS.getValue(new ResourceLocation(id));
        return isLiquid(block);
    }

    private static boolean isLiquid(net.minecraft.block.Block block) {
        return block instanceof net.minecraft.block.BlockLiquid || block instanceof net.minecraftforge.fluids.IFluidBlock;
    }

    /** The first liquid, still or flowing, within 6 blocks and in front of any solid block. */
    private static Look lookedAtLiquid(EntityPlayerMP player) {
        net.minecraft.util.math.Vec3d eye = player.getPositionEyes(1.0f);
        net.minecraft.util.math.Vec3d look = player.getLook(1.0f);
        net.minecraft.util.math.RayTraceResult solid = solidHit(player);
        double max = solid != null && solid.typeOfHit == net.minecraft.util.math.RayTraceResult.Type.BLOCK
                ? eye.distanceTo(solid.hitVec) : 6.0;
        int[] cell = FluidRay.first(eye.x, eye.y, eye.z, look.x, look.y, look.z, max,
                (x, y, z) -> liquidIn(player.world, new net.minecraft.util.math.BlockPos(x, y, z)));
        if (cell == null) {
            return Look.NONE;
        }
        net.minecraft.block.state.IBlockState state = player.world.getBlockState(new net.minecraft.util.math.BlockPos(cell[0], cell[1], cell[2]));
        net.minecraft.block.Block block = state.getBlock();
        ResourceLocation key = block.getRegistryName();
        if (key == null) {
            return Look.NONE;
        }
        net.minecraftforge.fluids.Fluid fluid;
        if (block instanceof net.minecraftforge.fluids.IFluidBlock forge) {
            fluid = forge.getFluid();
        } else {
            net.minecraft.block.Block still = block == net.minecraft.init.Blocks.FLOWING_WATER ? net.minecraft.init.Blocks.WATER
                    : block == net.minecraft.init.Blocks.FLOWING_LAVA ? net.minecraft.init.Blocks.LAVA : block;
            fluid = net.minecraftforge.fluids.FluidRegistry.lookupFluidForBlock(still);
        }
        return new Look(key.toString(), block.getMetaFromState(state), () -> null, fluid == null ? null : fluid.getName());
    }

    /** How much of the block at {@code pos} its liquid fills, or null when it holds none. */
    private static double[] liquidIn(net.minecraft.world.World world, net.minecraft.util.math.BlockPos pos) {
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        net.minecraft.block.Block block = state.getBlock();
        if (block instanceof net.minecraftforge.fluids.IFluidBlock forge) {
            // Negative for fluids lighter than air, which fill their block from the top.
            double full = forge.getFilledPercentage(world, pos);
            if (world.getBlockState(pos.up()).getBlock() == block && full > 0) {
                return new double[] {0, 1};
            }
            return full >= 0 ? new double[] {0, Math.min(1, full)} : new double[] {Math.max(0, 1 + full), 1};
        }
        if (block instanceof net.minecraft.block.BlockLiquid) {
            if (world.getBlockState(pos.up()).getMaterial() == state.getMaterial()) {
                return new double[] {0, 1};
            }
            return new double[] {0, 1 - net.minecraft.block.BlockLiquid.getLiquidHeightPercent(state.getValue(net.minecraft.block.BlockLiquid.LEVEL))};
        }
        return null;
    }

    /** What a player is looking at. {@code subject} is the block entity or the entity itself, null when there is none. */
    private record Look(String id, int meta, java.util.function.Supplier<net.minecraft.nbt.NBTTagCompound> data, Object subject) {

        static final Look NONE = new Look("", 0, () -> null, null);
    }

    /** Block Entity ID, Block Entity Class and Entity Class: whether the block entity or entity is what the task names. */
    private static boolean subjectMatches(MatchKind kind, String wanted, Object subject) {
        String name = wanted.strip();
        if (kind == MatchKind.BLOCK_ENTITY) {
            if (!(subject instanceof net.minecraft.tileentity.TileEntity tile)) {
                return false;
            }
            ResourceLocation key = net.minecraft.tileentity.TileEntity.getKey(tile.getClass());
            return key != null && key.toString().equals(name);
        }
        boolean fits = kind == MatchKind.BLOCK_ENTITY_CLASS ? subject instanceof net.minecraft.tileentity.TileEntity
                : subject instanceof net.minecraft.entity.Entity;
        if (!fits) {
            return false;
        }
        for (Class<?> c = subject.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** The saved data of the block entity at a position, or null when the block has none. */
    public static net.minecraft.nbt.NBTTagCompound blockEntityData(net.minecraft.world.World world, net.minecraft.util.math.BlockPos pos) {
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        return tile == null ? null : tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
    }

    private static boolean propertiesPass(Task t, java.util.function.Supplier<net.minecraft.nbt.NBTTagCompound> data) {
        return NbtMode.of(t.params()).testProperties(t.params().getString(NbtMode.PROPERTIES, ""), data);
    }

    public void onInteract(EntityPlayerMP player, boolean entity, String name, int meta,
            java.util.function.Supplier<net.minecraft.nbt.NBTTagCompound> data, Object subject) {
        TeamProgress team = quests.progressOf(player);
        for (Entry e : new ArrayList<>(entries)) {
            if (!e.task().type().equals("interaction") || !open(team, e)) {
                continue;
            }
            String type = e.task().params().getString("interaction_type", "block");
            String match = e.task().params().getString("to_interact", "");
            MatchKind kind = MatchKind.fromInteraction(type);
            if (kind == null || kind.entity() != entity) {
                continue;
            }
            int bracket = match.indexOf('[');
            String wanted = bracket >= 0 ? match.substring(0, bracket) : match;
            boolean ignoreMeta = e.task().params().getBool(MatchRules.IGNORE_METADATA, false);
            boolean hit = switch (kind) {
                case BLOCK -> BlockSpec.idOf(wanted).equals("minecraft:air") || BlockSpec.matches(name, meta, wanted, ignoreMeta);
                case ENTITY -> quests.idMap().entity(wanted).equals(name);
                default -> subjectMatches(kind, match, subject);
            };
            if (hit && propertiesPass(e.task(), data)) {
                quests.setTaskProgress(player, e.task(), 1);
            }
        }
    }

    /** Hard stop for the drain loop, so a battery that always answers never freezes the server thread. */
    private static final int DRAIN_LOOP_LIMIT = 1_000_000;

    private static final class Battery {
        final net.minecraftforge.energy.IEnergyStorage storage;
        final int max;
        final int stored;

        Battery(net.minecraftforge.energy.IEnergyStorage storage) {
            this.storage = storage;
            this.max = storage.getMaxEnergyStored();
            this.stored = storage.getEnergyStored();
        }
    }

    /**
     * Batteries in the order they get drained: biggest max capacity first, and among equally big ones the fullest.
     */
    private static java.util.List<Battery> batteriesByPriority(EntityPlayerMP player) {
        java.util.List<Battery> found = new java.util.ArrayList<>();
        for (int i = 0; i < player.inventory.mainInventory.size(); i++) {
            ItemStack stack = player.inventory.mainInventory.get(i);
            if (stack.isEmpty() || stack.getCount() != 1) {
                continue;
            }
            net.minecraftforge.energy.IEnergyStorage storage = stack.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
            if (storage == null || !storage.canExtract()) {
                continue;
            }
            Battery candidate = new Battery(storage);
            if (candidate.stored > 0) {
                found.add(candidate);
            }
        }
        found.sort((x, y) -> x.max != y.max ? Integer.compare(y.max, x.max) : Integer.compare(y.stored, x.stored));
        return found;
    }

    private String submitEnergy(EntityPlayerMP player, Task t) {
        TeamProgress team = quests.progressOf(player);
        Quest q = quests.book().questOfTask(t.id());
        if (team.isCompleted(q.id) || QuestRules.taskDone(team, t)) {
            return "Already done.";
        }
        if (!QuestRules.canProgress(quests.book(), team, q) || !QuestRules.dependenciesMet(quests.book(), team, q)) {
            return "That quest isn't available yet.";
        }
        if (!inSequence(team, q, t)) {
            return "Finish the earlier tasks of that quest first.";
        }
        long need = t.maxProgress() - team.taskProgress(t.id());
        java.util.List<Battery> batteries = batteriesByPriority(player);
        if (batteries.isEmpty()) {
            return "You aren't carrying an item with stored energy.";
        }
        boolean drainAll = t.drainMax();
        // Without Submit All Energy a hand-in is one Max Input Rate chunk in total, however many batteries it takes.
        long goal = drainAll ? need : Math.min(need, t.maxInput());
        long taken = 0;
        for (Battery battery : batteries) {
            if (taken >= goal) {
                break;
            }
            if (drainAll) {
                // One extractEnergy call is capped by the battery's own transfer rate, so keep pulling
                // from this battery until it is dry or the task is covered, then move on to the next one.
                for (int n = 0; n < DRAIN_LOOP_LIMIT && taken < goal; n++) {
                    int got = battery.storage.extractEnergy((int) Math.min(Integer.MAX_VALUE, goal - taken), false);
                    if (got <= 0) {
                        break;
                    }
                    taken += got;
                }
            } else {
                taken += battery.storage.extractEnergy((int) Math.min(Integer.MAX_VALUE, goal - taken), false);
            }
        }
        if (taken <= 0) {
            return "You aren't carrying an item with stored energy.";
        }
        quests.addTaskProgress(player, t, taken);
        player.inventoryContainer.detectAndSendChanges();
        return "Handed in " + taken + " FE.";
    }

    public void onKill(EntityPlayerMP killer, EntityLivingBase victim) {
        ResourceLocation key = EntityList.getKey(victim);
        if (key == null) {
            return;
        }
        TeamProgress team = quests.progressOf(killer);
        for (Entry e : new ArrayList<>(entries)) {
            if (!e.task().type().equals("kill") || !open(team, e)) {
                continue;
            }
            DataNode.Compound tp = e.task().params();
            String entityId = tp.getString("entity", "");
            if (entityId.isEmpty()) {
                entityId = "minecraft:zombie";
            }
            if (!quests.idMap().entity(entityId).equals(key.toString())) {
                continue;
            }
            String name = tp.getString("custom_name", "");
            if (!name.isEmpty() && !name.equals(victim.getCustomNameTag())) {
                continue;
            }
            String filter = tp.getString("nbt_filter", "");
            NbtMode mode = NbtMode.of(tp);
            if (!filter.isEmpty() && mode != NbtMode.IGNORE) {
                try {
                    net.minecraft.nbt.NBTTagCompound wantedNbt = net.minecraft.nbt.JsonToNBT.getTagFromJson(filter);
                    if (!mode.testFilter(wantedNbt, victim.writeToNBT(new net.minecraft.nbt.NBTTagCompound()))) {
                        continue;
                    }
                } catch (net.minecraft.nbt.NBTException ex) {
                    continue;
                }
            }
            quests.addTaskProgress(killer, e.task(), 1);
        }
    }

    public void onCraft(EntityPlayerMP player, ItemStack crafted) {
        if (paused(player)) {
            return;
        }
        TeamProgress team = quests.progressOf(player);
        for (Entry e : new ArrayList<>(entries)) {
            Task t = e.task();
            if (!t.type().equals("item") || !t.params().getBool("only_from_crafting", false) || screenOnly(t) || consumes(t) || !open(team, e)) {
                continue;
            }
            if (ItemEntries.multi(t.params())) {
                craftEntries(player, t, team, crafted);
                continue;
            }
            List<ItemResolver.Resolved> set = ItemSet.resolveAll(t.params().get("item"), quests.idMap());
            if (!set.isEmpty() && ItemSet.matches(set, crafted, MatchRules.of(t.params()))) {
                quests.addTaskProgress(player, t, crafted.getCount());
            }
        }
    }

    /** A crafted stack counts for every entry it fits that is not full yet, until enough entries are. */
    private void craftEntries(EntityPlayerMP player, Task t, TeamProgress team, ItemStack crafted) {
        List<ItemSet.Slot> slots = ItemSet.slots(t.params(), quests.idMap());
        MatchRules rules = MatchRules.of(t.params());
        long sig = ItemEntries.signature(t.params());
        boolean changed = false;
        for (int i = 0; i < slots.size(); i++) {
            ItemSet.Slot slot = slots.get(i);
            long have = team.entryProgress(t.id(), i, sig);
            if (!slot.items().isEmpty() && have < slot.required() && ItemSet.matches(slot.items(), crafted, rules)) {
                changed |= team.setEntryProgress(t.id(), i, Math.min(slot.required(), have + crafted.getCount()), sig);
            }
        }
        if (changed) {
            quests.markDirty(team.teamId());
            quests.setTaskProgress(player, t, Math.min(t.maxProgress(), fullEntries(slots, team, t, sig)));
        }
    }

    public void onAdvancement(EntityPlayerMP player, ResourceLocation advancement) {
        TeamProgress team = quests.progressOf(player);
        for (Entry e : new ArrayList<>(entries)) {
            // Tasks limited to some criteria are left to the regular check, which looks at each of them.
            if (e.task().type().equals("advancement") && open(team, e) && Criteria.of(e.task().params()).isEmpty()
                    && advancement.toString().equals(e.task().params().getString("advancement", ""))) {
                quests.setTaskProgress(player, e.task(), 1);
            }
        }
    }

    public String check(EntityPlayerMP player, String taskId) {
        if (paused(player)) {
            return PAUSED;
        }
        Task t = quests.book().task(taskId);
        if (t == null || !t.type().equals("checkmark")) {
            return "No checkmark task '" + taskId + "'.";
        }
        TeamProgress team = quests.progressOf(player);
        Quest q = quests.book().questOfTask(taskId);
        if (team.isCompleted(q.id) || QuestRules.taskDone(team, t)) {
            return "Already done.";
        }
        if (!QuestRules.canProgress(quests.book(), team, q) || !QuestRules.dependenciesMet(quests.book(), team, q)) {
            return "That quest isn't available yet.";
        }
        if (!inSequence(team, q, t)) {
            return "Finish the earlier tasks of that quest first.";
        }
        quests.setTaskProgress(player, t, 1);
        return QuestRules.taskDone(quests.progressOf(player), t) ? "Checked." : "You can't do that task yet.";
    }

    private String submitExperience(EntityPlayerMP player, Task t) {
        TeamProgress team = quests.progressOf(player);
        Quest q = quests.book().questOfTask(t.id());
        if (team.isCompleted(q.id) || QuestRules.taskDone(team, t)) {
            return "Already done.";
        }
        if (!QuestRules.canProgress(quests.book(), team, q) || !QuestRules.dependenciesMet(quests.book(), team, q)) {
            return "That quest isn't available yet.";
        }
        if (!inSequence(team, q, t)) {
            return "Finish the earlier tasks of that quest first.";
        }
        boolean points = t.params().getBool("points", false);
        long need = t.maxProgress() - team.taskProgress(t.id());
        long have = points ? player.experienceTotal : player.experienceLevel;
        long take = Math.min(need, have);
        if (take <= 0) {
            return "You don't have enough experience.";
        }
        if (points) {
            player.addExperience((int) -take);
        } else {
            player.addExperienceLevel((int) -take);
        }
        quests.addTaskProgress(player, t, take);
        return "Handed in " + take + (points ? " XP point(s)." : " XP level(s).");
    }

    public String submit(EntityPlayerMP player, String taskId) {
        return submit(player, taskId, -1);
    }

    /** {@code entry} is the Item List entry to hand in, or -1 for all of them. */
    public String submit(EntityPlayerMP player, String taskId, int entry) {
        // Checked before anything is taken from the player.
        if (paused(player)) {
            return PAUSED;
        }
        Task t = quests.book().task(taskId);
        if (t != null && t.type().equals("xp")) {
            return submitExperience(player, t);
        }
        if (t != null && t.type().equals("fluid")) {
            return submitFluid(player, t);
        }
        if (t != null && t.type().equals("forge_energy")) {
            return submitEnergy(player, t);
        }
        if (t == null || !t.type().equals("item")) {
            return "No item task '" + taskId + "'.";
        }
        if (screenOnly(t)) {
            return "This task only takes items through a Task Screen.";
        }
        boolean multi = ItemEntries.multi(t.params());
        List<ItemResolver.Resolved> set = multi ? List.of() : ItemSet.resolveAll(t.params().get("item"), quests.idMap());
        if (!multi && set.isEmpty()) {
            return "This task's item doesn't exist in 1.12.2.";
        }
        TeamProgress team = quests.progressOf(player);
        Quest q = quests.book().questOfTask(taskId);
        if (team.isCompleted(q.id) || QuestRules.taskDone(team, t)) {
            return "Already done.";
        }
        if (!QuestRules.canProgress(quests.book(), team, q) || !QuestRules.dependenciesMet(quests.book(), team, q)) {
            return "That quest isn't available yet.";
        }
        if (!inSequence(team, q, t)) {
            return "Finish the earlier tasks of that quest first.";
        }
        if (multi) {
            return submitEntries(player, t, team, entry);
        }
        long need = t.maxProgress() - team.taskProgress(taskId);
        long taken = 0;
        MatchRules rules = MatchRules.of(t.params());
        for (int i = 0; i < player.inventory.mainInventory.size() && taken < need; i++) {
            ItemStack s = player.inventory.mainInventory.get(i);
            if (ItemSet.matches(set, s, rules)) {
                int take = (int) Math.min(s.getCount(), need - taken);
                s.shrink(take);
                taken += take;
            }
        }
        if (taken == 0) {
            return "You don't have the items.";
        }
        quests.addTaskProgress(player, t, taken);
        return "Handed in " + taken + " item(s).";
    }
}
