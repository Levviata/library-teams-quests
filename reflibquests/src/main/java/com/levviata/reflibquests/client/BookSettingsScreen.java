/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.text.RichText;

@SideOnly(Side.CLIENT)
final class BookSettingsScreen extends SettingsScreen {

    private static final List<String> SHAPE_LABELS = List.of("Circle", "Square", "Rounded Square", "Diamond", "Pentagon",
            "Hexagon", "Octagon", "Heart", "Gear", "None");
    private static final List<String> SHAPE_NAMES = List.of("circle", "square", "rsquare", "diamond", "pentagon",
            "hexagon", "octagon", "heart", "gear", "none");
    private static final List<String> AUTO_LABELS = List.of("Disabled", "Enabled", "Enabled, No Toast", "Enabled, Invisible");
    private static final List<String> AUTO_VALUES = List.of("disabled", "enabled", "no_toast", "invisible");
    private static final List<String> MODES = List.of("Linear", "Flexible");

    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, String> initial = new LinkedHashMap<>();

    BookSettingsScreen(GuiScreen parent, QuestBook book) {
        super(parent, "Edit File");
        DataNode.Compound s = book.settings;
        values.put("title", s.getString("title", "Quest Book"));
        values.put("icon", ChapterPropertiesScreen.ICON_KEEP);
        values.put("tags", tagsOf(s));
        values.put("disable_gui", String.valueOf(s.getBool("disable_gui", false)));
        values.put("drop_book_on_death", String.valueOf(s.getBool("drop_book_on_death", false)));
        values.put("emergency_items_cooldown", String.valueOf(s.getInt("emergency_items_cooldown", 300)));
        values.put("emergency_items", com.levviata.reflib.api.data.Snbt.printCompact(new DataNode.Lst(s.getList("emergency_items"))));
        values.put("drop_loot_crates", String.valueOf(s.getBool("drop_loot_crates", false)));
        values.put("fallback_locale", book.fallbackLocale);
        values.put("editing_locale", book.editingLocale());
        values.put("grid_scale", String.valueOf(s.getDouble("grid_scale", 0.5)));
        values.put("hide_excluded_quests", String.valueOf(s.getBool("hide_excluded_quests", false)));
        values.put("detection_delay", String.valueOf(s.getInt("detection_delay", 20)));
        values.put("lock_message", s.getString("lock_message", ""));
        values.put("progression_mode", MODES.get(book.progressionMode.name().equals("FLEXIBLE") ? 1 : 0));
        values.put("pause_game", String.valueOf(s.getBool("pause_game", false)));
        values.put("show_lock_icons", String.valueOf(s.getBool("show_lock_icons", ClientPrefs.showLockIcon)));
        values.put("suppress_all_autoclaiming", String.valueOf(s.getBool("suppress_all_autoclaiming", false)));
        values.put("disable_toast", String.valueOf(s.getBool("disable_toast", false)));
        values.put("verify_on_load", String.valueOf(s.getBool("verify_on_load", false)));
        values.put("default_quest_shape", SHAPE_LABELS.get(Math.max(0, SHAPE_NAMES.indexOf(s.getString("default_quest_shape", "circle")))));
        values.put("default_consume_items", String.valueOf(s.getBool("default_consume_items", false)));
        values.put("default_quest_disable_jei", String.valueOf(s.getBool("default_quest_disable_jei", false)));
        values.put("default_reward_team", String.valueOf(s.getBool("default_reward_team", false)));
        values.put("default_autoclaim_rewards", AUTO_LABELS.get(Math.max(0, AUTO_VALUES.indexOf(s.getString("default_autoclaim_rewards", "disabled")))));
        DataNode.Compound byType = s.getCompound("default_reward_team_by_type");
        for (String[] t : TEAM_TYPES) {
            String k = "ftbquests:" + t[0];
            values.put("reward_team_" + t[0], !byType.has(k) ? "default" : byType.getBool(k, false) ? "true" : "false");
        }
        DataNode.Compound loot = s.getCompound("loot_crate_no_drop");
        values.put("reflib_theme", Themes.labelOf(s.getString("reflib_theme", "")));
        values.put("loot_boss", String.valueOf(loot.getInt("boss", 0)));
        values.put("loot_monster", String.valueOf(loot.getInt("monster", 600)));
        values.put("loot_passive", String.valueOf(loot.getInt("passive", 4000)));
        initial.putAll(values);

        section("Quest Book");
        text("Title", () -> values.get("title"), v -> values.put("title", v)).tip("Custom title");
        IconPicker.decorate(choice("Icon", ChapterPropertiesScreen.ICON_CHOICES, () -> values.get("icon"), v -> values.put("icon", v))
                .tip("Custom icon").defaults("None"), book.settings.getCompound("icon"));
        text("Tags", () -> values.get("tags"), v -> values.put("tags", v));
        unusedBool("Disable GUI", "disable_gui", "Only players who can edit can open the book.");
        unusedBool("Drop Book on Death", "drop_book_on_death", "Off: the Quest Book stays with the player on death and comes back on respawn. On: it drops like any item.");
        number("Emergency Items Cooldown", true, () -> values.get("emergency_items_cooldown"),
                v -> values.put("emergency_items_cooldown", String.valueOf(Math.max(0L, Long.parseLong(v)))))
                .tip("Seconds before a claimed emergency item comes back, for each player.\n"
                        + "Every entry has its own timer and they run in parallel; this is the length of the ones\n"
                        + "that don't have a timer of their own. 0 means no cooldown.");
        SettingsScreen.Entry emergencyRow = text("Emergency Items", () -> values.get("emergency_items"), v -> values.put("emergency_items", v))
                .tip("What players can claim with the ender chest button of the quest book.\nClick to edit the list; each entry can have its own timer.")
                .defaults("[]");
        emergencyRow.plain = true;
        emergencyRow.formatted(ItemListScreen::summary);
        emergencyRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(
                new ItemListScreen(this, values.get("emergency_items"), done::accept, true, parseSeconds(values.get("emergency_items_cooldown"))));
        unusedBool("Mobs Drop Loot Crates", "drop_loot_crates", "Mobs killed by a player can drop loot crates, using the weights below and on each reward table.");
        text("Fallback Locale", () -> values.get("fallback_locale"), v -> values.put("fallback_locale", v))
                .tip("The language that has every text, like en_us\n"
                        + "A text counts as untranslated when this language has it and the Editing Language doesn't\nEmpty means 'en_us'");
        text("Editing Language", () -> values.get("editing_locale"), v -> values.put("editing_locale", v))
                .tip("The language the quest text is shown, edited and saved in, for everybody\n"
                        + "Changing it saves the current text first, then loads the new language\n"
                        + "Text it has no translation for keeps its current words and isn't saved until you edit it");
        number("Grid Scale", false, () -> values.get("grid_scale"),
                v -> values.put("grid_scale", String.valueOf(Math.max(0.0625, Math.min(16.0, Double.parseDouble(v))))))
                .tip("Size of one grid cell, in quest units. Quests snap to it when moved or nudged, and the grid shown with the grid key is drawn at this size.");
        unusedBool("Hide Excluded Quests", "hide_excluded_quests",
                "Off: excluded quests stay visible but grayed out\nOn: they are hidden. A quest is excluded once the dependency it needs has no completions left (Max Completable Dependents).");
        number("Item Check Delay", true, () -> values.get("detection_delay"),
                v -> values.put("detection_delay", String.valueOf(Math.max(1, Long.parseLong(v)))))
                .tip("Minimum ticks between inventory checks after it changes\n"
                        + "Higher is easier on server TPS if inventories change a lot,\n"
                        + "but quests will complete a bit later.");
        text("Lock Message", () -> values.get("lock_message"), v -> values.put("lock_message", v))
                .tip("Shown instead of the book when a team is locked. Empty shows \"Quests locked!\".");
        choice("Progression Mode", MODES, () -> values.get("progression_mode"), v -> values.put("progression_mode", v))
                .tip("Linear: finish a quest before the ones that need it can start\n"
                        + "Flexible: dependants can progress early,\n"
                        + "  but can't complete until their dependencies do");
        bool("Pause Singleplayer on Quest Screen", () -> Boolean.parseBoolean(values.get("pause_game")),
                v -> values.put("pause_game", String.valueOf(v))).tip("Multiplayer ignores this.");
        bool("Show Lock on Locked Quests", () -> Boolean.parseBoolean(values.get("show_lock_icons")),
                v -> values.put("show_lock_icons", String.valueOf(v)))
                .tip("Quests waiting on their dependencies get a little lock.");
        bool("Stop All Auto-Claiming", () -> Boolean.parseBoolean(values.get("suppress_all_autoclaiming")),
                v -> values.put("suppress_all_autoclaiming", String.valueOf(v)))
                .tip("Nothing gets claimed automatically, and \"Claim All\" on the reward screen is blocked too\n"
                        + "Handy while building a pack so testers actually read the quests");
        bool("Disable Completion Toast", () -> Boolean.parseBoolean(values.get("disable_toast")),
                v -> values.put("disable_toast", String.valueOf(v)));

        unusedBool("Check Dependencies on Load", "verify_on_load",
                "Looks for dependency loops and chains over 1000 quests long whenever the book is loaded.\n"
                        + "What it finds goes to the server log and /rquests problems. No quest is changed.");

        section("Quest Book \u2192 Theme");
        List<Themes.Entry> themes = Themes.choices(true);
        List<String> themeLabels = themes.stream().map(Themes.Entry::label).toList();
        choice("Theme", themeLabels, () -> values.get("reflib_theme"), v -> values.put("reflib_theme", v))
                .tip("The theme every player sees unless they pick their own.\nIt beats the resource pack's theme.").defaults("None");
        SettingsScreen.Entry manageThemes = text("Edit Quest Book Themes", () -> "Open", v -> { }).plainText()
                .tip("Create, import and edit themes saved with this book, in its themes folder.");
        manageThemes.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(new ThemeManagerScreen(this, com.levviata.reflibquests.theme.ThemeFile.Scope.QUEST_BOOK));
        SettingsScreen.Entry exportTheme = text("Export Theme in FTB Quests Format", () -> "Export", v -> { }).plainText()
                .tip("Writes the chosen quest book theme to the book's themes/export/ftb_quests_theme.txt\nwithout the keys only Reflib Quests knows.");
        exportTheme.pick = done -> exportChosenTheme(values.get("reflib_theme"), themes);

        section("Quest Book \u2192 Defaults");
        bool("Default: Disable JEI Recipe", () -> Boolean.parseBoolean(values.get("default_quest_disable_jei")),
                v -> values.put("default_quest_disable_jei", String.valueOf(v)));
        choice("Quest Shape", SHAPE_LABELS, () -> values.get("default_quest_shape"), v -> values.put("default_quest_shape", v));
        choice("Reward 'Auto-claim'", AUTO_LABELS, () -> values.get("default_autoclaim_rewards"), v -> values.put("default_autoclaim_rewards", v));
        bool("Reward 'Team Reward'", () -> Boolean.parseBoolean(values.get("default_reward_team")),
                v -> values.put("default_reward_team", String.valueOf(v)));
        bool("Task 'Consume Items'", () -> Boolean.parseBoolean(values.get("default_consume_items")),
                v -> values.put("default_consume_items", String.valueOf(v)));

        section("Quest Book \u2192 Defaults \u2192 Per-Team Reward by Type");
        for (String[] t : TEAM_TYPES) {
            choice(t[1], TEAM_LABELS, () -> values.get("reward_team_" + t[0]), v -> values.put("reward_team_" + t[0], v))
                    .tip("One shared reward for the whole team, and only the player who claims it gets it. Default follows 'Reward Team Reward'.")
                    .defaults("default");
        }

        section("Quest Book \u2192 Entity Loot Crate Drop Empty Weight");
        number("Boss", true, () -> values.get("loot_boss"), v -> values.put("loot_boss", String.valueOf(Math.max(0L, Long.parseLong(v))))).tip("Weight of no crate dropping from boss mobs, compared with the crate weights of the tables.");
        number("Monster", true, () -> values.get("loot_monster"), v -> values.put("loot_monster", String.valueOf(Math.max(0L, Long.parseLong(v))))).tip("Weight of no crate dropping from monsters, compared with the crate weights of the tables.");
        number("Passive", true, () -> values.get("loot_passive"), v -> values.put("loot_passive", String.valueOf(Math.max(0L, Long.parseLong(v))))).tip("Weight of no crate dropping from passive mobs, compared with the crate weights of the tables.");
    }

