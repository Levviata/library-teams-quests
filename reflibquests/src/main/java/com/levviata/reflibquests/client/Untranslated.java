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
 * The red background behind text the player's language has no translation for. Only editors see it: a flagged text is the fallback
 * language's text on screen, and it is not saved into the player's language until it is edited (see {@code LangApply}).
 * The keys are the lang file keys ({@code quest.<id>.title}, ...); the server sends them in the book data.
 */
@SideOnly(Side.CLIENT)
final class Untranslated {

    private Untranslated() {}

    static boolean flagged(String key) {
        QuestBook b = ClientQuests.book();
        return b != null && ClientPrefs.highlightMissing && !b.untranslated.isEmpty() && ClientQuests.canEdit() && b.untranslated.contains(key);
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

    /** The boxes washed since the tooltip was last asked for, each with its key: hovering one explains the red. */
    private static final java.util.List<Object[]> WASHED = new java.util.ArrayList<>();

    static void wash(Rect r, String key) {
        wash(r.x(), r.y(), r.width(), r.height(), key);
    }

    /** Like {@link #wash(int, int, int, int)} for a box in screen coordinates, which also explains itself when hovered. */
    static void wash(int x, int y, int w, int h, String key) {
        wash(x, y, w, h);
        if (WASHED.size() < 64) {
            WASHED.add(new Object[] {new int[] {x, y, w, h}, key});
        }
    }

    /**
     * The two gray lines FTB Quests shows over missing text: which text has no translation in the player's language, and
     * which language it falls back to. Empty when the mouse is over no washed box. Forgets the boxes, so ask once a frame.
     */
    static java.util.List<String> takeHover(int mouseX, int mouseY) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        QuestBook b = ClientQuests.book();
        for (Object[] w : WASHED) {
            int[] r = (int[]) w[0];
            if (b != null && mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
                lines.add("\u00a77\u00a7oNo translation for " + kind((String) w[1]) + " in current locale '" + TableEdits.language() + "'");
                lines.add(TableEdits.language().equals(b.fallbackLocale)
                        ? "\u00a77\u00a7oShowing the previous fallback language's text; it isn't saved until you edit it"
                        : "\u00a77\u00a7oFalling back to '" + b.fallbackLocale + "'");
                break;
            }
        }
        WASHED.clear();
        return lines;
    }

    private static String kind(String key) {
        if (key.endsWith(".chapter_subtitle")) {
            return "chapter subtitle";
        }
        if (key.endsWith(".quest_subtitle")) {
            return "quest subtitle";
        }
        if (key.endsWith(".quest_desc")) {
            return "quest description";
        }
        return "title";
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
