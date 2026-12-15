/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.api.data.DataFiles;
import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.ReflibQuestsMod;
import com.levviata.reflibquests.model.BookEditor;
import com.levviata.reflibquests.model.LangKeys;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.net.QuestNet;

@SideOnly(Side.CLIENT)
final class TableEdits {

    private record Op(String op, DataNode.Compound args) {}

    private static final long AUTOSAVE_MS = 5 * 60_000L;

    private static final Set<String> LOCAL = Set.of(
            "create_table", "rename_table", "delete_table", "set_table_prop", "add_table_entry", "paste_table_entry", "set_entry_weight", "remove_table_entry", "set_table_groups",
            "move_quest", "delete_quest", "move_quests", "delete_quests", "move_items", "delete_items", "set_bezier", "delete_chapter", "rename_chapter", "set_chapter_prop", "set_text", "set_title", "set_subtitle",
            "set_prop", "set_flag", "set_shape", "toggle_dep", "task_value", "remove_task", "remove_reward", "move_image", "delete_image", "set_image_props", "move_link", "delete_link",
            "set_task_prop", "set_reward_prop", "set_book_prop", "move_task", "move_reward",
            "create_group", "rename_group", "delete_group", "set_chapter_group", "move_chapter", "move_group", "set_group_chapter");

    private static final List<Op> PENDING = new ArrayList<>();
    private static boolean fileChecked;
    private static String sentLanguage = "";
    private static long lastFlush = System.currentTimeMillis();

    private TableEdits() {}

    /** The queue file of the world or server being played, so edits made in one are never sent to another. */
    private static Path pendingFile;

    private static Path file() {
        if (pendingFile == null) {
            Minecraft mc = Minecraft.getMinecraft();
            String world = "unknown";
            if (mc.isIntegratedServerRunning() && mc.getIntegratedServer() != null) {
                world = "world_" + mc.getIntegratedServer().getFolderName();
            } else if (mc.getCurrentServerData() != null) {
                world = "server_" + mc.getCurrentServerData().serverIP.toLowerCase(java.util.Locale.ROOT);
            }
            // The hash keeps names apart that only differ in characters a file name cannot hold.
            String name = world.replaceAll("[^A-Za-z0-9._-]", "_") + "-" + Integer.toHexString(world.hashCode()) + ".snbt";
            pendingFile = new File(mc.gameDir, "config/reflibquests/pending_edits/" + name).toPath();
        }
        return pendingFile;
    }

    /** Forgets everything that belongs to the world just left. Unsent edits stay in that world's file. */
    private static void leaveWorld() {
        PENDING.clear();
        pendingFile = null;
        fileChecked = false;
        // A reward table screen dropped by a disconnect never accepts or cancels its session.
        holds = 0;
        active = null;
    }

    static void send(String op, DataNode.Compound args) {
        if (LOCAL.contains(op)) {
            record(op, args);
        } else {
            ChangeLog.addFor(op, args);
            flush();
            if (PENDING.isEmpty()) {
                QuestNet.edit(op, stamped(args));
            } else {
                // Earlier edits are still going out; this one keeps its place behind them.
                enqueue(op, args);
            }
        }
    }

    static void record(String op, DataNode.Compound args) {
        if (active != null && TABLE_OPS.contains(op)) {
            active.undo.addFirst(snapshot());
            while (active.undo.size() > HISTORY) {
                active.undo.removeLast();
            }
            active.redo.clear();
        }
        ChangeLog.addFor(op, args);
        QuestBook book = ClientQuests.book();
        if (book != null) {
            Map<String, String> before = new HashMap<>();
            LangKeys.keysOf(op, args).forEach(key -> before.put(key, LangKeys.current(book, key)));
            applyLocally(new BookEditor(book, new Random()), op, args);
            before.forEach((key, old) -> {
                if (!Objects.equals(old, LangKeys.current(book, key))) {
                    book.untranslated.remove(key);
                }
            });
        }
        enqueue(op, args);
    }

