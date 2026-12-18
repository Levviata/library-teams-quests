/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.DependencyMode;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.QuestLink;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.Tristate;
import com.levviata.reflibquests.model.ItemEntries;
import com.levviata.reflibquests.model.QuestBook;

/**
 * Writes a {@link QuestBook} as a Better Questing Unofficial (CleanroomMC/BetterQuesting, 1.12.2) quest database, the way
 * {@code /bq_admin default save} writes it: the folder {@code DefaultQuests} ({@code QuestSettings.json}, {@code QuestLines/},
 * {@code Quests/}), or the single file of {@code /bq_admin default saveLegacy}. Only the database is written, not progress.
 *
 * <p>Better Questing has no equal for many things of this mod. Those are left out and named in the problems of the result,
 * never turned into something similar. What {@link BetterQuestingImporter} carried over whole comes back unchanged.
 */
public final class BetterQuestingExporter {

    public record Result(List<String> problems, int lines, int quests, int tasks, int rewards) {}

    /** The format Better Questing 4.x writes and reads as current (BetterQuesting.FORMAT). */
    static final String FORMAT = "2.1.0";

    private static final String STD = "bq_standard";
    private static final int WILDCARD = 32767;
    private static final int FILE_NAME_MAX_LENGTH = 16;

    private final QuestBook book;
    private final List<String> problems = new ArrayList<>();
    private final Map<String, Integer> lossy = new TreeMap<>();
    private final Map<String, Integer> questIds = new LinkedHashMap<>();
    private final Map<String, Integer> lineIds = new LinkedHashMap<>();
    private int tasks;
    private int rewards;

    private BetterQuestingExporter(QuestBook book) {
        this.book = book;
    }

    // ---- entry -------------------------------------------------------------------------------------------------

    /** Writes the folder layout into {@code folder}; an existing Better Questing folder there is replaced, any other non-empty folder is refused. */
    public static Result export(QuestBook book, Path folder) throws IOException {
        BetterQuestingExporter ex = new BetterQuestingExporter(book);
        Built built = ex.build();
        prepare(folder);
        Files.createDirectories(folder);
        write(folder.resolve("QuestSettings.json"), built.settings.put("format", FORMAT));
        Path lineDir = folder.resolve("QuestLines");
        Files.createDirectories(lineDir);
        for (Built.Line l : built.lines) {
            write(lineDir.resolve(fileName(l.name, l.id) + ".json"), l.tag);
        }
        for (Built.QuestFile q : built.quests) {
            Path dir = folder.resolve("Quests");
            if (q.lineIds.isEmpty()) {
                dir = dir.resolve("NoQuestLine");
            } else if (q.lineIds.size() == 1) {
                int id = q.lineIds.get(0);
                dir = dir.resolve(fileName(built.lineNames.get(id), id));
            } else {
                dir = dir.resolve("MultipleQuestLine");
            }
            Files.createDirectories(dir);
            write(dir.resolve(fileName(q.name, q.id) + ".json"), q.tag);
        }
        return ex.result(built);
    }

    /** Writes the single-file layout ({@code questSettings}, {@code questDatabase}, {@code questLines}) to {@code file}. */
    public static Result exportSingleFile(QuestBook book, Path file) throws IOException {
        BetterQuestingExporter ex = new BetterQuestingExporter(book);
        Built built = ex.build();
        BqTag root = BqTag.compound();
        BqTag settings = built.settings;
        root.put("questSettings", settings);
        List<BqTag> quests = new ArrayList<>();
        for (Built.QuestFile q : built.quests) {
            quests.add(q.tag);
        }
        List<BqTag> lines = new ArrayList<>();
        for (Built.Line l : built.lines) {
            lines.add(l.tag);
        }
        root.put("questDatabase", BqTag.list(quests));
        root.put("questLines", BqTag.list(lines));
        root.put("format", FORMAT);
        if (file.toAbsolutePath().getParent() != null) {
            Files.createDirectories(file.toAbsolutePath().getParent());
        }
        write(file, root);
        return ex.result(built);
    }

    private Result result(Built built) {
        for (Map.Entry<String, Integer> e : lossy.entrySet()) {
            problems.add("lossy: " + e.getValue() + " x " + e.getKey());
        }
        return new Result(problems, built.lines.size(), built.quests.size(), tasks, rewards);
    }

