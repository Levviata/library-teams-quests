/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import net.minecraft.client.gui.Gui;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.theme.Tok;

/**
 * The red background behind text the editing language has no translation for. Only editors see it: a flagged text is the previous
 * language's text on screen, and it is never saved into the editing language until it is edited (see {@code LangApply}).
 * The keys are the lang file keys ({@code quest.<id>.title}, ...); the server sends them in the book data.
 */
@SideOnly(Side.CLIENT)
final class Untranslated {

    private Untranslated() {}

    static boolean flagged(String key) {
        QuestBook b = ClientQuests.book();
        return b != null && !b.untranslated.isEmpty() && ClientQuests.canEdit() && b.untranslated.containsKey(key);
    }

    static boolean any(String... keys) {
        for (String key : keys) {
            if (flagged(key)) {
                return true;
            }
        }
        return false;
    }

    static String quest(String id, String field) {
        return "quest." + id + "." + field;
    }

    static String chapter(String id, String field) {
        return "chapter." + id + "." + field;
    }

    static String group(String id) {
        return "chapter_group." + id + ".title";
    }

    static String task(String id) {
        return "task." + id + ".title";
    }

    static String image(String id) {
        return "image." + id + ".title";
    }

    static String table(String id) {
        return "reward_table." + id + ".title";
    }

    /** Fills the box of a flagged text with the theme's color; call it before the text is drawn so the text stays on top. */
    static void wash(Rect r) {
        wash(r.x(), r.y(), r.width(), r.height());
    }

    static void wash(int x, int y, int w, int h) {
        Gui.drawRect(x, y, x + w, y + h, Theme.color(Tok.UNTRANSLATED_FILL));
    }

    static void washIf(String key, Rect r) {
        if (flagged(key)) {
            wash(r);
        }
    }

    static void washIf(String key, int x, int y, int w, int h) {
        if (flagged(key)) {
            wash(x, y, w, h);
        }
    }
}
