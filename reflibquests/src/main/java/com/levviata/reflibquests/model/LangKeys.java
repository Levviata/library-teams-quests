/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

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

    public static String join(List<String> lines) {
        return lines == null ? "" : String.join("\n", lines);
    }

    /**
     * Drops the untranslated flags of text that was edited since it was flagged, and of text that no longer exists: from then
     * on the text belongs to the editing language and is saved there. Returns how many flags were dropped.
     */
    public static int prune(QuestBook book) {
        int dropped = 0;
        for (Iterator<Map.Entry<String, String>> it = book.untranslated.entrySet().iterator(); it.hasNext();) {
            Map.Entry<String, String> e = it.next();
            String now = current(book, e.getKey());
            if (now == null || !now.equals(e.getValue())) {
                it.remove();
                dropped++;
            }
        }
        return dropped;
    }
}
