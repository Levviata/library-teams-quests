/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.DependencyMode;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Tristate;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.net.QuestNet;
import com.levviata.reflibquests.text.RichText;

@SideOnly(Side.CLIENT)
final class QuestPropertiesScreen extends SettingsScreen {

    private final Entry titleRow;
    private final Entry subtitleRow;

    private static final List<String> SHAPE_LABELS = List.of("Default", "Circle", "Square", "Rounded Square", "Diamond", "Pentagon",
            "Hexagon", "Octagon", "Heart", "Gear", "None");
    private static final List<String> SHAPE_NAMES = List.of("", "circle", "square", "rsquare", "diamond", "pentagon",
            "hexagon", "octagon", "heart", "gear", "none");
    private static final List<String> MODES = List.of("Default", "Linear", "Flexible");
    private static final List<String> TRI = List.of("default", "true", "false");
    private static final List<String> REQUIREMENTS = List.of("All Completed", "One Completed", "All Started", "One Started");

    private final Quest quest;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, String> initial = new LinkedHashMap<>();

    QuestPropertiesScreen(GuiScreen parent, Quest q) {
        super(parent, "Quest Properties: " + RichText.stripCodes(QuestText.rawTitle(q)));
        this.quest = q;
        values.put("title", q.title);
        values.put("subtitle", q.subtitle);
        values.put("icon", ChapterPropertiesScreen.ICON_KEEP);
        values.put("shape", SHAPE_LABELS.get(Math.max(0, SHAPE_NAMES.indexOf(q.shape.equals("default") ? "" : q.shape))));
        values.put("size", String.valueOf(q.size));
        values.put("z", String.valueOf(q.z));
        values.put("disable_toast", String.valueOf(q.disableToast));
        values.put("hide_details", tri(q.hideDetailsUntilStartable));
        values.put("hide_deps_complete", tri(q.hideUntilDepsComplete));
        values.put("hide_deps_visible", tri(q.hideUntilDepsVisible));
        values.put("invisible", String.valueOf(q.invisible));
        values.put("invisible_until_tasks", String.valueOf(q.invisibleUntilTasks));
        values.put("dependencies", String.join(",", q.dependencies));
        values.put("dependency_requirement", REQUIREMENTS.get(q.dependencyMode.ordinal()));
        values.put("hide_dep_lines", tri(q.hideDependencyLines));
        values.put("hide_dependent_lines", tri(q.hideDependentLines));
        values.put("min_required_dependencies", String.valueOf(q.minRequiredDependencies));
        values.put("tags", String.join(", ", q.tags));
        values.put("max_completable_dependents", String.valueOf(q.maxCompletableDependents));
        values.put("icon_scale", String.valueOf(q.iconScale));
        values.put("guide_page", q.guidePage);
        values.put("preset", q.preset.isEmpty() ? "None" : q.preset);
        values.put("optional", String.valueOf(q.optional));
        values.put("repeatable", tri(q.canRepeat));
        values.put("sequential", tri(q.requireSequentialTasks));
        values.put("hide_text_until_complete", tri(q.hideTextUntilComplete));
        values.put("hide_lock_icon", String.valueOf(q.hideLockIcon));
        values.put("repeat_cooldown", String.valueOf(q.repeatCooldown));
        values.put("disable_jei", tri(q.disableJei));
        values.put("ignore_reward_blocking", String.valueOf(q.ignoreRewardBlocking));
        values.put("progression_mode", MODES.get(q.progressionMode.ordinal()));
        initial.putAll(values);

        section("Quest");
        titleRow = text("Title", () -> values.get("title"), v -> values.put("title", v)).tip("Custom title")
                .untranslated(Untranslated.quest(quest.id, "title"));
        subtitleRow = text("Subtitle", () -> values.get("subtitle"), v -> values.put("subtitle", v)).tip("A short line shown under the sections of the quest window.")
                .untranslated(Untranslated.quest(quest.id, "quest_subtitle"));
        IconPicker.decorate(choice("Icon", ChapterPropertiesScreen.ICON_CHOICES, () -> values.get("icon"), v -> values.put("icon", v))
                .tip("Custom icon")
                .defaults("None"), quest.icon);
        text("Tags", () -> values.get("tags"), v -> values.put("tags", v)).defaults("");
        bool("Disable Completion Toast", () -> Boolean.parseBoolean(values.get("disable_toast")), v -> values.put("disable_toast", String.valueOf(v)))
                .defaults("false");
        section("Quest → Appearance");
        number("Icon Scaling", false, () -> values.get("icon_scale"), v -> values.put("icon_scale", String.valueOf(Math.max(0.0625, Math.min(16.0, Double.parseDouble(v))))))
                .tip("Separate from the quest's own size").defaults("1.00");
        choice("Shape", SHAPE_LABELS, () -> values.get("shape"), v -> values.put("shape", v))
                .tip("How the quest is drawn on the map.").defaults("Default");
        number("Size", false, () -> values.get("size"), v -> values.put("size", String.valueOf(Math.max(0.0625, Math.min(64.0, Double.parseDouble(v))))))
                .tip("Size of the quest on the map.").defaults("1.00");
        List<String> presetNames = new ArrayList<>();
        presetNames.add("None");
        com.levviata.reflibquests.model.QuestBook presetBook = com.levviata.reflibquests.client.ClientQuests.book();
        if (presetBook != null) {
            presetNames.addAll(presetBook.settings.getCompound("presets").entries().keySet());
        }
        if (!presetNames.contains(values.get("preset"))) {
            presetNames.add(values.get("preset"));
        }
        choice("Visual Preset", presetNames, () -> values.get("preset"), v -> values.put("preset", v))
                .tip("Preset this quest uses").defaults("None");
        number("Z Position", false, () -> values.get("z"), v -> values.put("z", String.valueOf(Math.max(-1000.0, Math.min(1000.0, Double.parseDouble(v))))))
                .tip("Higher Z draws on top of lower Z. Same Z: the bigger quest goes on top.").defaults("0");
        section("Quest → Visibility");
        triState("Hide Details Until You Can Start", "hide_details", "Text and tasks stay out of sight until the quest can be started.");
        triState("Hide Until Dependencies Are Done", "hide_deps_complete", "Quest stays hidden until every quest it needs is completed.");
        triState("Hide Until Dependencies Show Up", "hide_deps_visible", "Quest stays hidden until the quests it needs are visible.");
        triState("Hide Text Until Done", "hide_text_until_complete",
                "You can open the quest, but the description stays blank until it's completed");
        bool("Hide Lock Icon", () -> Boolean.parseBoolean(values.get("hide_lock_icon")), v -> values.put("hide_lock_icon", String.valueOf(v)))
                .tip("Takes off the padlock shown on quests locked by a dependency").defaults("false");
        bool("Invisible Until Completed", () -> Boolean.parseBoolean(values.get("invisible")), v -> values.put("invisible", String.valueOf(v)))
                .tip("Quest doesn't show until it's completed.").defaults("false");
        number("Invisible Until X Tasks Done", true, () -> values.get("invisible_until_tasks"), v -> values.put("invisible_until_tasks", String.valueOf(Math.max(0, Math.min(20, Integer.parseInt(v))))))
                .tip("Quest doesn't show until this many of its tasks are done. 0 turns it off.").defaults("0");
        section("Quest → Dependencies");
        Entry dependencyRow = text("Dependency", () -> values.get("dependencies"), v -> values.put("dependencies", v))
                .plainText()
                .formatted(QuestPropertiesScreen::dependencyTitles)
                .tip("Quests that have to be finished before this one. Click to edit the list.")
                .defaults("[]");
        dependencyRow.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(new ListEditScreen(this, "Dependencies",
                idsOf(values.get("dependencies")), QuestPropertiesScreen::dependencyListRow, this::pickDependency,
                "No dependencies yet. Press + to add.", list -> done.accept(String.join(",", list))));
        choice("Dependency Requirement", REQUIREMENTS, () -> values.get("dependency_requirement"), v -> values.put("dependency_requirement", v))
                .tip("Condition the needed quests have to meet.").defaults("All Completed");
        triState("Hide Dependency Lines", "hide_dep_lines", "Hides the lines to the quests this one needs (still shown on hover).");
        triState("Hide Dependent Lines", "hide_dependent_lines", "Hides the lines to the quests that need this one (still shown on hover).");
        number("Max Completable Dependents", true, () -> values.get("max_completable_dependents"), v -> values.put("max_completable_dependents", String.valueOf(Math.max(0, Math.min(50, Integer.parseInt(v))))))
                .tip("Zero means no limit. Above zero, only that many dependents can be finished and the rest lock. Good for branching, pick one path").defaults("0");
        number("Min Required Dependencies", true, () -> values.get("min_required_dependencies"), v -> values.put("min_required_dependencies", String.valueOf(Math.max(0, Math.min(50, Integer.parseInt(v))))))
                .tip("Above 0: this many dependencies are enough.").defaults("0");
        section("Quest → Misc");
        bool("Optional Quest", () -> Boolean.parseBoolean(values.get("optional")), v -> values.put("optional", String.valueOf(v)))
                .tip("Optional quests aren't needed to finish the chapter.").defaults("false");
        triState("Repeatable Quest", "repeatable", "Can be done again after its rewards are claimed.");
        triState("Sequential Task Completion", "sequential", "Tasks must be done in order.");
        number("Quest Repeat Cooldown", true, () -> values.get("repeat_cooldown"),
                v -> values.put("repeat_cooldown", String.valueOf(Math.max(0L, Math.min(31_536_000L, Long.parseLong(v))))))
                .tip("Only used when 'Repeatable Quest' is on.\nSeconds to wait after claiming everything before doing the tasks again.").defaults("0");
        text("Guide Page", () -> values.get("guide_page"), v -> values.put("guide_page", v)).tip("Guide page opened by the 'Read more here...' link in the quest window").defaults("");
        triState("Disable JEI Recipe", "disable_jei", "Clicking an item here won't show its recipes.");
        bool("Ignore reward blocking", () -> Boolean.parseBoolean(values.get("ignore_reward_blocking")),
                v -> values.put("ignore_reward_blocking", String.valueOf(v)))
                .tip("Give the reward(s) even when '/rquests blockrewards' blocks them for the team").defaults("false");
        choice("Progression Mode", MODES, () -> values.get("progression_mode"), v -> values.put("progression_mode", v))
                .tip("Default uses the chapter's setting").defaults("Default");
    }