    static void queue(String op, DataNode.Compound args) {
        ChangeLog.addFor(op, args);
        enqueue(op, args);
    }

    private static void enqueue(String op, DataNode.Compound args) {
        if (PENDING.isEmpty()) {
            lastFlush = System.currentTimeMillis();
        }
        PENDING.add(new Op(op, stamped(args)));
        QuestBook book = ClientQuests.book();
        if (book != null) {
            book.untranslated.removeAll(LangKeys.confirmed(op, args));
        }
        persist();
    }

    /** The language the player's client shows, which is the one an edit writes its text in. */
    static String language() {
        ClientPrefs.ensureLoaded();
        String own = ClientPrefs.localeOverride.strip().toLowerCase(java.util.Locale.ROOT);
        if (own.matches("[a-z]{2}_[a-z]{2}")) {
            return own;
        }
        return Minecraft.getMinecraft().getLanguageManager().getCurrentLanguage().getLanguageCode().toLowerCase(java.util.Locale.ROOT);
    }

    /** The fallback language the player chose in the preferences, or empty to use the book's. */
    static String fallbackLanguage() {
        ClientPrefs.ensureLoaded();
        String own = ClientPrefs.fallbackLocale.strip().toLowerCase(java.util.Locale.ROOT);
        return own.matches("[a-z]{2}_[a-z]{2}") ? own : "";
    }

    /** A book from the server still flags the texts of edits that are waiting to be sent; they no longer count as untranslated. */
    static void clearPendingFlags(QuestBook book) {
        PENDING.forEach(o -> book.untranslated.removeAll(LangKeys.confirmed(o.op(), o.args())));
    }

    private static DataNode.Compound stamped(DataNode.Compound args) {
        return args.with("locale", language());
    }

    private static List<String> lines(List<DataNode> list) {
        List<String> out = new ArrayList<>();
        for (DataNode n : list) {
            if (n instanceof DataNode.Str s) {
                out.add(s.value());
            }
        }
        return out;
    }