    private static void prepare(Path folder) throws IOException {
        if (!Files.exists(folder)) {
            return;
        }
        if (!Files.isDirectory(folder)) {
            throw new IOException(folder + " is a file, not a folder");
        }
        boolean empty;
        try (Stream<Path> s = Files.list(folder)) {
            empty = s.findAny().isEmpty();
        }
        if (empty) {
            return;
        }
        // Better Questing's own save does the same: it replaces a folder that is a database and leaves any other folder alone.
        if (!Files.exists(folder.resolve("QuestSettings.json"))) {
            throw new IOException(folder + " is not empty and holds no Better Questing database; nothing was written");
        }
        for (String sub : List.of("QuestLines", "Quests")) {
            deleteTree(folder.resolve(sub));
        }
        Files.deleteIfExists(folder.resolve("QuestSettings.json"));
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> all = new ArrayList<>();
            walk.sorted(Comparator.reverseOrder()).forEach(all::add);
            for (Path p : all) {
                Files.delete(p);
            }
        }
    }

    private static void write(Path file, BqTag tag) throws IOException {
        Files.writeString(file, tag.toPrettyJson(), StandardCharsets.UTF_8);
    }

    /**
     * The file name Better Questing gives (QuestCommandDefaults.save): the letters of the name, 16 at most, a dash and the id.
     * Only letters may be in the name, because Better Questing finds the id again by taking the digits out of the file name.
     */
    static String fileName(String name, int id) {
        String letters = (name == null ? "" : name).replaceAll("§[0-9a-fk-or]", "").replaceAll("[^a-zA-Z]", "");
        if (letters.length() > FILE_NAME_MAX_LENGTH) {
            letters = letters.substring(0, FILE_NAME_MAX_LENGTH);
        }
        return letters + "-" + id;
    }

    /** The Better Questing tag kept in a carried copy; null (and a problem) when the copy was damaged by hand. */
    private BqTag carriedTag(String text) {
        try {
            return BqTag.fromJsonText(text);
        } catch (IllegalArgumentException ex) {
            problems.add("a carried Better Questing copy could not be read and was left out: " + ex.getMessage());
            return null;
        }
    }

    private void lossy(String what) {
        lossy.merge(what, 1, Integer::sum);
    }

    // ---- building ----------------------------------------------------------------------------------------------

    private static final class Built {
        static final class Line {
            int id;
            String name;
            BqTag tag;
        }

        static final class QuestFile {
            int id;
            String name;
            BqTag tag;
            final List<Integer> lineIds = new ArrayList<>();
        }

        BqTag settings = BqTag.compound();
        final List<Line> lines = new ArrayList<>();
        final List<QuestFile> quests = new ArrayList<>();
        final Map<Integer, String> lineNames = new LinkedHashMap<>();
    }

    private Built build() {
        Built out = new Built();
        assignIds();
        String carried = book.settings.getString(BetterQuestingImporter.SETTINGS, "");
        if (!carried.isEmpty()) {
            BqTag s = carriedTag(carried);
            if (s != null) {
                s.map().remove("format");
                out.settings = s;
            }
        }
        if (!book.groups().isEmpty()) {
            lossy("chapter groups (Better Questing has quest lines only)");
        }

        Map<Integer, Built.QuestFile> files = new LinkedHashMap<>();
        int order = 0;
        List<Chapter> chapters = new ArrayList<>(book.chapters());
        for (Chapter c : chapters) {
            boolean noLine = c.raw.getBool(BetterQuestingImporter.NO_LINE_FLAG, false);
            Integer lineId = noLine ? null : lineIds.get(c.id);
            if (!noLine) {
                if (!c.images.isEmpty()) {
                    lossy("chapter images and text boxes");
                }
                Built.Line line = new Built.Line();
                line.id = lineId;
                line.name = c.title;
                line.tag = line(c, lineId, order++);
                out.lines.add(line);
                out.lineNames.put(lineId, c.title);
            }
            for (Quest q : c.quests) {
                int qid = questIds.get(q.id);
                Built.QuestFile f = new Built.QuestFile();
                f.id = qid;
                f.name = q.title;
                f.tag = quest(q, c, qid);
                if (lineId != null) {
                    f.lineIds.add(lineId);
                }
                files.put(qid, f);
                if (lineId != null) {
                    ((BqTag) out.lines.get(out.lines.size() - 1).tag).listOf("quests").add(entry(qid, q.x, q.y, sizeOf(q)));
                }
            }
        }
        // A quest shown on other chapters through a link is on those quest lines in Better Questing too.
        for (Chapter c : chapters) {
            if (c.raw.getBool(BetterQuestingImporter.NO_LINE_FLAG, false)) {
                continue;
            }
            Integer lineId = lineIds.get(c.id);
            Built.Line line = null;
            for (Built.Line l : out.lines) {
                if (l.id == lineId) {
                    line = l;
                }
            }
            for (QuestLink link : c.links) {
                Integer target = questIds.get(link.linkedQuest());
                Quest tq = book.quest(link.linkedQuest());
                if (target == null || tq == null || line == null) {
                    problems.add("quest link " + link.id() + " points at the unknown quest " + link.linkedQuest() + "; skipped");
                    continue;
                }
                int[] size = sizeOf(tq);
                DataNode sz = link.raw().get("bq_size");
                if (sz instanceof DataNode.Lst l && l.items().size() == 2 && l.items().get(0) instanceof DataNode.Int a && l.items().get(1) instanceof DataNode.Int b
                        && Math.round(tq.size * BetterQuestingImporter.GRID) == a.value()) {
                    size = new int[] {a.value(), b.value()};
                }
                line.tag.listOf("quests").add(entry(target, link.x(), link.y(), size));
                Built.QuestFile f = files.get(target);
                if (f != null && !f.lineIds.contains(lineId)) {
                    f.lineIds.add(lineId);
                }
            }
        }
        out.quests.addAll(files.values());
        return out;
    }

    private void assignIds() {
        Set<Integer> usedQ = new HashSet<>();
        Set<Integer> usedL = new HashSet<>();
        List<String> pendingQ = new ArrayList<>();
        List<String> pendingL = new ArrayList<>();
        for (Chapter c : book.chapters()) {
            if (!c.raw.getBool(BetterQuestingImporter.NO_LINE_FLAG, false)) {
                Integer own = c.raw.has("bq_line_id") ? Integer.valueOf(c.raw.getInt("bq_line_id", -1)) : null;
                if (own != null && own >= 0 && usedL.add(own)) {
                    lineIds.put(c.id, own);
                } else {
                    pendingL.add(c.id);
                }
            }
            for (Quest q : c.quests) {
                Integer own = q.raw.has("bq_id") ? Integer.valueOf(q.raw.getInt("bq_id", -1)) : null;
                if (own != null && own >= 0 && usedQ.add(own)) {
                    questIds.put(q.id, own);
                } else {
                    pendingQ.add(q.id);
                }
            }
        }
        int next = 0;
        for (String id : pendingL) {
            while (usedL.contains(next)) {
                next++;
            }
            usedL.add(next);
            lineIds.put(id, next);
        }
        next = 0;
        for (String id : pendingQ) {
            while (usedQ.contains(next)) {
                next++;
            }
            usedQ.add(next);
            questIds.put(id, next);
        }
    }

    private static Integer parse(String digits) {
        try {
            return Integer.valueOf(digits);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static int[] sizeOf(Quest q) {
        DataNode sz = q.raw.get("bq_size");
        long px = Math.max(1, Math.round(q.size * BetterQuestingImporter.GRID));
        if (sz instanceof DataNode.Lst l && l.items().size() == 2 && l.items().get(0) instanceof DataNode.Int a && l.items().get(1) instanceof DataNode.Int b
                && a.value() == px) {
            return new int[] {a.value(), b.value()};
        }
        return new int[] {(int) px, (int) px};
    }

    private static BqTag entry(int questId, double x, double y, int[] size) {
        return BqTag.compound().put("id", questId).put("x", (int) Math.round(x * BetterQuestingImporter.GRID))
                .put("y", (int) Math.round(y * BetterQuestingImporter.GRID)).put("sizeX", size[0]).put("sizeY", size[1]);
    }

    // ---- quest lines -------------------------------------------------------------------------------------------

    private BqTag line(Chapter c, int id, int order) {
        BqTag p = BqTag.compound();
        p.put("name", c.title.isEmpty() ? "New Quest Line" : c.title);
        p.put("desc", c.subtitle.isEmpty() ? "No Description" : String.join("\n", c.subtitle));
        p.put("icon", stack(c.icon, 1, false));
        String extra = c.raw.getString(BetterQuestingImporter.EXTRA, "");
        if (!extra.isEmpty()) {
            BqTag kept = carriedTag(extra);
            if (kept != null) {
                for (Map.Entry<String, BqTag> e : kept.map().entrySet()) {
                    p.put(e.getKey(), e.getValue());
                }
            }
        }
        if (c.alwaysInvisible) {
            lossy("chapters that are always invisible");
        }
        BqTag props = BqTag.compound().put(BetterQuestingImporter.NS, p);
        return BqTag.compound().put("properties", props).put("quests", BqTag.list(new ArrayList<>())).put("lineID", id).put("order", order);
    }

    // ---- quests ------------------------------------------------------------------------------------------------

    private BqTag quest(Quest q, Chapter chapter, int id) {
        BqTag p = BqTag.compound();
        p.put("name", q.title.isEmpty() ? "New Quest" : q.title);
        p.put("desc", q.description.isEmpty() ? "No Description" : String.join("\n", q.description));
        p.put("icon", stack(q.icon, 1, false));
        p.put("frame", frameOf(q.shape.isEmpty() ? chapter.defaultQuestShape : q.shape));
        p.put("isSilent", q.disableToast);
        switch (q.dependencyMode) {
            case ALL_COMPLETED -> p.put("questLogic", "AND");
            case ONE_COMPLETED -> p.put("questLogic", "OR");
            case ALL_STARTED -> {
                lossy("quests that need their prerequisites started, not completed");
                p.put("questLogic", "AND");
            }
            default -> {
                lossy("quests that need their prerequisites started, not completed");
                p.put("questLogic", "OR");
            }
        }
        p.put("taskLogic", q.orTasks ? "OR" : "AND");
        boolean repeat = q.canRepeat == Tristate.TRUE || q.canRepeat == Tristate.DEFAULT && chapter.defaultRepeatable;
        if (repeat) {
            p.put("repeatTime", q.repeatCooldown * 20);
        }
        boolean autoClaim = false;
        for (Reward r : q.rewards) {
            autoClaim |= r.autoClaim().equals("enabled");
        }
        if (autoClaim) {
            p.put("autoClaim", true);
        }
        String extra = q.raw.getString(BetterQuestingImporter.EXTRA, "");
        if (!extra.isEmpty()) {
            BqTag kept = carriedTag(extra);
            if (kept != null) {
                for (Map.Entry<String, BqTag> e : kept.map().entrySet()) {
                    p.put(e.getKey(), e.getValue());
                }
            }
        }
        if (!q.subtitle.isEmpty()) {
            lossy("quest subtitles (Better Questing has a title and a description only)");
        }
        if (q.minRequiredDependencies > 0) {
            lossy("a minimum number of prerequisites");
        }
        if (q.optional || q.invisible || q.hideUntilDepsVisible != Tristate.DEFAULT || q.hideUntilDepsComplete != Tristate.DEFAULT) {
            lossy("optional and hidden quests");
        }

        BqTag out = BqTag.compound();
        out.put("properties", BqTag.compound().put(BetterQuestingImporter.NS, p));
        out.put("questID", id);
        List<Integer> pre = new ArrayList<>();
        for (String dep : q.dependencies) {
            Integer d = questIds.get(dep);
            if (d == null) {
                problems.add("quest " + q.id + " needs " + dep + ", which is not in the book; the prerequisite was left out");
            } else {
                pre.add(d);
            }
        }
        int[] preArray = pre.stream().mapToInt(Integer::intValue).toArray();
        out.put("preRequisites", BqTag.ints(preArray));
        DataNode types = q.raw.get("bq_prerequisite_types");
        if (types instanceof DataNode.Lst l && l.items().size() == preArray.length && preArray.length == q.dependencies.size()) {
            byte[] b = new byte[preArray.length];
            for (int i = 0; i < b.length; i++) {
                b[i] = (byte) ((DataNode.Int) l.items().get(i)).value();
            }
            out.put("preRequisiteTypes", BqTag.bytes(b));
        }

        List<BqTag> taskTags = new ArrayList<>();
        for (Task t : q.tasks) {
            BqTag tag = task(q, chapter, t, taskTags.size());
            if (tag != null) {
                taskTags.add(tag);
                tasks++;
            }
        }
        out.put("tasks", BqTag.list(taskTags));
        out.put("rewards", BqTag.list(rewards(q, id)));
        return out;
    }

    private static String frameOf(String shape) {
        for (Map.Entry<String, String> e : BetterQuestingImporter.SHAPES.entrySet()) {
            if (e.getValue().equals(shape)) {
                return e.getKey();
            }
        }
        return "ROUNDED_SQUARE";
    }

    // ---- items -------------------------------------------------------------------------------------------------

    /** A stack of Better Questing from an item spec of this mod; null when the spec is a filter or has no id. */
    private static BqTag stack(DataNode.Compound spec, long count, boolean wildcard) {
        String id = spec.getString("id", "");
        if (id.isEmpty()) {
            return BqTag.compound().put("id", "minecraft:nether_star").put("Count", 1).put("Damage", BqTag.shrt(0));
        }
        BqTag s = BqTag.compound().put("id", id).put("Count", (int) Math.max(1, Math.min(Integer.MAX_VALUE, count)));
        s.put("Damage", BqTag.shrt(wildcard ? WILDCARD : Math.max(0, spec.getInt("damage", 0))));
        if (!spec.getCompound("nbt").entries().isEmpty()) {
            s.put("tag", typed(spec, "nbt", BetterQuestingImporter.TYPED_NBT));
        }
        if (!spec.getCompound("caps").entries().isEmpty()) {
            s.put("ForgeCaps", typed(spec, "caps", BetterQuestingImporter.TYPED_CAPS));
        }
        return s;
    }

    /**
     * The tag of a stack. Reflib's data has no byte or short, so a stack that came from Better Questing keeps its original tag next to
     * the converted one, and that original is written back as long as the converted one has not been edited since. Anything else is
     * written with the widths {@link BqTag#fromNode} gives it.
     */
    private static BqTag typed(DataNode.Compound spec, String key, String typedKey) {
        String text = spec.getString(typedKey, "");
        if (!text.isEmpty()) {
            try {
                BqTag original = BqTag.fromJsonText(text);
                if (original.toCompoundNode().equals(spec.getCompound(key))) {
                    return original;
                }
            } catch (IllegalArgumentException ex) {
                // damaged by hand: fall through to the converted tag
            }
        }
        return BqTag.fromNode(spec.getCompound(key));
    }

    private static boolean isFilter(DataNode.Compound spec) {
        String id = spec.getString("id", "");
        return id.isEmpty() || id.startsWith("ftbfiltersystem:") || id.startsWith("#");
    }

    // ---- tasks -------------------------------------------------------------------------------------------------

    private BqTag task(Quest q, Chapter chapter, Task t, int index) {
        DataNode.Compound p = t.params();
        String carried = p.getString(BetterQuestingImporter.CARRY, "");
        if (t.type().equals("custom") && !carried.isEmpty()) {
            BqTag original = carriedTag(carried);
            if (original == null) {
                return null;
            }
            original.put("index", index);
            return original;
        }
        BqTag out = BqTag.compound().put("index", index);
        boolean optional = t.optionalTask();
        switch (t.type()) {
            case "checkmark" -> {
                out.put("taskID", STD + ":checkbox");
                if (optional) {
                    out.put("optional", true);
                }
                return out;
            }
            case "item" -> {
                return retrieval(q, chapter, t, out);
            }
            case "xp" -> {
                out.put("taskID", STD + ":xp").put("amount", (int) Math.max(1, Math.min(Integer.MAX_VALUE, p.getLong("value", 1))));
                out.put("isLevels", !p.getBool("points", false)).put("consume", true);
                if (optional) {
                    out.put("optional", true);
                }
                return out;
            }
            case "advancement" -> {
                if (!p.getString("advancement", "").isEmpty()) {
                    if (!p.getList("criteria").isEmpty() || !p.getString("criterion", "").isEmpty()) {
                        lossy("advancement tasks that name criteria (Better Questing waits for the whole advancement)");
                    }
                    out.put("taskID", STD + ":advancement").put("advancement_id", p.getString("advancement", ""));
                    if (optional) {
                        out.put("optional", true);
                    }
                    return out;
                }
            }
            case "kill" -> {
                if (!p.getString("custom_name", "").isEmpty() || !p.getString("nbt_filter", "").isEmpty()) {
                    lossy("kill tasks with a custom name or an NBT filter (the filter is left out)");
                }
                out.put("taskID", STD + ":hunt").put("target", p.getString("entity", "").isEmpty() ? "minecraft:zombie" : p.getString("entity", ""));
                out.put("required", (int) Math.max(1, Math.min(Integer.MAX_VALUE, p.getLong("value", 1))));
                // Better Questing's defaults for the flags a kill task has no equal for: DEFAULT_SUBTYPES and DEFAULT_IGNORE_NBT, both true.
                if (optional) {
                    out.put("optional", true);
                }
                return out;
            }
            case "dimension" -> {
                Integer dim = dimensionId(p.getString("dimension", ""));
                if (dim != null) {
                    out.put("taskID", STD + ":location").put("name", "").put("dimension", dim).put("range", -1);
                    if (optional) {
                        out.put("optional", true);
                    }
                    return out;
                }
            }
            default -> {
                // no equal: reported below
            }
        }
        problems.add("task " + t.id() + " (" + t.type() + ") has no equal in Better Questing; it was left out of the export");
        return null;
    }

    /** The vanilla dimensions by name and any plain number, as Names.dimensionId reads them; other names need the game's registry, so they have no id here. */
    private static Integer dimensionId(String name) {
        switch (name.toLowerCase(java.util.Locale.ROOT)) {
            case "minecraft:overworld", "overworld" -> {
                return 0;
            }
            case "minecraft:the_nether", "the_nether", "nether" -> {
                return -1;
            }
            case "minecraft:the_end", "the_end", "end" -> {
                return 1;
            }
            default -> {
                try {
                    return Integer.valueOf(name);
                } catch (NumberFormatException ex) {
                    return null;
                }
            }
        }
    }

    private BqTag retrieval(Quest q, Chapter chapter, Task t, BqTag out) {
        DataNode.Compound p = t.params();
        if (p.getBool("only_from_crafting", false)) {
            problems.add("task " + t.id() + " (item, only from crafting) has no equal in Better Questing; it was left out of the export");
            return null;
        }
        if (p.getBool("task_screen_only", false)) {
            lossy("item tasks that only a Task Screen takes");
        }
        List<DataNode.Compound> specs = new ArrayList<>();
        List<Long> counts = new ArrayList<>();
        List<DataNode> list = ItemEntries.list(p);
        if (!list.isEmpty()) {
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) instanceof DataNode.Compound c && !isFilter(c)) {
                    specs.add(c);
                    counts.add(ItemEntries.required(p, i));
                } else {
                    problems.add("task " + t.id() + " has an item filter that Better Questing cannot hold (only plain items); that entry was left out");
                }
            }
        } else if (p.get("item") instanceof DataNode.Compound c && !isFilter(c)) {
            specs.add(c);
            counts.add(Task.itemCount(p));
        } else {
            problems.add("task " + t.id() + " asks for an item filter that Better Questing cannot hold (only plain items); it was left out of the export");
            return null;
        }
        if (specs.isEmpty()) {
            return null;
        }
        boolean wildcard = p.getBool("ignore_damage", true);
        List<BqTag> stacks = new ArrayList<>();
        for (int i = 0; i < specs.size(); i++) {
            stacks.add(stack(specs.get(i), counts.get(i), wildcard));
        }
        out.put("taskID", STD + ":retrieval").put("requiredItems", BqTag.list(stacks));
        String mode = p.getString("nbt_mode", "ignore");
        out.put("ignoreNBT", mode.equals("ignore") || mode.isEmpty() || !(mode.equals("contain") || mode.equals("match")));
        out.put("partialMatch", !mode.equals("match"));
        // TaskTracker: an explicit value, else the book's default_consume_items.
        boolean consume = p.has("consume_items") ? p.getBool("consume_items", false) : book.settings.getBool("default_consume_items", false);
        out.put("consume", consume);
        if (specs.size() > 1) {
            int min = ItemEntries.minSubmitted(p);
            if (min != 1 && min < specs.size()) {
                lossy("item tasks that need some, but not all, of their items (Better Questing has all or any)");
            }
            out.put("entryLogic", min <= 1 ? "OR" : "AND");
        }
        if (t.optionalTask()) {
            out.put("optional", true);
        }
        return out;
    }

    // ---- rewards -----------------------------------------------------------------------------------------------

    private List<BqTag> rewards(Quest q, int qid) {
        List<BqTag> out = new ArrayList<>();
        // The stacks the importer split out of one Better Questing item reward share an index, and go back into one reward.
        Map<Integer, BqTag> joined = new LinkedHashMap<>();
        for (Reward r : q.rewards) {
            String carried = r.params().getString(BetterQuestingImporter.CARRY, "");
            if (r.type().equals("custom") && !carried.isEmpty()) {
                BqTag original = carriedTag(carried);
                if (original == null) {
                    continue;
                }
                original.put("index", out.size());
                out.add(original);
                rewards++;
                continue;
            }
            DataNode.Compound p = r.params();
            switch (r.type()) {
                case "item" -> {
                    DataNode.Compound spec = p.get("item") instanceof DataNode.Compound c ? c : DataNode.Compound.empty();
                    if (isFilter(spec)) {
                        problems.add("reward " + r.id() + " is an item filter that Better Questing cannot hold; it was left out of the export");
                        continue;
                    }
                    BqTag stack = stack(spec, Math.max(1, p.getLong("count", 1)), false);
                    Integer key = p.has(BetterQuestingImporter.INDEX) ? Integer.valueOf(p.getInt(BetterQuestingImporter.INDEX, -1)) : null;
                    BqTag target = key == null ? null : joined.get(key);
                    if (target == null) {
                        target = BqTag.compound().put("rewardID", STD + ":item").put("index", out.size()).put("rewards", BqTag.list(new ArrayList<>()));
                        out.add(target);
                        rewards++;
                        if (key != null) {
                            joined.put(key, target);
                        }
                    }
                    target.listOf("rewards").add(stack);
                }
                case "xp", "xp_levels" -> {
                    boolean levels = r.type().equals("xp_levels");
                    out.add(BqTag.compound().put("rewardID", STD + ":xp").put("index", out.size())
                            .put("amount", Math.max(1, p.getInt(levels ? "xp_levels" : "xp", 1))).put("isLevels", levels));
                    rewards++;
                }
                case "command" -> {
                    String command = p.getString("command", "");
                    if (command.startsWith("/")) {
                        command = command.substring(1);
                    }
                    if (p.getInt("permission_level", 0) != 4) {
                        lossy("command rewards below permission level 4 (Better Questing runs them with every right)");
                    }
                    out.add(BqTag.compound().put("rewardID", STD + ":command").put("index", out.size()).put("command", command)
                            .put("viaPlayer", false).put("asScript", true));
                    rewards++;
                }
                case "choice" -> {
                    RewardTable table = book.tables().get(p.getString("table_id", ""));
                    List<BqTag> choices = new ArrayList<>();
                    if (table != null) {
                        for (var e : table.entries) {
                            if (e.reward().type().equals("item") && e.reward().params().get("item") instanceof DataNode.Compound c && !isFilter(c)) {
                                choices.add(stack(c, Math.max(1, e.reward().params().getLong("count", 1)), false));
                            } else {
                                problems.add("choice reward " + r.id() + " has an entry that is not a plain item; that entry was left out");
                            }
                        }
                    }
                    if (choices.isEmpty()) {
                        problems.add("reward " + r.id() + " (choice) has no items Better Questing can hold; it was left out of the export");
                        continue;
                    }
                    out.add(BqTag.compound().put("rewardID", STD + ":choice").put("index", out.size()).put("choices", BqTag.list(choices)));
                    rewards++;
                }
                default -> problems.add("reward " + r.id() + " (" + r.type() + ") has no equal in Better Questing; it was left out of the export");
            }
        }
        // Indices of the joined rewards were taken from the position they had when made; renumber so they are 0..n-1 in order.
        for (int i = 0; i < out.size(); i++) {
            out.get(i).put("index", i);
        }
        return out;
    }
}
