/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.io.LangApply;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.ChapterGroup;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.DeepCopy;
import com.levviata.reflibquests.model.QuestBook;

final class History {

    static final int MAX = 300;

    private static final Set<String> LAYOUT_OPS = Set.of("create_chapter", "delete_chapter", "create_group", "rename_group", "delete_group",
            "set_chapter_group", "move_chapter", "move_group", "set_group_chapter");

    record ChapterSnap(String id, int index, @Nullable Chapter copy) {}

    record TableSnap(String id, @Nullable RewardTable copy) {}

    record Layout(List<String> chapterOrder, List<ChapterGroup> groups) {}

    /** {@code texts} is what the lang table of {@code locale} must hold once this entry is applied (null: no entry for the key). */
    record Entry(String label, long time, List<ChapterSnap> chapters, List<TableSnap> tables, @Nullable Layout layout, String locale,
            Map<String, DataNode> texts, Map<String, QuestBook.Carried> carried) {}

    static final class Open {
        final String op;
        final Set<String> chapterIds = new LinkedHashSet<>();
        final Set<String> tableIds = new LinkedHashSet<>();
        final Set<String> knownChapters = new LinkedHashSet<>();
        final Set<String> knownTables = new LinkedHashSet<>();
        final List<ChapterSnap> chapters = new ArrayList<>();
        final List<TableSnap> tables = new ArrayList<>();
        @Nullable Layout layout;
        String label = "";
        /** The editor's language and what it held for the texts this edit wrote into it. */
        String locale = "";
        final Map<String, DataNode> texts = new LinkedHashMap<>();
        /** What {@link QuestBook#carried} held for the texts whose flag this edit changed (null: not flagged). */
        final Map<String, QuestBook.Carried> carried = new LinkedHashMap<>();

        Open(String op) {
            this.op = op;
        }

        void carriedChanged(Map<String, QuestBook.Carried> before, Map<String, QuestBook.Carried> after) {
            before.forEach((key, was) -> {
                if (!was.equals(after.get(key))) {
                    carried.put(key, was);
                }
            });
        }
    }

    private final ArrayDeque<Entry> undo = new ArrayDeque<>();
    private final ArrayDeque<Entry> redo = new ArrayDeque<>();

    int undoCount() {
        return undo.size();
    }

    int redoCount() {
        return redo.size();
    }

    String undoLabel() {
        return undo.isEmpty() ? "" : undo.peekLast().label();
    }

    String redoLabel() {
        return redo.isEmpty() ? "" : redo.peekLast().label();
    }

    void clear() {
        undo.clear();
        redo.clear();
    }

