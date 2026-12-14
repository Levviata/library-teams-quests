/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.util.ArrayList;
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

    /** Puts the fallback language into the book. Text only another language has becomes the fallback text too. */
    public static void load(QuestBook book) {
        book.reindex();
        Map<String, Map<String, DataNode>> all = book.translations();
        apply(book, all.getOrDefault(book.fallbackLocale, Map.of()));
        for (Map<String, DataNode> table : all.values()) {
            for (Map.Entry<String, DataNode> e : table.entrySet()) {
                if ("".equals(LangKeys.current(book, e.getKey()))) {
                    LangKeys.set(book, e.getKey(), text(e.getValue()));
                }
            }
        }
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
        copy.untranslated.clear();
        if (locale.equals(copy.fallbackLocale)) {
            return;
        }
        copy.reindex();
        boolean own = !fallbackLocale.equals(copy.fallbackLocale);
        if (!locale.equals(fallbackLocale)) {
            for (String key : LangKeys.all(copy)) {
                boolean has = own && fallbackTable.containsKey(key)
                        ? !text(fallbackTable.get(key)).isEmpty() : !LangKeys.current(copy, key).isEmpty();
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
