/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.levviata.reflib.api.data.DataFiles;
import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.DependencyMode;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.QuestLink;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.Tristate;
import com.levviata.reflibquests.model.Definitions.WeightedReward;
import com.levviata.reflibquests.model.QuestBook;

/**
 * Reads a Better Questing Unofficial (CleanroomMC/BetterQuesting, 1.12.2) quest database into a {@link QuestBook}.
 *
 * <p>Two layouts are read, both written by {@code /bq_admin default}: the folder {@code DefaultQuests} ({@code QuestSettings.json},
 * {@code QuestLines/}, {@code Quests/}) and the single file ({@code DefaultQuests.json} or the world's {@code QuestDatabase.json}).
 * Only the database is read, not the players' progress, parties or lives.
 *
 * <p>A task or reward is converted only where this mod does exactly what Better Questing does. Every other one is kept whole
 * in an inert {@code custom} task or reward ({@link #CARRY}), so {@link BetterQuestingExporter} writes it back unchanged, and it
 * is named in the problems of the result. Nothing is guessed: what a conversion cannot carry is reported as lost.
 */
public final class BetterQuestingImporter {

    /** How many Better Questing pixels make one quest of this mod: 24 is the size Better Questing gives a new quest (QuestLineEntry). */
    static final double GRID = 24.0;

    /** Parameter of a {@code custom} task or reward that holds the Better Questing original as typed JSON. */
    static final String CARRY = "bq_original";

    /** Key of {@link Quest#raw} / {@link Chapter#raw} that holds what Better Questing keeps on a quest or quest line and this mod has no field for. */
    static final String EXTRA = "bq_extra";

    /** Key of {@link QuestBook#settings} that holds the Better Questing settings file. */
    /** Param of a converted reward: the index it had in its Better Questing quest. */
    static final String INDEX = "bq_reward_index";

    /** Keys of an item spec: the stack's tag and capabilities as Better Questing wrote them, with their number types. */
    static final String TYPED_NBT = "bq_nbt";
    static final String TYPED_CAPS = "bq_caps";

    static final String SETTINGS = "bq_settings";

    /** Key of {@link Chapter#raw} on the chapter that holds the quests that are in no quest line. */
    static final String NO_LINE_FLAG = "bq_no_quest_line";

    
    static final String NS = "betterquesting";
    private static final String STD = "bq_standard";
    private static final int WILDCARD = 32767;

    private final List<String> problems = new ArrayList<>();
    private final Map<String, Integer> lossy = new TreeMap<>();
    private int quests;
    private int tasks;
    private int rewards;
    private final QuestBook book = new QuestBook();

    private BetterQuestingImporter() {}

    // ---- ids: the 16 hex digits this mod gives every id (BookEditor.newId) -----------------------------------------

    private final java.util.Set<String> usedIds = new java.util.HashSet<>();
    private final Map<String, String> idByKey = new java.util.HashMap<>();

