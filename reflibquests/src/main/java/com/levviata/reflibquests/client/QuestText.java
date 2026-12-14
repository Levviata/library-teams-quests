/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import javax.annotation.Nullable;

import net.minecraft.item.ItemStack;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.game.ItemResolver;
import com.levviata.reflibquests.io.Ids;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.Task;

final class QuestText {

    private QuestText() {}

    static String rawTitle(Quest q) {
        if (!q.title.isEmpty()) {
            return q.title;
        }
        String auto = autoTitle(q);
        if (auto.isEmpty() && q.tasks.isEmpty()) {
            return "Unnamed";
        }
        return auto.isEmpty() ? q.id : auto;
    }

    static String title(Quest q) {
        return com.levviata.reflibquests.text.RichText.toRainbowAware(rawTitle(q));
    }

    static String titlePlain(Quest q) {
        return com.levviata.reflibquests.text.RichText.toSectionCodes(rawTitle(q));
    }

    static String taskTitle(Task t) {
        Quest holder = new Quest("task-title");
        holder.tasks.add(t);
        return autoTitle(holder);
    }

    private static String autoTitle(Quest q) {
        return autoTitle(q, true);
    }

    private static String autoTitle(Quest q, boolean ownTitle) {
        if (q.tasks.isEmpty()) {
            return "";
        }
        Task t = q.tasks.get(0);
        String custom = t.params().getString("title", "");
        if (ownTitle && !custom.isEmpty()) {
            return custom;
        }
        switch (t.type()) {
            case "item": {
                DataNode spec = t.params().get("item");
                if (spec instanceof DataNode.Lst list) {
                    return listTitle(list);
                }
                java.util.List<ItemResolver.Resolved> set = setOf(spec);

                String amount = t.maxProgress() > 1 ? t.maxProgress() + "x " : "";
                if (!set.isEmpty()) {
                    return amount + set.get(0).toStack(1).getDisplayName();
                }
                String id = spec instanceof DataNode.Str s ? s.value() : spec instanceof DataNode.Compound c ? c.getString("id", "") : "";
                return amount + (id.equals(com.levviata.reflibquests.game.ItemSet.SMART_FILTER) ? "Any of these items" : pretty(id));
            }
            case "checkmark":
                return "Checkmark";
            case "kill":
                return "Kill: " + t.maxProgress() + "x " + entityName(t.params().getString("entity", ""));
            case "xp": {
                boolean points = t.params().getBool("points", false);
                net.minecraft.client.entity.EntityPlayerSP me = net.minecraft.client.Minecraft.getMinecraft().player;
                long have = me == null ? Long.MAX_VALUE : points ? me.experienceTotal : me.experienceLevel;
                return (points ? "XP: " : "XP Levels: ") + "\u00a7c" + t.maxProgress();
            }
            case "location":
                return "Location";
            case "fluid": {

                long mb = t.maxProgress();
                String fl = t.params().get("fluid") instanceof DataNode.Compound fc ? fc.getString("fluid", "") : "";
                net.minecraftforge.fluids.Fluid known = net.minecraftforge.fluids.FluidRegistry.getFluid(fl.isEmpty() ? "water" : fl.substring(fl.indexOf(':') + 1));
                String name = known == null ? titleCase(fl.isEmpty() ? "water" : fl) : known.getLocalizedName(new net.minecraftforge.fluids.FluidStack(known, 1000));
                return (mb % 1000 == 0 ? mb / 1000 + " B" : mb + " mB") + " of " + name;
            }
            case "stat":
                return titleCase(t.params().getString("stat", ""));
            case "dimension":
                return "Visit Dimension: \u00a72" + dimensionName(t.params().getString("dimension", ""));
            case "biome":
                return "Visit Biome: \u00a72" + t.params().getString("biome", "");
            case "observation":
                return "Observation: \u00a72" + t.params().getString("to_observe", "");
            case "gamestage":
                return "Stage: \u00a7e" + t.params().getString("stage", "");
            case "interaction":
                return "Interaction: " + t.params().getString("to_interact", "minecraft:air");
            case "forge_energy":
                return energy(t.maxProgress()) + " FE";
            case "advancement": {
                String adv = t.params().getString("advancement", "");
                String last = adv.contains("/") ? adv.substring(adv.lastIndexOf('/') + 1) : adv.contains(":") ? adv.substring(adv.indexOf(':') + 1) : adv;
                return "Advancement: \u00a7e" + (last.equals("root") ? titleCase(adv.contains(":") ? adv.substring(0, adv.indexOf(':')) : adv) : titleCase(last));
            }
            default:
                return pretty(t.type());
        }
    }

