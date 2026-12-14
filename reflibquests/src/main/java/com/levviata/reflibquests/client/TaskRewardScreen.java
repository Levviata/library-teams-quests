/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.Task;

@SideOnly(Side.CLIENT)
final class TaskRewardScreen extends SettingsScreen {

    private static final List<String> CONSUME_LABELS = List.of("default", "true", "false");
    private static final List<String> AUTO_LABELS = List.of("Default", "Disabled", "Enabled", "Enabled, No Toast", "Enabled, Invisible");
    private static final List<String> AUTO_VALUES = List.of("default", "disabled", "enabled", "no_toast", "invisible");

    private final Task task;
    private final Reward reward;
    private String title;
    private static final String ICON_NONE = "None";
    private String iconChoice = ChapterPropertiesScreen.ICON_KEEP;
    private String tags = "";
    private String initialTags = "";
    private String amount = "";
    private String optional = "false";
    private String consume = "default";
    private String auto = "Default";

    private final java.util.Map<String, String> flags = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, String> initialFlags = new java.util.HashMap<>();
    private String team = "default";
    private String exclude = "false";
    private String ignoreBlocking = "false";
    private String initialTeam = "default";
    private String initialExclude = "false";
    private String initialIgnore = "false";
    private final String initialTitle;
    private final Entry titleRow;
    private final String initialAmount;
    private final String initialOptional;
    private final String initialConsume;
    private final String initialAuto;
    private final java.util.Map<String, String> extra = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, String> initialExtra = new java.util.HashMap<>();
    private String box = "";
    private String initialBox = "";
    private String target = "";
    private String initialTarget = "";

    static String taskTypeName(String type) {
        switch (type) {
            case "item": return "Item";
            case "custom": return "Custom";
            case "xp": return "XP";
            case "dimension": return "Visit Dimension";
            case "stat": return "Stat";
            case "kill": return "Kill Entity";
            case "location": return "Location";
            case "checkmark": return "Checkmark";
            case "advancement": return "Advancement";
            case "observation": return "Observation";
            case "biome": return "Visit Biome";
            case "structure": return "Find Structure";
            case "fluid": return "Fluid";
            case "energy": case "forge_energy": return "Forge Energy";
            case "gamestage": return "Stage";
            case "interaction": return "Interaction";
            default: return "Edit Task";
        }
    }

    record Draft(String chapter, double x, double y, DataNode.Compound taskArgs) {}

    record RewardDraft(String tableId, String entryId, String type, DataNode.Compound params) {}

    private RewardDraft rewardDraft;

    static TaskRewardScreen forRewardDraft(GuiScreen parent, RewardDraft draft) {
        TaskRewardScreen screen = new TaskRewardScreen(parent, null, new Reward(draft.entryId(), draft.type(), draft.params()), true);
        screen.rewardDraft = draft;
        return screen;
    }

    private Draft draft;
    private final List<DataNode.Compound> draftEdits = new java.util.ArrayList<>();

    static final String DRAFT_TASK = "@task";

    static TaskRewardScreen forDraft(GuiScreen parent, Draft draft) {
        DataNode.Compound a = draft.taskArgs();
        DataNode.Compound params = a.getCompound("params");
        if (a.getString("type", "").equals("item")) {
            params = DataNode.Compound.empty().with("item", a.getCompound("item")).with("count", a.getInt("count", 1));
        }
        TaskRewardScreen screen = new TaskRewardScreen(parent, new Task(DRAFT_TASK, a.getString("type", ""), params), null);
        screen.draft = draft;
        return screen;
    }

    private void emit(String op, DataNode.Compound args) {
        if (draft != null || rewardDraft != null) {
            draftEdits.add(DataNode.Compound.empty().with("op", op).with("args", args));
        } else {
            TableEdits.send(op, args);
        }
    }

    private boolean bigWindow;

    @Override
    protected float uiScale() {
        return 1f;
    }

    static TaskRewardScreen forTableEntry(GuiScreen parent, Reward reward) {
        return new TaskRewardScreen(parent, null, reward, true);
    }

    private static String boldTitle(String text) {
        return "§l" + text.replaceAll("§([0-9a-fA-F])", "§$1§l");
    }

    TaskRewardScreen(GuiScreen parent, @Nullable Task task, @Nullable Reward reward) {
        this(parent, task, reward, task == null && reward != null && ClientQuests.book() != null
                && ClientQuests.book().tables().values().stream().anyMatch(t -> t.entries.stream().anyMatch(e -> e.reward().id().equals(reward.id()))));
    }