    /**
     * An id for what Better Questing numbers (or counts) as {@code key}. It comes from a SHA-256 of the key, so importing the same
     * database twice gives the same ids; a clash with an id already given is settled by hashing again with a counter.
     */
    private String hexId(String key) {
        String known = idByKey.get(key);
        if (known != null) {
            return known;
        }
        String id;
        int attempt = 0;
        do {
            try {
                byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                        .digest((attempt++ == 0 ? key : key + "#" + attempt).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                long v = 0;
                for (int i = 0; i < 8; i++) {
                    v = v << 8 | hash[i] & 0xFF;
                }
                id = String.format("%016X", v);
            } catch (java.security.NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        } while (id.equals("0000000000000000") || !usedIds.add(id));
        idByKey.put(key, id);
        return id;
    }

    private String questId(int id) {
        return hexId("quest:" + id);
    }

    private String lineId(int id) {
        return hexId("line:" + id);
    }

    private String taskId(int quest, int index) {
        return hexId("task:" + quest + ":" + index);
    }

    private String rewardId(int quest, int index, int part) {
        return hexId("reward:" + quest + ":" + index + ":" + part);
    }

    private String tableId(int quest, int index) {
        return hexId("table:" + quest + ":" + index);
    }

    // ---- entry -------------------------------------------------------------------------------------------------

    /**
     * @param source the {@code DefaultQuests} folder, a folder that holds it, or the single database file
     */
    public static UpstreamImporter.Result load(Path source) {
        BetterQuestingImporter in = new BetterQuestingImporter();
        in.run(source);
        for (Map.Entry<String, Integer> e : in.lossy.entrySet()) {
            in.problems.add("lossy: " + e.getValue() + " x " + e.getKey());
        }
        in.book.reindex();
        return new UpstreamImporter.Result(in.book, in.problems, in.quests, in.tasks, in.rewards);
    }

    /** True when the path holds a Better Questing database this class can read. */
    public static boolean applies(Path source) {
        return resolve(source) != null;
    }

    private record Source(Path settings, Path lineDir, Path questDir, Path single) {}

    private static Source resolve(Path source) {
        if (Files.isRegularFile(source)) {
            return new Source(null, null, null, source);
        }
        if (!Files.isDirectory(source)) {
            return null;
        }
        Path dir = Files.exists(source.resolve("QuestSettings.json")) ? source
                : Files.exists(source.resolve("DefaultQuests").resolve("QuestSettings.json")) ? source.resolve("DefaultQuests") : null;
        if (dir != null) {
            return new Source(dir.resolve("QuestSettings.json"), dir.resolve("QuestLines"), dir.resolve("Quests"), null);
        }
        for (String name : List.of("DefaultQuests.json", "QuestDatabase.json")) {
            if (Files.isRegularFile(source.resolve(name))) {
                return new Source(null, null, null, source.resolve(name));
            }
        }
        return null;
    }

    private void run(Path source) {
        Source src = resolve(source);
        if (src == null) {
            problems.add("no Better Questing database at " + source
                    + " (expected a DefaultQuests folder with QuestSettings.json, or DefaultQuests.json / QuestDatabase.json)");
            return;
        }
        BqTag settings;
        List<BqTag> lineTags = new ArrayList<>();
        Map<Integer, BqTag> questTags = new TreeMap<>();
        if (src.single() != null) {
            BqTag root = read(src.single());
            if (root == null) {
                return;
            }
            settings = root.compoundOf("questSettings");
            for (BqTag l : root.listOf("questLines")) {
                lineTags.add(l);
            }
            for (BqTag q : root.listOf("questDatabase")) {
                putQuest(questTags, q, null);
            }
        } else {
            BqTag s = read(src.settings());
            settings = s == null ? BqTag.compound() : s;
            List<Path> lineFiles = jsonFiles(src.lineDir());
            // Better Questing orders the quest line files by the digits of their names (QuestCommandDefaults.load).
            lineFiles.sort(Comparator.comparingLong(BetterQuestingImporter::digits));
            for (Path f : lineFiles) {
                BqTag t = read(f);
                if (t != null) {
                    lineTags.add(t);
                }
            }
            for (Path f : jsonFiles(src.questDir())) {
                BqTag t = read(f);
                if (t != null) {
                    putQuest(questTags, t, f);
                }
            }
        }
        readSettings(settings);
        readLines(lineTags, questTags);
    }

    private static long digits(Path file) {
        String d = file.getFileName().toString().replaceAll("[^0-9]+", "");
        try {
            return d.isEmpty() ? Long.MAX_VALUE : Long.parseLong(d);
        } catch (NumberFormatException ex) {
            return Long.MAX_VALUE;
        }
    }

    private void putQuest(Map<Integer, BqTag> out, BqTag tag, Path file) {
        int id = tag.has("questID") ? tag.integer("questID", -1) : -1;
        if (id < 0 && file != null) {
            // The same fallback Better Questing uses: the digits of the file name.
            long d = digits(file);
            id = d == Long.MAX_VALUE || d > Integer.MAX_VALUE ? -1 : (int) d;
        }
        if (id < 0) {
            problems.add("quest without an id skipped" + (file == null ? "" : ": " + file));
            return;
        }
        if (out.put(id, tag) != null) {
            problems.add("quest " + id + " is in the database twice; the later one is used");
        }
    }

    private BqTag read(Path file) {
        try {
            return BqTag.fromJson(DataFiles.readLenient(file));
        } catch (IOException | RuntimeException ex) {
            problems.add(file + ": " + ex.getMessage());
            return null;
        }
    }

    private List<Path> jsonFiles(Path dir) {
        List<Path> out = new ArrayList<>();
        if (dir == null || !Files.isDirectory(dir)) {
            return out;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")).forEach(out::add);
        } catch (IOException ex) {
            problems.add("cannot list " + dir + ": " + ex.getMessage());
        }
        out.sort(Comparator.comparing(Path::toString));
        return out;
    }

    // ---- settings ----------------------------------------------------------------------------------------------

    private void readSettings(BqTag settings) {
        // Better Questing keeps the file's own copy of the settings; they have no place in this mod's data, so they travel whole.
        book.settings = book.settings.with(SETTINGS, settings.toJsonText());
    }

    // ---- quest lines -------------------------------------------------------------------------------------------

    private static BqTag props(BqTag holder) {
        return holder.compoundOf("properties").compoundOf(NS);
    }

    private void readLines(List<BqTag> lines, Map<Integer, BqTag> questTags) {
        Map<Integer, Boolean> placed = new LinkedHashMap<>();
        int order = 0;
        List<BqTag> sorted = new ArrayList<>(lines);
        // lineOrder in Better Questing is the "order" key; lines without one keep the file order.
        sorted.sort(Comparator.comparingInt(l -> l.integer("order", Integer.MAX_VALUE)));
        for (BqTag line : sorted) {
            int id = line.integer("lineID", -1);
            if (id < 0) {
                problems.add("quest line without lineID skipped");
                continue;
            }
            BqTag p = props(line);
            Chapter c = new Chapter(lineId(id));
            c.order = order++;
            c.title = p.string("name", "New Quest Line");
            c.subtitle = lines(p.string("desc", "No Description"));
            c.icon = icon(p.has("icon") ? p.compoundOf("icon") : null, DataNode.Compound.empty().with("id", "minecraft:book"));
            BqTag extra = BqTag.compound();
            for (String key : List.of("visibility", "bg_image", "bg_size")) {
                if (p.has(key)) {
                    extra.put(key, p.get(key));
                }
            }
            if (!extra.map().isEmpty()) {
                c.raw = c.raw.with(EXTRA, extra.toJsonText());
            }
            c.raw = c.raw.with("bq_line_id", id);
            if (p.has("visibility") && !p.string("visibility", "NORMAL").equals("NORMAL")) {
                lossy("quest line visibility is not converted (" + p.string("visibility", "") + ")");
            }
            if (!p.string("bg_image", "").isEmpty()) {
                lossy("quest line background images are not converted");
            }
            book.chapters().add(c);
            for (BqTag entry : line.listOf("quests")) {
                int qid = entry.integer("id", -1);
                BqTag qt = questTags.get(qid);
                if (qt == null) {
                    problems.add("quest line " + id + " lists quest " + qid + ", which is not in the database");
                    continue;
                }
                int sx = entry.has("size") ? entry.integer("size", 24) : entry.integer("sizeX", 24);
                int sy = entry.has("size") ? sx : entry.integer("sizeY", 24);
                int px = entry.integer("x", 0);
                int py = entry.integer("y", 0);
                if (!placed.containsKey(qid)) {
                    placed.put(qid, true);
                    Quest q = readQuest(qid, qt);
                    q.x = px / GRID;
                    q.y = py / GRID;
                    q.size = sx / GRID;
                    if (sx != sy) {
                        lossy("quests that are not square (the quest keeps its width)");
                    }
                    q.raw = q.raw.with("bq_size", new DataNode.Lst(List.of(new DataNode.Int(sx), new DataNode.Int(sy))));
                    c.quests.add(q);
                } else {
                    // A quest on a second quest line: this mod shows it there as a link to the quest.
                    DataNode.Compound raw = DataNode.Compound.empty().with("bq_size", new DataNode.Lst(List.of(new DataNode.Int(sx), new DataNode.Int(sy))))
                            .with("bq_line_entry", true);
                    c.links.add(new QuestLink(hexId("link:" + qid + ":" + id), questId(qid), px / GRID, py / GRID, raw));
                }
            }
        }
        // Quests no quest line lists still exist in Better Questing (the editor can reach them), so they keep a place of their own.
        Chapter orphans = null;
        for (Map.Entry<Integer, BqTag> e : questTags.entrySet()) {
            if (placed.containsKey(e.getKey())) {
                continue;
            }
            if (orphans == null) {
                orphans = new Chapter(hexId("line:none"));
                orphans.title = "Quests without a quest line";
                orphans.order = order;
                orphans.raw = orphans.raw.with(NO_LINE_FLAG, true);
                problems.add("quests in no quest line were put in the chapter '" + orphans.title + "'; they are written back without a quest line");
            }
            Quest q = readQuest(e.getKey(), e.getValue());
            int n = orphans.quests.size();
            q.x = (n % 10) * 2.0;
            q.y = (n / 10) * 2.0;
            orphans.quests.add(q);
        }
        if (orphans != null) {
            book.chapters().add(orphans);
        }
    }

    // ---- quests ------------------------------------------------------------------------------------------------

    private Quest readQuest(int qid, BqTag tag) {
        quests++;
        Quest q = new Quest(questId(qid));
        q.raw = q.raw.with("bq_id", qid);
        BqTag p = props(tag);
        q.title = p.string("name", "New Quest");
        q.description = lines(p.string("desc", "No Description"));
        q.icon = icon(p.has("icon") ? p.compoundOf("icon") : null, DataNode.Compound.empty().with("id", "minecraft:nether_star"));
        q.shape = shape(p.string("frame", "ROUNDED_SQUARE"));
        q.disableToast = p.bool("isSilent", false);

        String questLogic = p.string("questLogic", "AND");
        switch (questLogic) {
            case "AND" -> q.dependencyMode = DependencyMode.ALL_COMPLETED;
            case "OR" -> q.dependencyMode = DependencyMode.ONE_COMPLETED;
            default -> lossy("quest logic " + questLogic + " (this mod has all and one only)");
        }
        String taskLogic = p.string("taskLogic", "AND");
        switch (taskLogic) {
            case "AND" -> q.orTasks = false;
            case "OR" -> q.orTasks = true;
            default -> lossy("task logic " + taskLogic + " (this mod has all and one only)");
        }
        int repeat = p.integer("repeatTime", -1);
        if (repeat >= 0) {
            q.canRepeat = Tristate.TRUE;
            // Better Questing counts the cooldown in ticks (PanelButtonQuest divides it by 20), this mod in seconds (ProgressEngine).
            q.repeatCooldown = repeat / 20;
            if (repeat % 20 != 0) {
                lossy("repeat cooldowns that are not whole seconds");
            }
            if (!p.bool("repeat_relative", true)) {
                lossy("repeat cooldowns counted from the quest's completion");
            }
        }
        String vis = p.string("visibility", "NORMAL");
        BqTag extra = BqTag.compound();
        for (String key : List.of("visibility", "lockedProgress", "simultaneous", "ignoresView", "isGlobal", "globalShare", "snd_complete", "snd_update", "snd_unlock", "isMain")) {
            if (p.has(key)) {
                extra.put(key, p.get(key));
            }
        }
        if (!vis.equals("NORMAL")) {
            lossy("quest visibility " + vis);
        }
        for (String key : List.of("lockedProgress", "simultaneous", "ignoresView", "isGlobal", "globalShare")) {
            if (p.bool(key, false)) {
                lossy("quest property " + key);
            }
        }
        boolean autoClaim = p.bool("autoClaim", false);
        if (!extra.map().isEmpty()) {
            q.raw = q.raw.with(EXTRA, extra.toJsonText());
        }

        int[] pre = tag.intArray("preRequisites");
        byte[] types = tag.byteArray("preRequisiteTypes");
        boolean typed = false;
        for (int i = 0; i < pre.length; i++) {
            if (pre[i] >= 0) {
                q.dependencies.add(questId(pre[i]));
                if (i < types.length && types[i] != 0) {
                    typed = true;
                }
            }
        }
        if (typed) {
            q.raw = q.raw.with("bq_prerequisite_types", new DataNode.Lst(bytesOf(types)));
            lossy("implicit and hidden quest prerequisites (they are plain prerequisites here)");
        }

        List<BqTag> taskTags = new ArrayList<>(tag.listOf("tasks"));
        for (int i = 0; i < taskTags.size(); i++) {
            BqTag t = taskTags.get(i);
            int index = t.integer("index", i);
            q.tasks.add(task(qid, index, t));
            tasks++;
        }
        List<BqTag> rewardTags = new ArrayList<>(tag.listOf("rewards"));
        for (int i = 0; i < rewardTags.size(); i++) {
            BqTag r = rewardTags.get(i);
            int index = r.integer("index", i);
            for (Reward reward : reward(qid, index, r, autoClaim)) {
                // The exporter puts the item stacks that share an index back into one Better Questing reward.
                q.rewards.add(reward.type().equals("custom") ? reward : new Reward(reward.id(), reward.type(), reward.params().with(INDEX, index)));
                rewards++;
            }
        }
        return q;
    }

    private static List<DataNode> bytesOf(byte[] b) {
        List<DataNode> out = new ArrayList<>();
        for (byte v : b) {
            out.add(new DataNode.Int(v));
        }
        return out;
    }

    private static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        if (!text.isEmpty()) {
            for (String line : text.split("\n", -1)) {
                out.add(line);
            }
        }
        return out;
    }

    /** Better Questing's frame names that mean the same shape by name here; the others have no equal shape in this mod. */
    static final Map<String, String> SHAPES = Map.of("SQUARE", "square", "ROUNDED_SQUARE", "rsquare", "CIRCLE", "circle", "HEXAGON", "hexagon",
            "PENTAGON", "pentagon", "DIAMOND", "diamond", "HEART", "heart", "GEAR", "gear", "EMPTY", "none");

    private String shape(String frame) {
        String s = SHAPES.get(frame);
        if (s == null) {
            lossy("quest frame " + frame + " (this mod has no such shape; it shows the default one)");
            return "";
        }
        return s;
    }

    private void lossy(String what) {
        lossy.merge(what, 1, Integer::sum);
    }

    // ---- items -------------------------------------------------------------------------------------------------

    /** A Better Questing stack as an item spec of this mod; null when it holds no item. */
    private DataNode.Compound spec(BqTag stack) {
        if (stack == null) {
            return null;
        }
        BqTag idTag = stack.get("id");
        String id = idTag != null && idTag.id == BqTag.STRING ? (String) idTag.value : "";
        if (id.isEmpty() || id.equals("minecraft:air")) {
            return null;
        }
        DataNode.Compound out = DataNode.Compound.empty().with("id", id);
        int damage = stack.integer("Damage", 0);
        if (damage >= 0 && damage != WILDCARD) {
            out = out.with("damage", damage);
        }
        BqTag tag = stack.get("tag");
        if (tag != null && tag.id == BqTag.COMPOUND && !tag.map().isEmpty()) {
            out = out.with("nbt", tag.toCompoundNode());
            // Reflib's data has no byte or short, so the tag is also kept as Better Questing wrote it; the exporter uses it while "nbt" is unchanged.
            out = out.with(TYPED_NBT, tag.toJsonText());
        }
        BqTag caps = stack.get("ForgeCaps");
        if (caps != null && caps.id == BqTag.COMPOUND && !caps.map().isEmpty()) {
            out = out.with("caps", caps.toCompoundNode());
            out = out.with(TYPED_CAPS, caps.toJsonText());
        }
        if (!stack.string("OreDict", "").isEmpty()) {
            lossy("ore dictionary names on stacks (only the stack itself is matched)");
        }
        return out;
    }

    private static boolean wildcard(BqTag stack) {
        int damage = stack.integer("Damage", 0);
        return damage < 0 || damage == WILDCARD;
    }

    private DataNode.Compound icon(BqTag stack, DataNode.Compound def) {
        DataNode.Compound s = stack == null ? null : spec(stack);
        return s == null ? def : s;
    }

    // ---- tasks -------------------------------------------------------------------------------------------------

    private Task task(int qid, int index, BqTag t) {
        String type = t.string("taskID", "");
        String id = taskId(qid, index);
        DataNode.Compound p = DataNode.Compound.empty();
        boolean optional = t.bool("optional", false);
        switch (type) {
            case STD + ":checkbox" -> {
                if (optional) {
                    p = p.with("optional_task", true);
                }
                return new Task(id, "checkmark", p);
            }
            case STD + ":retrieval", STD + ":optional_retrieval" -> {
                Task item = retrieval(id, t, type.endsWith("optional_retrieval") || optional);
                if (item != null) {
                    return item;
                }
            }
            case STD + ":xp" -> {
                if (!t.bool("consume", true)) {
                    return carried(id, t, "xp task that does not take the experience");
                }
                p = p.with("value", Math.max(1, t.integer("amount", 30)));
                if (!t.bool("isLevels", true)) {
                    p = p.with("points", true);
                }
                if (optional) {
                    p = p.with("optional_task", true);
                }
                return new Task(id, "xp", p);
            }
            case STD + ":advancement" -> {
                String adv = t.string("advancement_id", "");
                if (adv.isEmpty()) {
                    return carried(id, t, "advancement task without an advancement");
                }
                p = p.with("advancement", adv);
                if (optional) {
                    p = p.with("optional_task", true);
                }
                return new Task(id, "advancement", p);
            }
            case STD + ":hunt" -> {
                if (!t.string("damageType", "").isEmpty() || !t.bool("ignoreNBT", true) && !t.compoundOf("targetNBT").map().isEmpty()) {
                    return carried(id, t, "hunt task with a damage type or an entity tag");
                }
                if (t.bool("subtypes", true)) {
                    lossy("hunt tasks that count subtypes of the entity (kill tasks match the entity exactly)");
                }
                p = p.with("entity", t.string("target", "minecraft:zombie")).with("value", Math.max(1, t.integer("required", 1)));
                if (optional) {
                    p = p.with("optional_task", true);
                }
                return new Task(id, "kill", p);
            }
            case STD + ":location" -> {
                // Only the case both mods treat alike: being in a dimension, wherever in it.
                boolean plain = t.string("biome", "").isEmpty() && t.string("structure", "").isEmpty() && t.integer("range", -1) <= 0
                        && !t.bool("invert", false) && !t.bool("visible", false);
                if (plain) {
                    p = p.with("dimension", String.valueOf(t.integer("dimension", 0)));
                    if (optional) {
                        p = p.with("optional_task", true);
                    }
                    return new Task(id, "dimension", p);
                }
            }
            default -> {
                // falls through to the carried copy below
            }
        }
        return carried(id, t, type.isEmpty() ? "task without a type" : type.replace(STD + ":", "") + " task");
    }

    private Task retrieval(String id, BqTag t, boolean optional) {
        String logic = t.string("entryLogic", "AND");
        if (!logic.equals("AND") && !logic.equals("OR")) {
            return null;
        }
        List<DataNode.Compound> specs = new ArrayList<>();
        boolean anyWildcard = false;
        boolean anyExact = false;
        for (BqTag stack : t.listOf("requiredItems")) {
            DataNode.Compound s = spec(stack);
            if (s == null) {
                continue;
            }
            if (wildcard(stack)) {
                anyWildcard = true;
            } else {
                anyExact = true;
            }
            specs.add(s.with("count", Math.max(1, stack.integer("Count", 1))));
        }
        if (specs.isEmpty()) {
            return null;
        }
        if (anyWildcard && anyExact) {
            return null;
        }
        DataNode.Compound p = DataNode.Compound.empty();
        if (specs.size() == 1) {
            DataNode.Compound only = specs.get(0);
            p = p.with("item", only.without("count")).with("count", only.getLong("count", 1));
        } else {
            List<DataNode> list = new ArrayList<>(specs);
            p = p.with("item", new DataNode.Lst(list)).with("min_submitted", logic.equals("AND") ? specs.size() : 1);
        }
        // Better Questing always compares the damage unless the stack is a wildcard (ItemComparison.StackMatch); this mod ignores it by default.
        if (anyExact) {
            p = p.with("ignore_damage", false);
        }
        // ItemComparison.StackMatch: NBT is compared unless ignoreNBT, and then only the tags the stack has (partial) or all of them.
        boolean ignoreNbt = t.bool("ignoreNBT", false);
        boolean partial = t.bool("partialMatch", true);
        p = p.with("nbt_mode", ignoreNbt ? "ignore" : partial ? "contain" : "match");
        p = p.with("consume_items", t.bool("consume", false));
        if (t.bool("autoConsume", false)) {
            lossy("retrieval tasks that take items automatically (auto consume)");
        }
        if (t.bool("groupDetect", false)) {
            lossy("retrieval tasks that count the items of the whole party (group detect)");
        }
        if (optional) {
            p = p.with("optional_task", true);
        }
        return new Task(id, "item", p);
    }

    /** A task this mod has no exact equal for: kept whole, in a task no check ever completes. */
    private Task carried(String id, BqTag t, String what) {
        problems.add("task " + id + " (" + what + ") has no exact equal in this mod; it is kept as an inert custom task and written back unchanged");
        DataNode.Compound p = DataNode.Compound.empty().with("value", 1).with("title", "[Better Questing] " + what).with(CARRY, t.toJsonText());
        return new Task(id, "custom", p);
    }

    // ---- rewards -----------------------------------------------------------------------------------------------

    private List<Reward> reward(int qid, int index, BqTag r, boolean autoClaim) {
        String type = r.string("rewardID", "");
        List<Reward> out = new ArrayList<>();
        String auto = autoClaim ? "enabled" : null;
        switch (type) {
            case STD + ":item" -> {
                int part = 0;
                for (BqTag stack : r.listOf("rewards")) {
                    DataNode.Compound s = spec(stack);
                    if (s != null) {
                        DataNode.Compound p = DataNode.Compound.empty().with("item", s).with("count", Math.max(1, stack.integer("Count", 1)));
                        out.add(new Reward(rewardId(qid, index, part++), "item", withAuto(p, auto)));
                    }
                }
                if (out.isEmpty()) {
                    out.add(carriedReward(qid, index, r, "item reward without an item"));
                }
                // The stacks of one Better Questing reward are one reward there; the exporter joins the parts of one index again.
                return out;
            }
            case STD + ":choice" -> {
                RewardTable table = new RewardTable(tableId(qid, index));
                table.title = "Quest " + qid + " choice";
                int n = 0;
                for (BqTag stack : r.listOf("choices")) {
                    DataNode.Compound s = spec(stack);
                    if (s != null) {
                        DataNode.Compound p = DataNode.Compound.empty().with("item", s).with("count", Math.max(1, stack.integer("Count", 1)));
                        table.entries.add(new WeightedReward(1.0f, new Reward(hexId("reward:" + qid + ":" + index + ":entry" + n++), "item", p)));
                    }
                }
                if (table.entries.isEmpty()) {
                    out.add(carriedReward(qid, index, r, "choice reward without a choice"));
                    return out;
                }
                book.tables().put(table.id, table);
                out.add(new Reward(rewardId(qid, index, 0), "choice", withAuto(DataNode.Compound.empty().with("table_id", table.id), auto)));
                return out;
            }
            case STD + ":xp" -> {
                int amount = Math.max(1, r.integer("amount", 1));
                boolean levels = r.bool("isLevels", true);
                DataNode.Compound p = levels ? DataNode.Compound.empty().with("xp_levels", amount) : DataNode.Compound.empty().with("xp", amount);
                out.add(new Reward(rewardId(qid, index, 0), levels ? "xp_levels" : "xp", withAuto(p, auto)));
                return out;
            }
            case STD + ":command" -> {
                String command = r.string("command", "");
                // Better Questing replaces VAR_NAME and VAR_UUID, splits the lines of a script, and with "viaPlayer" runs it as the player.
                boolean plain = !command.isEmpty() && !command.contains("\n") && !command.contains("VAR_NAME") && !command.contains("VAR_UUID")
                        && !r.bool("viaPlayer", false);
                if (plain) {
                    // RewardCommandSender answers canUseCommand with true for every level, so the command may run at the highest one.
                    boolean script = r.bool("asScript", true);
                    String run = script && command.startsWith("/") ? command.substring(1) : command;
                    DataNode.Compound p = DataNode.Compound.empty().with("command", run).with("permission_level", 4);
                    out.add(new Reward(rewardId(qid, index, 0), "command", withAuto(p, auto)));
                    return out;
                }
                out.add(carriedReward(qid, index, r, "command reward that uses VAR_NAME, VAR_UUID, several lines or the player's rights"));
                return out;
            }
            default -> {
                out.add(carriedReward(qid, index, r, type.isEmpty() ? "reward without a type" : type.replace(STD + ":", "") + " reward"));
                return out;
            }
        }
    }

    private static DataNode.Compound withAuto(DataNode.Compound p, String auto) {
        return auto == null ? p : p.with("auto", auto);
    }

    private Reward carriedReward(int qid, int index, BqTag r, String what) {
        String id = rewardId(qid, index, 0);
        problems.add("reward " + id + " (" + what + ") has no exact equal in this mod; it is kept as an inert custom reward and written back unchanged");
        return new Reward(id, "custom", DataNode.Compound.empty().with("title", "[Better Questing] " + what).with(CARRY, r.toJsonText()));
    }
}
