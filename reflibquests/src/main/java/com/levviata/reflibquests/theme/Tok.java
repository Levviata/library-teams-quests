/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.theme;

import java.util.ArrayList;
import java.util.List;

/**
 * Every value a theme can change. Keys that start with {@code reflib_} are ours and are left out when a theme is exported to
 * FTB Quests; the others are FTB's own keys, written under the same names so an exported file works there.
 */
public enum Tok {

    WINDOW_TEXTURE("reflib_window_texture", Kind.TEXTURE, "Panels", "Window texture", "minecraft:textures/gui/options_background.png"),
    WINDOW_TINT("reflib_window_tint", Kind.COLOR, "Panels", "Window texture tint", "#FF3C414D"),
    HEADER_TEXTURE("reflib_header_texture", Kind.TEXTURE, "Panels", "Title bar texture", "minecraft:textures/blocks/grass_top.png"),
    HEADER_TINT("reflib_header_tint", Kind.COLOR, "Panels", "Title bar texture tint", "#FF5A8A3C"),
    CONTENT_TEXTURE("reflib_content_texture", Kind.TEXTURE, "Panels", "Content area texture", "minecraft:textures/blocks/stone.png"),
    CONTENT_TINT("reflib_content_tint", Kind.COLOR, "Panels", "Content area texture tint", "#FF3E444E"),
    SIDEBAR_TEXTURE("reflib_sidebar_texture", Kind.TEXTURE, "Panels", "Chapter panel texture", "minecraft:textures/blocks/dirt.png"),
    SIDEBAR_TINT("reflib_sidebar_tint", Kind.COLOR, "Panels", "Chapter panel texture tint", "#FF7A7A7A"),
    MAP_TEXTURE("reflib_map_texture", Kind.TEXTURE, "Panels", "Map background texture", "minecraft:textures/blocks/stone.png"),
    MAP_TINT("reflib_map_tint", Kind.COLOR, "Panels", "Map background tint", "#FF57616E"),
    SEPARATOR_TEXTURE("reflib_separator_texture", Kind.TEXTURE, "Panels", "Category separator texture", "minecraft:textures/blocks/cobblestone.png"),
    SEPARATOR_TINT("reflib_separator_tint", Kind.COLOR, "Panels", "Category separator texture tint", "#FFA0A4AE"),
    ENTRY_LINE_TEXTURE("reflib_entry_line_texture", Kind.TEXTURE, "Panels", "Line between list entries texture (reward tables, item list)", "minecraft:textures/blocks/cobblestone.png"),
    BORDER_TEXTURE("reflib_border_texture", Kind.TEXTURE, "Panels", "Window border texture (nine-slice, 3 pixel edge)", "minecraft:textures/gui/widgets.png"),
    BORDER_TINT("reflib_border_tint", Kind.COLOR, "Panels", "Window border texture tint", "#8CFFFFFF"),
    SLOT_TEXTURE("reflib_slot_texture", Kind.TEXTURE, "Panels", "Item slot texture (the chest screen's slot by default; used without a texture: a flat slot)", "minecraft:textures/gui/container/generic_54.png"),
    MAP_FILL("reflib_map_fill", Kind.COLOR, "Panels", "Map background fill (used without a texture)", "#FF1F2228"),

