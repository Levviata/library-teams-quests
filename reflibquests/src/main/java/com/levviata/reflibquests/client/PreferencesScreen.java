/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.List;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.api.data.DataNode;

@SideOnly(Side.CLIENT)
final class PreferencesScreen extends SettingsScreen {

    private final DataNode.Compound before = ClientPrefs.snapshot();

    PreferencesScreen(GuiScreen parent) {
        super(parent, "Player Preferences");
        section("User Interface");
        bool("Backspace Goes Back", () -> ClientPrefs.backspaceHistory, v -> ClientPrefs.backspaceHistory = v)
                .tip("On: Backspace goes back to the previous quest.\nOff: Backspace closes the quest window, then the book.").defaults("true");
        bool("Keep Chapter Panel Open", () -> ClientPrefs.chapterPanelPinned, v -> ClientPrefs.chapterPanelPinned = v)
                .tip("Chapter panel stays open instead of hiding when the mouse leaves.").defaults("false");
        bool("Old Scroll Wheel", () -> ClientPrefs.oldScrollWheel, v -> ClientPrefs.oldScrollWheel = v)
                .tip("Off: wheel scrolls up and down, Shift pans, Ctrl zooms\nOn: wheel only zooms, like 1.19 and before").defaults("false");
        bool("Show Lock on Locked Quests", () -> ClientPrefs.showLockIcon, v -> ClientPrefs.showLockIcon = v)
                .tip("Little lock on quests whose dependencies aren't done.").defaults("true");
        section("Theme");
        List<Themes.Entry> themes = Themes.choices(false);
        List<String> labels = themes.stream().map(Themes.Entry::label).toList();
        choice("Theme", labels, () -> Themes.labelOf(ClientPrefs.themeName),
                v -> ClientPrefs.themeName = themes.stream().filter(t -> t.label().equals(v)).map(Themes.Entry::ref).findFirst().orElse(""))
                .tip("Your own pick wins over the quest book's theme, and that one over the resource pack's.\nNone: follow the quest book.").defaults("None");
        SettingsScreen.Entry manage = text("Edit Your Themes", () -> "Open", v -> { }).plainText()
                .tip("Create, import and edit themes. They are saved in config/reflibquests/themes.");
        manage.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(new ThemeManagerScreen(this, com.levviata.reflibquests.theme.ThemeFile.Scope.PLAYER));
        section("Notifications");
        choice("Completion Notification Style", List.of("Toast", "None"), () -> ClientPrefs.completionNotification, v -> ClientPrefs.completionNotification = v)
                .tip("How you hear about a finished quest or chapter.").defaults("Toast");
        bool("Play Completion Sounds", () -> ClientPrefs.completionSounds, v -> ClientPrefs.completionSounds = v).defaults("true");
        choice("Reward Notification Style", List.of("Toast", "None"), () -> ClientPrefs.rewardNotification, v -> ClientPrefs.rewardNotification = v)
                .tip("How you hear about a collected reward.").defaults("Toast");
        section("Pinned Quests");
        choice("Auto-pin Follows", List.of("Chapter", "Quest Book"), () -> ClientPrefs.autoPinFollows, v -> ClientPrefs.autoPinFollows = v)
                .tip("Chapter: only available quests in the last-viewed chapter are shown\nQuest Book: available quests from every chapter are shown").defaults("Chapter");
        bool("Exclude Flexible-Mode Quests", () -> ClientPrefs.excludeFlexible, v -> ClientPrefs.excludeFlexible = v)
                .tip("If true, quests which are only startable due to flexible mode (so not completable yet) are not shown in the tracker.\nIf false, all startable quests are shown").defaults("true");
        choice("Pinned Panel Position", List.of("Right", "Left"), () -> ClientPrefs.pinnedPosition, v -> ClientPrefs.pinnedPosition = v).defaults("Right");
        number("Pinned Panel Scale", false, () -> String.valueOf(ClientPrefs.pinnedScaling), v -> ClientPrefs.pinnedScaling = Math.max(0.25, Math.min(3.0, Double.parseDouble(v)))).defaults("0.75");
        number("Pinned Panel X Offset", true, () -> String.valueOf(ClientPrefs.pinnedXInset), v -> ClientPrefs.pinnedXInset = Integer.parseInt(v)).defaults("2");
        number("Pinned Panel Y Offset", true, () -> String.valueOf(ClientPrefs.pinnedYInset), v -> ClientPrefs.pinnedYInset = Integer.parseInt(v)).defaults("2");
        choice("Pinned Tracker Visibility", ClientPrefs.TRACKER_MODES, () -> ClientPrefs.trackerVisibility, v -> ClientPrefs.trackerVisibility = v).defaults("Quests and Tasks");
        section("Translations");
        text("Fallback Locale", () -> ClientPrefs.fallbackLocale, v -> ClientPrefs.fallbackLocale = v)
                .tip("The language used for text that has no translation in your language, like en_us\nIf empty, the quest book's fallback language is used").defaults("");
        bool("Highlight missing translations", () -> ClientPrefs.highlightMissing, v -> ClientPrefs.highlightMissing = v).tip("If true, text with no translation in your language is highlighted when you are in edit mode\nand your language isn't the fallback language").defaults("true");
        text("Locale Override", () -> ClientPrefs.localeOverride, v -> ClientPrefs.localeOverride = v)
                .tip("The language you read and edit quest text in, like en_us\nIf empty, your game language is used").defaults("");
        section("Change History Display");
        bool("Always Show Recent Changes", () -> ClientPrefs.alwaysShowHistory, v -> ClientPrefs.alwaysShowHistory = v).tip("Recent changes stay on the map and don't fade.").defaults("false");
        number("Recent Changes Show Time (seconds)", false, () -> String.valueOf(ClientPrefs.historySeconds), v -> ClientPrefs.historySeconds = Double.parseDouble(v)).defaults("5.00");
        number("Changelog Font Scale", false, () -> String.valueOf(ClientPrefs.changelogScale), v -> ClientPrefs.changelogScale = Double.parseDouble(v)).defaults("0.75");
        number("Max Line Count", true, () -> String.valueOf(ClientPrefs.maxLines), v -> ClientPrefs.maxLines = Integer.parseInt(v)).defaults("10");
    }

    @Override
    protected boolean showDefault() {
        return true;
    }

    @Override
    protected void accepted() {
        ClientPrefs.save();
    }

    @Override
    protected void cancelled() {
        ClientPrefs.restore(before);
    }
}