    static void applyLocally(BookEditor ed, String op, DataNode.Compound a) {
        switch (op) {
            case "create_table" -> ed.createTable(a.getString("title", ""), a.getString("id", ""));
            case "rename_table" -> ed.renameTable(a.getString("id", ""), a.getString("title", ""));
            case "delete_table" -> ed.deleteTable(a.getString("id", ""));
            case "set_table_prop" -> ed.setTableProp(a.getString("id", ""), a.getString("key", ""), a.getString("value", ""));
            case "set_entry_weight" -> ed.setEntryWeight(a.getString("id", ""), a.getString("entry", ""), (float) a.getDouble("weight", 0));
            case "remove_table_entry" -> ed.removeTableEntry(a.getString("id", ""), a.getString("entry", ""));
            case "set_table_groups" -> ed.setTableGroups(a.getString("id", ""), a.getList("groups"), a.getCompound("weights"));
            case "add_table_entry" -> ed.addTableEntry(a.getString("id", ""), a.getString("type", ""), a.getCompound("params"),
                    (float) a.getDouble("weight", 1), a.getString("entry", ""));
            case "paste_table_entry" -> ed.copyTableEntry(a.getString("id", ""), a.getString("reward", ""), a.getString("entry", ""));
            case "move_quest" -> ed.moveQuest(a.getString("id", ""), a.getDouble("x", Double.NaN), a.getDouble("y", Double.NaN), a.getBool("free", false));
            case "delete_quest" -> ed.deleteQuest(a.getString("id", ""));
            case "move_quests" -> ed.moveQuests(a);
            case "set_bezier" -> ed.setBezier(a.getString("id", ""), a.getCompound("points"));
            case "delete_quests" -> ed.deleteQuests(a);
            case "move_items" -> ed.moveItems(a);
            case "delete_items" -> ed.deleteItems(a);
            case "delete_chapter" -> ed.deleteChapter(a.getString("id", ""));
            case "rename_chapter" -> ed.renameChapter(a.getString("id", ""), a.getString("title", ""));
            case "set_chapter_prop" -> ed.setChapterProp(a.getString("id", ""), a.getString("key", ""), a.getString("value", ""));
            case "set_text" -> ed.setText(a.getString("id", ""), a.getString("title", ""), a.getString("subtitle", ""), lines(a.getList("desc")));
            case "set_title" -> ed.setTitleOnly(a.getString("id", ""), a.getString("text", ""));
            case "set_subtitle" -> ed.setSubtitleOnly(a.getString("id", ""), a.getString("text", ""));
            case "set_prop" -> ed.setProp(a.getString("id", ""), a.getString("key", ""), a.getString("value", ""));
            case "set_flag" -> ed.setFlag(a.getString("id", ""), a.getString("flag", ""), a.getBool("value", false));
            case "set_shape" -> ed.setShape(a.getString("id", ""), a.getString("shape", ""));
            case "toggle_dep" -> ed.toggleDependency(a.getString("id", ""), a.getString("dep", ""));
            case "task_value" -> ed.setTaskValue(a.getString("id", ""), a.getLong("value", 0));
            case "remove_task" -> ed.removeTask(a.getString("id", ""));
            case "remove_reward" -> ed.removeReward(a.getString("id", ""));
            case "move_image" -> ed.moveImage(a.getString("id", ""), a.getDouble("x", 0), a.getDouble("y", 0), a.getBool("free", false));
            case "delete_image" -> ed.deleteImage(a.getString("id", ""));
            case "set_image_props" -> ed.setImageProps(a.getString("id", ""), a.getCompound("props"));
            case "move_link" -> ed.moveLink(a.getString("id", ""), a.getDouble("x", Double.NaN), a.getDouble("y", Double.NaN), a.getBool("free", false));
            case "delete_link" -> ed.deleteLink(a.getString("id", ""));
            case "create_group" -> ed.createGroup(a.getString("title", ""), a.getString("id", ""));
            case "rename_group" -> ed.renameGroup(a.getString("id", ""), a.getString("title", ""));
            case "delete_group" -> ed.deleteGroup(a.getString("id", ""));
            case "set_chapter_group" -> ed.setChapterGroup(a.getString("id", ""), a.getString("group", ""));
            case "move_chapter" -> ed.moveChapter(a.getString("id", ""), a.getInt("by", 0));
            case "move_group" -> ed.moveGroup(a.getString("id", ""), a.getInt("by", 0));
            case "set_group_chapter" -> ed.setGroupChapter(a.getString("id", ""), a.getString("chapter", ""));
            case "set_task_prop" -> ed.setTaskProp(a.getString("id", ""), a.getString("key", ""), a.getString("value", ""));
            case "move_task" -> ed.moveTask(a.getString("id", ""), a.getInt("by", 0));
            case "move_reward" -> ed.moveReward(a.getString("id", ""), a.getInt("by", 0));
            case "set_book_prop" -> ed.setBookProp(a.getString("key", ""), a.getString("value", ""));
            case "set_reward_prop" -> ed.setRewardProp(a.getString("id", ""), a.getString("key", ""), a.getString("value", ""));
            default -> { }
        }
    }

    static final class Mark {
        private final int pending = PENDING.size();
        private final int log = ChangeLog.size();
        private final int undoNotes = ChangeLog.undoSize();
        private final java.util.Map<String, com.levviata.reflibquests.model.Definitions.RewardTable> tables = new java.util.LinkedHashMap<>();
        private boolean open = true;
        private final java.util.ArrayDeque<Snap> undo = new java.util.ArrayDeque<>();
        private final java.util.ArrayDeque<Snap> redo = new java.util.ArrayDeque<>();
        private final Mark outer = active;

