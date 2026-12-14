/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.ChapterImage;

@SideOnly(Side.CLIENT)
final class ImagePropertiesScreen extends SettingsScreen {

    private final Entry titleRow;

    private static final List<String> ALIGN = List.of("Start", "Middle", "End");
    private static final List<String> ACTIONS = List.of("No Action", "Open a URI", "Go to Quest", "Run a Command",
            "Post Custom Event", "Show Item Recipes", "Open Docs Page");

    private static final List<String> ACTION_IDS = List.of("", "open_uri", "open_quest", "run_command", "custom_event", "show_recipe", "show_docs");
    private static final String CLICK_DATA_TIP = "▪ Open URI: a http://, https:// or file:/// URL\n"
            + "▪ Go to Quest: a quest ID, get it from 'Copy Quest ID' in the right-click menu\n"
            + "▪ Run a Command: a command the server runs\n"
            + "▪ Post Custom Event: ID argument (namespace:path) for CustomClickEvent listeners\n"
            + "▪ Show Item Recipes: item ID\n"
            + "▪ Open Docs Page: <mod>,<book-id>[,<page-id>[,<anchor>]]";

    private final ChapterImage image;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, String> initial = new LinkedHashMap<>();

    ImagePropertiesScreen(GuiScreen parent, ChapterImage img) {
        super(parent, titleOf(img));
        this.image = img;
        DataNode.Compound r = img.raw();
        values.put("title", r.getString("title", ""));
        StringBuilder tagText = new StringBuilder();
        for (DataNode t : r.getList("tags")) {
            tagText.append(tagText.length() > 0 ? ", " : "").append(t instanceof DataNode.Str ts ? ts.value() : "");
        }
        values.put("tags", tagText.toString());
        values.put("click_type", r.getCompound("click_action").getString("type", ""));
        values.put("click_data", r.getCompound("click_action").getString("data", ""));
        values.put("dependency", r.getString("dependency", ""));
        values.put("height", plain(r.getDouble("height", 1)));
        values.put("image", r.getString("image", ""));
        values.put("alpha", String.valueOf(r.getInt("alpha", 255)));
        values.put("z", plain(r.getDouble("z", 0)));
        values.put("color", String.format(java.util.Locale.ROOT, "#%06X", r.has("color") ? r.getInt("color", 0xFFFFFF) & 0xFFFFFF : 0xFFFFFF));
        values.put("position_locked", String.valueOf(r.getBool("position_locked", false)));
        values.put("dev", String.valueOf(r.getBool("dev", false)));
        values.put("corner", String.valueOf(r.getBool("corner", false)));
        values.put("rotation", plain(r.getDouble("rotation", 0)));
        values.put("width", plain(r.getDouble("width", 1)));
        values.put("x", plain(r.getDouble("x", 0)));
        values.put("y", plain(r.getDouble("y", 0)));
        values.put("text_on_image", String.valueOf(r.getBool("text_on_image", false)));
        values.put("text_h_align", r.getString("text_h_align", "middle"));
        values.put("text_inset", String.valueOf(r.getInt("text_inset", 0)));
        values.put("text_v_align", r.getString("text_v_align", "middle"));
        initial.putAll(values);

        section("Image");
        titleRow = text("Title", () -> values.get("title"), v -> values.put("title", v.strip())).tip("Custom title").showValue().defaults("")
                .untranslated(Untranslated.image(image.id()));
        text("Tags", () -> values.get("tags"), v -> values.put("tags", v))
                .formatted(v -> {
                    int n = v.isBlank() ? 0 : v.split(",").length;
                    return "[ " + n + " item" + (n == 1 ? "" : "s") + " ]";
                }).plainText().defaults("[ 0 items ]");
        List<String> actions = new java.util.ArrayList<>(ACTIONS);
        if (!ACTION_IDS.contains(values.get("click_type"))) {
            actions.add(values.get("click_type"));
        }
        choice("Click Action", actions,
                () -> ACTION_IDS.contains(values.get("click_type")) ? ACTIONS.get(ACTION_IDS.indexOf(values.get("click_type"))) : values.get("click_type"),
                v -> values.put("click_type", ACTIONS.contains(v) ? ACTION_IDS.get(ACTIONS.indexOf(v)) : v))
                .defaults("No Action").listing();
        text("Click Action Data", () -> values.get("click_data"), v -> values.put("click_data", v)).tip(CLICK_DATA_TIP).defaults("");
        Entry dependency = text("Dependency", () -> values.get("dependency"), v -> values.put("dependency", v.strip())).plainText()
                .tip("The quest this image waits for: it shows once that quest is completed. Pick none to always show it.")
                .info(() -> "ID: " + (values.get("dependency").isEmpty() ? "None" : values.get("dependency")))
                .formatted(v -> {
                    if (v.isEmpty()) {
                        return "None";
                    }
                    com.levviata.reflibquests.model.QuestBook book = ClientQuests.book();
                    com.levviata.reflibquests.model.Definitions.Quest dep = book == null ? null : book.quest(v);
                    return dep == null ? v : com.levviata.reflibquests.text.RichText.stripCodes(QuestText.rawTitle(dep));
                }).defaults("");
        dependency.pick = done -> net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(new QuestPickerScreen(this, id -> null, done));
        number("Height", false, () -> values.get("height"), v -> values.put("height", plain(Math.max(0.0625, Math.min(200, Double.parseDouble(v)))))).defaults("1");
        // A text object has no picture of its own; its colours are chosen while writing it.
        boolean words = com.levviata.reflibquests.model.TextBox.is(r);
        if (!words) {
            image("Image", () -> values.get("image"), v -> values.put("image", v)).defaults("");
            number("Image Alpha", true, () -> values.get("alpha"), v -> values.put("alpha", String.valueOf(Math.max(0, Math.min(255, Integer.parseInt(v)))))).defaults("255");
            text("Image Tint", () -> values.get("color"), v -> values.put("color", v.strip())).plainText().withSwatch().defaults("#FFFFFF");
        }
        bool("Lock Position", () -> Boolean.parseBoolean(values.get("position_locked")), v -> values.put("position_locked", String.valueOf(v)))
                .tip("Can't drag the image\nSaves you from moving it by accident when stuff overlaps").defaults("false");
        bool("Only Show in Editing Mode", () -> Boolean.parseBoolean(values.get("dev")), v -> values.put("dev", String.valueOf(v))).defaults("false");
        bool("Rotate From Corner", () -> Boolean.parseBoolean(values.get("corner")), v -> values.put("corner", String.valueOf(v))).defaults("false");
        number("Rotation", false, () -> values.get("rotation"), v -> values.put("rotation", plain(Double.parseDouble(v)))).defaults("0");
        number("Width", false, () -> values.get("width"), v -> values.put("width", plain(Math.max(0.0625, Math.min(200, Double.parseDouble(v)))))).defaults("1");
        number("X", false, () -> values.get("x"), v -> values.put("x", plain(Double.parseDouble(v)))).defaults("0");
        number("Y", false, () -> values.get("y"), v -> values.put("y", plain(Double.parseDouble(v)))).defaults("0");
        number("Z Position", false, () -> values.get("z"), v -> values.put("z", plain(Math.max(-1000.0, Math.min(1000.0, Double.parseDouble(v))))))
                .tip("Shared with quests. Higher values draw on top; quests win ties.").defaults("0");

        if (!words) {
            section("Image → Image Text Properties");
            bool("Put Title on Image", () -> Boolean.parseBoolean(values.get("text_on_image")), v -> values.put("text_on_image", String.valueOf(v)))
                    .tip("On: title goes over the image\nOff: title is only a tooltip").defaults("false");
            choice("Text Horizontal Alignment", ALIGN, () -> cap(values.get("text_h_align")), v -> values.put("text_h_align", v.toLowerCase(java.util.Locale.ROOT)))
                    .defaults("Middle").listing().enabledIf(() -> Boolean.parseBoolean(values.get("text_on_image")));
            number("Text Inset", true, () -> values.get("text_inset"), v -> values.put("text_inset", String.valueOf(Math.max(0, Math.min(50, Integer.parseInt(v))))))
                    .tip("Side margins as % of width, top and bottom as % of height").defaults("0").range("0", "50")
                    .enabledIf(() -> Boolean.parseBoolean(values.get("text_on_image")));
            choice("Text Vertical Alignment", ALIGN, () -> cap(values.get("text_v_align")), v -> values.put("text_v_align", v.toLowerCase(java.util.Locale.ROOT)))
                    .defaults("Middle").listing().enabledIf(() -> Boolean.parseBoolean(values.get("text_on_image")));
        }
    }

    private static String titleOf(ChapterImage img) {
        String t = img.raw().getString("title", "");
        return (t.isEmpty() ? "" : t + "§r ") + (com.levviata.reflibquests.model.TextBox.is(img.raw()) ? "§b[Text]" : "§b[Image]");
    }

    private static String cap(String v) {
        return v.isEmpty() ? "Middle" : Character.toUpperCase(v.charAt(0)) + v.substring(1);
    }

    private static String plain(double v) {
        return new java.math.BigDecimal(v).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    @Override
    protected void accepted() {
        DataNode.Compound props = DataNode.Compound.empty();
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (!e.getValue().equals(initial.get(e.getKey())) || e.getKey().equals("title") && titleRow.confirmedUntranslated()) {
                props = props.with(e.getKey(), e.getValue());
            }
        }
        if (!props.entries().isEmpty()) {
            TableEdits.send("set_image_props", DataNode.Compound.empty().with("id", image.id()).with("props", props));
        }
    }

    @Override
    protected void cancelled() {

    }
}