    private static final String[][] TEAM_TYPES = {
        {"advancement", "Advancement"}, {"all_table", "All Table Reward"}, {"choice", "Choice Reward"}, {"command", "Command"},
        {"custom", "Custom"}, {"item", "Item"}, {"loot", "Loot Reward"}, {"random", "Random Reward"}, {"gamestage", "Stage"},
        {"toast", "Toast"}, {"xp", "XP"}, {"xp_levels", "XP Levels"}};
    private static final List<String> TEAM_LABELS = List.of("default", "false", "true");

    private static void exportChosenTheme(String label, List<Themes.Entry> themes) {
        String ref = themes.stream().filter(t -> t.label().equals(label)).map(Themes.Entry::ref).findFirst().orElse("");
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (!ref.startsWith("book:")) {
            if (mc.player != null) {
                mc.player.sendMessage(new net.minecraft.util.text.TextComponentString("[Quests] Pick one of the quest book's own themes first, then accept, then export."));
            }
            return;
        }
        TableEdits.send("export_theme", DataNode.Compound.empty().with("name", ref.substring(5)));
    }

    private static long parseSeconds(String text) {
        try {
            return Math.max(0L, Long.parseLong(text));
        } catch (NumberFormatException ex) {
            return 300L;
        }
    }

    private void unusedBool(String label, String key, String tip) {
        bool(label, () -> Boolean.parseBoolean(values.get(key)), v -> values.put(key, String.valueOf(v))).tip(tip).defaults("false");
    }

