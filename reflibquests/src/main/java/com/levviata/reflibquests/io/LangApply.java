/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.LangKeys;
import com.levviata.reflibquests.model.QuestBook;

/**
 * The book itself always holds the text of the fallback language; the other languages stay in the tables of
 * {@link QuestBook#translations()}. {@link #view} puts one of them on a copy of the book for a player, and {@link Edit} does
 * the same around one edit, then files each text under the language it belongs to.
 */
public final class LangApply {

    private LangApply() {}

    /**
     * Puts the fallback language into the book. Text it has no entry for is shown from {@code en_us}, or else the first other
     * language that has it, and is flagged as carried over, so it is not saved as the fallback language's own.
     */
    public static void load(QuestBook book) {
        book.reindex();
        Map<String, Map<String, DataNode>> all = book.translations();
        Map<String, DataNode> own = all.getOrDefault(book.fallbackLocale, Map.of());
        apply(book, own);
        List<String> others = new ArrayList<>(all.keySet());
        others.remove(book.fallbackLocale);
        Collections.sort(others);
        if (others.remove("en_us")) {
            others.add(0, "en_us");
        }
        for (String key : LangKeys.all(book)) {
            DataNode mine = own.get(key);
            // A text box's words are also kept in the chapter file, so having some does not make them the fallback's.
            if (mine != null && !text(mine).isEmpty() || !key.endsWith(".text") && !"".equals(LangKeys.current(book, key))) {
                continue;
            }
            for (String locale : others) {
                DataNode node = all.get(locale).get(key);
                if (node != null && !text(node).isEmpty()) {
                    LangKeys.set(book, key, text(node));
                    book.carried.putIfAbsent(key, new QuestBook.Carried(LangKeys.current(book, key), locale));
                    break;
                }
            }
        }
        syncCarried(book);
    }