    GLASS_0("reflib_glass_0", Kind.TEXTURE, "Glass panes", "Pane 0 texture (plain glass)", "minecraft:textures/blocks/glass.png"),
    GLASS_1("reflib_glass_1", Kind.TEXTURE, "Glass panes", "Pane 1 texture (orange stained glass)", "minecraft:textures/blocks/glass_orange.png"),
    GLASS_2("reflib_glass_2", Kind.TEXTURE, "Glass panes", "Pane 2 texture (magenta stained glass)", "minecraft:textures/blocks/glass_magenta.png"),
    GLASS_3("reflib_glass_3", Kind.TEXTURE, "Glass panes", "Pane 3 texture (light blue stained glass)", "minecraft:textures/blocks/glass_light_blue.png"),
    GLASS_4("reflib_glass_4", Kind.TEXTURE, "Glass panes", "Pane 4 texture (yellow stained glass)", "minecraft:textures/blocks/glass_yellow.png"),
    GLASS_5("reflib_glass_5", Kind.TEXTURE, "Glass panes", "Pane 5 texture (lime stained glass)", "minecraft:textures/blocks/glass_lime.png"),
    GLASS_6("reflib_glass_6", Kind.TEXTURE, "Glass panes", "Pane 6 texture (pink stained glass)", "minecraft:textures/blocks/glass_pink.png"),
    GLASS_7("reflib_glass_7", Kind.TEXTURE, "Glass panes", "Pane 7 texture (gray stained glass)", "minecraft:textures/blocks/glass_gray.png"),
    GLASS_8("reflib_glass_8", Kind.TEXTURE, "Glass panes", "Pane 8 texture (silver stained glass)", "minecraft:textures/blocks/glass_silver.png"),
    GLASS_9("reflib_glass_9", Kind.TEXTURE, "Glass panes", "Pane 9 texture (cyan stained glass)", "minecraft:textures/blocks/glass_cyan.png"),
    GLASS_10("reflib_glass_10", Kind.TEXTURE, "Glass panes", "Pane 10 texture (purple stained glass)", "minecraft:textures/blocks/glass_purple.png"),
    GLASS_11("reflib_glass_11", Kind.TEXTURE, "Glass panes", "Pane 11 texture (blue stained glass)", "minecraft:textures/blocks/glass_blue.png"),
    GLASS_12("reflib_glass_12", Kind.TEXTURE, "Glass panes", "Pane 12 texture (brown stained glass)", "minecraft:textures/blocks/glass_brown.png"),
    GLASS_13("reflib_glass_13", Kind.TEXTURE, "Glass panes", "Pane 13 texture (green stained glass)", "minecraft:textures/blocks/glass_green.png"),
    GLASS_14("reflib_glass_14", Kind.TEXTURE, "Glass panes", "Pane 14 texture (red stained glass)", "minecraft:textures/blocks/glass_red.png"),
    GLASS_15("reflib_glass_15", Kind.TEXTURE, "Glass panes", "Pane 15 texture (black stained glass)", "minecraft:textures/blocks/glass_black.png"),
    GLASS_SINGLE("reflib_glass_single", Kind.TEXTURE, "Glass panes", "One pane for every random pane (empty: a random pane from the range)", ""),
    GLASS_RANGE_MIN("reflib_glass_range_min", Kind.NUMBER, "Glass panes", "Random pane range: first pane (0 to 15)", "1"),
    GLASS_RANGE_MAX("reflib_glass_range_max", Kind.NUMBER, "Glass panes", "Random pane range: last pane (0 to 15)", "15"),

    WINDOW_FILL("reflib_window_fill", Kind.COLOR, "Flat panels", "Window fill (used without a texture)", "#F51F2228"),
    WINDOW_BORDER("reflib_window_border", Kind.COLOR, "Flat panels", "Window border", "#FF0E0F12"),
    HEADER_FILL("reflib_header_fill", Kind.COLOR, "Flat panels", "Title bar fill (used without a texture)", "#FF2B2F3A"),
    PANEL_FILL("reflib_panel_fill", Kind.COLOR, "Flat panels", "Content area fill (used without a texture)", "#FF22252C"),
    SEPARATOR_FILL("reflib_separator_fill", Kind.COLOR, "Flat panels", "Category separator fill (used without a texture)", "#FF3B4151"),
    SEPARATOR_BORDER("reflib_separator_border", Kind.COLOR, "Flat panels", "Category separator border (used without a texture)", "#FF576074"),
    SCREEN_DIM("reflib_screen_dim", Kind.COLOR, "Flat panels", "Dim behind the quest window", "#A0202426"),