    @Nullable
    static Open begin(QuestBook book, String op, DataNode.Compound a) {
        if (op.equals("save_now") || op.equals("reset_progress") || op.equals("complete_quest") || op.equals("undo") || op.equals("redo") || op.equals("set_book_prop")
                || op.equals("complete_task") || op.equals("reset_task") || op.equals("reset_reward")) {
            return null;
        }
        Open o = new Open(op);
        String id = a.getString("id", "");
        switch (op) {
            case "create_chapter", "create_table", "import_table", "create_group", "rename_group", "move_chapter", "move_group", "set_group_chapter" -> { }
            case "set_chapter_group" -> o.chapterIds.add(id);
            case "delete_group" -> {
                for (Chapter c : book.chapters()) {
                    if (c.groupId.equals(id)) {
                        o.chapterIds.add(c.id);
                    }
                }
            }
            case "create_quest", "paste_quests", "paste_items" -> o.chapterIds.add(a.getString("chapter", ""));
            case "paste_task", "paste_reward" -> {
                Chapter c = id.isEmpty() ? book.chapter(a.getString("chapter", "")) : book.chapterOf(id);
                if (c != null) {
                    o.chapterIds.add(c.id);
                }
            }
            case "move_items" -> {
                o.chapterIds.add(a.getString("chapter", ""));
                for (DataNode n : a.getList("moves")) {
                    Chapter c = n instanceof DataNode.Compound m ? book.chapterOf(m.getString("id", "")) : null;
                    if (c != null) {
                        o.chapterIds.add(c.id);
                    }
                }
                for (DataNode n : a.getList("images")) {
                    if (n instanceof DataNode.Compound m) {
                        addImageChapter(book, m.getString("id", ""), o);
                    }
                }
                for (DataNode n : a.getList("links")) {
                    if (n instanceof DataNode.Compound m) {
                        addLinkChapter(book, m.getString("id", ""), o);
                    }
                }
            }
            case "delete_items" -> {
                Set<String> gone = new LinkedHashSet<>();
                for (DataNode n : a.getList("ids")) {
                    if (n instanceof DataNode.Str sid) {
                        gone.add(sid.value());
                        Chapter c = book.chapterOf(sid.value());
                        if (c != null) {
                            o.chapterIds.add(c.id);
                        }
                    }
                }
                for (DataNode n : a.getList("images")) {
                    if (n instanceof DataNode.Str sid) {
                        addImageChapter(book, sid.value(), o);
                    }
                }
                for (DataNode n : a.getList("links")) {
                    if (n instanceof DataNode.Str sid) {
                        addLinkChapter(book, sid.value(), o);
                    }
                }
                addDependantChapters(book, gone, o);
            }
            case "move_quests" -> {
                for (DataNode n : a.getList("moves")) {
                    Chapter c = n instanceof DataNode.Compound m ? book.chapterOf(m.getString("id", "")) : null;
                    if (c != null) {
                        o.chapterIds.add(c.id);
                    }
                }
            }
            case "delete_quests" -> {
                Set<String> gone = new LinkedHashSet<>();
                for (DataNode n : a.getList("ids")) {
                    if (n instanceof DataNode.Str sid) {
                        gone.add(sid.value());
                        Chapter c = book.chapterOf(sid.value());
                        if (c != null) {
                            o.chapterIds.add(c.id);
                        }
                    }
                }
                addDependantChapters(book, gone, o);
            }
            case "rename_chapter", "set_chapter_prop" -> o.chapterIds.add(id);
            case "set_icon" -> {
                Chapter c = a.getString("kind", "").equals("chapter") ? book.chapter(id) : book.chapterOf(id);
                if (c != null) {
                    o.chapterIds.add(c.id);
                }
            }
            case "delete_chapter" -> {
                o.chapterIds.add(id);
                Chapter c = book.chapter(id);
                if (c != null) {
                    Set<String> gone = new LinkedHashSet<>();
                    c.quests.forEach(q -> gone.add(q.id));
                    addDependantChapters(book, gone, o);
                }
            }
            case "delete_quest" -> {
                Chapter c = book.chapterOf(id);
                if (c != null) {
                    o.chapterIds.add(c.id);
                }
                addDependantChapters(book, Set.of(id), o);
            }
            case "task_value", "remove_task", "set_task_prop", "move_task" -> {
                Quest q = book.questOfTask(id);
                Chapter c = q == null ? null : book.chapterOf(q.id);
                if (c != null) {
                    o.chapterIds.add(c.id);
                }
            }
            case "remove_reward", "set_reward_prop", "move_reward" -> {
                for (Chapter c : book.chapters()) {
                    for (Quest q : c.quests) {
                        for (Reward r : q.rewards) {
                            if (r.id().equals(id)) {
                                o.chapterIds.add(c.id);
                            }
                        }
                    }
                }
            }
            case "create_link", "create_image", "create_text" -> o.chapterIds.add(a.getString("chapter", ""));
            case "move_link", "delete_link" -> addLinkChapter(book, id, o);
            case "move_image", "delete_image", "set_image_props" -> {
                for (Chapter c : book.chapters()) {
                    for (var img : c.images) {
                        if (img.id().equals(id)) {
                            o.chapterIds.add(c.id);
                        }
                    }
                }
            }
            case "rename_table", "delete_table", "set_table_prop", "add_table_entry", "paste_table_entry", "set_entry_weight", "remove_table_entry",
                    "set_table_groups" -> o.tableIds.add(id);
            default -> {
                Chapter c = book.chapterOf(id);
                if (c != null) {
                    o.chapterIds.add(c.id);
                }
            }
        }
        for (Chapter c : book.chapters()) {
            o.knownChapters.add(c.id);
        }
        o.knownTables.addAll(book.tables().keySet());
        for (String cid : o.chapterIds) {
            Chapter c = book.chapter(cid);
            if (c != null) {
                o.chapters.add(new ChapterSnap(cid, book.chapters().indexOf(c), DeepCopy.chapter(c)));
            }
        }
        for (String tid : o.tableIds) {
            RewardTable t = book.tables().get(tid);
            if (t != null) {
                o.tables.add(new TableSnap(tid, DeepCopy.table(t)));
            }
        }
        if (LAYOUT_OPS.contains(op)) {
            List<String> order = new ArrayList<>();
            book.chapters().forEach(c -> order.add(c.id));
            List<ChapterGroup> groups = new ArrayList<>();
            book.groups().forEach(g -> groups.add(DeepCopy.group(g)));
            o.layout = new Layout(order, groups);
        }
        o.label = label(book, op, a);
        return o;
    }

