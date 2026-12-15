/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.ChapterGroup;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.DependencyMode;
import com.levviata.reflibquests.model.Definitions.Tristate;

public final class BookEditor {

    public enum Result { OK, NOT_FOUND, INVALID, CYCLE }

    public static final int MAX_TITLE = 1000;
    public static final int MAX_LINES = 200;
    public static final int MAX_LINE = 4000;
    public static final double MAX_COORD = 100_000;
    public static final long MAX_VALUE = 1_000_000_000L;

    /** The most entries an Item List can hold. */
    public static final int MAX_LIST = 256;

    public static final Set<String> TASK_TYPES = Set.of("item", "checkmark", "xp", "kill", "advancement", "dimension", "location", "custom", "biome", "structure", "observation", "stat", "fluid",
            "gamestage", "interaction", "forge_energy");

    /**
     * A stored dimension: a resource location, a dimension number, or the bare name of a 1.12.2 dimension type
     * (twilight_forest), which has no namespace to put in front.
     */
    private static final String DIMENSION_VALUE = "[a-z0-9_.-]+:[a-z0-9_./-]+|-?[0-9]+|[A-Za-z0-9_.-]+";

    public static final List<String> INTERACTION_TYPES = MatchKind.interactionTypes();

    public static final Set<String> REWARD_TYPES = Set.of("item", "xp", "xp_levels", "command", "toast", "advancement", "custom", "gamestage");

    public static final Set<String> TABLE_REWARD_TYPES = Set.of("choice", "random", "loot", "all_table");

    public static final List<String> STATS = Stats.IDS;
    public static final Set<String> SHAPES = Set.of("", "circle", "square", "diamond", "hexagon", "octagon", "pentagon", "heart", "gear", "rsquare", "none");
    public static final Set<String> FLAGS = Set.of("optional", "invisible", "repeatable", "sequential", "hide_details", "hide_deps_visible", "hide_deps_complete");

    private final QuestBook book;
    private final Random random;

    public BookEditor(QuestBook book, Random random) {
        this.book = book;
        this.random = random;
    }

    private Set<String> allIds() {
        Set<String> ids = new HashSet<>();
        for (Chapter c : book.chapters()) {
            ids.add(c.id);
            for (Quest q : c.quests) {
                ids.add(q.id);
                q.tasks.forEach(t -> ids.add(t.id()));
                q.rewards.forEach(r -> ids.add(r.id()));
            }
            c.images.forEach(img -> ids.add(img.id()));
        }
        book.groups().forEach(g -> ids.add(g.id));
        book.tables().forEach((id, t) -> {
            ids.add(id);
            t.entries.forEach(w -> ids.add(w.reward().id()));
        });
        return ids;
    }

    String newId() {
        Set<String> used = allIds();
        String id;
        do {
            id = String.format("%016X", random.nextLong());
        } while (used.contains(id) || id.equals("0000000000000000"));
        return id;
    }

    private static String clean(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.strip();
        return t.length() > max || t.indexOf('\n') >= 0 ? null : t;
    }

    public static double gridStep(DataNode.Compound settings) {
        double step = settings.getDouble("grid_scale", 0.5);
        return step >= 0.0625 && step <= 16.0 ? step : 0.5;
    }

    private double snap(double v) {
        double step = gridStep(book.settings);
        return Math.round(v / step) * step;
    }

    /** Snaps to the grid, or, for a free placement (Shift held while moving), keeps the spot, trimmed of float noise. */
    private double place(double v, boolean free) {
        return free ? Math.round(v * 1000.0) / 1000.0 : snap(v);
    }