        private Mark() {
            QuestBook book = ClientQuests.book();
            if (book != null) {
                book.tables().forEach((id, t) -> tables.put(id, com.levviata.reflibquests.model.DeepCopy.table(t)));
            }
            holds++;
            active = this;
        }
    }

    private static final Set<String> TABLE_OPS = Set.of(
            "create_table", "rename_table", "delete_table", "set_table_prop", "add_table_entry", "paste_table_entry", "set_entry_weight", "remove_table_entry", "set_table_groups");
    private static final int HISTORY = 100;

    /** The reward table session that is open right now; undo and redo here only reach edits made since it opened. */
    private static Mark active;

    private record Snap(java.util.Map<String, com.levviata.reflibquests.model.Definitions.RewardTable> tables, List<Op> pending, int log) {}

    private static Snap snapshot() {
        java.util.Map<String, com.levviata.reflibquests.model.Definitions.RewardTable> copy = new java.util.LinkedHashMap<>();
        QuestBook book = ClientQuests.book();
        if (book != null) {
            book.tables().forEach((id, t) -> copy.put(id, com.levviata.reflibquests.model.DeepCopy.table(t)));
        }
        return new Snap(copy, new ArrayList<>(PENDING), ChangeLog.size());
    }

    private static void restore(Snap snap) {
        QuestBook book = ClientQuests.book();
        if (book != null) {
            book.tables().clear();
            snap.tables().forEach((id, t) -> book.tables().put(id, com.levviata.reflibquests.model.DeepCopy.table(t)));
        }
        PENDING.clear();
        PENDING.addAll(snap.pending());
        if (PENDING.isEmpty()) {
            try {
                Files.deleteIfExists(file());
            } catch (IOException ex) {
                ReflibQuestsMod.LOGGER.warn("Cannot remove the pending quest edits: {}", ex.getMessage());
            }
        } else {
            persist();
        }
    }

    static boolean canUndoLocal() {
        return active != null && !active.undo.isEmpty();
    }

    static boolean canRedoLocal() {
        return active != null && !active.redo.isEmpty();
    }

    /** Undoes the last reward table edit of the open session; false when there is nothing to undo. */
    static boolean undoLocal() {
        if (!canUndoLocal()) {
            return false;
        }
        active.redo.addFirst(snapshot());
        restore(active.undo.removeFirst());
        ChangeLog.add("Undo", "", "");
        return true;
    }

    static boolean redoLocal() {
        if (!canRedoLocal()) {
            return false;
        }
        active.undo.addFirst(snapshot());
        restore(active.redo.removeFirst());
        ChangeLog.add("Redo", "", "");
        return true;
    }

    /** Handles Ctrl + Z and Ctrl + Y for the reward table screens; true when the key was one of them. */
    static boolean historyKey(int keyCode, boolean ctrl) {
        if (!ctrl) {
            return false;
        }
        if (keyCode == org.lwjgl.input.Keyboard.KEY_Y) {
            redoLocal();
            return true;
        }
        if (keyCode == org.lwjgl.input.Keyboard.KEY_Z) {
            undoLocal();
            return true;
        }
        return false;
    }

    private static int holds;

    static Mark mark() {
        return new Mark();
    }

    static void accept(Mark m) {
        if (m.open) {
            m.open = false;
            holds = Math.max(0, holds - 1);
            if (active == m) {
                active = m.outer;
            }
        }
    }

    static void rollback(Mark m) {
        if (!m.open) {
            return;
        }
        m.open = false;
        holds = Math.max(0, holds - 1);
        if (active == m) {
            active = m.outer;
        }
        QuestBook book = ClientQuests.book();
        if (book != null) {
            book.tables().clear();
            book.tables().putAll(m.tables);
        }
        while (PENDING.size() > m.pending) {
            PENDING.remove(PENDING.size() - 1);
        }
        ChangeLog.truncate(m.log);
        ChangeLog.truncateUndo(m.undoNotes);
        if (PENDING.isEmpty()) {
            try {
                Files.deleteIfExists(file());
            } catch (IOException ex) {
                ReflibQuestsMod.LOGGER.warn("Cannot remove the pending quest edits: {}", ex.getMessage());
            }
        } else {
            persist();
        }
    }