    private static void addImageChapter(QuestBook book, String imageId, Open o) {
        for (Chapter c : book.chapters()) {
            for (var img : c.images) {
                if (img.id().equals(imageId)) {
                    o.chapterIds.add(c.id);
                }
            }
        }
    }

    private static void addLinkChapter(QuestBook book, String linkId, Open o) {
        for (Chapter c : book.chapters()) {
            if (c.links.stream().anyMatch(l -> l.id().equals(linkId))) {
                o.chapterIds.add(c.id);
            }
        }
    }

    private static void addDependantChapters(QuestBook book, Set<String> gone, Open o) {
        for (Chapter c : book.chapters()) {
            boolean touched = false;
            for (Quest q : c.quests) {
                for (String dep : q.dependencies) {
                    if (gone.contains(dep)) {
                        touched = true;
                    }
                }
            }
            for (var link : c.links) {
                if (gone.contains(link.linkedQuest())) {
                    touched = true;
                }
            }
            if (touched) {
                o.chapterIds.add(c.id);
            }
        }
    }

    void commit(QuestBook book, Open o) {
        for (int i = 0; i < book.chapters().size(); i++) {
            Chapter c = book.chapters().get(i);
            if (!o.knownChapters.contains(c.id)) {
                o.chapters.add(new ChapterSnap(c.id, i, null));
            }
        }
        for (String tid : book.tables().keySet()) {
            if (!o.knownTables.contains(tid)) {
                o.tables.add(new TableSnap(tid, null));
            }
        }
        if (o.chapters.isEmpty() && o.tables.isEmpty() && o.layout == null) {
            return;
        }
        undo.addLast(new Entry(o.label, System.currentTimeMillis(), o.chapters, o.tables, o.layout, o.locale, o.texts, o.carried));
        while (undo.size() > MAX) {
            undo.removeFirst();
        }
        redo.clear();
    }

    @Nullable
    String undo(QuestBook book) {
        return step(book, undo, redo);
    }

    @Nullable
    String redo(QuestBook book) {
        return step(book, redo, undo);
    }

    @Nullable
    private String step(QuestBook book, ArrayDeque<Entry> from, ArrayDeque<Entry> to) {
        Entry e = from.pollLast();
        if (e == null) {
            return null;
        }

        List<ChapterSnap> now = new ArrayList<>();
        for (ChapterSnap s : e.chapters()) {
            Chapter c = book.chapter(s.id());
            now.add(new ChapterSnap(s.id(), c == null ? s.index() : book.chapters().indexOf(c), c == null ? null : DeepCopy.chapter(c)));
        }
        List<TableSnap> nowTables = new ArrayList<>();
        for (TableSnap s : e.tables()) {
            RewardTable t = book.tables().get(s.id());
            nowTables.add(new TableSnap(s.id(), t == null ? null : DeepCopy.table(t)));
        }
        for (ChapterSnap s : e.chapters()) {
            Chapter existing = book.chapter(s.id());
            int at = existing == null ? -1 : book.chapters().indexOf(existing);
            if (s.copy() == null) {
                if (existing != null) {
                    book.chapters().remove(at);
                }
            } else if (existing != null) {
                book.chapters().set(at, s.copy());
            } else {
                book.chapters().add(Math.min(Math.max(0, s.index()), book.chapters().size()), s.copy());
            }
        }
        for (TableSnap s : e.tables()) {
            if (s.copy() == null) {
                book.tables().remove(s.id());
            } else {
                book.tables().put(s.id(), s.copy());
            }
        }
        Layout nowLayout = null;
        if (e.layout() != null) {
            List<String> order = new ArrayList<>();
            book.chapters().forEach(c -> order.add(c.id));
            List<ChapterGroup> groups = new ArrayList<>();
            book.groups().forEach(g -> groups.add(DeepCopy.group(g)));
            nowLayout = new Layout(order, groups);

            book.groups().clear();
            book.groups().addAll(e.layout().groups());
            List<String> saved = e.layout().chapterOrder();
            book.chapters().sort(java.util.Comparator.comparingInt(c -> {
                int at = saved.indexOf(c.id);
                return at < 0 ? Integer.MAX_VALUE : at;
            }));
            for (int i = 0; i < book.chapters().size(); i++) {
                book.chapters().get(i).order = i;
            }
        }
        Map<String, DataNode> nowTexts = new LinkedHashMap<>();
        if (!e.texts().isEmpty()) {
            Map<String, DataNode> table = book.translations().computeIfAbsent(e.locale(), l -> new LinkedHashMap<>());
            e.texts().forEach((key, value) -> nowTexts.put(key, value == null ? table.remove(key) : table.put(key, value)));
        }
        Map<String, QuestBook.Carried> nowCarried = new LinkedHashMap<>();
        e.carried().forEach((key, value) -> nowCarried.put(key, value == null ? book.carried.remove(key) : book.carried.put(key, value)));
        LangApply.settleCarried(book, List.of());
        to.addLast(new Entry(e.label(), System.currentTimeMillis(), now, nowTables, nowLayout, e.locale(), nowTexts, nowCarried));
        return e.label();
    }