    /** What every text of the book says right now; take it before the fallback language is changed, for {@link #carry}. */
    public static Map<String, String> snapshot(QuestBook book) {
        book.reindex();
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : LangKeys.all(book)) {
            out.put(key, LangKeys.current(book, key));
        }
        return out;
    }

    /**
     * Call it after the new fallback language was put into the book with {@link #load}. A text the new fallback language has
     * no entry for keeps what it said in {@code before}, the previous fallback language's words: it is flagged
     * ({@link QuestBook#untranslated}) so editors see it tinted, and it is not saved into the new fallback language until
     * somebody edits it. {@code previous} is the fallback language the book had before.
     */
    public static void carry(QuestBook book, Map<String, String> before, String previous) {
        Map<String, QuestBook.Carried> old = new LinkedHashMap<>(book.carried);
        book.carried.clear();
        book.reindex();
        Map<String, DataNode> own = book.translations().getOrDefault(book.fallbackLocale, Map.of());
        for (String key : LangKeys.all(book)) {
            DataNode mine = own.get(key);
            String was = before.get(key);
            if (mine != null && !text(mine).isEmpty()) {
                continue;
            }
            QuestBook.Carried earlier = old.get(key);
            if (was == null || was.isEmpty()) {
                if (earlier != null) {
                    book.carried.put(key, earlier);
                }
                continue;
            }
            LangKeys.set(book, key, was);
            // A text carried over before is not in the previous file: it stays with the language it first came from.
            DataNode saved = book.translations().getOrDefault(previous, Map.of()).get(key);
            String from = earlier == null || saved != null && text(saved).equals(was) ? previous : earlier.from();
            book.carried.put(key, new QuestBook.Carried(was, from));
        }
        syncCarried(book);
    }

    /**
     * Call it after {@link #load} with what was saved about carried texts ({@code saved}: lang key to the language the words
     * come from), so that each shows that language's words again instead of the one loading picked. A key the fallback
     * language has an entry for by now is left alone.
     */
    public static void restoreCarried(QuestBook book, Map<String, String> saved) {
        book.reindex();
        Map<String, DataNode> own = book.translations().getOrDefault(book.fallbackLocale, Map.of());
        saved.forEach((key, from) -> {
            DataNode node = book.translations().getOrDefault(from, Map.of()).get(key);
            if (!own.containsKey(key) && node != null && !text(node).isEmpty() && LangKeys.current(book, key) != null) {
                LangKeys.set(book, key, text(node));
                book.carried.put(key, new QuestBook.Carried(LangKeys.current(book, key), from));
            }
        });
        syncCarried(book);
    }

    /**
     * Call it after every change to the book. Drops the carried texts that were edited ({@code confirmed} lists the ones an
     * edit in the fallback language was about, even when the words stayed the same) or that no longer exist, and follows the
     * ones whose words were changed in the language they come from.
     */
    public static void settleCarried(QuestBook book, Iterable<String> confirmed) {
        book.reindex();
        for (String key : confirmed) {
            // A text box sends its words along when it is only restyled, so they count only when they change (as in Edit).
            if (!key.endsWith(".text")) {
                book.carried.remove(key);
            }
        }
        for (var it = book.carried.entrySet().iterator(); it.hasNext();) {
            var e = it.next();
            String key = e.getKey();
            QuestBook.Carried c = e.getValue();
            if (!c.words().equals(LangKeys.current(book, key))) {
                it.remove();
                continue;
            }
            DataNode node = book.translations().getOrDefault(c.from(), Map.of()).get(key);
            if (node == null || text(node).equals(c.words())) {
                continue;
            }
            LangKeys.set(book, key, text(node));
            if (text(node).isEmpty()) {
                it.remove();
            } else {
                e.setValue(new QuestBook.Carried(LangKeys.current(book, key), c.from()));
            }
        }
        syncCarried(book);
    }

    private static void syncCarried(QuestBook book) {
        book.untranslated.clear();
        book.untranslated.addAll(book.carried.keySet());
    }

    /**
     * Turns a copy of the book into what a player of this language sees, and lists in {@link QuestBook#untranslated} the
     * texts that language has no translation for.
     */
    public static void view(QuestBook copy, Map<String, DataNode> table, String locale) {
        view(copy, table, locale, Map.of(), copy.fallbackLocale);
    }

    /**
     * Like {@link #view(QuestBook, Map, String)} for a player who chose a fallback language of their own: text the player's
     * language lacks shows that language's words, or the book's when it has none either.
     */
    public static void view(QuestBook copy, Map<String, DataNode> table, String locale, Map<String, DataNode> fallbackTable, String fallbackLocale) {
        // What the copy was flagged with is the fallback language's own missing text: it has nothing to be missing from.
        java.util.Set<String> carried = new java.util.HashSet<>(copy.untranslated);
        copy.untranslated.clear();
        if (locale.equals(copy.fallbackLocale)) {
            return;
        }
        copy.reindex();
        boolean own = !fallbackLocale.equals(copy.fallbackLocale);
        if (!locale.equals(fallbackLocale)) {
            for (String key : LangKeys.all(copy)) {
                boolean has = own && fallbackTable.containsKey(key)
                        ? !text(fallbackTable.get(key)).isEmpty() : !carried.contains(key) && !LangKeys.current(copy, key).isEmpty();
                if (!table.containsKey(key) && has) {
                    copy.untranslated.add(key);
                }
            }
            if (own) {
                apply(copy, fallbackTable);
            }
        }
        apply(copy, table);
    }

    private static void apply(QuestBook book, Map<String, DataNode> table) {
        for (Map.Entry<String, DataNode> e : table.entrySet()) {
            LangKeys.set(book, e.getKey(), text(e.getValue()));
        }
    }

    private static String text(DataNode node) {
        if (node instanceof DataNode.Str s) {
            return s.value();
        }
        List<String> lines = new ArrayList<>();
        if (node instanceof DataNode.Lst l) {
            for (DataNode n : l.items()) {
                if (n instanceof DataNode.Str s) {
                    lines.add(s.value());
                }
            }
        }
        return LangKeys.join(lines);
    }

    /** One edit made by a player of one language: {@link #begin} before the edit, {@link #finish} after it. */
    public static final class Edit {

        private final QuestBook book;
        private final String locale;
        private final Map<String, String> fallback = new LinkedHashMap<>();
        private final Map<String, String> shown = new LinkedHashMap<>();

        private Edit(QuestBook book, String locale) {
            this.book = book;
            this.locale = locale;
        }

        /** Puts the player's language into the book, so the edit works on the text the player sees. */
        public static Edit begin(QuestBook book, String locale) {
            Edit edit = new Edit(book, locale);
            if (!locale.equals(book.fallbackLocale)) {
                book.reindex();
                for (String key : LangKeys.all(book)) {
                    edit.fallback.put(key, LangKeys.current(book, key));
                }
                apply(book, book.translations().getOrDefault(locale, Map.of()));
                for (String key : edit.fallback.keySet()) {
                    edit.shown.put(key, LangKeys.current(book, key));
                }
            }
            return edit;
        }

        /**
         * Saves every text that changed, and every {@code confirmed} one, into the player's language and puts the fallback
         * text back. Text the fallback language had nothing for stays in the book, so it becomes the fallback text too.
         *
         * @return what the player's language had before, for each key written (null where it had nothing), for undo
         */
        public Map<String, DataNode> finish(Iterable<String> confirmed) {
            Map<String, DataNode> before = new LinkedHashMap<>();
            if (locale.equals(book.fallbackLocale)) {
                return before;
            }
            book.reindex();
            Map<String, DataNode> table = book.translations().computeIfAbsent(locale, l -> new LinkedHashMap<>());
            List<String> write = new ArrayList<>();
            // A text box sends its words along when it is only moved or restyled, so they count only when they change.
            confirmed.forEach(key -> {
                if (!key.endsWith(".text")) {
                    write.add(key);
                }
            });
            for (String key : LangKeys.all(book)) {
                if (!LangKeys.current(book, key).equals(shown.getOrDefault(key, ""))) {
                    write.add(key);
                }
            }
            for (String key : write) {
                String now = LangKeys.current(book, key);
                if (now == null || before.containsKey(key) || now.isEmpty() && fallback.getOrDefault(key, "").isEmpty()) {
                    continue;
                }
                before.put(key, table.get(key));
                table.put(key, LangKeys.node(key, now));
            }
            for (Map.Entry<String, String> e : fallback.entrySet()) {
                if (!e.getValue().isEmpty() || !before.containsKey(e.getKey())) {
                    LangKeys.set(book, e.getKey(), e.getValue());
                }
            }
            return before;
        }
    }
}
