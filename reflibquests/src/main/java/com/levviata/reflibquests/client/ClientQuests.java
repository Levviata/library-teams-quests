/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.event.ClickEvent;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.ReflibQuestsMod;
import com.levviata.reflibquests.io.BookCodec;
import com.levviata.reflibquests.io.Gz;
import com.levviata.reflibquests.io.IdMap;
import com.levviata.reflibquests.model.ProgressCodec;
import com.levviata.reflibquests.model.ProgressEngine;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.model.TeamProgress;

public final class ClientQuests {

    private static QuestBook book;
    private static IdMap idMap = IdMap.withBuiltin(DataNode.Compound.empty());
    private static ProgressEngine engine;
    private static TeamProgress progress;
    private static int bookVersion;
    private static java.util.List<String> pins = java.util.List.of();
    private static boolean canEdit;
    private static boolean editing;

    private ClientQuests() {}

    public static void onBook(byte[] packed) {
        try {
            BookCodec.Decoded d = BookCodec.read(Gz.unpack(packed));
            book = d.book();
            idMap = IdMap.withBuiltin(d.idMap());
            engine = new ProgressEngine(book);
            bookVersion++;
            ReflibQuestsMod.LOGGER.info("Quest book synced: {} chapters, {} quests ({} bytes packed)",
                    book.chapters().size(), book.allQuests().size(), packed.length);
        } catch (IllegalArgumentException ex) {
            ReflibQuestsMod.LOGGER.error("Could not read the quest book from the server: {}", ex.getMessage());
        }
    }

    public static void onDelta(byte[] packed) {
        if (book == null) {
            return;
        }
        try {
            DataNode.Compound c = Gz.unpack(packed);
            for (DataNode n : c.getList("chapters")) {
                if (!(n instanceof DataNode.Compound e)) {
                    continue;
                }
                String id = e.getString("id", "");
                int at = -1;
                for (int i = 0; i < book.chapters().size(); i++) {
                    if (book.chapters().get(i).id.equals(id)) {
                        at = i;
                    }
                }
                if (at >= 0) {
                    book.chapters().remove(at);
                }
                if (e.getInt("index", -1) >= 0) {
                    book.chapters().add(Math.min(e.getInt("index", 0), book.chapters().size()), BookCodec.chapterFrom(e.getCompound("data")));
                }
            }
            for (DataNode n : c.getList("tables")) {
                if (!(n instanceof DataNode.Compound e)) {
                    continue;
                }
                String id = e.getString("id", "");
                if (e.getCompound("data").entries().isEmpty()) {
                    book.tables().remove(id);
                } else {
                    book.tables().put(id, BookCodec.tableFrom(e.getCompound("data")));
                }
            }
            book.reindex();
            bookVersion++;
        } catch (IllegalArgumentException ex) {
            ReflibQuestsMod.LOGGER.error("Could not read the changed parts from the server: {}", ex.getMessage());
        }
    }

    public static void onProgress(byte[] packed) {
        try {
            DataNode.Compound c = Gz.unpack(packed);
            progress = ProgressCodec.read(UUID.fromString(c.getString("team", "")), c);
        } catch (IllegalArgumentException ex) {
            ReflibQuestsMod.LOGGER.error("Could not read quest progress from the server: {}", ex.getMessage());
        }
    }

    public static void onPerms(boolean allowed, boolean inEditMode, boolean refused) {
        canEdit = allowed;
        editing = allowed && inEditMode;
        if (refused) {
            ChangeLog.add("Turn on edit mode to edit quests.", "", "");
        }
    }

    public static void onPerms(boolean allowed, boolean inEditMode) {
        onPerms(allowed, inEditMode, false);
    }

    /** Whether edit mode is on. The server keeps the real value and sends it with the permissions. */
    public static boolean editing() {
        return editing && canEdit;
    }

    private static int undoCount;
    private static int redoCount;
    private static String undoLabel = "";
    private static String redoLabel = "";

    public static void onHistory(int undo, int redo, String undoText, String redoText) {
        undoCount = undo;
        redoCount = redo;
        undoLabel = undoText;
        redoLabel = redoText;
        if (undo == 0 && redo == 0 && !TableEdits.hasPending()) {
            ChangeLog.clearHistoryNotes();
        }
    }

    public static int undoCount() {
        return undoCount;
    }

    public static int redoCount() {
        return redoCount;
    }

    public static String undoLabel() {
        return undoLabel;
    }

    public static String redoLabel() {
        return redoLabel;
    }

    public static boolean canEdit() {
        return canEdit;
    }

    public static void onPins(java.util.List<String> ids) {
        pins = java.util.List.copyOf(ids);
    }

    public static java.util.List<String> pins() {
        return pins;
    }

    private static long[] emergencyRemaining = new long[0];
    private static long emergencyAt;
    private static final long EMERGENCY_MESSAGE_MS = 4000;
    private static String emergencyMessage = "";
    private static long emergencyMessageUntil;

    /** What the server last said about a claim while it is still to be shown, else an empty text. */
    public static String emergencyMessage() {
        return System.currentTimeMillis() < emergencyMessageUntil ? emergencyMessage : "";
    }