    static boolean hasPending() {
        return !PENDING.isEmpty();
    }

    private static boolean inQuestUi() {
        Object s = Minecraft.getMinecraft().currentScreen;
        return s != null && s.getClass().getName().startsWith("com.levviata.reflibquests.client.");
    }

    static void flush() {
        if (PENDING.isEmpty() || !ClientQuests.ready() || !ClientQuests.editing()) {
            return;
        }
        // A few per call: the server accepts requests at a limited rate, and one that it refuses is lost.
        int sent = Math.min(FLUSH_BATCH, PENDING.size());
        for (int i = 0; i < sent; i++) {
            Op o = PENDING.get(i);
            QuestNet.edit(o.op(), o.args());
        }
        PENDING.subList(0, sent).clear();
        if (!PENDING.isEmpty()) {
            // The rest goes out on the next ticks, and stays on disk until it has.
            persist();
            return;
        }
        lastFlush = System.currentTimeMillis();
        try {
            Files.deleteIfExists(file());
        } catch (IOException ex) {
            ReflibQuestsMod.LOGGER.warn("Cannot remove the pending quest edits: {}", ex.getMessage());
        }
    }

    /** Edits sent per flush; under the server's burst for them, so a long backlog is not refused. */
    private static final int FLUSH_BATCH = 10;

    static void tick() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null) {
            sentLanguage = "";
            leaveWorld();
            return;
        }
        if (!fileChecked && ClientQuests.ready()) {
            fileChecked = true;
            loadFile();
        }
        if (ClientQuests.ready() && !(language() + "|" + fallbackLanguage()).equals(sentLanguage)) {
            sentLanguage = language() + "|" + fallbackLanguage();
            QuestNet.language(language(), fallbackLanguage());
        }
        if (PENDING.isEmpty()) {
            return;
        }
        if (holds > 0) {
            return;
        }
        if (!inQuestUi() || System.currentTimeMillis() - lastFlush >= AUTOSAVE_MS) {
            flush();
        }
    }

    private static void persist() {
        try {
            List<DataNode> list = new ArrayList<>();
            for (Op o : PENDING) {
                list.add(DataNode.Compound.empty().with("op", o.op()).with("args", o.args()));
            }
            DataFiles.write(file(), DataNode.Compound.empty().with("ops", new DataNode.Lst(list)));
        } catch (IOException ex) {
            ReflibQuestsMod.LOGGER.warn("Cannot keep the pending quest edits: {}", ex.getMessage());
        }
    }

    private static void loadFile() {
        File shared = new File(Minecraft.getMinecraft().gameDir, "config/reflibquests/pending_table_edits.snbt");
        if (shared.isFile()) {
            // Written before the queue was kept per world; which world it belongs to is unknown.
            ReflibQuestsMod.LOGGER.warn("Unsent quest edits in {} are not sent, because the file does not say which world they are for.", shared);
        }
        try {
            if (!file().toFile().isFile()) {
                return;
            }
            DataNode.Compound c = DataFiles.readLenient(file());
            List<Op> found = new ArrayList<>();
            for (DataNode n : c.getList("ops")) {
                if (n instanceof DataNode.Compound o) {
                    found.add(new Op(o.getString("op", ""), o.getCompound("args")));
                }
            }
            found.addAll(PENDING);
            PENDING.clear();
            PENDING.addAll(found);
            ReflibQuestsMod.LOGGER.info("Found {} quest edit(s) that were not sent last time; they are sent while edit mode is on.", found.size());
        } catch (IOException | RuntimeException ex) {
            ReflibQuestsMod.LOGGER.warn("Cannot read the pending quest edits: {}", ex.getMessage());
        }
    }
}