    private static List<String> idsOf(String joined) {
        List<String> out = new ArrayList<>();
        for (String id : joined.split(",")) {
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }

    /** The value of the Dependency row: the titles of the quests it needs, like {@code [A, B]}. */
    private static String dependencyTitles(String joined) {
        QuestBook book = ClientQuests.book();
        List<String> titles = new ArrayList<>();
        for (String id : idsOf(joined)) {
            Quest dep = book == null ? null : book.quest(id);
            titles.add(dep == null ? id : RichText.stripCodes(QuestText.rawTitle(dep)));
        }
        return "[" + String.join(", ", titles) + "]";
    }

    private static ListEditScreen.Row dependencyListRow(String id) {
        QuestBook book = ClientQuests.book();
        Quest dep = book == null ? null : book.quest(id);
        if (dep == null) {
            return new ListEditScreen.Row(id, id, "", null);
        }
        Chapter chapter = book.chapterOf(id);
        String chapterName = chapter == null ? "" : RichText.stripCodes(chapter.title.isEmpty() ? chapter.id : chapter.title);
        return new ListEditScreen.Row(id, QuestText.title(dep), chapterName, (x, y) -> QuestIcons.draw(dep, x, y, 1.25f));
    }

    private void pickDependency(ListEditScreen from, List<String> current, java.util.function.Consumer<String> add) {
        net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(new QuestPickerScreen(from, id -> dependencyRefusal(id, current), add));
    }

    /** Why a quest can't become a dependency of this one, or null when it can. */
    private String dependencyRefusal(String id, List<String> current) {
        if (id.equals(quest.id)) {
            return "A quest can't need itself.";
        }
        if (current.contains(id)) {
            return "That quest is already a dependency.";
        }
        QuestBook book = ClientQuests.book();
        if (book != null && QuestRules.dependencyLoops(book, quest.id, id)) {
            return "That would make the quests need each other in a loop.";
        }
        return null;
    }

    /** Sends only what differs from what the quest has now, so a change made elsewhere meanwhile is not flipped back. */
    private void syncDependencies(String wanted) {
        QuestBook book = ClientQuests.book();
        Quest live = book == null ? null : book.quest(quest.id);
        List<String> now = live == null ? quest.dependencies : live.dependencies;
        Set<String> after = new LinkedHashSet<>(idsOf(wanted));
        for (String id : new ArrayList<>(now)) {
            if (!after.contains(id)) {
                toggleDependency(id);
            }
        }
        for (String id : after) {
            if (!now.contains(id)) {
                toggleDependency(id);
            }
        }
    }

    private void toggleDependency(String depId) {
        TableEdits.send("toggle_dep", DataNode.Compound.empty().with("id", quest.id).with("dep", depId));
    }

    private void triState(String label, String key, String tip) {
        choice(label, TRI, () -> values.get(key), v -> values.put(key, v)).tip(tip).defaults("default");
    }

    private static String tri(Tristate t) {
        return t == Tristate.TRUE ? "true" : t == Tristate.FALSE ? "false" : "default";
    }

    private void prop(String key, String value) {
        TableEdits.send("set_prop", DataNode.Compound.empty().with("id", quest.id).with("key", key).with("value", value));
    }

    @Override
    protected void accepted() {
        boolean textChanged = !values.get("title").equals(initial.get("title")) || !values.get("subtitle").equals(initial.get("subtitle"));
        List<DataNode> confirmed = new ArrayList<>();
        if (titleRow.confirmedUntranslated()) {
            confirmed.add(new DataNode.Str("title"));
        }
        if (subtitleRow.confirmedUntranslated()) {
            confirmed.add(new DataNode.Str("quest_subtitle"));
        }
        if (textChanged || !confirmed.isEmpty()) {
            List<DataNode> lines = new ArrayList<>();
            for (String line : quest.description) {
                lines.add(new DataNode.Str(line));
            }
            TableEdits.send("set_text", DataNode.Compound.empty().with("id", quest.id).with("title", values.get("title"))
                    .with("subtitle", values.get("subtitle")).with("desc", new DataNode.Lst(lines)).with("confirmed", new DataNode.Lst(confirmed)));
        }
        for (Map.Entry<String, String> e : values.entrySet()) {
            String key = e.getKey();
            if (key.equals("title") || key.equals("subtitle") || e.getValue().equals(initial.get(key))) {
                continue;
            }
            if (key.equals("icon")) {
                DataNode.Compound iconEdit = IconPicker.edit("quest", quest.id, e.getValue());
                if (iconEdit != null) {
                    TableEdits.send("set_icon", iconEdit);
                }
                continue;
            }
            String v = e.getValue();
            switch (key) {
                case "shape":
                    prop(key, SHAPE_NAMES.get(SHAPE_LABELS.indexOf(v)));
                    break;
                case "dependencies":
                    syncDependencies(v);
                    break;
                case "dependency_requirement":
                    prop(key, DependencyMode.values()[REQUIREMENTS.indexOf(v)].name());
                    break;
                case "hide_details":
                case "hide_deps_complete":
                case "hide_deps_visible":
                case "hide_dep_lines":
                case "hide_dependent_lines":
                case "repeatable":
                case "sequential":
                case "hide_text_until_complete":
                case "disable_jei":
                    prop(key, v.toLowerCase(java.util.Locale.ROOT));
                    break;
                case "progression_mode":
                    prop(key, v.toUpperCase(java.util.Locale.ROOT));
                    break;
                default:
                    prop(key, v);
                    break;
            }
        }
    }

    @Override
    protected void cancelled() {

    }
}