    /** What the server says about the emergency entries; the countdown runs from the world time of this moment. */
    public static void onEmergency(long[] remaining, String message) {
        emergencyRemaining = remaining.clone();
        if (!message.isEmpty()) {
            emergencyMessage = message;
            emergencyMessageUntil = System.currentTimeMillis() + EMERGENCY_MESSAGE_MS;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        emergencyAt = mc.world == null ? 0 : mc.world.getTotalWorldTime();
    }

    /**
     * The chat line after a save. The click is added here because chat from a server cannot open files, and only the
     * host has the folder on this computer.
     */
    public static void onSaveResult(boolean ok, String detail) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc.player == null) {
            return;
        }
        TextComponentString head = new TextComponentString(ok ? "Success: " : "Failure: ");
        head.getStyle().setColor(ok ? TextFormatting.GREEN : TextFormatting.RED);
        TextComponentString body = new TextComponentString(detail);
        if (ok && mc.isIntegratedServerRunning()) {
            body.getStyle().setUnderlined(true).setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, detail));
        }
        mc.player.sendMessage(new TextComponentString("").appendSibling(head).appendSibling(body));
    }

    /** Ticks until the entry can be claimed again, 0 when it is ready (or the server has not said anything yet). */
    public static long emergencyRemaining(int index) {
        if (index < 0 || index >= emergencyRemaining.length) {
            return 0;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        long passed = mc.world == null ? 0 : Math.max(0, mc.world.getTotalWorldTime() - emergencyAt);
        return Math.max(0, emergencyRemaining[index] - passed);
    }

    private static java.util.List<String> autoPins = java.util.List.of();
    private static String autoPinTitle = "";
    private static Object autoPinKey;

    /** The title the tracker shows over the auto-pinned quests: the chapter's, or the quest book's. */
    public static String autoPinTitle() {
        return autoPinTitle;
    }

    /**
     * The quests auto pin shows: every quest that is available now (not completed, shown, not shut out, and
     * startable) in the last-viewed chapter, or in every chapter when "Auto-pin Follows" is "Quest Book". A
     * quest that is only startable because of flexible mode counts only when "Exclude Flexible-Mode Quests" is off.
     * Cached until the book, the progress, the chapter or those two options change.
     */
    public static java.util.List<String> autoPins(String openChapterId) {
        if (book == null || progress == null) {
            return java.util.List.of();
        }
        boolean wholeBook = ClientPrefs.autoPinFollows.equals("Quest Book");
        java.util.List<Object> key = java.util.Arrays.asList(book, bookVersion, progress, wholeBook ? "" : openChapterId,
                wholeBook, ClientPrefs.excludeFlexible);
        if (key.equals(autoPinKey)) {
            return autoPins;
        }
        autoPinKey = key;
        java.util.List<String> out = new java.util.ArrayList<>();
        autoPinTitle = "Quest Book";
        for (com.levviata.reflibquests.model.Definitions.Chapter c : book.chapters()) {
            if (c.alwaysInvisible || !wholeBook && !c.id.equals(openChapterId)) {
                continue;
            }
            if (!wholeBook) {
                autoPinTitle = com.levviata.reflibquests.text.RichText.stripCodes(c.title.isEmpty() ? c.id : c.title);
            }
            for (com.levviata.reflibquests.model.Definitions.Quest q : c.quests) {
                if (out.size() >= com.levviata.reflibquests.model.PinStore.MAX_PER_PLAYER) {
                    break;
                }
                if (isAvailable(q)) {
                    out.add(q.id);
                }
            }
        }
        autoPins = java.util.List.copyOf(out);
        return autoPins;
    }

    private static boolean isAvailable(com.levviata.reflibquests.model.Definitions.Quest q) {
        if (progress.isCompleted(q.id) || com.levviata.reflibquests.model.QuestRules.excluded(book, progress, q)
                || !com.levviata.reflibquests.model.QuestRules.isVisible(book, progress, q)) {
            return false;
        }
        if (com.levviata.reflibquests.model.QuestRules.dependenciesMet(book, progress, q)) {
            return true;
        }
        return !ClientPrefs.excludeFlexible
                && book.effectiveMode(q) == com.levviata.reflibquests.model.Definitions.ProgressionMode.FLEXIBLE;
    }

    public static boolean ready() {
        return book != null && progress != null;
    }

    @Nullable
    public static QuestBook book() {
        return book;
    }

    public static IdMap idMap() {
        return idMap;
    }

    @Nullable
    public static ProgressEngine engine() {
        return engine;
    }

    @Nullable
    public static TeamProgress progress() {
        return progress;
    }

    public static int bookVersion() {
        return bookVersion;
    }

    public static void clear() {
        book = null;
        progress = null;
        engine = null;
        pins = java.util.List.of();
        emergencyRemaining = new long[0];
        canEdit = false;
        editing = false;
        idMap = IdMap.withBuiltin(DataNode.Compound.empty());
        ClientAdvancements.clear();
    }
}