    private static String titleCase(String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        StringBuilder out = new StringBuilder();
        for (String word : path.split("[_ /]+")) {
            if (!word.isEmpty()) {
                out.append(out.length() > 0 ? " " : "").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return out.toString();
    }

    static boolean grantable(com.levviata.reflibquests.model.QuestBook book, com.levviata.reflibquests.model.Definitions.Reward r, int depth) {
        switch (r.type()) {
            case "item":
                return !setOf(r.params().get("item")).isEmpty();
            case "gamestage":
                return com.levviata.reflibquests.game.Stages.available();
            case "random":
            case "loot":
            case "all_table":
            case "choice": {
                if (depth > 3) {
                    return false;
                }
                com.levviata.reflibquests.model.Definitions.RewardTable table = book.tables().get(tableId(r));
                if (table == null) {
                    return false;
                }
                for (com.levviata.reflibquests.model.Definitions.WeightedReward w : table.entries) {
                    if (grantable(book, w.reward(), depth + 1)) {
                        return true;
                    }
                }
                return table.entries.isEmpty();
            }
            default:
                return true;
        }
    }

    /** The icon of what an Observation or Interaction task names: the block or the entity's egg, a chest for block entities, a name tag for entity classes. */
    @Nullable
    private static ItemStack matchIcon(@Nullable com.levviata.reflibquests.model.MatchKind kind, String match) {
        if (kind == null) {
            return blockIcon(match);
        }
        switch (kind) {
            case ENTITY:
                return entityEgg(match);
            case ENTITY_CLASS:
                return new ItemStack(net.minecraft.init.Items.NAME_TAG);
            case BLOCK_ENTITY:
            case BLOCK_ENTITY_CLASS:
                return new ItemStack(net.minecraft.init.Blocks.CHEST);
            case FLUID:
                return SelectorScreen.bucketOf(match.startsWith("minecraft:") ? match.substring("minecraft:".length()) : match);
            default:
                return blockIcon(match);
        }
    }

    /** The title an Item List gives its task: {@code [Dark Oak Sapling, x2 Iron Ore]}. An entry with a count of 1 shows no count. */
    static String listTitle(DataNode.Lst list) {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (DataNode entry : list.items()) {
            ItemStack s = stackOf(entry);
            long count = com.levviata.reflibquests.model.ItemEntries.entryCount(entry);
            String ore = com.levviata.reflibquests.model.OreLists.oreOf(entry);
            String name = ore != null ? ore : s != null ? s.getDisplayName() : entry instanceof DataNode.Compound c ? pretty(c.getString("id", "")) : "an unknown item";
            names.add((count > 1 ? "x" + count + " " : "") + name);
        }
        return "[" + String.join(", ", names) + "]";
    }

    static String itemName(@Nullable DataNode spec) {
        if (spec instanceof DataNode.Lst list) {
            return listTitle(list);
        }
        ItemStack s = stackOf(spec);
        if (s != null) {
            return s.getDisplayName();
        }
        String id = spec instanceof DataNode.Str str ? str.value() : spec instanceof DataNode.Compound c ? c.getString("id", "") : "";
        return id.equals(com.levviata.reflibquests.game.ItemSet.SMART_FILTER) ? "Any of these items" : id.isEmpty() ? "an unknown item" : pretty(id);
    }

    static String titleRainbow(Quest q) {
        return com.levviata.reflibquests.text.RichText.toRainbowAware(rawTitle(q));
    }

    private static String pretty(String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        StringBuilder sb = new StringBuilder();
        for (String word : path.replace('/', ' ').replace('_', ' ').split(" +")) {
            if (!word.isEmpty()) {
                sb.append(sb.length() > 0 ? " " : "").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return sb.toString();
    }

    private static final java.util.IdentityHashMap<DataNode, java.util.List<ItemResolver.Resolved>> SETS = new java.util.IdentityHashMap<>();
    private static int setsVersion = -1;

    static void clearDisplayCache() {
        SETS.clear();
    }

    static java.util.List<ItemResolver.Resolved> setOf(@Nullable DataNode spec) {
        if (spec == null) {
            return java.util.List.of();
        }
        int version = ClientQuests.bookVersion();
        if (version != setsVersion) {
            SETS.clear();
            setsVersion = version;
        }
        return SETS.computeIfAbsent(spec, s -> com.levviata.reflibquests.game.ItemSet.resolveAll(s, ClientQuests.idMap()));
    }

    @Nullable
    static ItemStack stackOf(@Nullable DataNode spec) {
        if (spec instanceof DataNode.Compound c && c.get("image") instanceof DataNode.Str img && !img.value().isEmpty()) {
            return imageMarker(img.value());
        }
        java.util.List<ItemResolver.Resolved> set = setOf(spec);
        if (set.isEmpty()) {
            return null;
        }
        if (com.levviata.reflibquests.model.OreLists.oreOf(spec) != null) {
            return set.get((int) ((System.currentTimeMillis() / 1000) % set.size())).toStack(1);
        }
        if (com.levviata.reflibquests.game.ItemSet.isFilter(spec)) {
            return set.get((int) ((System.currentTimeMillis() / 2000) % set.size())).toStack(1);
        }
        return set.get(0).toStack(Math.max(1, set.get(0).count()));
    }

    static final String MISSING_TAG = "reflib_missing";

    /** Stands in for an item that does not exist: it is drawn with the game's missing texture, and {@code label} is its name. */
    static ItemStack missing(String label) {
        ItemStack marker = new ItemStack(net.minecraft.init.Blocks.BARRIER);
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setBoolean(MISSING_TAG, true);
        marker.setTagCompound(tag);
        if (label != null && !label.isEmpty()) {
            marker.setStackDisplayName(label);
        }
        return marker;
    }

    static boolean isMissing(ItemStack stack) {
        return !stack.isEmpty() && stack.hasTagCompound() && stack.getTagCompound().getBoolean(MISSING_TAG);
    }

    /** The name an Item List entry shows when it has no item: its ore dictionary name, or its item id. */
    static String entryLabel(@Nullable DataNode entry) {
        String ore = com.levviata.reflibquests.model.OreLists.oreOf(entry);
        if (ore != null) {
            return ore;
        }
        String id = entry instanceof DataNode.Str str ? str.value() : entry instanceof DataNode.Compound c ? c.getString("id", "") : "";
        return id.isEmpty() ? "Unknown item" : id;
    }

    static ItemStack imageMarker(String id) {
        ItemStack marker = new ItemStack(net.minecraft.init.Items.PAINTING);
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setString(IMAGE_TAG, id);
        marker.setTagCompound(tag);
        return marker;
    }

    static final String IMAGE_TAG = "reflib_image";

    @Nullable
    static String imageOf(ItemStack stack) {
        return stack.hasTagCompound() && stack.getTagCompound().hasKey(IMAGE_TAG) ? stack.getTagCompound().getString(IMAGE_TAG) : null;
    }

    @Nullable
    static ItemStack stackOfOld(@Nullable DataNode spec) {
        ItemResolver.Resolved r = ItemResolver.resolve(spec, ClientQuests.idMap());
        return r == null ? null : r.toStack(Math.max(1, r.count()));
    }

    static String entityName(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String mapped = ClientQuests.idMap().entity(raw);
        String id = mapped == null || mapped.isEmpty() ? raw : mapped;
        net.minecraft.util.ResourceLocation key = new net.minecraft.util.ResourceLocation(id.contains(":") ? id : "minecraft:" + id);
        String translation = net.minecraft.entity.EntityList.getTranslationName(key);
        if (translation != null) {
            String lang = "entity." + translation + ".name";
            if (net.minecraft.client.resources.I18n.hasKey(lang)) {
                return net.minecraft.client.resources.I18n.format(lang);
            }
        }
        return titleCase(raw);
    }

    static ItemStack spawnEgg(String entityName) {
        String id = entityName == null ? "" : ClientQuests.idMap().entity(entityName);
        if (id.isEmpty()) {
            return null;
        }
        net.minecraft.nbt.NBTTagCompound entity = new net.minecraft.nbt.NBTTagCompound();
        entity.setString("id", id.contains(":") ? id : "minecraft:" + id);
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setTag("EntityTag", entity);
        ItemStack egg = new ItemStack(net.minecraft.init.Items.SPAWN_EGG);
        egg.setTagCompound(tag);
        return egg;
    }

    /** Thousands-grouped number like FTB Quests shows it (5.000 in es, 5,000 in en). */
    static String energy(long value) {
        return new java.text.DecimalFormat("#,###", java.text.DecimalFormatSymbols.getInstance()).format(value);
    }

    /**
     * Flat red redstone-block tile FTB Quests uses for Forge Energy. Never registered: it only carries the sprite
     * through the same flat-icon path fluids use (quest slots, search, chapter icons, toasts).
     */
    static final net.minecraftforge.fluids.Fluid ENERGY_ICON = new net.minecraftforge.fluids.Fluid("reflibquests_energy_icon",
            new net.minecraft.util.ResourceLocation("minecraft", "blocks/redstone_block"), new net.minecraft.util.ResourceLocation("minecraft", "blocks/redstone_block"));

    /** Flat sprite a task is drawn with instead of an item, or null: fluid tasks use their fluid, Forge Energy the red tile. */
    @Nullable
    static net.minecraftforge.fluids.Fluid flatIconOf(Task t) {
        if (t.type().equals("fluid")) {
            return fluidOf(t);
        }
        if (t.type().equals("forge_energy") && t.params().getCompound("icon").entries().isEmpty()) {
            return ENERGY_ICON;
        }
        return null;
    }

    @Nullable
    static net.minecraftforge.fluids.Fluid fluidOf(Task t) {
        DataNode own = t.params().get("icon");
        if (own instanceof DataNode.Compound c && !c.entries().isEmpty()) {
            return null;
        }
        DataNode f = t.params().get("fluid");
        String name = f instanceof DataNode.Compound fc ? fc.getString("fluid", "") : f instanceof DataNode.Str fs ? fs.value() : "";
        int colon = name.indexOf(':');
        try {
            return net.minecraftforge.fluids.FluidRegistry.getFluid(colon < 0 ? name : name.substring(colon + 1));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    @Nullable
    static ItemStack taskIcon(Task t) {
        DataNode own = t.params().get("icon");
        if (own instanceof DataNode.Compound c && !c.entries().isEmpty()) {
            ItemStack s = stackOf(c);
            if (s != null) {
                return s;
            }
        }
        if (t.type().equals("kill")) {
            return spawnEgg(t.params().getString("entity", ""));
        }
        if (t.type().equals("item")) {
            return stackOf(t.params().get("item"));
        }

        switch (t.type()) {
            case "xp":
                return new ItemStack(net.minecraft.init.Items.EXPERIENCE_BOTTLE);
            case "fluid": {
                DataNode f = t.params().get("fluid");
                String name = f instanceof DataNode.Compound fc ? fc.getString("fluid", "") : f instanceof DataNode.Str fs ? fs.value() : "";
                int colon = name.indexOf(':');
                String bare = colon < 0 ? name : name.substring(colon + 1);
                try {
                    net.minecraftforge.fluids.Fluid fl = net.minecraftforge.fluids.FluidRegistry.getFluid(bare);
                    ItemStack bucket = fl == null ? ItemStack.EMPTY : net.minecraftforge.fluids.FluidUtil.getFilledBucket(new net.minecraftforge.fluids.FluidStack(fl, 1000));
                    return bucket.isEmpty() ? null : bucket;
                } catch (RuntimeException ex) {
                    return null;
                }
            }
            case "dimension":
                return DimensionSelectorScreen.iconOf(t.params().getString("dimension", ""));
            case "stat":
                return statIcon(t.params().getString("stat", ""));
            case "location":
                return new ItemStack(net.minecraft.init.Items.COMPASS);
            case "advancement":
                return advancementIcon(t.params().getString("advancement", ""));
            case "observation":
                return matchIcon(com.levviata.reflibquests.model.MatchKind.fromObservation(t.params().getString("observation_type", "block")),
                        t.params().getString("to_observe", ""));
            case "biome":
                return SelectorBase.itemOf(com.levviata.reflibquests.io.BiomeIcons.of(t.params().getString("biome", "")));
            case "structure":
                return SelectorBase.itemOf(com.levviata.reflibquests.io.Structures.find(t.params().getString("structure", ""))
                        .map(com.levviata.reflibquests.io.Structures.Structure::icon)
                        .orElse(com.levviata.reflibquests.io.BiomeIcons.UNKNOWN));
            case "gamestage":
                return null;
            case "interaction": {
                com.levviata.reflibquests.model.MatchKind kind = com.levviata.reflibquests.model.MatchKind.fromInteraction(t.params().getString("interaction_type", "block"));
                // A kind this version does not have, such as a tag, names a whole group, so there is no single thing to show.
                return kind == null ? ItemStack.EMPTY : matchIcon(kind, t.params().getString("to_interact", ""));
            }
            case "forge_energy":
                return new ItemStack(net.minecraft.init.Blocks.REDSTONE_BLOCK);
            default:
                return null;
        }
    }

    /** The item form of a block id (a {@code [state]} suffix is ignored). Empty for air and for blocks that have no item. */
    private static ItemStack blockIcon(String spec) {
        int bracket = spec.indexOf('[');
        com.levviata.reflibquests.game.BlockSpec.Parsed parsed = com.levviata.reflibquests.game.BlockSpec.parse(bracket >= 0 ? spec.substring(0, bracket) : spec);
        String id = parsed.id();
        if (id.isEmpty()) {
            return ItemStack.EMPTY;
        }
        net.minecraft.block.Block block = net.minecraftforge.fml.common.registry.ForgeRegistries.BLOCKS
                .getValue(new net.minecraft.util.ResourceLocation(id.contains(":") ? id : "minecraft:" + id));
        return block == null ? ItemStack.EMPTY : new ItemStack(net.minecraft.item.Item.getItemFromBlock(block), 1, Math.max(0, parsed.meta()));
    }

    /** The spawn egg of an entity, or the plain spawn egg (no entity) when it has none or is not set. */
    private static ItemStack entityEgg(String name) {
        ItemStack plain = new ItemStack(net.minecraft.init.Items.SPAWN_EGG);
        if (name == null || name.isEmpty()) {
            return plain;
        }
        String id = ClientQuests.idMap().entity(name);
        if (id == null || id.isEmpty()) {
            return plain;
        }
        net.minecraft.util.ResourceLocation key = new net.minecraft.util.ResourceLocation(id.contains(":") ? id : "minecraft:" + id);
        if (!net.minecraft.entity.EntityList.ENTITY_EGGS.containsKey(key)) {
            return plain;
        }
        ItemStack egg = spawnEgg(name);
        return egg == null ? plain : egg;
    }

    /**
     * The advancement's own icon once the server's list has arrived (only players who can edit are sent it), otherwise
     * the old stand-in: grass for a root advancement, wheat for the others.
     */
    static ItemStack advancementIcon(String id) {
        com.levviata.reflibquests.io.AdvancementList.Info info = id.isEmpty() ? null : ClientAdvancements.get(id);
        if (info == null) {
            ClientAdvancements.requestIfMissing();
        } else if (info.display() && !info.icon().id().isEmpty()) {
            ItemStack own = AdvancementSelectorScreen.stackOf(info.icon());
            if (!own.isEmpty()) {
                return own;
            }
        }
        return id.endsWith("/root") ? new ItemStack(net.minecraft.init.Blocks.GRASS) : new ItemStack(net.minecraft.init.Items.WHEAT);
    }

    /** One item per statistic; ids the table does not know keep the iron sword. */
    private static ItemStack statIcon(String id) {
        String canonical = com.levviata.reflibquests.model.Stats.canonical(id);
        String spec = canonical == null ? null : STAT_ICONS.get(canonical);
        return SelectorBase.itemOf(spec == null ? "minecraft:iron_sword" : spec);
    }

    private static final java.util.Map<String, String> STAT_ICONS = java.util.Map.ofEntries(
            java.util.Map.entry("mob_kills", "minecraft:iron_sword"),
            java.util.Map.entry("player_kills", "minecraft:skull:3"),
            java.util.Map.entry("deaths", "minecraft:skull:0"),
            java.util.Map.entry("jump", "minecraft:rabbit_foot"),
            java.util.Map.entry("damage_dealt", "minecraft:diamond_sword"),
            java.util.Map.entry("damage_taken", "minecraft:shield"),
            java.util.Map.entry("play_one_minute", "minecraft:clock"),
            java.util.Map.entry("time_since_death", "minecraft:totem_of_undying"),
            java.util.Map.entry("sneak_time", "minecraft:leather_leggings"),
            java.util.Map.entry("leave_game", "minecraft:wooden_door"),
            java.util.Map.entry("drop", "minecraft:item_frame"),
            java.util.Map.entry("walk_one_cm", "minecraft:leather_boots"),
            java.util.Map.entry("sprint_one_cm", "minecraft:golden_boots"),
            java.util.Map.entry("crouch_one_cm", "minecraft:leather_leggings"),
            java.util.Map.entry("swim_one_cm", "minecraft:water_bucket"),
            java.util.Map.entry("dive_one_cm", "minecraft:prismarine_shard"),
            java.util.Map.entry("fall_one_cm", "minecraft:feather"),
            java.util.Map.entry("climb_one_cm", "minecraft:ladder"),
            java.util.Map.entry("fly_one_cm", "minecraft:fireworks"),
            java.util.Map.entry("aviate_one_cm", "minecraft:elytra"),
            java.util.Map.entry("boat_one_cm", "minecraft:boat"),
            java.util.Map.entry("horse_one_cm", "minecraft:saddle"),
            java.util.Map.entry("minecart_one_cm", "minecraft:minecart"),
            java.util.Map.entry("pig_one_cm", "minecraft:carrot_on_a_stick"),
            java.util.Map.entry("animals_bred", "minecraft:golden_carrot"),
            java.util.Map.entry("fish_caught", "minecraft:fish"),
            java.util.Map.entry("junk_fished", "minecraft:bowl"),
            java.util.Map.entry("treasure_fished", "minecraft:name_tag"),
            java.util.Map.entry("talked_to_villager", "minecraft:book"),
            java.util.Map.entry("traded_with_villager", "minecraft:emerald"),
            java.util.Map.entry("cake_slices_eaten", "minecraft:cake"),
            java.util.Map.entry("cauldron_filled", "minecraft:cauldron"),
            java.util.Map.entry("cauldron_used", "minecraft:cauldron"),
            java.util.Map.entry("armor_cleaned", "minecraft:leather_chestplate"),
            java.util.Map.entry("banner_cleaned", "minecraft:banner:15"),
            java.util.Map.entry("item_enchanted", "minecraft:enchanting_table"),
            java.util.Map.entry("record_played", "minecraft:record_13"),
            java.util.Map.entry("noteblock_played", "minecraft:noteblock"),
            java.util.Map.entry("noteblock_tuned", "minecraft:noteblock"),
            java.util.Map.entry("flower_potted", "minecraft:flower_pot"),
            java.util.Map.entry("sleep_in_bed", "minecraft:bed"),
            java.util.Map.entry("chest_opened", "minecraft:chest"),
            java.util.Map.entry("enderchest_opened", "minecraft:ender_chest"),
            java.util.Map.entry("shulker_box_opened", "minecraft:purple_shulker_box"),
            java.util.Map.entry("trapped_chest_triggered", "minecraft:trapped_chest"),
            java.util.Map.entry("furnace_interaction", "minecraft:furnace"),
            java.util.Map.entry("crafting_table_interaction", "minecraft:crafting_table"),
            java.util.Map.entry("brewingstand_interaction", "minecraft:brewing_stand"),
            java.util.Map.entry("beacon_interaction", "minecraft:beacon"),
            java.util.Map.entry("dropper_inspected", "minecraft:dropper"),
            java.util.Map.entry("hopper_inspected", "minecraft:hopper"),
            java.util.Map.entry("dispenser_inspected", "minecraft:dispenser"));

    static String autoMode(com.levviata.reflibquests.model.QuestBook book, Reward r) {
        String mode = r.autoClaim();
        return mode.equals("default") ? book.settings.getString("default_autoclaim_rewards", "disabled") : mode;
    }

    static boolean hiddenReward(com.levviata.reflibquests.model.QuestBook book, Reward r) {
        return autoMode(book, r).equals("invisible");
    }

    static boolean silentReward(com.levviata.reflibquests.model.QuestBook book, Reward r) {
        String mode = autoMode(book, r);
        return mode.equals("no_toast") || mode.equals("invisible");
    }

    @Nullable
    static net.minecraftforge.fluids.Fluid iconFluid(Quest q) {
        Task linked = q.iconTask();
        if (linked != null) {
            return flatIconOf(linked);
        }
        if (!q.icon.entries().isEmpty() && stackOf(q.icon) != null) {
            return null;
        }
        for (Task t : q.tasks) {
            ItemStack icon = taskIcon(t);
            if (icon != null && !icon.isEmpty()) {
                return flatIconOf(t);
            }
        }
        return null;
    }

    @Nullable
    static ItemStack iconOf(Quest q) {
        Task linked = q.iconTask();
        if (linked != null) {
            return linkedStack(linked);
        }
        if (!q.icon.entries().isEmpty()) {
            ItemStack s = stackOf(q.icon);
            if (s != null) {
                return s;
            }
        }
        for (Task t : q.tasks) {
            ItemStack s = taskIcon(t);
            if (s != null && !s.isEmpty()) {
                return s;
            }
        }
        for (Reward r : q.rewards) {
            if (r.type().equals("item")) {
                ItemStack s = stackOf(r.params().get("item"));
                if (s != null) {
                    return s;
                }
            }
        }
        return null;
    }

    /** The item a task's slot shows, or null when the slot draws a fluid or a texture instead. */
    @Nullable
    static ItemStack linkedStack(Task t) {
        ItemStack own = SlotIcons.own(t.params());
        if (own != null) {
            return own;
        }
        if (t.type().equals("checkmark")) {
            return null;
        }
        return t.type().equals("item") ? stackOf(t.params().get("item")) : taskIcon(t);
    }

    static String task(Task t) {
        Quest holder = new Quest("task-title");
        holder.tasks.add(t);
        String title = autoTitle(holder, true);
        return title.isEmpty() ? taskSentence(t) : title;
    }

    private static String taskSentence(Task t) {
        DataNode.Compound p = t.params();
        switch (t.type()) {
            case "item": {
                ItemStack s = stackOf(p.get("item"));
                String name = s == null ? itemName(p.get("item")) : s.getDisplayName();
                return (t.maxProgress() > 1 ? "Collect " + t.maxProgress() + "x " : "Collect ") + name;
            }
            case "checkmark":
                return "Confirm";
            case "xp":
                return p.getBool("points", false) ? "Gain " + t.maxProgress() + " XP points" : "Reach XP level " + t.maxProgress();
            case "kill":
                return "Kill " + t.maxProgress() + "x " + shortName(p.getString("entity", "?"));
            case "advancement":
                return "Earn advancement " + p.getString("advancement", "?");
            case "dimension":
                return "Visit " + dimensionName(p.getString("dimension", "?"));
            case "location":
                return "Reach a location";
            case "biome":
                return "Visit the " + shortName(p.getString("biome", "?")) + " biome";
            case "structure":
                return "Find " + shortName(p.getString("structure", "?"));
            case "observation":
                return "Look at " + shortName(p.getString("to_observe", "?"));
            case "gamestage":
                return "Stage: " + p.getString("stage", "?");
            case "interaction":
                return "Interact with " + shortName(p.getString("to_interact", "minecraft:air"));
            case "forge_energy":
                return energy(t.maxProgress()) + " FE";
            default:
                return t.type() + " (not supported yet)";
        }
    }

    static String reward(Reward r) {
        DataNode.Compound p = r.params();
        if (!r.type().equals("item") && !p.getString("title", "").isEmpty()) {
            return p.getString("title", "");
        }
        switch (r.type()) {
            case "item": {
                ItemStack s = stackOf(p.get("item"));
                int count = (int) Math.min(Integer.MAX_VALUE, Task.itemCount(p));
                return (count > 1 ? count + "x " : "") + (s == null ? itemName(p.get("item")) : s.getDisplayName());
            }
            case "xp":
                return "XP: §a+" + Math.max(1, p.getInt("xp", 1));
            case "xp_levels":
                return "XP Levels: §a+" + Math.max(1, p.getInt("xp_levels", 1));
            case "command":
                return "Command: §c" + p.getString("command", "");
            case "toast":
                return "Toast";
            case "custom":
                return "Custom";
            case "gamestage":
                return "Stage: §e" + p.getString("stage", "");
            case "advancement": {
                String adv = p.getString("advancement", "");
                String last = adv.contains("/") ? adv.substring(adv.lastIndexOf('/') + 1) : adv.contains(":") ? adv.substring(adv.indexOf(':') + 1) : adv;
                return "Advancement: §e" + (last.equals("root") ? titleCase(adv.contains(":") ? adv.substring(0, adv.indexOf(':')) : adv) : titleCase(last));
            }
            case "choice":
            case "random":
            case "loot":
            case "all_table": {

                com.levviata.reflibquests.model.QuestBook qb = ClientQuests.book();
                com.levviata.reflibquests.model.Definitions.RewardTable table = qb == null ? null : qb.tables().get(tableId(r));
                if (table != null && !table.title.isEmpty()) {
                    return table.title;
                }
                if (table != null && table.entries.isEmpty()) {
                    return "Empty Table";
                }
                return r.type().equals("choice") ? "Choose one reward" : r.type().equals("random") ? "Random pick" : r.type().equals("loot") ? "Loot" : "Several rewards";
            }
            default:
                return r.type() + " (not supported yet)";
        }
    }

    static String tableId(Reward r) {
        return Ids.tableId(r.params());
    }

    /**
     * The dimension's name from {@code dimension.<id>.title} in the language files (a mod's or a resource pack's) for the
     * game's language, else the id itself.
     */
    static String dimensionName(String stored) {
        String id = com.levviata.reflibquests.io.Names.dimensionLabel(stored);
        String key = "dimension." + id + ".title";
        return net.minecraft.client.resources.I18n.hasKey(key) ? net.minecraft.client.resources.I18n.format(key) : id;
    }

    private static String shortName(String id) {
        int c = id.indexOf(':');
        String s = c >= 0 ? id.substring(c + 1) : id;
        return s.replace('_', ' ');
    }
}