    private static String quoted(QuestBook book, String questId) {
        Quest q = book.quest(questId);
        String t = q == null ? "" : q.title.replaceAll("&[0-9a-fk-orz]", "").replaceAll("§.", "");
        return t.isEmpty() ? "a quest" : "\"" + t + "\"";
    }

    private static String label(QuestBook book, String op, DataNode.Compound a) {
        String id = a.getString("id", "");
        switch (op) {
            case "move_quest":
                return "Moved " + quoted(book, id);
            case "delete_quest":
                return "Deleted " + quoted(book, id);
            case "set_bezier":
                return "Changed the curve of " + quoted(book, id);
            case "move_quests":
                return "Moved " + a.getList("moves").size() + " quests";
            case "delete_quests":
                return "Deleted " + a.getList("ids").size() + " quests";
            case "move_items":
                return "Moved " + items(a.getList("moves").size(), a.getList("images").size(), a.getList("links").size());
            case "delete_items":
                return "Deleted " + items(a.getList("ids").size(), a.getList("images").size(), a.getList("links").size());
            case "paste_items":
                return "Pasted " + items(a.getList("ids").size(), a.getList("images").size());
            case "create_quest":
                return "Created a quest";
            case "paste_task":
                return "Pasted a task";
            case "paste_reward":
                return "Pasted a reward";
            case "create_chapter":
                return "Created a chapter";
            case "create_group":
            case "rename_group":
            case "delete_group":
            case "move_group":
                return "Changed a chapter group";
            case "set_chapter_group":
            case "move_chapter":
                return "Moved a chapter";
            case "delete_chapter":
                return "Deleted a chapter";
            case "rename_chapter":
            case "set_chapter_prop":
                return "Changed a chapter";
            case "import_table":
                return "Imported a reward table";
            case "create_table":
            case "rename_table":
            case "delete_table":
            case "set_table_prop":
            case "add_table_entry":
            case "paste_table_entry":
            case "set_entry_weight":
            case "remove_table_entry":
            case "set_table_groups":
                return "Changed a reward table";
            case "move_image":
            case "delete_image":
            case "set_image_props":
                return "Changed a picture";
            case "create_image":
                return "Added a picture";
            case "create_text":
                return "Added a text";
            case "move_link":
                return "Moved a link";
            case "create_link":
                return "Linked a quest";
            case "delete_link":
                return "Removed a quest link";
            default:
                return "Changed " + quoted(book, id.isEmpty() ? "" : id);
        }
    }

    private static String items(int quests, int images) {
        return items(quests, images, 0);
    }

    /** "3 quests and 2 links", with only the kinds that are present. */
    private static String items(int quests, int images, int links) {
        List<String> parts = new ArrayList<>();
        if (quests > 0) {
            parts.add(quests + (quests == 1 ? " quest" : " quests"));
        }
        if (images > 0) {
            parts.add(images + (images == 1 ? " picture" : " pictures"));
        }
        if (links > 0) {
            parts.add(links + (links == 1 ? " link" : " links"));
        }
        if (parts.isEmpty()) {
            return "0 quests";
        }
        return String.join(" and ", parts);
    }

    static String pretty(String op) {
        String s = op.replace('_', ' ');
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }
}