    BOX_BORDER("reflib_box_border", Kind.COLOR, "Controls", "Box border", "#FF1B1D1E"),
    BORDER_THICKNESS("reflib_border_thickness", Kind.NUMBER, "Controls", "Box border thickness (pixels)", "1"),
    FIELD_FILL("reflib_field_fill", Kind.COLOR, "Controls", "Text field fill", "#FF181A20"),
    WEIGHT_FILL("reflib_weight_fill", Kind.COLOR, "Controls", "Reward table chance box fill", "#FF202020"),
    WEIGHT_RIM_LIGHT("reflib_weight_rim_light", Kind.COLOR, "Controls", "Reward table chance box rim, top and left", "#FFC3C3C3"),
    WEIGHT_RIM_DARK("reflib_weight_rim_dark", Kind.COLOR, "Controls", "Reward table chance box rim, bottom and right", "#FF5A5A5B"),
    INPUT_FILL("reflib_input_fill", Kind.COLOR, "Controls", "Search and name field fill", "#FF5E81AC"),
    BUTTON_FILL("reflib_button_fill", Kind.COLOR, "Controls", "Button fill", "#FF23262F"),
    BUTTON_HOVER("reflib_button_hover", Kind.COLOR, "Controls", "Button fill when hovered", "#FF3A4054"),
    SELECTION_RIM("reflib_selection_rim", Kind.COLOR, "Controls", "Rim of the keyboard-highlighted cell or row", "#FFB0B0FF"),
    BUTTON_STYLE("reflib_button_style", Kind.CHOICE, "Controls", "Button style", "vanilla"),
    POPUP_FILL("reflib_popup_fill", Kind.COLOR, "Controls", "Menu and popup fill", "#FF2F343B"),
    TEXT("reflib_text", Kind.COLOR, "Controls", "Text on flat panels", "#FFD8DEE9"),
    INFO_FILL("reflib_info_fill", Kind.COLOR, "Controls", "Info box fill", "#FF2A6FB5"),
    INFO_HOVER("reflib_info_hover", Kind.COLOR, "Controls", "Info box fill when hovered", "#FF3F8FD8"),
    INFO_RIM("reflib_info_rim", Kind.COLOR, "Controls", "Info box rim", "#FF123F6E"),

    VALUE_TRUE("reflib_value_true_color", Kind.COLOR, "Option values", "True", "#FF4EA84E"),
    VALUE_FALSE("reflib_value_false_color", Kind.COLOR, "Option values", "False", "#FFD03A3A"),
    VALUE_CHOICE("reflib_value_choice_color", Kind.COLOR, "Option values", "Choice (also default)", "#FF2F8BFF"),
    VALUE_NUMBER("reflib_value_number_color", Kind.COLOR, "Option values", "Number", "#FFFFD21F"),
    VALUE_TEXT("reflib_value_text_color", Kind.COLOR, "Option values", "Text", "#FFFFAA33"),
    VALUE_SELECTOR("reflib_value_selector_color", Kind.COLOR, "Option values", "Picked with a selector", "#FFB06BFF"),
    VALUE_COLOR("reflib_value_color_color", Kind.COLOR, "Option values", "Color code", "#FF26C6DA"),
    VALUE_INVALID("reflib_value_invalid_color", Kind.COLOR, "Option values", "Invalid", "#FFA50000"),

    UNTRANSLATED_FILL("reflib_untranslated_fill", Kind.COLOR, "Translation", "Text your language has no translation for (editors only, drawn behind the text; FTB Quests uses #28FF0000)", "#28FF0000"),

    BASE_COLOR("reflib_base_color", Kind.COLOR, "One color", "Base color (recolors every panel color not listed above)", ""),

