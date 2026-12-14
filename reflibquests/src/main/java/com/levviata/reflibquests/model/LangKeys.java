/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.List;

import com.levviata.reflib.api.data.DataNode;

import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.ChapterGroup;
import com.levviata.reflibquests.model.Definitions.ChapterImage;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;

/**
 * The keys of the lang files ({@code quest.<id>.title}, {@code chapter.<id>.chapter_subtitle}, ...) and the text of the book
 * each one stands for. Ids never contain a dot, so a key is the kind, the id and the field.
 */
public final class LangKeys {

    private LangKeys() {}

    /** The text a key stands for right now (several lines are joined with a line break), or null when what it belongs to is gone. */
    public static String current(QuestBook book, String key) {
        int first = key.indexOf('.');
        int last = key.lastIndexOf('.');
        if (first <= 0 || last <= first) {
            return null;
        }
        String kind = key.substring(0, first);
        String id = key.substring(first + 1, last);
        String field = key.substring(last + 1);
        switch (kind) {
            case "chapter_group" -> {
                for (ChapterGroup g : book.groups()) {
                    if (g.id.equals(id)) {
                        return field.equals("title") ? g.title : null;
                    }
                }
                return null;
            }
            case "chapter" -> {
                Chapter c = book.chapter(id);
                if (c == null) {
                    return null;
                }
                return switch (field) {
                    case "title" -> c.title;
                    case "chapter_subtitle" -> join(c.subtitle);
                    default -> null;
                };
            }
            case "image" -> {
                for (Chapter c : book.chapters()) {
                    for (ChapterImage i : c.images) {
                        if (i.id().equals(id)) {
                            return field.equals("title") ? i.raw().getString("title", "")
                                    : field.equals("text") ? i.raw().getCompound(TextBox.KEY).getString("text", "") : null;
                        }
                    }
                }
                return null;
            }
            case "quest" -> {
                Quest q = book.quest(id);
                if (q == null) {
                    return null;
                }
                return switch (field) {
                    case "title" -> q.title;
                    case "quest_subtitle" -> q.subtitle;
                    case "quest_desc" -> join(q.description);
                    default -> null;
                };
            }
            case "task" -> {
                Task t = book.task(id);
                return t != null && field.equals("title") ? t.params().getString("title", "") : null;
            }
            case "reward_table" -> {
                RewardTable t = book.tables().get(id);
                return t != null && field.equals("title") ? t.title : null;
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * The lang keys an edit writes text for. Whatever the new text is, even the same words as before, the edit makes the
     * text the editing language's own, so these keys are no longer untranslated.
     */
    public static List<String> keysOf(String op, DataNode.Compound a) {
        String id = a.getString("id", "");
        if (id.isEmpty()) {
            return List.of();
        }
        return switch (op) {
            case "rename_chapter" -> List.of("chapter." + id + ".title");
            case "set_chapter_prop" -> a.getString("key", "").equals("subtitle") ? List.of("chapter." + id + ".chapter_subtitle") : List.of();
            case "rename_group" -> List.of("chapter_group." + id + ".title");
            case "set_text" -> List.of("quest." + id + ".title", "quest." + id + ".quest_subtitle", "quest." + id + ".quest_desc");
            case "set_title" -> List.of("quest." + id + ".title");
            case "set_subtitle" -> List.of("quest." + id + ".quest_subtitle");
            case "add_lines" -> List.of("quest." + id + ".quest_desc");
            case "set_image_props" -> {
                List<String> keys = new java.util.ArrayList<>();
                if (a.getCompound("props").has("title")) {
                    keys.add("image." + id + ".title");
                }
                if (a.getCompound("props").has(TextBox.KEY)) {
                    keys.add("image." + id + ".text");
                }
                yield keys;
            }
            case "set_task_prop" -> a.getString("key", "").equals("title") ? List.of("task." + id + ".title") : List.of();
            case "rename_table" -> List.of("reward_table." + id + ".title");
            default -> List.of();
        };
    }

    /** Every key the book has text for right now, empty or not. */
    public static List<String> all(QuestBook book) {
        List<String> keys = new ArrayList<>();
        for (ChapterGroup g : book.groups()) {
            keys.add("chapter_group." + g.id + ".title");
        }
        for (Chapter c : book.chapters()) {
            keys.add("chapter." + c.id + ".title");
            keys.add("chapter." + c.id + ".chapter_subtitle");
            for (ChapterImage i : c.images) {
                keys.add("image." + i.id() + ".title");
                if (TextBox.is(i.raw())) {
                    keys.add("image." + i.id() + ".text");
                }
            }
            for (Quest q : c.quests) {
                keys.add("quest." + q.id + ".title");
                keys.add("quest." + q.id + ".quest_subtitle");
                keys.add("quest." + q.id + ".quest_desc");
                for (Task t : q.tasks) {
                    keys.add("task." + t.id() + ".title");
                }
            }
        }
        for (RewardTable t : book.tables().values()) {
            keys.add("reward_table." + t.id + ".title");
        }
        return keys;
    }

    /** Writes the text of a key into the book (lines are split at line breaks); does nothing when it has nowhere to go. */
    public static void set(QuestBook book, String key, String text) {
        String now = current(book, key);
        if (now == null || now.equals(text)) {
            return;
        }
        int first = key.indexOf('.');
        int last = key.lastIndexOf('.');
        String kind = key.substring(0, first);
        String id = key.substring(first + 1, last);
        String field = key.substring(last + 1);
        switch (kind) {
            case "chapter_group" -> {
                for (ChapterGroup g : book.groups()) {
                    if (g.id.equals(id)) {
                        g.title = text;
                    }
                }
            }
            case "chapter" -> {
                Chapter c = book.chapter(id);
                if (field.equals("title")) {
                    c.title = text;
                } else {
                    c.subtitle = lines(text);
                }
            }
            case "image" -> {
                for (Chapter c : book.chapters()) {
                    for (int n = 0; n < c.images.size(); n++) {
                        ChapterImage i = c.images.get(n);
                        if (i.id().equals(id)) {
                            c.images.set(n, new ChapterImage(i.id(), field.equals("text") ? worded(i.raw(), text) : titled(i.raw(), text)));
                        }
                    }
                }
            }
            case "quest" -> {
                Quest q = book.quest(id);
                if (field.equals("title")) {
                    q.title = text;
                } else if (field.equals("quest_subtitle")) {
                    q.subtitle = text;
                } else {
                    q.description = lines(text);
                }
            }
            case "task" -> {
                for (Chapter c : book.chapters()) {
                    for (Quest q : c.quests) {
                        for (int n = 0; n < q.tasks.size(); n++) {
                            Task t = q.tasks.get(n);
                            if (t.id().equals(id)) {
                                q.tasks.set(n, new Task(t.id(), t.type(), titled(t.params(), text)));
                            }
                        }
                    }
                }
            }
            default -> book.tables().get(id).title = text;
        }
    }

    /** How a lang file holds the text of this key: a list of lines for the multi-line fields. */
    public static DataNode node(String key, String text) {
        if (!key.endsWith(".chapter_subtitle") && !key.endsWith(".quest_desc")) {
            return new DataNode.Str(text);
        }
        List<DataNode> items = new ArrayList<>();
        for (String line : lines(text)) {
            items.add(new DataNode.Str(line));
        }
        return new DataNode.Lst(items);
    }

    private static DataNode.Compound worded(DataNode.Compound image, String text) {
        return image.with(TextBox.KEY, image.getCompound(TextBox.KEY).with("text", text));
    }

    private static DataNode.Compound titled(DataNode.Compound data, String title) {
        return title.isEmpty() ? data.without("title") : data.with("title", title);
    }

    private static List<String> lines(String text) {
        return text.isEmpty() ? new ArrayList<>() : new ArrayList<>(List.of(text.split("\n", -1)));
    }

    /**
     * The keys an edit makes translated even where the words stay the same. An edit of several texts at once names, in
     * {@code confirmed}, the fields the editor actually went into; only those count.
     */
    public static List<String> confirmed(String op, DataNode.Compound a) {
        List<String> keys = keysOf(op, a);
        if (!a.has("confirmed")) {
            return keys;
        }
        List<DataNode> fields = a.getList("confirmed");
        return keys.stream().filter(key -> fields.contains(new DataNode.Str(key.substring(key.lastIndexOf('.') + 1)))).toList();
    }

    public static String join(List<String> lines) {
        return lines == null ? "" : String.join("\n", lines);
    }
}
