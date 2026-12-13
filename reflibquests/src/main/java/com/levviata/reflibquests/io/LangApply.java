/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.ChapterGroup;
import com.levviata.reflibquests.model.Definitions.ChapterImage;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.LangKeys;
import com.levviata.reflibquests.model.QuestBook;

/**
 * Puts the text of the book's editing language into the book, from the tables in {@link QuestBook#translations()}.
 * <p>
 * Text the editing language has no translation for, but the fallback language has, is flagged in
 * {@link QuestBook#untranslated}. When the language is loaded that text is the fallback language's; when the language
 * was switched while the book is open ({@code keepCurrent}) it stays what it is on screen. Either way it is not saved
 * into the editing language until somebody edits it.
 */
public final class LangApply {

    private final QuestBook book;
    private final Map<String, DataNode> edit;
    private final Map<String, DataNode> fallback;
    private final boolean keepCurrent;

    private LangApply(QuestBook book, Map<String, DataNode> edit, Map<String, DataNode> fallback, boolean keepCurrent) {
        this.book = book;
        this.edit = edit;
        this.fallback = fallback;
        this.keepCurrent = keepCurrent;
    }

    public static void apply(QuestBook book, boolean keepCurrent) {
        book.untranslated.clear();
        String editing = book.editingLocale();
        boolean same = editing.equals(book.fallbackLocale);
        Map<String, Map<String, DataNode>> all = book.translations();
        Map<String, DataNode> edit = all.get(editing);
        Map<String, DataNode> fallback = same ? null : all.get(book.fallbackLocale);
        if (edit == null && fallback == null && same && !keepCurrent && !all.isEmpty()) {
            // The fallback language has no file at all: the first language there is stands in for it.
            edit = all.values().iterator().next();
        }
        if (edit == null) {
            edit = Map.of();
        }
        if (edit.isEmpty() && (fallback == null || fallback.isEmpty()) && !keepCurrent) {
            return;
        }
        new LangApply(book, edit, fallback, keepCurrent).run();
    }

    private void run() {
        for (ChapterGroup g : book.groups()) {
            g.title = text("chapter_group." + g.id + ".title", g.title);
        }
        for (Chapter c : book.chapters()) {
            c.title = text("chapter." + c.id + ".title", c.title);
            c.subtitle = list("chapter." + c.id + ".chapter_subtitle", c.subtitle);
            for (int ii = 0; ii < c.images.size(); ii++) {
                ChapterImage img = c.images.get(ii);
                String own = img.raw().getString("title", "");
                String title = text("image." + img.id() + ".title", own);
                if (!title.isEmpty() && !title.equals(own)) {
                    img = new ChapterImage(img.id(), img.raw().with("title", title));
                    c.images.set(ii, img);
                }
                if (com.levviata.reflibquests.model.TextBox.is(img.raw())) {
                    DataNode.Compound box = img.raw().getCompound(com.levviata.reflibquests.model.TextBox.KEY);
                    String words = box.getString("text", "");
                    String shown = text("image." + img.id() + ".text", words);
                    if (!shown.isEmpty() && !shown.equals(words)) {
                        c.images.set(ii, new ChapterImage(img.id(),
                                img.raw().with(com.levviata.reflibquests.model.TextBox.KEY, box.with("text", shown))));
                    }
                }
            }
            for (Quest q : c.quests) {
                q.title = text("quest." + q.id + ".title", q.title);
                q.subtitle = text("quest." + q.id + ".quest_subtitle", q.subtitle);
                for (int ti = 0; ti < q.tasks.size(); ti++) {
                    Task old = q.tasks.get(ti);
                    String own = old.params().getString("title", "");
                    String title = text("task." + old.id() + ".title", own);
                    if (!title.isEmpty() && !title.equals(own)) {
                        q.tasks.set(ti, new Task(old.id(), old.type(), old.params().with("title", title)));
                    }
                }
                q.description = list("quest." + q.id + ".quest_desc", q.description);
            }
        }
        for (RewardTable t : book.tables().values()) {
            t.title = text("reward_table." + t.id + ".title", t.title);
        }
    }

    private String text(String key, String current) {
        if (edit.get(key) instanceof DataNode.Str s) {
            return s.value();
        }
        if (fallback != null && fallback.get(key) instanceof DataNode.Str s) {
            String shown = keepCurrent ? current : s.value();
            book.untranslated.put(key, shown);
            return shown;
        }
        return current;
    }

    private List<String> list(String key, List<String> current) {
        List<String> own = strings(edit.get(key));
        if (!own.isEmpty()) {
            return own;
        }
        List<String> other = fallback == null ? List.of() : strings(fallback.get(key));
        if (!other.isEmpty()) {
            List<String> shown = keepCurrent ? current : other;
            book.untranslated.put(key, LangKeys.join(shown));
            return shown;
        }
        return current;
    }

    private static List<String> strings(DataNode node) {
        List<String> out = new ArrayList<>();
        if (node instanceof DataNode.Lst l) {
            for (DataNode n : l.items()) {
                if (n instanceof DataNode.Str s) {
                    out.add(s.value());
                }
            }
        }
        return out;
    }
}