    private static boolean coordOk(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v) && Math.abs(v) <= MAX_COORD;
    }

    private static String slug(String title) {
        String s = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? "chapter" : s.length() > 40 ? s.substring(0, 40) : s;
    }

    public Chapter createChapter(String title) {
        String t = clean(title, MAX_TITLE);
        if (t == null || t.isEmpty()) {
            return null;
        }
        Chapter c = new Chapter(newId());
        c.title = t;
        Set<String> names = new HashSet<>();
        book.chapters().forEach(x -> names.add(x.filename.toLowerCase(Locale.ROOT)));
        String base = slug(t);
        String name = base;
        int n = 2;
        while (names.contains(name)) {
            name = base + "_" + n++;
        }
        c.filename = name;
        c.order = book.chapters().stream().mapToInt(x -> x.order).max().orElse(-1) + 1;
        book.chapters().add(c);
        book.reindex();
        return c;
    }

    public Result renameChapter(String id, String title) {
        Chapter c = book.chapter(id);
        String t = clean(title, MAX_TITLE);
        if (c == null) {
            return Result.NOT_FOUND;
        }
        if (t == null || t.isEmpty()) {
            return Result.INVALID;
        }
        c.title = t;
        return Result.OK;
    }

    public Result setIcon(String kind, String id, DataNode.Compound icon) {
        if (kind.equals("book")) {
            book.settings = icon.entries().isEmpty() ? book.settings.without("icon") : book.settings.with("icon", icon);
            return Result.OK;
        }
        if (kind.equals("quest")) {
            Quest q = book.quest(id);
            if (q == null) {
                return Result.NOT_FOUND;
            }
            q.icon = icon;
            return Result.OK;
        }
        if (kind.equals("chapter")) {
            Chapter c = book.chapter(id);
            if (c == null) {
                return Result.NOT_FOUND;
            }
            c.icon = icon;
            return Result.OK;
        }
        if (kind.equals("task")) {
            Quest q = book.questOfTask(id);
            if (q == null) {
                return Result.NOT_FOUND;
            }
            for (int i = 0; i < q.tasks.size(); i++) {
                Task t = q.tasks.get(i);
                if (t.id().equals(id)) {
                    q.tasks.set(i, new Task(t.id(), t.type(), icon.entries().isEmpty() ? t.params().without("icon") : t.params().with("icon", icon)));
                    book.reindex();
                    return Result.OK;
                }
            }
            return Result.NOT_FOUND;
        }
        if (kind.equals("reward")) {
            for (Chapter c : book.chapters()) {
                for (Quest q : c.quests) {
                    for (int i = 0; i < q.rewards.size(); i++) {
                        Reward r = q.rewards.get(i);
                        if (r.id().equals(id)) {
                            q.rewards.set(i, new Reward(r.id(), r.type(), icon.entries().isEmpty() ? r.params().without("icon") : r.params().with("icon", icon)));
                            book.reindex();
                            return Result.OK;
                        }
                    }
                }
            }
            for (RewardTable tbl : book.tables().values()) {
                for (int ti = 0; ti < tbl.entries.size(); ti++) {
                    Definitions.WeightedReward entry = tbl.entries.get(ti);
                    if (entry.reward().id().equals(id)) {
                        Reward r = entry.reward();
                        tbl.entries.set(ti, new Definitions.WeightedReward(entry.weight(),
                                new Reward(r.id(), r.type(), icon.entries().isEmpty() ? r.params().without("icon") : r.params().with("icon", icon))));
                        return Result.OK;
                    }
                }
            }
            return Result.NOT_FOUND;
        }
        return Result.INVALID;
    }

    public static DataNode.Compound parseNbt(String text) {
        if (text == null || text.length() > 4000) {
            return null;
        }
        try {
            DataNode.Compound c = com.levviata.reflib.api.data.Snbt.parse(text);
            net.minecraft.nbt.JsonToNBT.getTagFromJson(com.levviata.reflib.api.data.Snbt.printCompact(c));
            return c;
        } catch (RuntimeException | net.minecraft.nbt.NBTException ex) {
            return null;
        }
    }

    public Result setChapterProp(String id, String key, String value) {
        Chapter c = book.chapter(id);
        if (c == null) {
            return Result.NOT_FOUND;
        }
        if (key == null || value == null) {
            return Result.INVALID;
        }
        boolean on = Boolean.parseBoolean(value);
        switch (key) {
            case "shape" -> {
                String s = value.toLowerCase(Locale.ROOT);
                if (!SHAPES.contains(s)) {
                    return Result.INVALID;
                }
                c.defaultQuestShape = s;
            }
            case "always_invisible" -> c.alwaysInvisible = on;
            case "hide_details" -> c.hideQuestDetailsUntilStartable = on;
            case "hide_deps_visible" -> c.hideQuestUntilDepsVisible = on;
            case "hide_deps_complete" -> c.hideQuestUntilDepsComplete = on;
            case "progression_mode" -> {
                Definitions.ProgressionMode m = Definitions.ProgressionMode.parse(value, null);
                if (m == null) {
                    return Result.INVALID;
                }
                c.progressionMode = m;
            }
            case "repeatable" -> c.defaultRepeatable = on;
            case "sequential" -> c.requireSequentialTasks = on;
            case "hide_dep_lines" -> c.defaultHideDependencyLines = on;
            case "subtitle" -> {

                List<String> lines = new ArrayList<>();
                if (!value.isBlank()) {
                    for (String part : value.split("\\\\n")) {
                        String l = clean(part.strip(), 200);
                        if (l == null) {
                            return Result.INVALID;
                        }
                        lines.add(l);
                    }
                }
                if (lines.size() > 10) {
                    return Result.INVALID;
                }
                c.subtitle = lines;
            }
            case "disable_toast" -> c.disableToast = on;
            case "hide_text" -> c.hideTextUntilComplete = on;
            case "consume_items" -> {
                if (!List.of("default", "true", "false").contains(value)) {
                    return Result.INVALID;
                }
                c.defaultConsumeItems = value.equals("default") ? Tristate.DEFAULT : value.equals("true") ? Tristate.TRUE : Tristate.FALSE;
            }
            case "quest_size" -> {
                double d;
                try {
                    d = Double.parseDouble(value);
                } catch (NumberFormatException ex) {
                    return Result.INVALID;
                }
                if (!(d >= 0.0625 && d <= 64.0)) {
                    return Result.INVALID;
                }
                c.defaultQuestSize = d;
            }
            case "preset" -> {
                if (value.length() > 64) {
                    return Result.INVALID;
                }
                c.preset = value.equals("None") ? "" : value;
            }
            case "min_width" -> {
                int n;
                try {
                    n = Integer.parseInt(value.strip());
                } catch (NumberFormatException ex) {
                    return Result.INVALID;
                }
                if (n < 0 || n > 1000) {
                    return Result.INVALID;
                }
                c.minWindowWidth = n;
            }
            case "tags" -> {
                List<String> tags = new ArrayList<>();
                for (String part : value.split(",")) {
                    String t = part.strip();
                    if (!t.isEmpty()) {
                        if (t.length() > 40) {
                            return Result.INVALID;
                        }
                        tags.add(t);
                    }
                }
                if (tags.size() > 20) {
                    return Result.INVALID;
                }
                c.tags = tags;
            }
            case "autofocus" -> {
                if (!value.isEmpty() && c.quests.stream().noneMatch(q -> q.id.equals(value))) {
                    return Result.INVALID;
                }
                c.autofocusId = value;
            }
            default -> {
                return Result.INVALID;
            }
        }
        return Result.OK;
    }

    /**
     * The emergency items a book setting holds, written as an SNBT list. Each entry keeps its item (or ore) and count,
     * and an optional {@code timer} in seconds that stands in for the general cooldown; 0 means no cooldown.
     * Returns null when the text does not read or an entry is not usable.
     */
    static DataNode.Lst parseEmergencyItems(String text) {
        if (text.isEmpty()) {
            return new DataNode.Lst(List.of());
        }
        DataNode parsed;
        try {
            parsed = com.levviata.reflib.api.data.Snbt.parse("{l:" + text + "}").get("l");
        } catch (RuntimeException ex) {
            return null;
        }
        if (!(parsed instanceof DataNode.Lst l) || l.items().size() > EmergencyStore.MAX_ENTRIES) {
            return null;
        }
        List<DataNode> out = new ArrayList<>();
        for (DataNode n : l.items()) {
            if (!(n instanceof DataNode.Compound c) || c.getString("id", "").isEmpty() && c.getString("ore", "").isEmpty()) {
                return null;
            }
            long count = Math.max(1, Math.min(Integer.MAX_VALUE, c.getLong("count", 1)));
            c = count == 1 && !c.has("count") ? c : c.with("count", count);
            if (c.has(EmergencyStore.TIMER_KEY)) {
                long seconds = c.getLong(EmergencyStore.TIMER_KEY, -1);
                if (seconds < 0 || seconds > EmergencyStore.MAX_SECONDS) {
                    return null;
                }
                c = c.with(EmergencyStore.TIMER_KEY, seconds);
            }
            out.add(c);
        }
        return new DataNode.Lst(out);
    }

    public Result setBookProp(String key, String value) {
        if (key == null || value == null) {
            return Result.INVALID;
        }
        String v = value.strip();
        DataNode.Compound s = book.settings;
        switch (key) {
            case "title" -> {
                String t = clean(v, MAX_TITLE);
                if (t == null || t.isEmpty()) {
                    return Result.INVALID;
                }
                s = s.with("title", t);
            }
            case "reflib_theme" -> {

                if (!v.isEmpty() && !v.matches("(builtin|book|pack):[a-z0-9_-]{1,32}")) {
                    return Result.INVALID;
                }
                s = v.isEmpty() ? s.without(key) : s.with(key, v);
            }
            case "default_quest_shape" -> {
                if (!SHAPES.contains(v.toLowerCase(Locale.ROOT))) {
                    return Result.INVALID;
                }
                s = s.with(key, v.toLowerCase(Locale.ROOT));
            }
            case "default_consume_items", "default_quest_disable_jei", "default_reward_team", "show_lock_icons" -> {
                if (!v.equals("true") && !v.equals("false")) {
                    return Result.INVALID;
                }
                s = s.with(key, v.equals("true"));
            }
            case "reward_team_item", "reward_team_choice", "reward_team_all_table", "reward_team_random", "reward_team_loot",
                    "reward_team_command", "reward_team_custom", "reward_team_xp", "reward_team_xp_levels",
                    "reward_team_advancement", "reward_team_toast", "reward_team_gamestage", "reward_team_currency" -> {

                if (!List.of("default", "true", "false").contains(v)) {
                    return Result.INVALID;
                }
                String typeKey = "ftbquests:" + key.substring("reward_team_".length());
                DataNode.Compound byType = s.getCompound("default_reward_team_by_type");
                byType = v.equals("default") ? byType.without(typeKey) : byType.with(typeKey, v.equals("true"));
                s = byType.entries().isEmpty() ? s.without("default_reward_team_by_type") : s.with("default_reward_team_by_type", byType);
            }
            case "default_autoclaim_rewards" -> {
                if (!AUTO_CLAIM.contains(v) || v.equals("default")) {
                    return Result.INVALID;
                }
                s = s.with(key, v);
            }
            case "disable_gui", "drop_book_on_death", "drop_loot_crates", "hide_excluded_quests", "pause_game",
                    "suppress_all_autoclaiming", "disable_toast", "verify_on_load" -> {
                if (!v.equals("true") && !v.equals("false")) {
                    return Result.INVALID;
                }
                s = s.with(key, v.equals("true"));
            }
            case "emergency_items" -> {
                DataNode.Lst list = parseEmergencyItems(v);
                if (list == null) {
                    return Result.INVALID;
                }
                s = list.items().isEmpty() ? s.without(key) : s.with(key, list);
            }
            case "emergency_items_cooldown" -> {
                int n;
                try {
                    n = Integer.parseInt(v);
                } catch (NumberFormatException ex) {
                    return Result.INVALID;
                }
                if (n < 0 || n > 10_000_000) {
                    return Result.INVALID;
                }
                s = s.with(key, n);
            }
            case "grid_scale" -> {
                double d;
                try {
                    d = Double.parseDouble(v);
                } catch (NumberFormatException ex) {
                    return Result.INVALID;
                }
                if (!(d >= 0.0625 && d <= 16.0)) {
                    return Result.INVALID;
                }
                s = s.with(key, d);
            }
            case "lock_message" -> {
                String t = clean(v, 200);
                if (t == null) {
                    return Result.INVALID;
                }
                s = s.with(key, t);
            }
            case "tags" -> {
                List<DataNode> tags = new ArrayList<>();
                for (String part : v.split(",")) {
                    String t = part.strip();
                    if (!t.isEmpty()) {
                        if (t.length() > 40) {
                            return Result.INVALID;
                        }
                        tags.add(new DataNode.Str(t));
                    }
                }
                if (tags.size() > 20) {
                    return Result.INVALID;
                }
                s = s.with(key, new DataNode.Lst(tags));
            }
            case "loot_boss", "loot_monster", "loot_passive" -> {
                int n;
                try {
                    n = Integer.parseInt(v);
                } catch (NumberFormatException ex) {
                    return Result.INVALID;
                }
                if (n < 0 || n > 1_000_000) {
                    return Result.INVALID;
                }
                DataNode.Compound weights = s.getCompound("loot_crate_no_drop");
                s = s.with("loot_crate_no_drop", weights.with(key.substring(5), n));
            }
            case "detection_delay" -> {
                int n;
                try {
                    n = Integer.parseInt(v);
                } catch (NumberFormatException ex) {
                    return Result.INVALID;
                }
                if (n < 1 || n > 12_000) {
                    return Result.INVALID;
                }
                s = s.with(key, n);
            }
            case "progression_mode" -> {
                Definitions.ProgressionMode m = Definitions.ProgressionMode.parse(v, null);
                if (m == null || m == Definitions.ProgressionMode.DEFAULT) {
                    return Result.INVALID;
                }
                book.progressionMode = m;
                return Result.OK;
            }
            case "fallback_locale" -> {
                if (!v.matches("[a-z]{2}_[a-z]{2}")) {
                    return Result.INVALID;
                }
                book.fallbackLocale = v;
                return Result.OK;
            }
            default -> {
                return Result.INVALID;
            }
        }
        book.settings = s;
        return Result.OK;
    }

    public ChapterGroup createGroup(String title, String wantedId) {
        String t = clean(title, MAX_TITLE);
        if (t == null || t.isEmpty()) {
            return null;
        }
        boolean usable = wantedId != null && wantedId.matches("[0-9A-F]{16}") && !wantedId.equals("0000000000000000")
                && !allIds().contains(wantedId);
        ChapterGroup g = new ChapterGroup(usable ? wantedId : newId());
        g.title = t;
        book.groups().add(g);
        return g;
    }

    private ChapterGroup group(String id) {
        for (ChapterGroup g : book.groups()) {
            if (g.id.equals(id)) {
                return g;
            }
        }
        return null;
    }

    public Result renameGroup(String id, String title) {
        ChapterGroup g = group(id);
        String t = clean(title, MAX_TITLE);
        if (g == null) {
            return Result.NOT_FOUND;
        }
        if (t == null || t.isEmpty()) {
            return Result.INVALID;
        }
        g.title = t;
        return Result.OK;
    }

    public Result deleteGroup(String id) {
        ChapterGroup g = group(id);
        if (g == null) {
            return Result.NOT_FOUND;
        }
        for (Chapter c : book.chapters()) {
            if (c.groupId.equals(id)) {
                c.groupId = "";
            }
        }
        book.groups().remove(g);
        return Result.OK;
    }

    public Result setGroupChapter(String groupId, String chapterId) {
        ChapterGroup g = group(groupId);
        if (g == null) {
            return Result.NOT_FOUND;
        }
        if (chapterId == null) {
            return Result.INVALID;
        }
        if (chapterId.isEmpty()) {
            g.raw = g.raw.without("chapter");
            return Result.OK;
        }
        Chapter c = book.chapter(chapterId);
        if (c == null) {
            return Result.NOT_FOUND;
        }
        if (c.groupId.equals(groupId)) {
            return Result.INVALID;
        }
        for (ChapterGroup other : book.groups()) {
            if (other != g && chapterId.equals(other.raw.getString("chapter", ""))) {
                other.raw = other.raw.without("chapter");
            }
        }
        g.raw = g.raw.with("chapter", chapterId);
        return Result.OK;
    }

    public Result setChapterGroup(String chapterId, String groupId) {
        Chapter c = book.chapter(chapterId);
        if (c == null) {
            return Result.NOT_FOUND;
        }
        if (groupId == null || (!groupId.isEmpty() && group(groupId) == null)) {
            return Result.INVALID;
        }
        c.groupId = groupId;
        return Result.OK;
    }

    public Result moveChapter(String chapterId, int delta) {
        Chapter c = book.chapter(chapterId);
        if (c == null) {
            return Result.NOT_FOUND;
        }
        if (delta != -1 && delta != 1) {
            return Result.INVALID;
        }
        List<Chapter> all = book.chapters();
        int at = all.indexOf(c);
        int to = at + delta;
        while (to >= 0 && to < all.size() && !all.get(to).groupId.equals(c.groupId)) {
            to += delta;
        }
        if (to < 0 || to >= all.size()) {
            return Result.OK;
        }
        Chapter other = all.get(to);
        all.set(at, other);
        all.set(to, c);
        for (int i = 0; i < all.size(); i++) {
            all.get(i).order = i;
        }
        return Result.OK;
    }

    public Result moveGroup(String id, int delta) {
        ChapterGroup g = group(id);
        if (g == null) {
            return Result.NOT_FOUND;
        }
        if (delta != -1 && delta != 1) {
            return Result.INVALID;
        }
        List<ChapterGroup> all = book.groups();
        int at = all.indexOf(g);
        int to = at + delta;
        if (to >= 0 && to < all.size()) {
            all.set(at, all.get(to));
            all.set(to, g);
        }
        return Result.OK;
    }

    public Result deleteChapter(String id) {
        Chapter c = book.chapter(id);
        if (c == null) {
            return Result.NOT_FOUND;
        }
        Set<String> gone = new HashSet<>();
        c.quests.forEach(q -> gone.add(q.id));
        book.chapters().remove(c);
        removeReferencesTo(gone);
        book.reindex();
        return Result.OK;
    }

    public Quest createQuest(String chapterId, double x, double y) {
        Chapter c = book.chapter(chapterId);
        if (c == null || !coordOk(x) || !coordOk(y)) {
            return null;
        }
        Quest q = new Quest(newId());
        q.size = c.defaultQuestSize;
        q.title = "";
        q.x = snap(x);
        q.y = snap(y);
        q.tasks.add(new Task(newId(), "checkmark", DataNode.Compound.empty()));
        c.quests.add(q);
        book.reindex();
        return q;
    }

    /**
     * Sets the shape of the lines from a quest to its dependencies: {@code points} holds, by dependency id, the path of every
     * line that is not straight (a line left out is straight). Each entry is either a path as {@link DepPath#toNode()} writes it
     * or the four numbers of the older editor's curve, which is read as one B\u00e9zier curve. Every curve the quest had is
     * replaced, those of the older editor included.
     */
    public Result setBezier(String questId, DataNode.Compound points) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        java.util.Map<String, DepPath> next = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, DataNode> e : points.entries().entrySet()) {
            DepPath path = DepPath.fromNode(e.getValue());
            if (path == null || !q.dependencies.contains(e.getKey())) {
                return Result.INVALID;
            }
            if (!path.isDefault()) {
                next.put(e.getKey(), path);
            }
        }
        q.depPaths = next;
        q.depControlPts = new java.util.LinkedHashMap<>();
        return Result.OK;
    }

    public static final int MAX_PASTE = 200;

    /** The most pictures one chapter can hold. */
    public static final int MAX_IMAGES = 500;

    public List<String> pasteQuests(String chapterId, List<String> sourceIds, double x, double y, boolean keepDependencies) {
        return pasteItems(chapterId, sourceIds, List.of(), x, y, keepDependencies);
    }

    /**
     * Copies quests and pictures together. The group's top-left corner (the smallest x and the smallest y of the copied
     * centres) lands on the given spot and every copy keeps its distance from it. Copies keep all the original's
     * properties, so a copy of a position-locked picture is locked too. Returns the new ids, quests first, or null when
     * nothing could be pasted.
     */
    public List<String> pasteItems(String chapterId, List<String> questIds, List<String> imageIds, double x, double y, boolean keepDependencies) {
        Chapter target = book.chapter(chapterId);
        int total = questIds.size() + imageIds.size();
        if (target == null || !coordOk(x) || !coordOk(y) || total == 0 || total > MAX_PASTE) {
            return null;
        }
        List<Quest> sources = new ArrayList<>();
        for (String id : questIds) {
            Quest src = book.quest(id);
            if (src != null && sources.stream().noneMatch(o -> o.id.equals(id))) {
                sources.add(src);
            }
        }
        List<Definitions.ChapterImage> pictures = new ArrayList<>();
        for (String id : imageIds) {
            Definitions.ChapterImage src = imageById(id);
            if (src != null && pictures.stream().noneMatch(o -> o.id().equals(id))) {
                pictures.add(src);
            }
        }
        if (sources.isEmpty() && pictures.isEmpty()) {
            return null;
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        for (Quest src : sources) {
            minX = Math.min(minX, src.x);
            minY = Math.min(minY, src.y);
        }
        for (Definitions.ChapterImage src : pictures) {
            minX = Math.min(minX, src.raw().getDouble("x", 0));
            minY = Math.min(minY, src.raw().getDouble("y", 0));
        }
        java.util.Map<String, String> renamed = new java.util.LinkedHashMap<>();
        for (Quest src : sources) {
            renamed.put(src.id, newId());
        }
        List<String> created = new ArrayList<>();
        for (Quest src : sources) {
            Quest cp = DeepCopy.quest(src, renamed.get(src.id));
            cp.x = snap(x + (src.x - minX));
            cp.y = snap(y + (src.y - minY));
            List<Task> tasks = new ArrayList<>(cp.tasks);
            cp.tasks.clear();
            for (Task t : tasks) {
                String id = newId();
                if (cp.icon.getString("task", "").equals(t.id())) {
                    cp.icon = DataNode.Compound.empty().with("task", id);
                }
                cp.tasks.add(new Task(id, t.type(), t.params()));
            }
            List<Reward> rewards = new ArrayList<>(cp.rewards);
            cp.rewards.clear();
            for (Reward r : rewards) {
                cp.rewards.add(new Reward(newId(), r.type(), r.params()));
            }
            List<String> deps = new ArrayList<>(cp.dependencies);
            cp.dependencies.clear();
            for (String d : deps) {
                if (renamed.containsKey(d)) {
                    cp.dependencies.add(renamed.get(d));
                } else if (keepDependencies && book.quest(d) != null && book.chapterOf(src.id) == target) {
                    // Pasted into another chapter, a copy keeps none of the dependencies of the chapter it came from.
                    cp.dependencies.add(d);
                }
            }
            target.quests.add(cp);
            created.add(cp.id);
        }
        book.reindex();
        for (Definitions.ChapterImage src : pictures) {
            if (target.images.size() >= MAX_IMAGES) {
                break;
            }
            String id = newId();
            DataNode.Compound raw = src.raw().with("id", id)
                    .with("x", snap(x + (src.raw().getDouble("x", 0) - minX)))
                    .with("y", snap(y + (src.raw().getDouble("y", 0) - minY)));
            target.images.add(new Definitions.ChapterImage(id, raw));
            created.add(id);
        }
        return created;
    }

    public Result moveQuest(String id, double x, double y) {
        return moveQuest(id, x, y, false);
    }

    /** Moves a quest; with free it lands exactly where it was dropped instead of on the grid. */
    public Result moveQuest(String id, double x, double y, boolean free) {
        Quest q = book.quest(id);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        if (!coordOk(x) || !coordOk(y)) {
            return Result.INVALID;
        }
        q.x = place(x, free);
        q.y = place(y, free);
        return Result.OK;
    }

    public Result moveQuests(DataNode.Compound a) {
        List<DataNode> moves = a.getList("moves");
        boolean free = a.getBool("free", false);
        if (moves.isEmpty() || moves.size() > MAX_PASTE) {
            return Result.INVALID;
        }
        for (DataNode n : moves) {
            if (!(n instanceof DataNode.Compound m)) {
                return Result.INVALID;
            }
            if (book.quest(m.getString("id", "")) == null) {
                return Result.NOT_FOUND;
            }
            if (!coordOk(m.getDouble("x", Double.NaN)) || !coordOk(m.getDouble("y", Double.NaN))) {
                return Result.INVALID;
            }
        }
        for (DataNode n : moves) {
            DataNode.Compound m = (DataNode.Compound) n;
            moveQuest(m.getString("id", ""), m.getDouble("x", Double.NaN), m.getDouble("y", Double.NaN), free);
        }
        return Result.OK;
    }

    /**
     * Moves quests ("moves"), pictures ("images") and quest links ("links") in one go, each entry being {id, x, y}. A
     * picture whose position is locked stays where it is without making the rest fail; only when nothing at all could
     * move is the result INVALID.
     */
    public Result moveItems(DataNode.Compound a) {
        List<DataNode> quests = a.getList("moves");
        List<DataNode> images = a.getList("images");
        List<DataNode> links = a.getList("links");
        boolean free = a.getBool("free", false);
        if (quests.size() + images.size() + links.size() == 0 || quests.size() > MAX_PASTE || images.size() > MAX_PASTE
                || links.size() > MAX_PASTE) {
            return Result.INVALID;
        }
        for (DataNode n : quests) {
            if (!(n instanceof DataNode.Compound m)) {
                return Result.INVALID;
            }
            if (book.quest(m.getString("id", "")) == null) {
                return Result.NOT_FOUND;
            }
            if (!coordOk(m.getDouble("x", Double.NaN)) || !coordOk(m.getDouble("y", Double.NaN))) {
                return Result.INVALID;
            }
        }
        for (DataNode n : images) {
            if (!(n instanceof DataNode.Compound m)) {
                return Result.INVALID;
            }
            if (imageById(m.getString("id", "")) == null) {
                return Result.NOT_FOUND;
            }
            if (!coordOk(m.getDouble("x", Double.NaN)) || !coordOk(m.getDouble("y", Double.NaN))) {
                return Result.INVALID;
            }
        }
        for (DataNode n : links) {
            if (!(n instanceof DataNode.Compound m)) {
                return Result.INVALID;
            }
            if (!linkExists(m.getString("id", ""))) {
                return Result.NOT_FOUND;
            }
            if (!coordOk(m.getDouble("x", Double.NaN)) || !coordOk(m.getDouble("y", Double.NaN))) {
                return Result.INVALID;
            }
        }
        // With "chapter" the items also change chapter. Dependencies are by quest id, so they are all kept.
        String targetId = a.getString("chapter", "");
        Chapter target = targetId.isEmpty() ? null : book.chapter(targetId);
        if (!targetId.isEmpty() && target == null) {
            return Result.NOT_FOUND;
        }
        if (target != null) {
            changeChapter(target, quests, images, links);
        }
        int moved = 0;
        for (DataNode n : quests) {
            DataNode.Compound m = (DataNode.Compound) n;
            if (moveQuest(m.getString("id", ""), m.getDouble("x", Double.NaN), m.getDouble("y", Double.NaN), free) == Result.OK) {
                moved++;
            }
        }
        for (DataNode n : images) {
            DataNode.Compound m = (DataNode.Compound) n;
            if (moveImage(m.getString("id", ""), m.getDouble("x", Double.NaN), m.getDouble("y", Double.NaN), free) == Result.OK) {
                moved++;
            }
        }
        for (DataNode n : links) {
            DataNode.Compound m = (DataNode.Compound) n;
            if (moveLink(m.getString("id", ""), m.getDouble("x", Double.NaN), m.getDouble("y", Double.NaN), free) == Result.OK) {
                moved++;
            }
        }
        return moved > 0 ? Result.OK : Result.INVALID;
    }

    private void changeChapter(Chapter target, List<DataNode> quests, List<DataNode> images, List<DataNode> links) {
        Set<String> questIds = idsOf(quests);
        Set<String> imageIds = idsOf(images);
        Set<String> linkIds = idsOf(links);
        for (Chapter c : book.chapters()) {
            if (c == target) {
                continue;
            }
            for (Quest q : new ArrayList<>(c.quests)) {
                if (questIds.contains(q.id)) {
                    c.quests.remove(q);
                    target.quests.add(q);
                }
            }
            for (Definitions.ChapterImage img : new ArrayList<>(c.images)) {
                if (imageIds.contains(img.id()) && !isLocked(img)) {
                    c.images.remove(img);
                    target.images.add(img);
                }
            }
            for (Definitions.QuestLink l : new ArrayList<>(c.links)) {
                if (linkIds.contains(l.id())) {
                    c.links.remove(l);
                    target.links.add(l);
                }
            }
        }
        book.reindex();
    }

    private static Set<String> idsOf(List<DataNode> moves) {
        Set<String> ids = new HashSet<>();
        for (DataNode n : moves) {
            if (n instanceof DataNode.Compound m) {
                ids.add(m.getString("id", ""));
            }
        }
        return ids;
    }

    /**
     * Deletes quests ("ids"), pictures ("images") and quest links ("links") in one go. Pictures whose position is locked are kept. The result
     * is INVALID when nothing was deleted only because everything left was locked.
     */
    public Result deleteItems(DataNode.Compound a) {
        List<DataNode> ids = a.getList("ids");
        List<DataNode> images = a.getList("images");
        List<DataNode> links = a.getList("links");
        if (ids.size() + images.size() + links.size() == 0 || ids.size() > 1000 || images.size() > 1000 || links.size() > 1000) {
            return Result.INVALID;
        }
        boolean any = false;
        boolean kept = false;
        // Links go first: deleting a link never touches its quest, and a quest deleted in the same go may take its links along.
        for (DataNode n : links) {
            if (n instanceof DataNode.Str s && deleteLink(s.value()) == Result.OK) {
                any = true;
            }
        }
        for (DataNode n : ids) {
            if (n instanceof DataNode.Str s && deleteQuest(s.value()) == Result.OK) {
                any = true;
            }
        }
        for (DataNode n : images) {
            if (n instanceof DataNode.Str s) {
                Result r = deleteImage(s.value());
                any |= r == Result.OK;
                kept |= r == Result.INVALID;
            }
        }
        return any ? Result.OK : kept ? Result.INVALID : Result.NOT_FOUND;
    }

    public Result deleteQuests(DataNode.Compound a) {
        List<DataNode> ids = a.getList("ids");
        if (ids.isEmpty() || ids.size() > 1000) {
            return Result.INVALID;
        }
        boolean any = false;
        for (DataNode n : ids) {
            if (n instanceof DataNode.Str s && deleteQuest(s.value()) == Result.OK) {
                any = true;
            }
        }
        return any ? Result.OK : Result.NOT_FOUND;
    }

    public Result deleteQuest(String id) {
        Chapter c = book.chapterOf(id);
        Quest q = book.quest(id);
        if (c == null || q == null) {
            return Result.NOT_FOUND;
        }
        c.quests.remove(q);
        removeReferencesTo(Set.of(id));
        book.reindex();
        return Result.OK;
    }

    private void removeReferencesTo(Set<String> questIds) {
        for (Chapter c : book.chapters()) {
            for (Quest q : c.quests) {
                q.dependencies.removeIf(questIds::contains);
                q.depControlPts.keySet().removeIf(questIds::contains);
                q.depPaths.keySet().removeIf(questIds::contains);
            }
            c.links.removeIf(l -> questIds.contains(l.linkedQuest()));
        }
    }

    public Result setTitleOnly(String questId, String title) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        String t = clean(title, MAX_TITLE);
        if (t == null) {
            return Result.INVALID;
        }
        q.title = t;
        return Result.OK;
    }

    public Result setSubtitleOnly(String questId, String subtitle) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        String s = clean(subtitle, MAX_TITLE);
        if (s == null) {
            return Result.INVALID;
        }
        q.subtitle = s;
        return Result.OK;
    }

    public Result addLines(String questId, List<String> lines) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        if (lines == null || lines.isEmpty() || q.description.size() + lines.size() > MAX_LINES) {
            return Result.INVALID;
        }
        for (String l : lines) {
            if (l == null || l.length() > MAX_LINE || l.indexOf((char) 10) >= 0) {
                return Result.INVALID;
            }
        }
        List<String> next = new ArrayList<>(q.description);
        next.addAll(lines);
        q.description = next;
        return Result.OK;
    }

    public Result moveImage(String imageId, double x, double y) {
        return moveImage(imageId, x, y, false);
    }

    /** Moves a picture; with free it lands exactly where it was dropped instead of on the grid. */
    public Result moveImage(String imageId, double x, double y, boolean free) {
        if (!coordOk(x) || !coordOk(y)) {
            return Result.INVALID;
        }
        for (Chapter c : book.chapters()) {
            for (int i = 0; i < c.images.size(); i++) {
                Definitions.ChapterImage img = c.images.get(i);
                if (img.id().equals(imageId)) {
                    if (isLocked(img)) {
                        return Result.INVALID;
                    }
                    c.images.set(i, new Definitions.ChapterImage(img.id(), img.raw().with("x", place(x, free)).with("y", place(y, free))));
                    return Result.OK;
                }
            }
        }
        return Result.NOT_FOUND;
    }

    public Result setImageProps(String imageId, DataNode.Compound props) {
        if (props == null || props.entries().isEmpty()) {
            return Result.INVALID;
        }
        for (Chapter c : book.chapters()) {
            for (int i = 0; i < c.images.size(); i++) {
                Definitions.ChapterImage img = c.images.get(i);
                if (!img.id().equals(imageId)) {
                    continue;
                }
                DataNode.Compound raw = img.raw();
                for (java.util.Map.Entry<String, DataNode> e : props.entries().entrySet()) {
                    String key = e.getKey();
                    if (key.equals(TextBox.KEY)) {
                        if (!TextBox.is(raw) || !(e.getValue() instanceof DataNode.Compound box) || TextBox.read(box).isBlank()) {
                            return Result.INVALID;
                        }
                        raw = raw.with(key, TextBox.read(box).write());
                        continue;
                    }
                    String v = e.getValue() instanceof DataNode.Str s ? s.value().strip()
                            : e.getValue() instanceof DataNode.Dbl d ? String.valueOf(d.value())
                            : e.getValue() instanceof DataNode.Int n ? String.valueOf(n.value()) : null;
                    if (v == null) {
                        return Result.INVALID;
                    }
                    try {
                        switch (key) {
                            case "x", "y" -> {
                                double d = Double.parseDouble(v);
                                if (!coordOk(d)) {
                                    return Result.INVALID;
                                }
                                raw = raw.with(key, d);
                            }
                            case "width", "height" -> {
                                double d = Double.parseDouble(v);
                                if (!(d >= 0.0625 && d <= 200)) {
                                    return Result.INVALID;
                                }
                                raw = raw.with(key, d);
                            }
                            case "rotation" -> {
                                double d = Double.parseDouble(v);
                                if (!Double.isFinite(d) || Math.abs(d) > 100_000) {
                                    return Result.INVALID;
                                }
                                raw = raw.with(key, d);
                            }
                            case "alpha" -> {
                                int n = Integer.parseInt(v);
                                if (n < 0 || n > 255) {
                                    return Result.INVALID;
                                }
                                raw = raw.with(key, n);
                            }
                            case "z" -> {
                                double d = Double.parseDouble(v);
                                if (!(d >= -ImageDepth.LIMIT && d <= ImageDepth.LIMIT)) {
                                    return Result.INVALID;
                                }
                                raw = raw.with(key, d);
                            }
                            case "dev" -> {
                                if (!v.equals("true") && !v.equals("false")) {
                                    return Result.INVALID;
                                }
                                raw = v.equals("true") ? raw.with(key, true) : raw.without(key);
                            }
                            case "image" -> {
                                String t = clean(v, 200);
                                if (t == null || t.isEmpty()) {
                                    return Result.INVALID;
                                }
                                raw = raw.with(key, t);
                            }
                            case "color" -> {

                                if (v.isEmpty()) {
                                    raw = raw.without(key);
                                } else {
                                    int n = v.startsWith("#") ? Integer.parseInt(v.substring(1), 16) : Integer.parseInt(v);
                                    if (n < 0 || n > 0xFFFFFF) {
                                        return Result.INVALID;
                                    }
                                    raw = n == 0xFFFFFF ? raw.without(key) : raw.with(key, n);
                                }
                            }
                            case "title" -> {
                                String t = clean(v, 200);
                                if (t == null) {
                                    return Result.INVALID;
                                }
                                raw = t.isEmpty() ? raw.without(key) : raw.with(key, t);
                            }
                            case "corner", "position_locked", "text_on_image" -> {
                                if (!v.equals("true") && !v.equals("false")) {
                                    return Result.INVALID;
                                }
                                raw = v.equals("true") ? raw.with(key, true) : raw.without(key);
                            }
                            case "dependency" -> {
                                if (!v.isEmpty() && book.quest(com.levviata.reflibquests.io.Ids.normalize(v)) == null) {
                                    return Result.INVALID;
                                }
                                raw = v.isEmpty() ? raw.without(key) : raw.with(key, com.levviata.reflibquests.io.Ids.normalize(v));
                            }
                            case "text_inset" -> {
                                int n = Integer.parseInt(v);
                                if (n < 0 || n > 50) {
                                    return Result.INVALID;
                                }
                                raw = n == 0 ? raw.without(key) : raw.with(key, n);
                            }
                            case "text_h_align", "text_v_align" -> {
                                if (!List.of("start", "middle", "end").contains(v)) {
                                    return Result.INVALID;
                                }
                                raw = v.equals("middle") ? raw.without(key) : raw.with(key, v);
                            }
                            case "click_type", "click_data" -> {
                                String t = clean(v, 500);
                                if (t == null) {
                                    return Result.INVALID;
                                }
                                DataNode.Compound click = raw.getCompound("click_action");
                                String field = key.equals("click_type") ? "type" : "data";
                                click = t.isEmpty() ? click.without(field) : click.with(field, t);
                                raw = click.entries().isEmpty() ? raw.without("click_action") : raw.with("click_action", click);
                            }
                            case "tags" -> {
                                List<DataNode> list = new ArrayList<>();
                                for (String part : v.split(",")) {
                                    String t = clean(part, 60);
                                    if (t == null) {
                                        return Result.INVALID;
                                    }
                                    if (!t.isEmpty()) {
                                        list.add(new DataNode.Str(t));
                                    }
                                }
                                raw = list.isEmpty() ? raw.without(key) : raw.with(key, new DataNode.Lst(list));
                            }
                            default -> {
                                return Result.INVALID;
                            }
                        }
                    } catch (NumberFormatException ex) {
                        return Result.INVALID;
                    }
                }
                c.images.set(i, new Definitions.ChapterImage(img.id(), raw));
                return Result.OK;
            }
        }
        return Result.NOT_FOUND;
    }

    public String createLink(String chapterId, String questId, double x, double y) {
        Chapter c = book.chapter(chapterId);
        if (c == null || book.quest(questId) == null || !coordOk(x) || !coordOk(y) || c.links.size() >= 1000) {
            return null;
        }
        String id = newId();
        c.links.add(new Definitions.QuestLink(id, questId, snap(x), snap(y), DataNode.Compound.empty()));
        return id;
    }

    /** Moves a quest link on its own: the original quest it points to stays where it is. */
    public Result moveLink(String id, double x, double y, boolean free) {
        for (Chapter c : book.chapters()) {
            for (int i = 0; i < c.links.size(); i++) {
                Definitions.QuestLink l = c.links.get(i);
                if (!l.id().equals(id)) {
                    continue;
                }
                if (!coordOk(x) || !coordOk(y)) {
                    return Result.INVALID;
                }
                c.links.set(i, new Definitions.QuestLink(l.id(), l.linkedQuest(), place(x, free), place(y, free), l.raw()));
                return Result.OK;
            }
        }
        return Result.NOT_FOUND;
    }

    private boolean linkExists(String id) {
        for (Chapter c : book.chapters()) {
            for (Definitions.QuestLink l : c.links) {
                if (l.id().equals(id)) {
                    return true;
                }
            }
        }
        return false;
    }

    public Result deleteLink(String linkId) {
        for (Chapter c : book.chapters()) {
            if (c.links.removeIf(l -> l.id().equals(linkId))) {
                return Result.OK;
            }
        }
        return Result.NOT_FOUND;
    }

    public String createImage(String chapterId, String image, double x, double y, double width, double height) {
        Chapter c = book.chapter(chapterId);
        String name = clean(image, 200);
        if (c == null || name == null || name.isEmpty() || !coordOk(x) || !coordOk(y) || c.images.size() >= MAX_IMAGES
                || !(width >= 0.0625 && width <= 200) || !(height >= 0.0625 && height <= 200)) {
            return null;
        }
        String id = newId();
        DataNode.Compound raw = DataNode.Compound.empty().with("x", snap(x)).with("y", snap(y))
                .with("width", width).with("height", height).with("rotation", 0.0).with("image", name).with("id", id)
                .with("z", 0.0);
        c.images.add(new Definitions.ChapterImage(id, raw));
        return id;
    }

    /** Adds a text object, which is kept with the chapter's pictures. It lands exactly where given. */
    public String createText(String chapterId, double x, double y, double width, double height, DataNode.Compound textBox) {
        Chapter c = book.chapter(chapterId);
        TextBox box = TextBox.read(textBox);
        if (c == null || box.isBlank() || !coordOk(x) || !coordOk(y) || c.images.size() >= MAX_IMAGES
                || !(width >= 0.0625 && width <= 200) || !(height >= 0.0625 && height <= 200)) {
            return null;
        }
        String id = newId();
        DataNode.Compound raw = DataNode.Compound.empty().with("x", place(x, true)).with("y", place(y, true))
                .with("width", width).with("height", height).with("rotation", 0.0).with(TextBox.KEY, box.write())
                .with("id", id).with("z", 0.0);
        c.images.add(new Definitions.ChapterImage(id, raw));
        return id;
    }

    /** Deletes a picture. A picture whose position is locked is kept, and the result is INVALID. */
    public Result deleteImage(String imageId) {
        for (Chapter c : book.chapters()) {
            for (Definitions.ChapterImage img : c.images) {
                if (img.id().equals(imageId)) {
                    if (isLocked(img)) {
                        return Result.INVALID;
                    }
                    c.images.remove(img);
                    return Result.OK;
                }
            }
        }
        return Result.NOT_FOUND;
    }

    /** Whether the picture's position is locked, which keeps it from being moved or deleted. */
    public static boolean isLocked(Definitions.ChapterImage image) {
        return image.raw().getBool("position_locked", false);
    }

    private Definitions.ChapterImage imageById(String id) {
        for (Chapter c : book.chapters()) {
            for (Definitions.ChapterImage img : c.images) {
                if (img.id().equals(id)) {
                    return img;
                }
            }
        }
        return null;
    }

    public Result setText(String questId, String title, String subtitle, List<String> description) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        String t = clean(title, MAX_TITLE);
        String s = clean(subtitle, MAX_TITLE);
        if (t == null || s == null || description == null || description.size() > MAX_LINES) {
            return Result.INVALID;
        }
        List<String> lines = new ArrayList<>();
        for (String l : description) {
            if (l == null || l.length() > MAX_LINE || l.indexOf('\n') >= 0) {
                return Result.INVALID;
            }
            lines.add(l);
        }
        q.title = t;
        q.subtitle = s;
        q.description = lines;
        return Result.OK;
    }

    public Result toggleDependency(String questId, String depId) {
        Quest q = book.quest(questId);
        Quest dep = book.quest(depId);
        if (q == null || dep == null) {
            return Result.NOT_FOUND;
        }
        if (questId.equals(depId)) {
            return Result.INVALID;
        }
        if (q.dependencies.remove(depId)) {
            return Result.OK;
        }
        if (dependsOn(dep, questId, new HashSet<>())) {
            return Result.CYCLE;
        }
        q.dependencies.add(depId);
        return Result.OK;
    }

    private boolean dependsOn(Quest from, String targetId, Set<String> seen) {
        if (!seen.add(from.id)) {
            return false;
        }
        for (String d : from.dependencies) {
            if (d.equals(targetId)) {
                return true;
            }
            Quest next = book.quest(d);
            if (next != null && dependsOn(next, targetId, seen)) {
                return true;
            }
        }
        return false;
    }

    public Result setShape(String questId, String shape) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        String s = shape == null ? "" : shape.toLowerCase(Locale.ROOT);
        if (!SHAPES.contains(s)) {
            return Result.INVALID;
        }
        q.shape = s;
        return Result.OK;
    }

    public Result setProp(String questId, String key, String value) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        String v = value == null ? "" : value.trim();
        try {
            switch (key) {
                case "shape":
                    return setShape(questId, v);
                case "size": {
                    double d = Double.parseDouble(v);
                    if (!(d >= 0.0625 && d <= 64.0)) {
                        return Result.INVALID;
                    }
                    q.size = d;
                    return Result.OK;
                }
                case "z": {
                    double d = Double.parseDouble(v);
                    if (!(d >= -1000 && d <= 1000)) {
                        return Result.INVALID;
                    }
                    q.z = d;
                    return Result.OK;
                }
                case "dependency_requirement":
                    q.dependencyMode = DependencyMode.valueOf(v.toUpperCase(Locale.ROOT));
                    return Result.OK;
                case "min_required_dependencies": {
                    int n = Integer.parseInt(v);
                    if (n < 0 || n > 50) {
                        return Result.INVALID;
                    }
                    q.minRequiredDependencies = n;
                    return Result.OK;
                }
                case "tags": {
                    List<String> tags = new ArrayList<>();
                    for (String part : v.split(",")) {
                        String t = part.strip();
                        if (!t.isEmpty()) {
                            if (t.length() > 40) {
                                return Result.INVALID;
                            }
                            tags.add(t);
                        }
                    }
                    if (tags.size() > 20) {
                        return Result.INVALID;
                    }
                    q.tags = tags;
                    return Result.OK;
                }
                case "max_completable_dependents": {
                    int n = Integer.parseInt(v);
                    if (n < 0 || n > 50) {
                        return Result.INVALID;
                    }
                    q.maxCompletableDependents = n;
                    return Result.OK;
                }
                case "icon_scale": {
                    double d = Double.parseDouble(v);
                    if (!(d >= 0.0625 && d <= 16.0)) {
                        return Result.INVALID;
                    }
                    q.iconScale = d;
                    return Result.OK;
                }
                case "guide_page":
                    if (v.length() > 200) {
                        return Result.INVALID;
                    }
                    q.guidePage = v;
                    return Result.OK;
                case "preset":
                    if (v.length() > 64) {
                        return Result.INVALID;
                    }
                    q.preset = v.equals("None") ? "" : v;
                    return Result.OK;
                case "invisible_until_tasks": {
                    int n = Integer.parseInt(v);
                    if (n < 0 || n > 20) {
                        return Result.INVALID;
                    }
                    q.invisibleUntilTasks = n;
                    return Result.OK;
                }
                case "repeat_cooldown": {
                    long n = Long.parseLong(v);
                    if (n < 0 || n > 31_536_000L) {
                        return Result.INVALID;
                    }
                    q.repeatCooldown = (int) n;
                    return Result.OK;
                }
                case "optional":
                    q.optional = Boolean.parseBoolean(v);
                    return Result.OK;
                case "invisible":
                    q.invisible = Boolean.parseBoolean(v);
                    return Result.OK;
                case "disable_toast":
                    q.disableToast = Boolean.parseBoolean(v);
                    return Result.OK;
                case "hide_lock_icon":
                    q.hideLockIcon = Boolean.parseBoolean(v);
                    return Result.OK;
                case "ignore_reward_blocking":
                    q.ignoreRewardBlocking = Boolean.parseBoolean(v);
                    return Result.OK;
                case "progression_mode":
                    q.progressionMode = Definitions.ProgressionMode.valueOf(v.toUpperCase(Locale.ROOT));
                    return Result.OK;
                default:
                    break;
            }
        } catch (IllegalArgumentException ex) {
            return Result.INVALID;
        }
        Tristate tri = v.equalsIgnoreCase("true") ? Tristate.TRUE : v.equalsIgnoreCase("false") ? Tristate.FALSE
                : v.equalsIgnoreCase("default") ? Tristate.DEFAULT : null;
        if (tri == null) {
            return Result.INVALID;
        }
        switch (key) {
            case "repeatable":
                q.canRepeat = tri;
                return Result.OK;
            case "sequential":
                q.requireSequentialTasks = tri;
                return Result.OK;
            case "hide_details":
                q.hideDetailsUntilStartable = tri;
                return Result.OK;
            case "hide_deps_visible":
                q.hideUntilDepsVisible = tri;
                return Result.OK;
            case "hide_deps_complete":
                q.hideUntilDepsComplete = tri;
                return Result.OK;
            case "hide_dep_lines":
                q.hideDependencyLines = tri;
                return Result.OK;
            case "hide_dependent_lines":
                q.hideDependentLines = tri;
                return Result.OK;
            case "hide_text_until_complete":
                q.hideTextUntilComplete = tri;
                return Result.OK;
            case "disable_jei":
                q.disableJei = tri;
                return Result.OK;
            default:
                return Result.INVALID;
        }
    }

    public Result setFlag(String questId, String flag, boolean value) {
        Quest q = book.quest(questId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        Tristate tri = value ? Tristate.TRUE : Tristate.DEFAULT;
        switch (flag) {
            case "optional":
                q.optional = value;
                break;
            case "invisible":
                q.invisible = value;
                break;
            case "repeatable":
                q.canRepeat = tri;
                break;
            case "sequential":
                q.requireSequentialTasks = tri;
                break;
            case "hide_details":
                q.hideDetailsUntilStartable = tri;
                break;
            case "hide_deps_visible":
                q.hideUntilDepsVisible = tri;
                break;
            case "hide_deps_complete":
                q.hideUntilDepsComplete = tri;
                break;
            default:
                return Result.INVALID;
        }
        return Result.OK;
    }

    public String addTask(String questId, String type, DataNode.Compound params) {
        Quest q = book.quest(questId);
        if (q == null || !TASK_TYPES.contains(type) || params == null || q.tasks.size() >= 20) {
            return null;
        }
        DataNode.Compound p = params;
        if (type.equals("item") && !p.has("item")) {
            return null;
        }
        if (type.equals("gamestage") && !p.has("stage")) {
            p = p.with("stage", "myStage");
        }
        if (type.equals("interaction")) {
            if (!p.has("to_interact")) {
                p = p.with("to_interact", "minecraft:air");
            }
            if (!p.has("interaction_type")) {
                p = p.with("interaction_type", "block");
            }
        }
        if ((type.equals("xp") || type.equals("kill") || type.equals("stat") || type.equals("forge_energy")
                || type.equals("custom")) && !p.has("value")) {
            p = p.with("value", 1);
        }
        String id = newId();
        q.tasks.add(new Task(id, type, p));
        book.reindex();
        return id;
    }

    /** Puts a copy of a task, with a new id, at the end of a quest. Returns the new id, or null when it can't be done. */
    public String copyTask(String questId, String sourceTaskId) {
        Quest q = book.quest(questId);
        Task src = book.task(sourceTaskId);
        if (q == null || src == null || q.tasks.size() >= 20) {
            return null;
        }
        String id = newId();
        q.tasks.add(new Task(id, src.type(), src.params()));
        book.reindex();
        return id;
    }

    public Result moveTask(String taskId, int by) {
        Quest q = book.questOfTask(taskId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        int at = -1;
        for (int i = 0; i < q.tasks.size(); i++) {
            if (q.tasks.get(i).id().equals(taskId)) {
                at = i;
            }
        }
        int to = at + Integer.signum(by);
        if (at < 0 || to < 0 || to >= q.tasks.size()) {
            return Result.INVALID;
        }
        java.util.Collections.swap(q.tasks, at, to);
        book.reindex();
        return Result.OK;
    }

    public Result moveReward(String rewardId, int by) {
        for (Chapter c : book.chapters()) {
            for (Quest q : c.quests) {
                for (int i = 0; i < q.rewards.size(); i++) {
                    if (q.rewards.get(i).id().equals(rewardId)) {
                        int to = i + Integer.signum(by);
                        if (to < 0 || to >= q.rewards.size()) {
                            return Result.INVALID;
                        }
                        java.util.Collections.swap(q.rewards, i, to);
                        return Result.OK;
                    }
                }
            }
        }
        return Result.NOT_FOUND;
    }

    /** Links the quest's icon to the task, so the quest keeps showing whatever the task shows. */
    public Result setIconFromTask(String questId, String taskId) {
        Quest q = book.quest(questId);
        if (q == null || q.tasks.stream().noneMatch(t -> t.id().equals(taskId))) {
            return Result.NOT_FOUND;
        }
        q.icon = DataNode.Compound.empty().with("task", taskId);
        return Result.OK;
    }

    /** The closest item to a task's icon, for formats that can't link a quest icon to a task; empty when there is none. */
    public static DataNode.Compound itemIconFor(Task t) {
        DataNode.Compound own = t.params().getCompound("icon");
        if (!own.entries().isEmpty()) {
            return own;
        }
        DataNode item = t.params().get("item");
        if (item instanceof DataNode.Compound c) {
            return c.without("count");
        }
        if (item instanceof DataNode.Str s) {
            return DataNode.Compound.empty().with("id", s.value());
        }
        String id = switch (t.type()) {
            case "xp" -> "minecraft:experience_bottle";
            case "dimension" -> "minecraft:ender_eye";
            case "stat" -> "minecraft:iron_sword";
            case "location" -> "minecraft:compass";
            case "advancement" -> t.params().getString("advancement", "").endsWith("/root") ? "minecraft:grass" : "minecraft:wheat";
            case "biome" -> "minecraft:sapling";
            case "structure" -> "minecraft:paper";
            case "fluid" -> "minecraft:bucket";
            case "gamestage" -> "minecraft:lever";
            case "interaction" -> "minecraft:diamond_pickaxe";
            case "forge_energy" -> "minecraft:redstone_block";
            case "kill" -> t.params().getString("entity", "").isEmpty() ? "" : "minecraft:spawn_egg";
            default -> "";
        };
        if (id.isEmpty()) {
            return DataNode.Compound.empty();
        }
        DataNode.Compound spec = DataNode.Compound.empty().with("id", id);
        if (t.type().equals("kill")) {
            String entity = t.params().getString("entity", "");
            spec = spec.with("tag", DataNode.Compound.empty()
                    .with("EntityTag", DataNode.Compound.empty().with("id", entity.contains(":") ? entity : "minecraft:" + entity)));
        }
        return spec;
    }

    public Result removeTask(String taskId) {
        Quest q = book.questOfTask(taskId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        q.tasks.removeIf(t -> t.id().equals(taskId));
        if (q.icon.getString("task", "").equals(taskId)) {
            q.icon = DataNode.Compound.empty();
        }
        book.reindex();
        return Result.OK;
    }

    public Result setTaskValue(String taskId, long value) {
        Quest q = book.questOfTask(taskId);
        if (q == null) {
            return Result.NOT_FOUND;
        }
        for (int i = 0; i < q.tasks.size(); i++) {
            Task t = q.tasks.get(i);
            if (!t.id().equals(taskId)) {
                continue;
            }
            String key = t.type().equals("item") ? "count" : List.of("xp", "kill", "stat", "energy", "forge_energy", "custom").contains(t.type()) ? "value" : null;
            if (key == null || value < 1 || value > MAX_VALUE) {
                return Result.INVALID;
            }
            q.tasks.set(i, new Task(t.id(), t.type(), t.params().with(key, value > Integer.MAX_VALUE ? (DataNode) new DataNode.Lng(value) : new DataNode.Int((int) value))));
            book.reindex();
            return Result.OK;
        }
        return Result.NOT_FOUND;
    }

    public String addReward(String questId, String type, DataNode.Compound params) {
        Quest q = book.quest(questId);
        boolean tableType = TABLE_REWARD_TYPES.contains(type);
        if (q == null || !(REWARD_TYPES.contains(type) || tableType) || params == null || q.rewards.size() >= 20) {
            return null;
        }
        if (type.equals("item") && !params.has("item")) {
            return null;
        }
        if (type.equals("gamestage")) {
            if (params.getString("stage", "").isBlank()) {
                return null;
            }

            if (!params.has("auto")) {
                params = params.with("auto", "invisible");
            }
            if (!params.has("ignore_reward_blocking")) {
                params = params.with("ignore_reward_blocking", true);
            }
        }
        if (tableType) {
            String tid = com.levviata.reflibquests.io.Ids.tableId(params);
            if (!book.tables().containsKey(tid)) {
                return null;
            }

            DataNode tableRef = tid.matches("[0-9A-F]{1,16}") ? new DataNode.Lng(Long.parseUnsignedLong(tid, 16)) : new DataNode.Str(tid);
            params = DataNode.Compound.empty().with("table_id", tableRef).with("exclude_from_claim_all", true);
        }
        String id = newId();
        q.rewards.add(new Reward(id, type, params));
        return id;
    }

    public Result removeReward(String rewardId) {
        for (Chapter c : book.chapters()) {
            for (Quest q : c.quests) {
                if (q.rewards.removeIf(r -> r.id().equals(rewardId))) {
                    return Result.OK;
                }
            }
        }
        return Result.NOT_FOUND;
    }

    /**
     * Puts a copy of a reward, with a new id, at the end of a quest. The source can be a quest's reward or a table entry.
     * A reward that points at a reward table keeps pointing at that same table. Returns the new id, or null.
     */
    public String copyReward(String questId, String sourceRewardId) {
        Quest q = book.quest(questId);
        Reward src = book.reward(sourceRewardId);
        if (q == null || src == null || q.rewards.size() >= 20) {
            return null;
        }
        if (TABLE_REWARD_TYPES.contains(src.type()) && !book.tables().containsKey(com.levviata.reflibquests.io.Ids.tableId(src.params()))) {
            return null;
        }
        String id = newId();
        q.rewards.add(new Reward(id, src.type(), src.params()));
        return id;
    }

    public static final Set<String> AUTO_CLAIM = Set.of("default", "disabled", "enabled", "no_toast", "invisible");

    private static DataNode.Compound withText(DataNode.Compound p, String key, String value, int max) {
        String t = clean(value, max);
        if (t == null) {
            return null;
        }
        return t.isEmpty() ? p.without(key) : p.with(key, t);
    }

    /** One criterion per line; the total keeps an edit message within its size limit. */
    private static boolean validCriteria(String joined) {
        return joined.length() <= 8000 && joined.lines().allMatch(line -> line.length() <= 200);
    }

    public static String targetKey(String type) {
        return switch (type) {
            case "kill" -> "entity";
            case "dimension" -> "dimension";
            case "biome" -> "biome";
            case "structure" -> "structure";
            case "advancement" -> "advancement";
            default -> null;
        };
    }

    public Result setTaskProp(String taskId, String key, String value) {
        Quest q = book.questOfTask(taskId);
        if (q == null || key == null || value == null) {
            return Result.NOT_FOUND;
        }
        for (int i = 0; i < q.tasks.size(); i++) {
            Task t = q.tasks.get(i);
            if (!t.id().equals(taskId)) {
                continue;
            }
            DataNode.Compound p = t.params();
            switch (key) {
                case "title" -> p = withText(p, "title", value, 200);
                case "tags" -> {
                                    List<DataNode> tagList = new ArrayList<>();
                                    for (String part : value.split(",")) {
                                        String tg = part.strip();
                                        if (!tg.isEmpty()) {
                                            if (tg.length() > 40) {
                                                return Result.INVALID;
                                            }
                                            tagList.add(new DataNode.Str(tg));
                                        }
                                    }
                                    if (tagList.size() > 20) {
                                        return Result.INVALID;
                                    }
                                    p = tagList.isEmpty() ? p.without("tags") : p.with("tags", new DataNode.Lst(tagList));
                                }
                case "item" -> {

                    if (!t.type().equals("item")) {
                        return Result.INVALID;
                    }
                    String[] parts = value.strip().split("[|]", 3);
                    net.minecraft.util.ResourceLocation rl = parts[0].contains(":") ? new net.minecraft.util.ResourceLocation(parts[0]) : null;
                    if (rl == null || !net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.containsKey(rl)) {
                        return Result.INVALID;
                    }
                    DataNode.Compound spec = DataNode.Compound.empty().with("id", parts[0]);
                    if (parts.length > 1) {
                        try {
                            int damage = Integer.parseInt(parts[1]);
                            if (damage > 0 && damage < 32767) {
                                spec = spec.with("damage", damage);
                            }
                        } catch (NumberFormatException ex) {
                            return Result.INVALID;
                        }
                    }
                    if (parts.length > 2 && !parts[2].isBlank()) {
                        DataNode.Compound nbt = parseNbt(parts[2]);
                        if (nbt == null) {
                            return Result.INVALID;
                        }
                        if (!nbt.entries().isEmpty()) {
                            spec = spec.with("nbt", nbt);
                        }
                    }
                    p = p.with("item", ItemCaps.split(spec));
                }
                case "item_ore" -> {
                    if (!t.type().equals("item")) {
                        return Result.INVALID;
                    }
                    String ore = value.strip();
                    if (!OreLists.namesOf(p.get("item")).contains(ore)) {
                        return Result.INVALID;
                    }
                    if (OreLists.members(ore).isEmpty()) {
                        return Result.INVALID;
                    }
                    // One ore entry holds the whole ore dictionary name; the task's Count moves onto it.
                    long oreCount = Task.itemCount(p);
                    DataNode.Compound oreEntry = DataNode.Compound.empty().with("ore", ore);
                    p = p.with("item", new DataNode.Lst(new ArrayList<DataNode>(List.of(oreCount > 1 ? oreEntry.with("count", oreCount) : oreEntry))))
                            .without("count").without("nbt_mode").without("ignore_metadata").without("ignore_damage");
                }
                case "item_list" -> {
                    if (!t.type().equals("item")) {
                        return Result.INVALID;
                    }
                    DataNode parsedList;
                    try {
                        parsedList = com.levviata.reflib.api.data.Snbt.parse("{l:" + (value.isBlank() ? "[]" : value) + "}").get("l");
                    } catch (RuntimeException ex) {
                        return Result.INVALID;
                    }
                    if (!(parsedList instanceof DataNode.Lst listNode) || listNode.items().size() > MAX_LIST) {
                        return Result.INVALID;
                    }
                    List<DataNode> listEntries = new ArrayList<>();
                    for (DataNode entryNode : listNode.items()) {
                        if (!(entryNode instanceof DataNode.Compound entrySpec)
                                || entrySpec.getString("id", "").isBlank() && OreLists.oreOf(entrySpec) == null) {
                            return Result.INVALID;
                        }
                        listEntries.add(entrySpec);
                    }
                    p = p.with("item", new DataNode.Lst(listEntries));
                }
                case "min_submitted" -> {
                    long least;
                    try {
                        least = Long.parseLong(value.strip());
                    } catch (NumberFormatException ex) {
                        return Result.INVALID;
                    }
                    if (!t.type().equals("item") || least < 1) {
                        return Result.INVALID;
                    }
                    // Kept up to the longest list there can be; the completion rule clamps it to the entries the list has.
                    int n = (int) Math.min(MAX_LIST, least);
                    p = n == 1 ? p.without(key) : p.with(key, new DataNode.Int(n));
                }
                case "fluid_nbt" -> {
                    if (!t.type().equals("fluid")) {
                        return Result.INVALID;
                    }
                    DataNode.Compound f = p.get("fluid") instanceof DataNode.Compound fc ? fc : DataNode.Compound.empty().with("fluid", "minecraft:water").with("amount", 1000);
                    if (value.isBlank()) {
                        f = f.without("nbt");
                    } else {
                        DataNode.Compound nbt = parseNbt(value.strip());
                        if (nbt == null) {
                            return Result.INVALID;
                        }
                        f = nbt.entries().isEmpty() ? f.without("nbt") : f.with("nbt", nbt);
                    }
                    p = p.with("fluid", f);
                }
                case "fluid", "fluid_amount" -> {
                    if (!t.type().equals("fluid")) {
                        return Result.INVALID;
                    }
                    DataNode.Compound f = p.get("fluid") instanceof DataNode.Compound fc ? fc : DataNode.Compound.empty().with("fluid", "minecraft:water").with("amount", 1000);
                    if (key.equals("fluid")) {
                        String name = value.strip();
                        String bare = name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
                        if (!net.minecraftforge.fluids.FluidRegistry.isFluidRegistered(bare)) {
                            return Result.INVALID;
                        }
                        f = f.with("fluid", name.contains(":") ? name : "minecraft:" + name);
                    } else {
                        long amount;
                        try {
                            amount = Long.parseLong(value.strip());
                        } catch (NumberFormatException ex) {
                            return Result.INVALID;
                        }
                        if (amount < 1 || amount > Integer.MAX_VALUE) {
                            return Result.INVALID;
                        }
                        f = f.with("amount", (int) amount);
                    }
                    p = p.with("fluid", f);
                }
                case "stat" -> {
                    String path = Stats.canonical(value);
                    if (!t.type().equals("stat") || path == null) {
                        return Result.INVALID;
                    }
                    p = p.with(key, "minecraft:" + path);
                }
                case "stage" -> {
                    String v = value.strip();
                    if (!t.type().equals("gamestage") || v.isEmpty() || v.length() > 100) {
                        return Result.INVALID;
                    }
                    p = p.with(key, v);
                }
                case "team_stage" -> {
                    if (!t.type().equals("gamestage") || !value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.with(key, true) : p.without(key);
                }
                case "to_interact" -> {
                    String v = value.strip();
                    if (!t.type().equals("interaction") || v.isEmpty() || v.length() > 200) {
                        return Result.INVALID;
                    }
                    p = p.with(key, v);
                }
                case "interaction_type" -> {
                    if (!t.type().equals("interaction") || !INTERACTION_TYPES.contains(value)) {
                        return Result.INVALID;
                    }
                    p = p.with(key, value);
                }
                case "criterion" -> {
                    if (!t.type().equals("advancement") || !validCriteria(value)) {
                        return Result.INVALID;
                    }
                    p = Criteria.with(p, Criteria.split(value));
                }
                case "timer" -> {
                    int ticks;
                    try {
                        ticks = Integer.parseInt(value.strip());
                    } catch (NumberFormatException ex) {
                        return Result.INVALID;
                    }
                    if (!t.type().equals("observation") || ticks < 0 || ticks > 1_000_000) {
                        return Result.INVALID;
                    }
                    p = p.with(key, ticks);
                }
                case "observation_type" -> {
                    if (!t.type().equals("observation") || !MatchKind.observationTypes().contains(value)) {
                        return Result.INVALID;
                    }
                    p = p.with(key, value);
                }
                case "to_observe" -> {
                    String v = value.strip();
                    if (!t.type().equals("observation") || v.isEmpty() || v.length() > 200) {
                        return Result.INVALID;
                    }
                    p = p.with(key, v);
                }
                case "dimension" -> {
                    if (!t.type().equals("location") || !value.strip().matches(DIMENSION_VALUE)) {
                        return Result.INVALID;
                    }
                    p = p.with(key, value.strip());
                }
                case "ignore_dimension" -> {
                    if (!t.type().equals("location") || !value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.with(key, true) : p.without(key);
                }
                case "custom_name", "nbt_filter" -> {
                    if (!t.type().equals("kill") || value.length() > 300) {
                        return Result.INVALID;
                    }
                    String v = value.strip();
                    if (key.equals("nbt_filter") && !v.isEmpty()) {
                        try {
                            net.minecraft.nbt.JsonToNBT.getTagFromJson(v);
                        } catch (net.minecraft.nbt.NBTException ex) {
                            return Result.INVALID;
                        }
                    }
                    p = v.isEmpty() ? p.without(key) : p.with(key, v);
                }
                case "properties" -> {
                    if (!List.of("observation", "interaction").contains(t.type()) || value.length() > 4000) {
                        return Result.INVALID;
                    }
                    String v = value.strip();
                    if (!v.isEmpty()) {
                        try {
                            net.minecraft.nbt.JsonToNBT.getTagFromJson(v);
                        } catch (net.minecraft.nbt.NBTException ex) {
                            return Result.INVALID;
                        }
                    }
                    p = v.isEmpty() || v.equals("{}") ? p.without(key) : p.with(key, v);
                }
                case "max_input" -> {
                    long rate;
                    try {
                        rate = Long.parseLong(value.strip());
                    } catch (NumberFormatException ex) {
                        return Result.INVALID;
                    }
                    if (!t.type().equals("forge_energy") || rate < 1 || rate > MAX_VALUE) {
                        return Result.INVALID;
                    }
                    p = rate == 1000L ? p.without(key) : p.with(key, rate > Integer.MAX_VALUE ? (DataNode) new DataNode.Lng(rate) : new DataNode.Int((int) rate));
                }
                case "points" -> {
                    if (!t.type().equals("xp") || !value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = p.with(key, value.equals("true"));
                }
                case "drain_max" -> {
                    if (!t.type().equals("forge_energy") || !value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.with(key, true) : p.without(key);
                }
                case "task_screen_only" -> {
                    if (!t.type().equals("item") || !value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.with(key, true) : p.without(key);
                }
                case "optional_task" -> {
                    if (!value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.with("optional_task", true) : p.without("optional_task");
                }
                case "consume_items" -> {
                    if (!t.type().equals("item") || !List.of("default", "true", "false").contains(value)) {
                        return Result.INVALID;
                    }
                    p = value.equals("default") ? p.without("consume_items") : p.with("consume_items", value.equals("true"));
                }
                case "disable_toast" -> {
                    if (!value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.with(key, true) : p.without(key);
                }
                case "nbt_mode" -> {
                    if (!List.of("item", "fluid", "kill", "observation", "interaction").contains(t.type())
                            || !List.of("ignore", "match", "contain").contains(value)) {
                        return Result.INVALID;
                    }
                    p = value.equals("ignore") ? p.without(key) : p.with(key, value);
                }
                case "ignore_damage" -> {
                    if (!t.type().equals("item") || !value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.without(key) : p.with(key, false);
                }
                case "ignore_metadata" -> {
                    if (!List.of("item", "observation", "interaction").contains(t.type()) || !value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    p = value.equals("true") ? p.with(key, true) : p.without(key);
                }
                case "only_from_crafting" -> {
                    if (!t.type().equals("item") || !List.of("default", "true", "false").contains(value)) {
                        return Result.INVALID;
                    }
                    p = value.equals("default") ? p.without(key) : p.with(key, value.equals("true"));
                }
                case "box" -> {

                    String[] parts = value.split("[,\\s]+");
                    if (!t.type().equals("location") || parts.length != 6) {
                        return Result.INVALID;
                    }
                    int[] n = new int[6];
                    for (int k = 0; k < 6; k++) {
                        try {
                            n[k] = Integer.parseInt(parts[k].strip());
                        } catch (NumberFormatException ex) {
                            return Result.INVALID;
                        }
                        if (Math.abs(n[k]) > MAX_COORD || k >= 3 && n[k] < 1) {
                            return Result.INVALID;
                        }
                    }
                    p = p.with("position", new DataNode.Lst(List.of(new DataNode.Int(n[0]), new DataNode.Int(n[1]), new DataNode.Int(n[2]))))
                            .with("size", new DataNode.Lst(List.of(new DataNode.Int(n[3]), new DataNode.Int(n[4]), new DataNode.Int(n[5]))));
                }
                case "target" -> {
                    String pk = targetKey(t.type());
                    String v = value.strip();
                    if (pk == null || !v.matches("dimension".equals(pk) ? DIMENSION_VALUE : "[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                        return Result.INVALID;
                    }
                    if (pk.equals("advancement") && !v.equals(p.getString(pk, ""))) {
                        p = Criteria.with(p, List.of());
                    }
                    p = p.with(pk, v);
                }
                default -> {
                    return Result.INVALID;
                }
            }
            if (p == null) {
                return Result.INVALID;
            }
            q.tasks.set(i, new Task(t.id(), t.type(), p));
            book.reindex();
            return Result.OK;
        }
        return Result.NOT_FOUND;
    }

    public Result setRewardProp(String rewardId, String key, String value) {
        if (key == null || value == null) {
            return Result.INVALID;
        }

        for (RewardTable tbl : book.tables().values()) {
            for (int ti = 0; ti < tbl.entries.size(); ti++) {
                Definitions.WeightedReward entry = tbl.entries.get(ti);
                if (entry.reward().id().equals(rewardId)) {
                    Quest stand = new Quest("stand-in");
                    stand.rewards.add(entry.reward());
                    Result res = setRewardPropIn(stand, rewardId, key, value);
                    if (res == Result.OK) {
                        tbl.entries.set(ti, new Definitions.WeightedReward(entry.weight(), stand.rewards.get(0)));
                    }
                    return res;
                }
            }
        }
        for (Chapter c : book.chapters()) {
            for (Quest q : c.quests) {
                Result res = setRewardPropIn(q, rewardId, key, value);
                if (res != Result.NOT_FOUND) {
                    return res;
                }
            }
        }
        return Result.NOT_FOUND;
    }

    private Result setRewardPropIn(Quest q, String rewardId, String key, String value) {
        if (key == null || value == null) {
            return Result.INVALID;
        }

        {
            {
                for (int i = 0; i < q.rewards.size(); i++) {
                    Reward r = q.rewards.get(i);
                    if (!r.id().equals(rewardId)) {
                        continue;
                    }
                    DataNode.Compound p = r.params();
                    switch (key) {
                        case "item" -> {

                            if (!r.type().equals("item")) {
                                return Result.INVALID;
                            }
                            String[] parts = value.strip().split("[|]", 3);
                            net.minecraft.util.ResourceLocation rl = parts[0].contains(":") ? new net.minecraft.util.ResourceLocation(parts[0]) : null;
                            if (rl == null || !net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.containsKey(rl)) {
                                return Result.INVALID;
                            }
                            DataNode.Compound spec = DataNode.Compound.empty().with("id", parts[0]);
                            if (parts.length > 1 && parts[1].matches("[0-9]+") && Integer.parseInt(parts[1]) > 0 && Integer.parseInt(parts[1]) < 32767) {
                                spec = spec.with("damage", Integer.parseInt(parts[1]));
                            }
                            if (parts.length > 2 && !parts[2].isBlank()) {
                                DataNode.Compound nbt = parseNbt(parts[2]);
                                if (nbt == null) {
                                    return Result.INVALID;
                                }
                                if (!nbt.entries().isEmpty()) {
                                    spec = spec.with("nbt", nbt);
                                }
                            }
                            p = p.with("item", ItemCaps.split(spec));
                        }
                        case "title" -> p = withText(p, "title", value, 200);
                        case "tags" -> {
                                            List<DataNode> tagList = new ArrayList<>();
                                            for (String part : value.split(",")) {
                                                String tg = part.strip();
                                                if (!tg.isEmpty()) {
                                                    if (tg.length() > 40) {
                                                        return Result.INVALID;
                                                    }
                                                    tagList.add(new DataNode.Str(tg));
                                                }
                                            }
                                            if (tagList.size() > 20) {
                                                return Result.INVALID;
                                            }
                                            p = tagList.isEmpty() ? p.without("tags") : p.with("tags", new DataNode.Lst(tagList));
                                        }
                        case "auto" -> {
                            if (!AUTO_CLAIM.contains(value)) {
                                return Result.INVALID;
                            }
                            p = value.equals("default") ? p.without("auto") : p.with("auto", value);
                        }
                        case "count", "xp", "xp_levels" -> {
                            boolean fits = key.equals("count") ? r.type().equals("item") : r.type().equals(key);
                            long n;
                            try {
                                n = Long.parseLong(value.strip());
                            } catch (NumberFormatException ex) {
                                return Result.INVALID;
                            }
                            if (!fits || n < 1 || n > (key.equals("xp_levels") ? 10_000 : MAX_VALUE)) {
                                return Result.INVALID;
                            }
                            p = p.with(key, (int) Math.min(n, Integer.MAX_VALUE));
                        }
                        case "criterion" -> {
                            if (!r.type().equals("advancement") || !validCriteria(value)) {
                                return Result.INVALID;
                            }
                            p = Criteria.with(p, Criteria.split(value));
                        }
                        case "command", "description", "advancement" -> {
                            String need = key.equals("command") ? "command" : key.equals("description") ? "toast" : "advancement";
                            if (!r.type().equals(need)) {
                                return Result.INVALID;
                            }
                            String v = value.strip();
                            if (key.equals("advancement") && !v.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                                return Result.INVALID;
                            }
                            if (key.equals("advancement") && !v.equals(p.getString(key, ""))) {
                                p = Criteria.with(p, List.of());
                            }
                            p = withText(p, key, v, 500);
                        }
                        case "exclude_from_claim_all", "ignore_reward_blocking", "disable_reward_screen_blur", "only_one" -> {
                            if (!value.equals("true") && !value.equals("false")) {
                                return Result.INVALID;
                            }
                            p = value.equals("true") ? p.with(key, true) : p.without(key);
                        }
                        case "stage" -> {
                            String v = value.strip();
                            if (!r.type().equals("gamestage") || v.isEmpty() || v.length() > 100) {
                                return Result.INVALID;
                            }
                            p = p.with("stage", v);
                        }
                        case "remove" -> {
                            if (!r.type().equals("gamestage") || !value.equals("true") && !value.equals("false")) {
                                return Result.INVALID;
                            }
                            p = value.equals("true") ? p.with("remove", true) : p.without("remove");
                        }
                        case "team_reward" -> {
                            if (!List.of("default", "true", "false").contains(value)) {
                                return Result.INVALID;
                            }
                            p = value.equals("default") ? p.without(key) : p.with(key, value.equals("true"));
                        }
                        case "feedback_message" -> {
                            if (!r.type().equals("command") || value.length() > 500) {
                                return Result.INVALID;
                            }
                            p = value.strip().isEmpty() ? p.without(key) : p.with(key, value.strip());
                        }
                        case "random_bonus" -> {
                            int bonus;
                            try {
                                bonus = Integer.parseInt(value.strip());
                            } catch (NumberFormatException ex) {
                                return Result.INVALID;
                            }
                            if (!r.type().equals("item") || bonus < 0 || bonus > 100_000) {
                                return Result.INVALID;
                            }
                            p = bonus == 0 ? p.without(key) : p.with(key, bonus);
                        }
                        case "permission_level" -> {
                            if (!r.type().equals("command") || !value.matches("[0-4]")) {
                                return Result.INVALID;
                            }
                            p = p.with("permission_level", Integer.parseInt(value));
                        }
                        case "silent" -> {
                            if (!r.type().equals("command") || !(value.equals("true") || value.equals("false"))) {
                                return Result.INVALID;
                            }
                            p = value.equals("true") ? p.with("silent", true) : p.without("silent");
                        }
                        default -> {
                            return Result.INVALID;
                        }
                    }
                    if (p == null) {
                        return Result.INVALID;
                    }
                    q.rewards.set(i, new Reward(r.id(), r.type(), p));
                    book.reindex();
                    return Result.OK;
                }
            }
        }
        return Result.NOT_FOUND;
    }

    public static final int MAX_TABLE_ENTRIES = 200;
    public static final float MAX_WEIGHT = 1_000_000f;

    public RewardTable createTable(String title) {
        return createTable(title, "");
    }

    public RewardTable createTable(String title, String wantedId) {
        String t = clean(title, MAX_TITLE);
        if (t == null || t.isEmpty()) {
            return null;
        }
        boolean usable = wantedId != null && wantedId.matches("[0-9A-F]{16}") && !wantedId.equals("0000000000000000")
                && !allIds().contains(wantedId);
        RewardTable table = new RewardTable(usable ? wantedId : newId());
        table.title = t;
        Set<String> names = new HashSet<>();
        book.tables().values().forEach(x -> names.add(x.filename.toLowerCase(Locale.ROOT)));
        String base = slug(t);
        String name = base;
        int n = 2;
        while (names.contains(name)) {
            name = base + "_" + n++;
        }
        table.filename = name;
        table.order = book.tables().values().stream().mapToInt(x -> x.order).max().orElse(-1) + 1;
        book.tables().put(table.id, table);
        return table;
    }

    public Result renameTable(String id, String title) {
        RewardTable t = book.tables().get(id);
        String s = clean(title, MAX_TITLE);
        if (t == null) {
            return Result.NOT_FOUND;
        }
        if (s == null || s.isEmpty()) {
            return Result.INVALID;
        }
        t.title = s;
        return Result.OK;
    }

    public Result deleteTable(String id) {
        if (book.tables().get(id) == null) {
            return Result.NOT_FOUND;
        }
        for (Chapter c : book.chapters()) {
            for (Quest q : c.quests) {
                for (Reward r : q.rewards) {
                    if (id.equalsIgnoreCase(com.levviata.reflibquests.io.Ids.tableId(r.params()))) {
                        return Result.INVALID;
                    }
                }
            }
        }
        book.tables().remove(id);
        return Result.OK;
    }

    public Result setTableProp(String id, String key, String value) {
        RewardTable t = book.tables().get(id);
        if (t == null) {
            return Result.NOT_FOUND;
        }
        try {
            switch (key) {
                case "empty_weight" -> {
                    float v = Float.parseFloat(value);
                    if (!(v >= 0 && v <= MAX_WEIGHT)) {
                        return Result.INVALID;
                    }
                    t.emptyWeight = v;
                }
                case "hide_tooltip", "use_title" -> {

                    if (!value.equals("true") && !value.equals("false")) {
                        return Result.INVALID;
                    }
                    t.raw = t.raw.with(key, value.equals("true"));
                }
                case "loot_size" -> {
                    int v = Integer.parseInt(value);
                    if (v < 0 || v > 100) {
                        return Result.INVALID;
                    }
                    t.lootSize = v;
                }
                case "loot_enabled" -> {
                    if (value.equals("true")) {
                        if (!t.raw.has("loot_crate")) {
                            t.raw = t.raw.with("loot_crate", LootPreset.crateFor(t.id, t.title));
                        }
                    } else if (value.equals("false")) {
                        t.raw = t.raw.without("loot_crate");
                    } else {
                        return Result.INVALID;
                    }
                }
                case "tags" -> {
                    List<DataNode> tagList = new ArrayList<>();
                    for (String part : value.split(",")) {
                        String tg = part.strip();
                        if (!tg.isEmpty()) {
                            if (tg.length() > 40 || tagList.size() >= 20) {
                                return Result.INVALID;
                            }
                            tagList.add(new DataNode.Str(tg));
                        }
                    }
                    t.raw = tagList.isEmpty() ? t.raw.without("tags") : t.raw.with("tags", new DataNode.Lst(tagList));
                }
                case "icon" -> {

                    if (value.equals("clear")) {
                        t.raw = t.raw.without("icon");
                    } else if (value.startsWith("image:") && value.length() < 206) {
                        t.raw = t.raw.with("icon", DataNode.Compound.empty().with("image", value.substring(6)));
                    } else if (value.startsWith("item:") && value.substring(5).split("[|]", 3)[0].matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                        String[] parts = value.substring(5).split("[|]", 3);
                        DataNode.Compound item = DataNode.Compound.empty().with("id", parts[0]);
                        if (parts.length > 1 && parts[1].matches("[0-9]+") && Integer.parseInt(parts[1]) > 0) {
                            item = item.with("damage", Integer.parseInt(parts[1]));
                        }
                        if (parts.length > 2 && !parts[2].isBlank()) {
                            DataNode.Compound nbt = parseNbt(parts[2]);
                            if (nbt == null) {
                                return Result.INVALID;
                            }
                            if (!nbt.entries().isEmpty()) {
                                item = item.with("nbt", nbt);
                            }
                        }
                        t.raw = t.raw.with("icon", item);
                    } else {
                        return Result.INVALID;
                    }
                }
                case "loot_string_id", "loot_item_name", "loot_color", "loot_glow", "loot_boss", "loot_monster", "loot_passive" -> {
                    DataNode.Compound crate = t.raw.getCompound("loot_crate");
                    DataNode.Compound drops = crate.getCompound("drops");
                    switch (key) {
                        case "loot_string_id" -> {
                            if (value.length() > 60 || !value.matches("[a-z0-9_]*")) {
                                return Result.INVALID;
                            }
                            crate = crate.with("string_id", value);
                        }
                        case "loot_item_name" -> {
                            if (value.length() > 100) {
                                return Result.INVALID;
                            }
                            crate = crate.with("item_name", value);
                        }
                        case "loot_color" -> {
                            String hex = value.startsWith("#") ? value.substring(1) : value;
                            if (!hex.matches("[0-9a-fA-F]{6}")) {
                                return Result.INVALID;
                            }
                            crate = crate.with("color", Integer.parseInt(hex, 16));
                        }
                        case "loot_glow" -> {
                            if (!value.equals("true") && !value.equals("false")) {
                                return Result.INVALID;
                            }
                            crate = crate.with("glow", value.equals("true"));
                        }
                        default -> {
                            int weight = Integer.parseInt(value);
                            if (weight < 0 || weight > 1_000_000) {
                                return Result.INVALID;
                            }
                            drops = drops.with(key.substring(5), weight);
                            crate = crate.with("drops", drops);
                        }
                    }
                    t.raw = t.raw.with("loot_crate", crate);
                }
                default -> {
                    return Result.INVALID;
                }
            }
        } catch (NumberFormatException ex) {
            return Result.INVALID;
        }
        return Result.OK;
    }

    public String addTableEntry(String tableId, String type, DataNode.Compound params, float weight) {
        return addTableEntry(tableId, type, params, weight, "");
    }

    public String addTableEntry(String tableId, String type, DataNode.Compound params, float weight, String wantedId) {
        RewardTable t = book.tables().get(tableId);
        if (t == null || !REWARD_TYPES.contains(type) || params == null || t.entries.size() >= MAX_TABLE_ENTRIES
                || !(weight > 0 && weight <= MAX_WEIGHT)) {
            return null;
        }
        if (type.equals("item") && !params.has("item")) {
            return null;
        }
        String id = wantedId != null && wantedId.matches("[0-9A-F]{16}") && !wantedId.equals("0000000000000000")
                && !allIds().contains(wantedId) ? wantedId : newId();
        t.entries.add(new Definitions.WeightedReward(weight, new Reward(id, type, params)));
        return id;
    }

    /**
     * Adds a copy of a reward to a table. A copy of a table entry takes the entry's weight, and joins the entry's weight group
     * when the table holds that group; a copy of a quest's reward gets weight 1. Reward tables can't hold other tables.
     */
    public String copyTableEntry(String tableId, String sourceRewardId, String wantedId) {
        RewardTable t = book.tables().get(tableId);
        Reward src = book.reward(sourceRewardId);
        if (t == null || src == null || !REWARD_TYPES.contains(src.type())) {
            return null;
        }
        Definitions.WeightedReward from = book.tableEntry(sourceRewardId);
        String id = addTableEntry(tableId, src.type(), src.params(), from == null ? 1f : from.weight(), wantedId);
        if (id != null && from != null) {
            Definitions.WeightGroup group = WeightGroups.groupOf(t, sourceRewardId);
            if (group != null) {
                WeightGroups.join(t, id, group.id());
            }
        }
        return id;
    }

    public Result setEntryWeight(String tableId, String rewardId, float weight) {
        RewardTable t = book.tables().get(tableId);
        if (t == null) {
            return Result.NOT_FOUND;
        }
        if (!(weight > 0 && weight <= MAX_WEIGHT)) {
            return Result.INVALID;
        }
        for (int i = 0; i < t.entries.size(); i++) {
            if (t.entries.get(i).reward().id().equals(rewardId)) {
                t.entries.set(i, new Definitions.WeightedReward(weight, t.entries.get(i).reward()));
                return Result.OK;
            }
        }
        return Result.NOT_FOUND;
    }

    public Result removeTableEntry(String tableId, String rewardId) {
        RewardTable t = book.tables().get(tableId);
        if (t == null) {
            return Result.NOT_FOUND;
        }
        if (!t.entries.removeIf(w -> w.reward().id().equals(rewardId))) {
            return Result.NOT_FOUND;
        }
        WeightGroups.leave(t, rewardId);
        return Result.OK;
    }

    /**
     * Replaces a table's weight groups. Every member of a group takes the group's weight; entries outside all groups take
     * the weight given for them in {@code weights} (reward id to weight), or keep their own.
     */
    public Result setTableGroups(String tableId, List<DataNode> groups, DataNode.Compound weights) {
        RewardTable t = book.tables().get(tableId);
        if (t == null) {
            return Result.NOT_FOUND;
        }
        List<Definitions.WeightGroup> next = WeightGroups.read(groups);
        if (next.size() != groups.size() || next.size() > MAX_TABLE_ENTRIES) {
            return Result.INVALID;
        }
        Set<String> ids = new HashSet<>();
        Set<String> titles = new HashSet<>();
        Set<String> taken = new HashSet<>();
        for (Definitions.WeightGroup g : next) {
            if (g.id().isEmpty() || !ids.add(g.id()) || g.title().isBlank() || g.title().length() > WeightGroups.MAX_TITLE
                    || !titles.add(WeightGroups.key(g.title())) || g.color() < 0 || g.color() > 15
                    || !(g.weight() > 0 && g.weight() <= MAX_WEIGHT)) {
                return Result.INVALID;
            }
            for (String member : g.members()) {
                if (!taken.add(member)) {
                    return Result.INVALID;
                }
            }
        }
        for (String id : weights.entries().keySet()) {
            float w = (float) weights.getDouble(id, 0);
            if (!(w > 0 && w <= MAX_WEIGHT)) {
                return Result.INVALID;
            }
        }
        for (int i = 0; i < t.entries.size(); i++) {
            Definitions.WeightedReward entry = t.entries.get(i);
            String id = entry.reward().id();
            if (weights.has(id)) {
                t.entries.set(i, new Definitions.WeightedReward((float) weights.getDouble(id, 0), entry.reward()));
            }
        }
        t.groups.clear();
        t.groups.addAll(next);
        WeightGroups.normalize(t);
        return Result.OK;
    }

    /**
     * Adds a copy of {@code src} to the book as a new table called {@code title}. The table's and the entries' ids are kept
     * when they are free and made new when they are not, and the weight groups follow their entries. When anything is wrong
     * nothing is added.
     *
     * @return why it was refused, or null
     */
    public String importTable(String title, RewardTable src) {
        String name = clean(title, MAX_TITLE);
        if (name == null || name.isEmpty()) {
            return "That table name won't work.";
        }
        if (src.entries.size() > MAX_TABLE_ENTRIES) {
            return "A reward table holds up to " + MAX_TABLE_ENTRIES + " entries, and this one has " + src.entries.size() + ".";
        }
        if (!(src.emptyWeight >= 0 && src.emptyWeight <= MAX_WEIGHT) || src.lootSize < 0 || src.lootSize > 100) {
            return "The table's empty weight or loot size is out of range.";
        }
        RewardTable made = createTable(name, src.id);
        if (made == null) {
            return "That table name won't work.";
        }
        made.emptyWeight = src.emptyWeight;
        made.lootSize = src.lootSize;
        made.raw = src.raw;
        java.util.Map<String, String> ids = new java.util.HashMap<>();
        int number = 0;
        for (Definitions.WeightedReward w : src.entries) {
            number++;
            Reward r = w.reward();
            String id = addTableEntry(made.id, r.type(), r.params().without("weight"), w.weight(), r.id());
            if (id == null) {
                book.tables().remove(made.id);
                return "Entry " + number + " can't be used as a reward in a table (" + r.type() + ").";
            }
            ids.put(r.id(), id);
        }
        if (!src.groups.isEmpty()) {
            List<Definitions.WeightGroup> mapped = new java.util.ArrayList<>();
            for (Definitions.WeightGroup g : src.groups) {
                List<String> members = new java.util.ArrayList<>();
                for (String member : g.members()) {
                    if (ids.containsKey(member)) {
                        members.add(ids.get(member));
                    }
                }
                mapped.add(g.withMembers(members));
            }
            List<DataNode> groups = DataNode.Compound.empty().with("groups", WeightGroups.write(mapped)).getList("groups");
            if (setTableGroups(made.id, groups, DataNode.Compound.empty()) != Result.OK) {
                book.tables().remove(made.id);
                return "The table's weight groups are not valid.";
            }
        }
        return null;
    }
}