    private static String tagsOf(DataNode.Compound s) {
        StringBuilder sb = new StringBuilder();
        for (DataNode n : s.getList("tags")) {
            if (n instanceof DataNode.Str str) {
                sb.append(sb.length() > 0 ? ", " : "").append(str.value());
            }
        }
        return sb.toString();
    }

    @Override
    protected void accepted() {
        for (Map.Entry<String, String> e : values.entrySet()) {
            String key = e.getKey();
            String v = e.getValue();
            if (v.equals(initial.get(key))) {
                continue;
            }
            if (key.equals("icon")) {
                DataNode.Compound iconEdit = IconPicker.edit("book", "", v);
                if (iconEdit != null) {
                    TableEdits.send("set_icon", iconEdit);
                }
                continue;
            }
            if (key.equals("fallback_locale") || key.equals("editing_locale")) {
                // These save the book and read the language files again, so they go to the server at once and not with the queued edits.
                TableEdits.send("set_locale", DataNode.Compound.empty().with("key", key).with("value", v.strip()));
                continue;
            }
            switch (key) {
                case "default_quest_shape" -> v = SHAPE_NAMES.get(SHAPE_LABELS.indexOf(v));
                case "reward_team_item", "reward_team_choice", "reward_team_all_table", "reward_team_random", "reward_team_loot",
                        "reward_team_command", "reward_team_custom", "reward_team_xp", "reward_team_xp_levels",
                        "reward_team_advancement", "reward_team_toast", "reward_team_gamestage" -> v = v.toLowerCase(Locale.ROOT);
                case "default_autoclaim_rewards" -> v = AUTO_VALUES.get(AUTO_LABELS.indexOf(v));
                case "progression_mode" -> v = v.toUpperCase(Locale.ROOT);
                case "reflib_theme" -> {
                    String chosen = v;
                    v = Themes.choices(true).stream().filter(t -> t.label().equals(chosen)).map(Themes.Entry::ref).findFirst().orElse("");
                }
                case "title" -> v = RichText.stripCodes(v).isEmpty() ? initial.get("title") : v.strip();
                default -> { }
            }
            TableEdits.send("set_book_prop", DataNode.Compound.empty().with("key", key).with("value", v));
        }
    }

    @Override
    protected void cancelled() {

    }
}