    TaskRewardScreen(GuiScreen parent, @Nullable Task task, @Nullable Reward reward, boolean tableEntry) {
        super(parent, task != null ? "§n" + com.levviata.reflibquests.text.RichText.stripCodes(QuestText.taskTitle(task)) + "§r §9[Task]"
                : tableEntry ? boldTitle(QuestText.reward(reward))
                : "§n" + com.levviata.reflibquests.text.RichText.stripCodes(QuestText.reward(reward)) + "§r §d[Reward]");
        this.bigWindow = tableEntry;
        this.task = task;
        this.reward = reward;
        DataNode.Compound p = task != null ? task.params() : reward.params();
        title = p.getString("title", "");
        StringBuilder tagText = new StringBuilder();
        for (DataNode tn : p.getList("tags")) {
            if (tn instanceof DataNode.Str ts) {
                tagText.append(tagText.length() > 0 ? ", " : "").append(ts.value());
            }
        }
        tags = tagText.toString();
        initialTags = tags;
        if (task != null) {
            if (task.type().equals("item") || List.of("xp", "kill", "stat", "energy", "forge_energy", "custom").contains(task.type())) {
                amount = String.valueOf(task.maxProgress());
            }
            optional = task.optionalTask() ? "true" : "false";
            consume = !p.has("consume_items") ? "default" : p.getBool("consume_items", false) ? "true" : "false";
        } else {
            String key = reward.type().equals("item") ? "count" : reward.type();
            if (reward.type().equals("item") || reward.type().equals("xp") || reward.type().equals("xp_levels")) {
                amount = String.valueOf(Math.max(1, p.getInt(key, 1)));
            }
            int at = AUTO_VALUES.indexOf(p.getString("auto", "default"));
            auto = AUTO_LABELS.get(Math.max(0, at));
            if (reward != null) {
                team = !p.has("team_reward") ? "default" : p.getBool("team_reward", false) ? "true" : "false";
                exclude = p.getBool("exclude_from_claim_all", false) ? "true" : "false";
                ignoreBlocking = p.getBool("ignore_reward_blocking", false) ? "true" : "false";
                initialTeam = team;
                initialExclude = exclude;
                initialIgnore = ignoreBlocking;
            }
        }
        initialTitle = title;
        initialAmount = amount;
        initialOptional = optional;
        initialConsume = consume;
        initialAuto = auto;

        titleRow = text("Title", () -> title, v -> title = v).tip("Custom title");

        boolean hasIcon = !p.getCompound("icon").entries().isEmpty();
        iconChoice = ChapterPropertiesScreen.ICON_KEEP;
        IconPicker.decorate(choice("Icon", ChapterPropertiesScreen.ICON_CHOICES, () -> iconChoice, v -> iconChoice = v)
                .tip("Custom icon").defaults("None"), p.getCompound("icon"));
        text("Tags", () -> tags, v -> tags = v);
        if (!amount.isEmpty()) {
            number(task != null && (task.type().equals("item") || task.type().equals("kill")) ? "Count" : task != null && task.type().equals("stat") ? "Value"
                    : task != null && task.type().equals("forge_energy") ? "FE / RF"
                    : task != null && task.type().equals("xp") ? "XP"
                    : task != null && task.type().equals("custom") ? "Max Progress"
                    : task == null && reward.type().equals("item") ? "Count" : "Amount", true, () -> amount,
                    v -> amount = String.valueOf(Math.max(1L, Long.parseLong(v)))).tip(task != null && task.type().equals("item")
                            ? "Amount of items required. Acts as a multiplier if Item List has more than one item, ex: x entry's count (in Item List) * y count. This calculation is per item in the list."
                            : "How many are needed (or given).");
        }
        if (task != null && task.type().equals("xp")) {
            flag("Points", "points", List.of("false", "true"), yesNo(p, "points"),
                    "Off: XP is counted in levels. On: XP is counted in points.");
        }
        if (task != null && task.type().equals("forge_energy")) {
            extra.put("max_input", String.valueOf(task.maxInput()));
            initialExtra.put("max_input", extra.get("max_input"));
            number("Max Input Rate", true, () -> extra.get("max_input"), v -> extra.put("max_input", String.valueOf(Math.max(1L, Long.parseLong(v)))))
                    .tip("Most FE taken per hand-in. Ignored when Submit All Energy is on.");
            flag("Submit All Energy", "drain_max", List.of("false", "true"), yesNo(p, "drain_max"),
                    "One hand-in drains as much as the batteries can give (up to what the task still needs), instead of a single Max Input Rate chunk.");
        }
        String tk = task == null ? null : com.levviata.reflibquests.model.BookEditor.targetKey(task.type());
        if (task != null && task.type().equals("kill")) {

            extra.put("custom_name", p.getString("custom_name", ""));
            extra.put("nbt_filter", p.getString("nbt_filter", ""));
            initialExtra.putAll(extra);
            text("Entity Name", () -> extra.get("custom_name"), v -> extra.put("custom_name", v)).tip("Only mobs with this name count. Empty counts any.");
        }
        if (tk != null) {
            target = p.getString(tk, "");
            initialTarget = target;
            boolean dimensionTask = task.type().equals("dimension");
            List<String> dimensions = new java.util.ArrayList<>(com.levviata.reflibquests.io.Names.dimensionNames());
            if (dimensionTask && !target.isEmpty() && !dimensions.contains(target)) {
                dimensions.add(target);
            }
            Entry targetRow = dimensionTask ? choice("Dimension", dimensions, () -> target, v -> target = v)
                    : text(task.type().equals("kill") ? "Entity Type" : task.type().equals("biome") ? "Biome"
                    : task.type().equals("structure") ? "Structure" : "Advancement", () -> target, v -> target = v);
            targetRow.tip(dimensionTask ? "Dimension to visit. Click to choose one from the list."
                    : task.type().equals("biome") ? "Biome to visit. Click to choose one from the list."
                    : task.type().equals("structure") ? "Structure to find. Click to choose one from the list."
                    : task.type().equals("advancement") ? "Advancement to earn. Click to choose one from the list."
                    : "Registry name, like minecraft:plains.");
            if (task.type().equals("biome")) {
                targetRow.plain = true;
                targetRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                        BiomeSelectorScreen.create(net.minecraft.client.Minecraft.getMinecraft().currentScreen, target, done));
            }
            if (task.type().equals("structure")) {
                targetRow.plain = true;
                targetRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                        StructureSelectorScreen.create(net.minecraft.client.Minecraft.getMinecraft().currentScreen, target, done));
            }
            if (task.type().equals("advancement")) {
                pickAdvancement(targetRow, () -> target);
            }
            if (dimensionTask) {
                targetRow.plain = true;
                targetRow.formatted(com.levviata.reflibquests.io.Names::dimensionLabel);
                targetRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                        DimensionSelectorScreen.create(net.minecraft.client.Minecraft.getMinecraft().currentScreen, target, done));
            }
            if (task.type().equals("kill")) {
                targetRow.plain = true;
                targetRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                        RegistrySelectorScreen.entity(net.minecraft.client.Minecraft.getMinecraft().currentScreen, target, done));
            }
        }
        if (task != null && task.type().equals("kill")) {
            text("NBT Filter", () -> extra.get("nbt_filter"), v -> extra.put("nbt_filter", v)).tip("Only mobs with this data count (like {Age:5}).");
            nbtMode(p, "Ignore: the filter is not checked. Match: each tag named in the filter must be exactly equal. Contain: the mob's data must contain the filter.");
        }
        if (task != null && task.type().equals("item")) {
            DataNode itemNode = p.get("item");
            List<DataNode> start = itemNode instanceof DataNode.Lst l ? l.items() : itemNode instanceof DataNode.Compound ? List.of(itemNode) : List.of();
            extra.put("item_list", com.levviata.reflib.api.data.Snbt.printCompact(new DataNode.Lst(new java.util.ArrayList<>(start))));
            initialExtra.put("item_list", extra.get("item_list"));
            Entry listRow = text("Item List", () -> extra.get("item_list"), v -> extra.put("item_list", v))
                    .tip("Items to hand in or collect. Click to edit the list.").defaults("[]");
            listRow.plain = true;
            listRow.formatted(ItemListScreen::summary);
            listRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                    new ItemListScreen(net.minecraft.client.Minecraft.getMinecraft().currentScreen, extra.get("item_list"), done::accept));
            extra.put("min_submitted", String.valueOf(Math.max(1, p.getInt("min_submitted", 1))));
            initialExtra.put("min_submitted", extra.get("min_submitted"));
            number("Min Submitted to Complete", true, () -> extra.get("min_submitted"),
                    v -> extra.put("min_submitted", String.valueOf(Math.max(1L, Math.min(com.levviata.reflibquests.model.BookEditor.MAX_LIST, Long.parseLong(v))))))
                    .tip("How many entries in Item List need to be submitted to complete the task. Does nothing if Item List is empty.").defaults("1");
        }
        if (task != null && task.type().equals("fluid")) {

            List<String> names = new java.util.ArrayList<>();
            for (String fl : net.minecraftforge.fluids.FluidRegistry.getRegisteredFluids().keySet()) {
                names.add("minecraft:" + fl);
            }
            java.util.Collections.sort(names);
            DataNode fnode = p.get("fluid");
            String fname = fnode instanceof DataNode.Compound fc ? fc.getString("fluid", "minecraft:water") : "minecraft:water";
            long famount = fnode instanceof DataNode.Compound fc2 ? fc2.getLong("amount", 1000) : 1000;
            extra.put("fluid", fname.contains(":") ? fname : "minecraft:" + fname);
            extra.put("fluid_amount", String.valueOf(famount));
            extra.put("fluid_nbt", fnode instanceof DataNode.Compound fc3 && !fc3.getCompound("nbt").entries().isEmpty()
                    ? com.levviata.reflib.api.data.Snbt.printCompact(fc3.getCompound("nbt")) : "");
            initialExtra.put("fluid_nbt", extra.get("fluid_nbt"));
            initialExtra.put("fluid", extra.get("fluid"));
            initialExtra.put("fluid_amount", extra.get("fluid_amount"));

            Entry fluidRow = choice("Fluid", names, () -> extra.get("fluid"), v -> extra.put("fluid", v))
                    .tip("Fluid to hand in, and how many mB (a bucket is 1000).");
            fluidRow.plain = true;
            fluidRow.formatted(v -> SelectorScreen.fluidLabel(v, parseLong(extra.get("fluid_amount"), 1000)));
            fluidRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                    SelectorScreen.fluids(net.minecraft.client.Minecraft.getMinecraft().currentScreen, true, (name, amount, nbt) -> {
                        extra.put("fluid_amount", String.valueOf(Math.max(1L, Math.min(Integer.MAX_VALUE, amount))));
                        extra.put("fluid_nbt", nbt == null ? "" : nbt);
                        done.accept("minecraft:" + name);
                    }).preselectFluid(extra.get("fluid"), parseLong(extra.get("fluid_amount"), 1000), extra.get("fluid_nbt")));

            Entry fluidNbtRow = text("Fluid NBT", () -> extra.get("fluid_nbt"), v -> extra.put("fluid_nbt", v))
                    .tip("Only fluids with this data count. Click to edit. Empty accepts any.");
            fluidNbtRow.plain = true;
            fluidNbtRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                    QuickPromptScreen.nbt(net.minecraft.client.Minecraft.getMinecraft().currentScreen,
                            extra.get("fluid_nbt").isEmpty() ? "{}" : extra.get("fluid_nbt"),
                            tag -> done.accept(tag.isEmpty() ? "" : tag.toString())));
            nbtMode(p, "Ignore: the fluid's data is not checked. Match: it must be exactly the task's data (no data when the task has none). Contain: it must contain the task's data.");
        }
        if (task != null && task.type().equals("stat")) {

            List<String> labels = new java.util.ArrayList<>();
            for (String id : com.levviata.reflibquests.model.BookEditor.STATS) {
                labels.add(statLabel(id));
            }
            String current = p.getString("stat", "minecraft:mob_kills");
            String canonicalStat = com.levviata.reflibquests.model.Stats.canonical(current);
            extra.put("stat", statLabel(canonicalStat != null ? canonicalStat : current.contains(":") ? current.substring(current.indexOf(':') + 1) : current));
            initialExtra.put("stat", extra.get("stat"));
            Entry statRow = choice("Stat Name", labels, () -> extra.get("stat"), v -> extra.put("stat", v)).tip("What is counted. Click to choose one from the list.");
            statRow.pick = done -> {
                List<ListPickerScreen.Option> options = new java.util.ArrayList<>();
                for (String id : com.levviata.reflibquests.model.BookEditor.STATS) {
                    options.add(new ListPickerScreen.Option(statLabel(id), statLabel(id), "minecraft:" + id));
                }
                options.sort(java.util.Comparator.comparing(ListPickerScreen.Option::label));
                net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                        new ListPickerScreen(net.minecraft.client.Minecraft.getMinecraft().currentScreen, "Select Stat Name", options, done));
            };
        }
        if (task != null && task.type().equals("gamestage")) {

            extra.put("stage", p.getString("stage", ""));
            extra.put("team_stage", p.getBool("team_stage", false) ? "true" : "false");
            initialExtra.putAll(extra);
            text("Stage", () -> extra.get("stage"), v -> extra.put("stage", v)).tip("Game Stages stage the player needs.");
            choice("Team Stage", List.of("false", "true"), () -> extra.get("team_stage"), v -> extra.put("team_stage", v))
                    .tip("Only kept for newer files. 1.12.2 checks the player's own stages.");
        }
        if (task != null && task.type().equals("interaction")) {

            extra.put("to_interact", p.getString("to_interact", "minecraft:air"));
            extra.put("interaction_type", p.getString("interaction_type", "block"));
            initialExtra.putAll(extra);
            Entry matchRow = text("Match", () -> extra.get("to_interact"), v -> extra.put("to_interact", v))
                    .tip("What gets right-clicked. Click to choose; the List Mode button of the selector switches between Block ID, Block Entity ID, "
                            + "Block Entity Class, Entity ID and Entity Class. A class also matches the classes that extend it. minecraft:air as a Block ID matches any block.");
            matchRow.plain = true;
            matchRow.formatted(v -> interactionLabel(extra.get("interaction_type")) + ": " + v);
            matchRow.companion(() -> extra.get("interaction_type"), v -> extra.put("interaction_type", v));
            matchRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                    RegistrySelectorScreen.match(net.minecraft.client.Minecraft.getMinecraft().currentScreen,
                            extra.get("interaction_type"), extra.get("to_interact"), (type, id) -> {
                                matchRow.pendingAux = type;
                                done.accept(id);
                            }));
            propertiesRows(p);
        }
        if (task != null && task.type().equals("advancement")) {
            extra.put("criterion", com.levviata.reflibquests.model.Criteria.join(com.levviata.reflibquests.model.Criteria.of(p)));
            initialExtra.put("criterion", extra.get("criterion"));
            criterionRow(() -> target).tip("Criteria that must be completed. Default needs the whole advancement.");
        }
        if (task != null && task.type().equals("observation")) {
            extra.put("timer", String.valueOf(p.getInt("timer", 0)));
            extra.put("observation_type", p.getString("observation_type", "block"));
            extra.put("to_observe", p.getString("to_observe", "minecraft:stone"));
            initialExtra.put("timer", extra.get("timer"));
            initialExtra.put("observation_type", extra.get("observation_type"));
            initialExtra.put("to_observe", extra.get("to_observe"));
            text("Timer", () -> extra.get("timer"), v -> extra.put("timer", v)).tip("Ticks you have to look at it. Looking away keeps the progress. 0 counts a single look.");
            Entry observeRow = text("Match", () -> extra.get("to_observe"), v -> extra.put("to_observe", v))
                    .tip("What to look at. Click to choose; the List Mode button of the selector switches between Block ID, Block Entity ID, "
                            + "Block Entity Class, Entity ID, Entity Class and All Fluids. A class also matches the classes that extend it. "
                            + "A liquid counts whether it is still or flowing.");
            observeRow.plain = true;
            observeRow.formatted(v -> observationKind(extra.get("observation_type")).label() + ": " + v);
            observeRow.companion(() -> extra.get("observation_type"), v -> extra.put("observation_type", v));
            observeRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                    RegistrySelectorScreen.observation(net.minecraft.client.Minecraft.getMinecraft().currentScreen,
                            observationKind(extra.get("observation_type")).interaction(), extra.get("to_observe"), (type, id) -> {
                                observeRow.pendingAux = com.levviata.reflibquests.model.MatchKind.fromSelector(type).observation();
                                done.accept(id);
                            }));
            propertiesRows(p);
        }
        if (task != null && task.type().equals("location")) {
            extra.put("dimension", p.getString("dimension", "minecraft:overworld"));
            extra.put("ignore_dimension", p.getBool("ignore_dimension", false) ? "true" : "false");
            initialExtra.put("dimension", extra.get("dimension"));
            initialExtra.put("ignore_dimension", extra.get("ignore_dimension"));
            Entry locationDimension = text("Dimension", () -> extra.get("dimension"), v -> extra.put("dimension", v)).tip("Dimension the box is in. Click to choose one from the list.");
            locationDimension.plain = true;
            locationDimension.formatted(com.levviata.reflibquests.io.Names::dimensionLabel);
            locationDimension.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                    DimensionSelectorScreen.create(net.minecraft.client.Minecraft.getMinecraft().currentScreen, extra.get("dimension"), done));
            choice("Ignore Dimension", List.of("false", "true"), () -> extra.get("ignore_dimension"), v -> extra.put("ignore_dimension", v))
                    .tip("Box works in any dimension.");
        }
        if (task != null && task.type().equals("location")) {
            List<com.levviata.reflib.api.data.DataNode> pos = p.getList("position");
            List<com.levviata.reflib.api.data.DataNode> size = p.getList("size");
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                com.levviata.reflib.api.data.DataNode n = (i < 3 ? pos : size).size() == 3 ? (i < 3 ? pos : size).get(i % 3) : null;
                b.append(i > 0 ? ", " : "").append(n instanceof DataNode.Int v ? v.value() : 0);
            }
            box = b.toString();
            initialBox = box;

            String[] names = {"X Position", "Y Position", "Z Position", "X Size (W)", "Y Size (H)", "Z Size (D)"};
            for (int k = 0; k < 6; k++) {
                final int at = k;
                number(names[k], true, () -> box.split(", *")[at], v -> {
                    String[] parts = box.split(", *");
                    long n;
                    try {
                        n = Long.parseLong(v.strip());
                    } catch (NumberFormatException ex) {
                        return;
                    }
                    parts[at] = String.valueOf(at >= 3 ? Math.max(1, n) : n);
                    box = String.join(", ", parts);
                }).tip(k < 3 ? "One corner of the box, in blocks." : "Box size in blocks.");
            }
        }
        if (task != null) {
            choice("Optional Task", List.of("false", "true"), () -> optional, v -> optional = v)
                    .tip("Also adds \"[Optional Task]\"");
            flag("Disable Completion Toast", "disable_toast", List.of("false", "true"), yesNo(p, "disable_toast"), "");
            if (task.type().equals("observation") || task.type().equals("interaction")) {
                flag("Ignore Metadata", "ignore_metadata", List.of("false", "true"), yesNo(p, "ignore_metadata"), "Any metadata value of the block counts. Blocks can be written namespace:name@metadata.");
            }
            if (task.type().equals("item")) {
                String crafting = !p.has("only_from_crafting") ? "default" : p.getBool("only_from_crafting", false) ? "true" : "false";
                flag("Only Detect From Crafting", "only_from_crafting", CONSUME_LABELS, crafting, "Only crafted items count.");
                nbtMode(p, "Ignore: the item's data is not checked. Match: it must be exactly the task's data (no data when the task has none). Contain: it must contain the task's data.");
                flag("Ignore Metadata", "ignore_metadata", List.of("false", "true"), yesNo(p, "ignore_metadata"), "Any metadata value of the item counts.");
                if (com.levviata.reflibquests.game.ItemSet.resolveAll(p.get("item"), ClientQuests.idMap()).stream().anyMatch(r -> r.item().isDamageable())) {
                    flag("Ignore Damage", "ignore_damage", List.of("false", "true"), p.getBool("ignore_damage", true) ? "true" : "false", "Damaged items count the same as undamaged ones.");
                }
                choice("Consume Items", CONSUME_LABELS, () -> consume, v -> consume = v);
                flag("Task Screen Only", "task_screen_only", List.of("false", "true"), yesNo(p, "task_screen_only"), "Items can only be handed in through a Task Screen.");
            }
        } else {
            String rt = reward.type();
            if (rt.equals("item") && p.get("item") instanceof DataNode.Compound rewardItem) {

                String rewardNbt = com.levviata.reflibquests.model.ItemCaps.joinNbt(rewardItem).entries().isEmpty() ? "" : "|" + com.levviata.reflib.api.data.Snbt.printCompact(com.levviata.reflibquests.model.ItemCaps.joinNbt(rewardItem));
                extra.put("item", rewardItem.getString("id", "") + (rewardItem.getInt("damage", 0) > 0 || !rewardNbt.isEmpty() ? "|" + rewardItem.getInt("damage", 0) : "") + rewardNbt);
                Entry rewardItemRow = text("Item", () -> extra.get("item"), v -> extra.put("item", v)).tip("Item that is given.");
                rewardItemRow.plain = true;
                rewardItemRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                        SelectorScreen.items(net.minecraft.client.Minecraft.getMinecraft().currentScreen, stack ->
                                done.accept(stack.getItem().getRegistryName() + (stack.getMetadata() > 0 || stack.hasTagCompound() ? "|" + stack.getMetadata() : "")
                                        + (stack.hasTagCompound() && !stack.getTagCompound().isEmpty() ? "|" + stack.getTagCompound() : ""))
                        ).preselectItem(stackOfRow(extra.get("item"))));
            }
            if (rt.equals("item")) {
                extra.put("random_bonus", String.valueOf(Math.max(0, p.getInt("random_bonus", 0))));
                text("Random Bonus", () -> extra.get("random_bonus"), v -> extra.put("random_bonus", v))
                        .tip("Up to this many extra items at random on top of the count.");
            }
            if (rt.equals("command")) {
                extra.put("feedback_message", p.getString("feedback_message", ""));
                text("Feedback Toast", () -> extra.get("feedback_message"), v -> extra.put("feedback_message", v))
                        .tip("Message shown to the player after the command runs.");
                extra.put("command", p.getString("command", ""));
                extra.put("permission_level", String.valueOf(Math.max(0, Math.min(4, p.getInt("permission_level", 0)))));
                extra.put("silent", p.getBool("silent", false) ? "true" : "false");
                text("Command", () -> extra.get("command"), v -> extra.put("command", v)).tip("Command to run. @p is the player.");
                choice("Permission Level to Run With", List.of("0", "1", "2", "3", "4"), () -> extra.get("permission_level"), v -> extra.put("permission_level", v))
                        .tip("0 default, 1, 2 Game Master, 3 Server Admin, 4 Server Owner.");
                choice("Silent", List.of("false", "true"), () -> extra.get("silent"), v -> extra.put("silent", v));
            } else if (rt.equals("gamestage")) {

                extra.put("remove", p.getBool("remove", false) ? "true" : "false");
                extra.put("stage", p.getString("stage", ""));
                choice("Remove", List.of("false", "true"), () -> extra.get("remove"), v -> extra.put("remove", v))
                        .tip("Remove the stage instead of giving it.");
                text("Stage", () -> extra.get("stage"), v -> extra.put("stage", v))
                        .tip("Game Stages stage to give (the Stage task checks the same one).");
            } else if (rt.equals("toast")) {
                extra.put("description", p.getString("description", ""));
                text("Description", () -> extra.get("description"), v -> extra.put("description", v));
            } else if (rt.equals("advancement")) {
                extra.put("advancement", p.getString("advancement", ""));
                extra.put("criterion", com.levviata.reflibquests.model.Criteria.join(com.levviata.reflibquests.model.Criteria.of(p)));
                Entry advancementRow = text("Advancement", () -> extra.get("advancement"), v -> extra.put("advancement", v))
                        .tip("Advancement that is given. Click to choose one from the list.");
                pickAdvancement(advancementRow, () -> extra.get("advancement"));
                criterionRow(() -> extra.get("advancement")).tip("Criteria that are granted. Default grants the whole advancement.");
            }
            initialExtra.putAll(extra);
            choice("Auto-claim", AUTO_LABELS, () -> auto, v -> auto = v)
                    .tip("Gives the reward by itself once the quest is complete.");
            choice("Per-Team Reward", CONSUME_LABELS, () -> team, v -> team = v)
                    .tip("One shared reward for the team, only the player who claims it gets it. Off: every online member gets it");
            Entry excludeRow = choice("Skip on Claim All", List.of("false", "true"), () -> exclude, v -> exclude = v);
            if (com.levviata.reflibquests.model.BookEditor.TABLE_REWARD_TYPES.contains(rt)) {

                exclude = "true";
                initialExclude = "true";
                excludeRow.enabled = () -> false;
                com.levviata.reflibquests.model.QuestBook tableBook = ClientQuests.book();
                com.levviata.reflibquests.model.Definitions.RewardTable table = tableBook == null ? null : tableBook.tables().get(com.levviata.reflibquests.io.Ids.tableId(p));
                final String tableName = table == null ? com.levviata.reflibquests.io.Ids.tableId(p) : table.title.isEmpty() ? table.id : table.title;
                Entry tableRow = text("Reward Table", () -> tableName, v -> { });
                tableRow.enabled = () -> false;
            }
            choice("Ignore reward blocking", List.of("false", "true"), () -> ignoreBlocking, v -> ignoreBlocking = v);
            flag("No Blur on Reward Screen", "disable_reward_screen_blur", List.of("false", "true"), yesNo(p, "disable_reward_screen_blur"),
                    "Reward screen doesn't blur the background.");
            if (rt.equals("item")) {
                flag("Only One", "only_one", List.of("false", "true"), yesNo(p, "only_one"), "Skipped if the player already has the item. NBT isn't checked.");
            }
        }
    }

    /** Makes a row choose from the advancement list; another advancement also resets the Criterion row. */
    private void pickAdvancement(Entry row, java.util.function.Supplier<String> current) {
        row.plain = true;
        row.companion(() -> extra.get("criterion"), v -> extra.put("criterion", v));
        row.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                AdvancementSelectorScreen.create(net.minecraft.client.Minecraft.getMinecraft().currentScreen, current.get(), id -> {
                    // The same advancement written without its namespace stays as stored, with its criteria.
                    if (!id.equals(ClientAdvancements.fullId(current.get()))) {
                        row.pendingAux = "";
                        done.accept(id);
                    }
                }));
    }

    private Entry criterionRow(java.util.function.Supplier<String> advancement) {
        Entry row = text("Criterion", () -> extra.get("criterion"), v -> extra.put("criterion", v));
        row.plain = true;
        row.formatted(v -> v.isEmpty() ? "Default Criterion" : v.replace("\n", ", "));
        row.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                CriterionSelectorScreen.create(net.minecraft.client.Minecraft.getMinecraft().currentScreen, advancement.get(), extra.get("criterion"), done));
        return row;
    }

    private static net.minecraft.item.ItemStack stackOfRow(String row) {
        if (row == null || row.isBlank()) {
            return net.minecraft.item.ItemStack.EMPTY;
        }
        String[] parts = row.split("[|]", 3);
        net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(parts[0]);
        if (item == null) {
            return net.minecraft.item.ItemStack.EMPTY;
        }
        net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item, 1, (int) parseLong(parts.length > 1 ? parts[1] : "0", 0));
        if (parts.length > 2 && !parts[2].isBlank()) {
            try {
                stack.setTagCompound(net.minecraft.nbt.JsonToNBT.getTagFromJson(parts[2]));
            } catch (net.minecraft.nbt.NBTException ex) {

            }
        }
        return stack;
    }

    private static String interactionLabel(String type) {
        com.levviata.reflibquests.model.MatchKind kind = com.levviata.reflibquests.model.MatchKind.fromInteraction(type);
        return kind == null ? "Block" : kind.label();
    }

    private static com.levviata.reflibquests.model.MatchKind observationKind(String type) {
        com.levviata.reflibquests.model.MatchKind kind = com.levviata.reflibquests.model.MatchKind.fromObservation(type);
        return kind == null ? com.levviata.reflibquests.model.MatchKind.BLOCK : kind;
    }

    private static long parseLong(String s, long fallback) {
        try {
            return Long.parseLong(s == null ? "" : s.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** An XP task's title follows its Points option: "XP: n" in points, "XP Levels: n" in levels, unless the task has a title of its own. */
    @Override
    protected String titleText() {
        if (task != null && task.type().equals("xp") && task.params().getString("title", "").isEmpty()) {
            return "§n" + ("true".equals(flags.get("points")) ? "XP: " : "XP Levels: ") + amount + "§r §9[Task]";
        }
        return super.titleText();
    }

    private void flag(String label, String key, List<String> options, String current, String tip) {
        flags.put(key, current);
        initialFlags.put(key, current);
        choice(label, options, () -> flags.get(key), v -> flags.put(key, v)).tip(tip);
    }

    private void nbtMode(com.levviata.reflib.api.data.DataNode.Compound p, String tip) {
        String mode = com.levviata.reflibquests.game.NbtMode.of(p).value();
        flag("NBT Mode", com.levviata.reflibquests.game.NbtMode.KEY, List.of("Ignore", "Match", "Contain"),
                Character.toUpperCase(mode.charAt(0)) + mode.substring(1), tip);
    }

    /** The Properties filter and its NBT Mode, for Observation and Interaction tasks. */
    private void propertiesRows(com.levviata.reflib.api.data.DataNode.Compound p) {
        String key = com.levviata.reflibquests.game.NbtMode.PROPERTIES;
        extra.put(key, p.getString(key, ""));
        initialExtra.put(key, extra.get(key));
        Entry row = text("Properties", () -> extra.get(key), v -> extra.put(key, v))
                .tip("Only targets whose NBT data matches count, written as {...}. Empty accepts any.");
        row.plain = true;
        row.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                QuickPromptScreen.nbt(net.minecraft.client.Minecraft.getMinecraft().currentScreen,
                        extra.get(key).isEmpty() ? "{}" : extra.get(key),
                        tag -> done.accept(tag.isEmpty() ? "" : tag.toString())));
        nbtMode(p, "Ignore: Properties is not checked. Match: each tag named in Properties must be exactly equal. "
                + "Contain: the target's data must contain Properties.");
    }

    private static String yesNo(com.levviata.reflib.api.data.DataNode.Compound p, String key) {
        return p.getBool(key, false) ? "true" : "false";
    }

    private static String statLabel(String id) {
        StringBuilder out = new StringBuilder();
        for (String word : id.split("_")) {
            if (!word.isEmpty()) {
                out.append(out.length() > 0 ? " " : "").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return out.toString();
    }

    private boolean rowsOrdered;

    @Override
    public void initGui() {
        super.initGui();
        if (task == null && !rowsOrdered) {
            rowsOrdered = true;

            int start = 0;
            while (start < entries.size() && !entries.get(start).label.equals("Tags")) {
                start++;
            }
            start++;
            if (start < entries.size()) {
                List<Entry> rest = new java.util.ArrayList<>(entries.subList(start, entries.size()));
                rest.sort(java.util.Comparator.comparing(e -> e.label.toLowerCase(java.util.Locale.ROOT)));
                for (int i = 0; i < rest.size(); i++) {
                    entries.set(start + i, rest.get(i));
                }
            }
        }
        if (task != null && !rowsOrdered) {
            rowsOrdered = true;

            int from = 0;
            while (from < entries.size() && !entries.get(from).label.equals("Tags")) {
                from++;
            }
            from++;
            if (from < entries.size()) {
                List<Entry> middle = new java.util.ArrayList<>(entries.subList(from, entries.size()));
                Entry toast = null;
                for (Entry e : new java.util.ArrayList<>(middle)) {
                    if (e.label.equals("Disable Completion Toast")) {
                        toast = e;
                        middle.remove(e);
                    }
                }

                middle.sort(java.util.Comparator.comparing(e -> e.label.endsWith(" Position") ? "~1" + e.label
                        : e.label.endsWith(")") && e.label.contains(" Size (") ? "~2" + e.label : e.label.toLowerCase(java.util.Locale.ROOT)));
                if (toast != null) {
                    middle.add(toast);
                }
                for (int i = 0; i < middle.size(); i++) {
                    entries.set(from + i, middle.get(i));
                }
            }
        }
    }

    private void change(String op, String id, String key, String value) {
        emit(op, DataNode.Compound.empty().with("id", id).with("key", key).with("value", value));
    }

    @Override
    protected void accepted() {
        applyEdits();
        if (rewardDraft != null) {
            TableEdits.record("add_table_entry", DataNode.Compound.empty().with("id", rewardDraft.tableId()).with("weight", 1.0)
                    .with("entry", rewardDraft.entryId()).with("type", rewardDraft.type()).with("params", rewardDraft.params()));
            for (DataNode.Compound e : draftEdits) {
                String op = e.getString("op", "");
                if (op.equals("set_reward_prop")) {
                    TableEdits.record(op, e.getCompound("args"));
                } else {
                    TableEdits.send(op, e.getCompound("args"));
                }
            }
        }
        if (draft != null) {

            DataNode.Compound create = DataNode.Compound.empty().with("chapter", draft.chapter()).with("x", draft.x()).with("y", draft.y())
                    .with("task", draft.taskArgs()).with("edits", new DataNode.Lst(new java.util.ArrayList<DataNode>(draftEdits)));
            TableEdits.send("create_quest", create);
        }
    }

    private void applyEdits() {
        sendFlags();
        String kindName = task != null ? "task" : "reward";
        String ownId = task != null ? task.id() : reward.id();
        DataNode.Compound iconEdit = IconPicker.edit(kindName, ownId, iconChoice);
        if (iconEdit != null) {
            emit("set_icon", iconEdit);
        }
        if (!tags.equals(initialTags)) {
            change(task != null ? "set_task_prop" : "set_reward_prop", ownId, "tags", tags);
        }
        if (task != null) {
            if (!title.equals(initialTitle) || titleRow.confirmed && Untranslated.flagged(Untranslated.task(task.id()))) {
                change("set_task_prop", task.id(), "title", title.strip());
            }
            if (!amount.isEmpty() && !amount.equals(initialAmount)) {
                emit("task_value", DataNode.Compound.empty().with("id", task.id()).with("value", Long.parseLong(amount)));
            }
            if (!box.equals(initialBox)) {
                change("set_task_prop", task.id(), "box", box.strip());
            }
            if (!target.equals(initialTarget)) {
                change("set_task_prop", task.id(), "target", target.strip());
            }
            for (java.util.Map.Entry<String, String> e : extra.entrySet()) {
                // A new advancement clears the stored criteria, so these are sent again even if they read the same.
                boolean resend = e.getKey().equals("criterion") && !target.equals(initialTarget);
                if (resend || !e.getValue().equals(initialExtra.get(e.getKey()))) {
                    String ev = e.getValue().strip();
                    if (e.getKey().equals("stat")) {
                        for (String id : com.levviata.reflibquests.model.BookEditor.STATS) {
                            if (statLabel(id).equals(ev)) {
                                ev = "minecraft:" + id;
                            }
                        }
                    }
                    change("set_task_prop", task.id(), e.getKey(), e.getKey().equals("ignore_dimension") || e.getKey().equals("team_stage") ? ev.toLowerCase(java.util.Locale.ROOT) : ev);
                }
            }
            if (!optional.equals(initialOptional)) {
                change("set_task_prop", task.id(), "optional_task", optional.equals("true") ? "true" : "false");
            }
            if (!consume.equals(initialConsume)) {
                change("set_task_prop", task.id(), "consume_items", consume.toLowerCase(java.util.Locale.ROOT));
            }
        } else {
            if (!title.equals(initialTitle)) {
                change("set_reward_prop", reward.id(), "title", title.strip());
            }
            if (!amount.isEmpty() && !amount.equals(initialAmount)) {
                String key = reward.type().equals("item") ? "count" : reward.type();
                change("set_reward_prop", reward.id(), key, amount);
            }
            for (java.util.Map.Entry<String, String> e : extra.entrySet()) {
                boolean resend = e.getKey().equals("criterion")
                        && !java.util.Objects.equals(extra.get("advancement"), initialExtra.get("advancement"));
                if (resend || !e.getValue().equals(initialExtra.get(e.getKey()))) {
                    String v = e.getKey().equals("silent") || e.getKey().equals("remove") ? e.getValue().toLowerCase(java.util.Locale.ROOT) : e.getValue().strip();
                    change("set_reward_prop", reward.id(), e.getKey(), v);
                }
            }
            if (!team.equals(initialTeam)) {
                change("set_reward_prop", reward.id(), "team_reward", team.toLowerCase(java.util.Locale.ROOT));
            }
            if (!exclude.equals(initialExclude)) {
                change("set_reward_prop", reward.id(), "exclude_from_claim_all", exclude.toLowerCase(java.util.Locale.ROOT));
            }
            if (!ignoreBlocking.equals(initialIgnore)) {
                change("set_reward_prop", reward.id(), "ignore_reward_blocking", ignoreBlocking.toLowerCase(java.util.Locale.ROOT));
            }
            if (!auto.equals(initialAuto)) {
                change("set_reward_prop", reward.id(), "auto", AUTO_VALUES.get(AUTO_LABELS.indexOf(auto)));
            }
        }
    }

    private void sendFlags() {
        for (java.util.Map.Entry<String, String> e : flags.entrySet()) {
            if (!e.getValue().equals(initialFlags.get(e.getKey()))) {
                change(task != null ? "set_task_prop" : "set_reward_prop", task != null ? task.id() : reward.id(), e.getKey(),
                        e.getValue().toLowerCase(java.util.Locale.ROOT));
            }
        }
    }

    @Override
    protected void cancelled() {

    }
}
