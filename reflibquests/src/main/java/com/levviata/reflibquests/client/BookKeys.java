/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;

/**
 * The quest book's own keys, listed in Minecraft's Controls screen so players can move them. The defaults are the
 * ones the book has always used. Keys that act on a typed character (the inline text editor, Escape, Enter, the
 * arrows) and the Alt shortcuts stay fixed.
 */
@SideOnly(Side.CLIENT)
final class BookKeys {

    private static final String CATEGORY = "Reflib Quests Book";

    static final KeyBinding SEARCH = key("Search", Keyboard.KEY_F, KeyModifier.CONTROL);
    static final KeyBinding PREFERENCES = key("Player Preferences", Keyboard.KEY_P, KeyModifier.CONTROL);
    static final KeyBinding RECENTER = key("Recenter Chapter", Keyboard.KEY_SPACE, KeyModifier.NONE);
    static final KeyBinding ZOOM_IN = key("Zoom In", Keyboard.KEY_EQUALS, KeyModifier.NONE);
    static final KeyBinding ZOOM_OUT = key("Zoom Out", Keyboard.KEY_MINUS, KeyModifier.NONE);
    static final KeyBinding ZOOM_RESET = key("Reset Zoom", Keyboard.KEY_0, KeyModifier.NONE);
    static final KeyBinding EXTENDED_INFO = key("Extended Info (hold)", Keyboard.KEY_F1, KeyModifier.NONE);
    static final KeyBinding NEXT_CHAPTER = key("Next Chapter", Keyboard.KEY_TAB, KeyModifier.NONE);
    static final KeyBinding PREVIOUS_CHAPTER = key("Previous Chapter", Keyboard.KEY_TAB, KeyModifier.SHIFT);
    static final KeyBinding SELECT_ALL = key("Select All", Keyboard.KEY_A, KeyModifier.CONTROL);
    static final KeyBinding SELECT_NONE = key("Select None", Keyboard.KEY_D, KeyModifier.CONTROL);
    static final KeyBinding COPY = key("Copy", Keyboard.KEY_C, KeyModifier.CONTROL);
    static final KeyBinding PASTE = key("Paste", Keyboard.KEY_V, KeyModifier.CONTROL);
    static final KeyBinding TOGGLE_CROSSHAIRS = key("Toggle Crosshairs", Keyboard.KEY_R, KeyModifier.CONTROL);
    static final KeyBinding DELETE = key("Delete Selected", Keyboard.KEY_DELETE, KeyModifier.NONE);

    private BookKeys() {}

    private static KeyBinding key(String name, int code, KeyModifier modifier) {
        return new KeyBinding(name, KeyConflictContext.GUI, modifier, code, CATEGORY);
    }

    static void register() {
        for (KeyBinding k : new KeyBinding[] {SEARCH, PREFERENCES, RECENTER, ZOOM_IN, ZOOM_OUT, ZOOM_RESET, EXTENDED_INFO,
                NEXT_CHAPTER, PREVIOUS_CHAPTER, SELECT_ALL, SELECT_NONE, COPY, PASTE, TOGGLE_CROSSHAIRS, DELETE}) {
            ClientRegistry.registerKeyBinding(k);
        }
    }

    /** Whether a key that is held down right now, such as the extended info key. */
    static boolean held(KeyBinding k) {
        int code = k.getKeyCode();
        return code > 0 && Keyboard.isKeyDown(code);
    }

    /**
     * Whether this typed key is the binding's key. A binding with no modifier still matches while Shift, Ctrl or Alt are
     * held, because the book reads those itself (Shift+Delete deletes without asking, Shift+Ctrl+V pastes without
     * dependencies). A binding that has a modifier needs it held.
     */
    static boolean pressed(KeyBinding b, int keyCode) {
        if (keyCode == Keyboard.KEY_NONE || keyCode != b.getKeyCode() || !b.getKeyConflictContext().isActive()) {
            return false;
        }
        KeyModifier m = b.getKeyModifier();
        return m == KeyModifier.NONE || m.isActive(b.getKeyConflictContext());
    }

    /** The binding as the key reference shows it, for example {@code CTRL + F}, {@code Tab} or {@code Unbound}. */
    static String label(KeyBinding b) {
        int code = b.getKeyCode();
        if (code == Keyboard.KEY_NONE) {
            return "Unbound";
        }
        String name = net.minecraft.client.settings.GameSettings.getKeyDisplayString(code);
        if (name.length() > 1 && !name.matches("F\\d+|NUMPAD\\d")) {
            name = name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1).toLowerCase(java.util.Locale.ROOT);
        }
        return switch (b.getKeyModifier()) {
            case CONTROL -> "CTRL + " + name;
            case SHIFT -> "SHIFT + " + name;
            case ALT -> "ALT + " + name;
            default -> name;
        };
    }

    static boolean zoomIn(int keyCode) {
        return pressed(ZOOM_IN, keyCode) || keyCode == Keyboard.KEY_ADD;
    }

    static boolean zoomOut(int keyCode) {
        return pressed(ZOOM_OUT, keyCode) || keyCode == Keyboard.KEY_SUBTRACT;
    }

    static boolean zoomReset(int keyCode) {
        return pressed(ZOOM_RESET, keyCode) || keyCode == Keyboard.KEY_NUMPAD0;
    }
}
