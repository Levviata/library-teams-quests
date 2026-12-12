/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflibquests.text.RichText;

@SideOnly(Side.CLIENT)
final class InsertDialogs {

    private InsertDialogs() {}

    @SideOnly(Side.CLIENT)
    static final class ImageDialog extends SettingsScreen {
        private String texture = "";
        private String align = "Center";
        private boolean fit;
        private int w = 100;
        private int h = 100;
        private boolean wEdited;
        private boolean hEdited;
        private final Consumer<String> done;

        ImageDialog(GuiScreen parent, Consumer<String> done) {
            super(parent, "Add Image");
            this.done = done;
            section("Image");
            image("Image Location", () -> texture, v -> {
                texture = v;
                useOriginalSize();
            }).tip("A texture such as modid:textures/gui/picture.png").defaults("none");
            choice("Alignment", List.of("Left", "Center", "Right"), () -> align, v -> align = v).defaults("Center");
            bool("Stretch to Window Width?", () -> fit, v -> fit = v).tip("Resize the picture to fit the quest window width.").defaults("false");
            number("Image Height", true, () -> String.valueOf(h), v -> {
                h = Math.max(1, Math.min(4096, Integer.parseInt(v)));
                hEdited = true;
            }).tip("Starts at the picture's original height (one frame, for an animated texture).").defaults("original size");
            number("Image Width", true, () -> String.valueOf(w), v -> {
                w = Math.max(1, Math.min(4096, Integer.parseInt(v)));
                wEdited = true;
            }).tip("Starts at the picture's original width (one frame, for an animated texture).").defaults("original size");
        }

        /** Puts the size fields at the chosen picture's original size, except the ones that were set by hand. */
        private void useOriginalSize() {
            int[] size = DescriptionView.originalSize(texture.trim());
            if (size == null) {
                return;
            }
            if (!wEdited) {
                w = Math.max(1, Math.min(4096, size[0]));
            }
            if (!hEdited) {
                h = Math.max(1, Math.min(4096, size[1]));
            }
        }

        @Override
        protected void accepted() {
            if (!texture.isBlank()) {
                done.accept(RichText.imageTag(texture.trim(), w, h, RichText.Align.valueOf(align.toUpperCase(java.util.Locale.ROOT)), fit));
            }
        }

        @Override
        protected void cancelled() {

        }
    }

    @SideOnly(Side.CLIENT)
    static final class LinkDialog extends SettingsScreen {
        private String url = "";
        private String label = "";
        private final Consumer<String> done;

        LinkDialog(GuiScreen parent, Consumer<String> done) {
            super(parent, "Insert URL/Docs Link");
            this.done = done;
            section("Link");
            text("Web link or 'docs:' link", () -> url, v -> url = v).tip("https://... for a website. Players get asked before it opens.");
            text("Text shown", () -> label, v -> label = v).tip("Text players click on. Empty uses the address.");
        }

        @Override
        protected void accepted() {
            if (!url.isBlank()) {
                done.accept(RichText.linkJson(label.isBlank() ? url.trim() : label.trim(), "open_url", url.trim()));
            }
        }

        @Override
        protected void cancelled() {

        }
    }
}