    DEP_THICKNESS("dependency_line_thickness", Kind.NUMBER, "FTB: dependency lines", "Line thickness", "", true),
    DEP_REQUIRES_COLOR("dependency_line_requires_color", Kind.COLOR, "FTB: dependency lines", "Requires color", "", true),
    DEP_REQUIRED_FOR_COLOR("dependency_line_required_for_color", Kind.COLOR, "FTB: dependency lines", "Required for color", "", true),
    DEP_COMPLETED_COLOR("dependency_line_completed_color", Kind.COLOR, "FTB: dependency lines", "Completed color", "", true),
    DEP_UNCOMPLETED_COLOR("dependency_line_uncompleted_color", Kind.COLOR, "FTB: dependency lines", "Uncompleted color", "", true),
    DEP_UNAVAILABLE_COLOR("dependency_line_unavailable_color", Kind.COLOR, "FTB: dependency lines", "Unavailable color", "", true),
    DEP_REQUIRES_SPEED("dependency_line_requires_speed", Kind.NUMBER, "FTB: dependency lines", "Requires animation speed", "", true),
    DEP_REQUIRED_FOR_SPEED("dependency_line_required_for_speed", Kind.NUMBER, "FTB: dependency lines", "Required for animation speed", "", true),
    DEP_COMPLETED_SPEED("dependency_line_completed_speed", Kind.NUMBER, "FTB: dependency lines", "Completed animation speed", "", true),
    DEP_UNCOMPLETED_SPEED("dependency_line_uncompleted_speed", Kind.NUMBER, "FTB: dependency lines", "Uncompleted animation speed", "", true),
    DEP_UNAVAILABLE_SPEED("dependency_line_unavailable_speed", Kind.NUMBER, "FTB: dependency lines", "Unavailable animation speed", "", true),

    QUEST_NOT_STARTED("quest_not_started_color", Kind.COLOR, "FTB: quests", "Not started outline", "", true),
    QUEST_STARTED("quest_started_color", Kind.COLOR, "FTB: quests", "Started outline", "", true),
    QUEST_COMPLETED("quest_completed_color", Kind.COLOR, "FTB: quests", "Completed outline", "", true),
    QUEST_LOCKED("quest_locked_color", Kind.COLOR, "FTB: quests", "Locked outline", "", true),
    FULL_SCREEN_QUEST("full_screen_quest", Kind.NUMBER, "FTB: quests", "Quest windows fill the screen (0 or 1)", "", true);

    public enum Kind { COLOR, TEXTURE, NUMBER, CHOICE }

    /** The prefix of keys that exist only here. */
    public static final String PREFIX = "reflib_";

    public final String key;
    public final Kind kind;
    public final String group;
    public final String label;
    /** The value the Minecraft theme gives it; empty means "not set", which is the case for FTB's keys and the base color. */
    public final String fallback;
    /** Whether FTB Quests knows this key. */
    public final boolean ftb;

    Tok(String key, Kind kind, String group, String label, String fallback) {
        this(key, kind, group, label, fallback, false);
    }

    Tok(String key, Kind kind, String group, String label, String fallback, boolean ftb) {
        this.key = key;
        this.kind = kind;
        this.group = group;
        this.label = label;
        this.fallback = fallback;
        this.ftb = ftb;
    }

    public static boolean isOurs(String key) {
        return key.startsWith(PREFIX);
    }

    public static Tok of(String key) {
        for (Tok t : values()) {
            if (t.key.equals(key)) {
                return t;
            }
        }
        return null;
    }

    public static List<Tok> inGroup(String group) {
        List<Tok> out = new ArrayList<>();
        for (Tok t : values()) {
            if (t.group.equals(group)) {
                out.add(t);
            }
        }
        return out;
    }

    public static List<String> groups() {
        List<String> out = new ArrayList<>();
        for (Tok t : values()) {
            if (!out.contains(t.group)) {
                out.add(t.group);
            }
        }
        return out;
    }
}
