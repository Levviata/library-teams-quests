/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import javax.annotation.Nullable;

import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;

import com.levviata.reflib.api.data.DataFiles;
import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflib.api.team.Teams;
import com.levviata.reflibquests.ReflibQuestsMod;
import com.levviata.reflibquests.api.QuestEvents;
import com.levviata.reflibquests.io.BetterQuestingExporter;
import com.levviata.reflibquests.io.BetterQuestingImporter;
import com.levviata.reflibquests.io.BookCodec;
import com.levviata.reflibquests.io.Gz;
import com.levviata.reflibquests.io.IdMap;
import com.levviata.reflibquests.io.LangApply;
import com.levviata.reflibquests.io.LegacyImporter;
import com.levviata.reflibquests.io.QuestBackup;
import com.levviata.reflibquests.io.UpstreamExporter;
import com.levviata.reflibquests.net.QuestNet;
import com.levviata.reflibquests.io.UpstreamImporter;
import com.levviata.reflibquests.model.DependencyCheck;
import com.levviata.reflibquests.model.EmergencyStore;
import com.levviata.reflibquests.model.MatchKind;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.PinStore;
import com.levviata.reflibquests.model.PlayerTags;
import com.levviata.reflibquests.model.ChangeProgress;
import com.levviata.reflibquests.model.RewardQueue;
import com.levviata.reflibquests.model.ProgressCodec;
import com.levviata.reflibquests.model.ProgressFiles;
import com.levviata.reflibquests.model.ProgressEngine;
import com.levviata.reflibquests.model.ProgressEvent;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.model.TeamProgress;

public final class QuestServer {

    public static final Set<String> SUPPORTED_TASKS = Set.of("item", "checkmark", "xp", "kill", "advancement", "dimension", "location", "custom",
            "biome", "structure", "observation", "stat", "fluid", "gamestage", "interaction", "forge_energy");

    private static QuestServer instance;

    private final MinecraftServer server;
    private final File configDir;
    private QuestBook book = new QuestBook();
    private ProgressEngine engine = new ProgressEngine(book).withRoster(team -> Teams.get().membersOf(team)).withCarrier(this::carryHeld);
    private IdMap idMap = IdMap.withBuiltin(DataNode.Compound.empty());
    private DataNode.Compound idMapRaw = DataNode.Compound.empty();
    private byte[] bookBytes = new byte[0];
    /** Each online player's Minecraft language, as their client reported it. */
    private final java.util.Map<UUID, String> languages = new java.util.HashMap<>();
    /** The fallback language each player chose; players who did not are not in it and get the book's. */
    private final java.util.Map<UUID, String> fallbacks = new java.util.HashMap<>();
    /** The packed book per language other than the fallback one, built when a player of that language needs it. */
    private LocaleBooks localizedBooks = new LocaleBooks(QuestLimits.current().localeCacheSize);
    private PinStore pins = new PinStore();
    private EmergencyStore emergency = new EmergencyStore();
    private boolean emergencySeen;
    private DataNode emergencyItemsSeen;
    private long emergencyCooldownSeen;
    // Written by the server thread and by the save thread (a failed save marks the book dirty again).
    private volatile boolean bookDirty;
    private long resyncAt;
    private long resyncFirstAt;
    // Set on the save thread, read on the save thread and, after it is joined, on the server thread.
    private volatile boolean backedUp;
    private final Map<UUID, TeamProgress> teams = new LinkedHashMap<>();
    private final Set<UUID> dirty = new HashSet<>();

    private final Set<UUID> syncDirty = new HashSet<>();
    private final RewardGranter rewards = new RewardGranter(this);
    private final TaskTracker tracker = new TaskTracker(this);
    private final List<String> inertTasks = new ArrayList<>();

    private final Teams.ChangeListener teamListener;
    /** Everything about a player that has to last; see {@link PlayerTags}. */
    private final PlayerTags tags;
    private final com.levviata.reflibquests.model.KeptItems keptBooks;
    private final RewardQueue held;

    private QuestServer(MinecraftServer server) {
        this.server = server;
        this.teamListener = player -> server.addScheduledTask(() -> {
            EntityPlayerMP p = server.getPlayerList().getPlayerByUUID(player);
            if (p != null) {
                QuestNet.sendProgress(p, Gz.pack(ProgressCodec.write(progressOf(p))));
                deliverHeld(p);
            }
        });
        this.configDir = new File(server.getDataDirectory(), "config/reflibquests");
        this.tags = new PlayerTags(dataDir().toPath().resolve("players"), ReflibQuestsMod.LOGGER::error);
        this.keptBooks = new com.levviata.reflibquests.model.KeptItems(tags);
        this.held = new RewardQueue(tags, QuestLimits.current().maxHeldPerPlayer, ReflibQuestsMod.LOGGER::error);
    }

    @Nullable
    public static QuestServer get() {
        return instance;
    }

    public static void start(MinecraftServer server) {
        instance = new QuestServer(server);
        Teams.addListener(instance.teamListener);
        instance.loadPins();
        instance.loadEmergency();
        instance.reload();
        instance.recoverHeldRewards();
    }

    public static void stop() {
        if (instance != null) {
            Teams.removeListener(instance.teamListener);
            instance.saveAll();
            instance = null;
        }
    }

    public MinecraftServer server() {
        return server;
    }

    public QuestBook book() {
        return book;
    }

    public ProgressEngine engine() {
        return engine;
    }

    public IdMap idMap() {
        return idMap;
    }

    public RewardGranter rewards() {
        return rewards;
    }

    File configDir() {
        return configDir;
    }

    public TaskTracker tracker() {
        return tracker;
    }

    public List<String> inertTasks() {
        return inertTasks;
    }

    /** Dependency loops and overlong chains, when the book's Check Dependencies on Load is on. Worked out on each call. */
    public List<String> dependencyProblems() {
        return book.settings.getBool("verify_on_load", false) ? DependencyCheck.problems(book) : List.of();
    }

    public File questFolder() {
        File nested = new File(configDir, "quests");
        if (!hasChapters(nested) && hasChapters(configDir)) {
            return configDir;
        }
        return nested;
    }

    /** Where the quest book themes live: the quests folder's themes folder, so they travel with the book. */
    public java.nio.file.Path themeFolder() {
        return questFolder().toPath().resolve("themes");
    }

    private static boolean hasChapters(File folder) {
        String[] names = new File(folder, "chapters").list();
        return names != null && names.length > 0;
    }

    public void reload() {
        waitForExport();
        history.clear();
        if (bookDirty) {
            exportBook();
        }
        Path mapFile = configDir.toPath().resolve("id_map.snbt");
        idMapRaw = DataNode.Compound.empty();
        idMap = IdMap.withBuiltin(idMapRaw);
        if (Files.exists(mapFile)) {
            try {
                idMapRaw = DataFiles.read(mapFile);
                idMap = IdMap.withBuiltin(idMapRaw);
                ReflibQuestsMod.LOGGER.info("Loaded {} id mappings", idMap.size());
            } catch (IOException ex) {
                ReflibQuestsMod.LOGGER.error("Cannot read {}: {}", mapFile, ex.getMessage());
            }
        }
        if (LegacyImporter.applies(questFolder().toPath())) {
            backupBeforeConversion();
        }
        UpstreamImporter.Result r = UpstreamImporter.load(questFolder().toPath());
        book = r.book();
        book.themeFiles = com.levviata.reflibquests.theme.ThemeStore.readAll(themeFolder(), com.levviata.reflibquests.theme.ThemeFile.Scope.QUEST_BOOK);
        engine = new ProgressEngine(book).withRoster(team -> Teams.get().membersOf(team)).withCarrier(this::carryHeld);
        ReflibQuestsMod.LOGGER.info("Loaded {} chapters, {} quests, {} tasks, {} rewards, {} reward tables from {}",
                book.chapters().size(), r.quests(), r.tasks(), r.rewards(), book.tables().size(), questFolder());
        int shown = 0;
        for (String problem : r.problems()) {
            if (shown++ < 20) {
                ReflibQuestsMod.LOGGER.warn("Quest data problem: {}", problem);
            }
        }
        if (r.problems().size() > 20) {
            ReflibQuestsMod.LOGGER.warn("... and {} more problems", r.problems().size() - 20);
        }
        migrateFilters();
        tracker.reloadCadence();
        tracker.rebuild();
        findInertTasks();
        for (String problem : dependencyProblems()) {
            ReflibQuestsMod.LOGGER.error("Quest dependency problem: {}", problem);
        }
        packBook();
        pins.prune(book);
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            syncPlayer(p);
        }
    }

    /** Writes down the Quest Books a dying player keeps; false when they could not be written and must drop instead. */
    public boolean keepBooks(UUID player, List<String> stacks) {
        return keptBooks.add(player, stacks);
    }

    public boolean hasKeptBooks(UUID player) {
        return keptBooks.has(player);
    }

    public List<String> keptBooks(UUID player) {
        return keptBooks.of(player);
    }

    public void clearKeptBooks(UUID player) {
        keptBooks.clear(player);
    }

    /**
     * Forgets what is kept about a player only while they are online: their language, the permission their client was
     * told, half-counted observations. Nothing persistent is touched: progress, held rewards, edit mode and teams stay.
     */
    public void onPlayerLogout(UUID id) {
        languages.remove(id);
        fallbacks.remove(id);
        sentPermission.remove(id);
        tracker.forget(id);
        tags.unload(id);
    }

    public void syncPlayer(EntityPlayerMP player) {
        if (bookBytesStale) {
            packBook();
            bookBytesStale = false;
        }
        QuestNet.sendBook(player, bookFor(player));
        // Ahead of the progress, so that held rewards are not announced as collected.
        QuestNet.sendPaused(player, isProgressionPaused(player.getUniqueID()));
        QuestNet.sendProgress(player, Gz.pack(ProgressCodec.write(progressOf(player))));
        QuestNet.sendPins(player, pins.pinsOf(player.getUniqueID()));
        sendEmergency(player);
        migrateEditMode(player);
        sendPerms(player);
        sendHistory(player);
    }

    private void packBook() {
        bookBytes = Gz.pack(BookCodec.write(book, idMapRaw));
        localizedBooks = new LocaleBooks(QuestLimits.current().localeCacheSize);
    }

    /** The language the player gets the book in: what their client asked for, if the book has it, else the fallback. */
    private String languageOf(EntityPlayerMP player) {
        String asked = languages.get(player.getUniqueID());
        return asked == null ? book.fallbackLocale : LocaleBooks.resolve(asked, book.translations().keySet(), book.fallbackLocale);
    }

    /** The fallback language the player chose, if the book has it, else the book's. */
    private String fallbackOf(EntityPlayerMP player) {
        String asked = fallbacks.get(player.getUniqueID());
        return asked == null ? book.fallbackLocale : LocaleBooks.resolve(asked, book.translations().keySet(), book.fallbackLocale);
    }

    private byte[] bookFor(EntityPlayerMP player) {
        if (bookBytesStale) {
            packBook();
            bookBytesStale = false;
        }
        String locale = languageOf(player);
        String fallback = fallbackOf(player);
        if (locale.equals(book.fallbackLocale)) {
            return bookBytes;
        }
        return localizedBooks.get(locale + "|" + fallback, () -> {
            QuestBook copy = BookCodec.read(BookCodec.write(book, idMapRaw)).book();
            LangApply.view(copy, book.translations().getOrDefault(locale, java.util.Map.of()), locale,
                    book.translations().getOrDefault(fallback, java.util.Map.of()), fallback);
            return Gz.pack(BookCodec.write(copy, idMapRaw));
        });
    }

    /**
     * The client's Minecraft language (and the fallback it chose) changed or was just learned: send that player the book
     * in it. What a client names is only a request, kept for that player alone. The book they get is in languages the
     * book has, or the fallback, so nothing a client sends can make the server keep more than the few packed books the
     * cache allows.
     */
    public void handleLanguage(EntityPlayerMP player, String locale, String fallback) {
        if (!LocaleBooks.validShape(locale) || !(fallback.isEmpty() || LocaleBooks.validShape(fallback))) {
            return;
        }
        String chosen = fallback.isEmpty() ? book.fallbackLocale : fallback;
        boolean sameLanguage = locale.equals(languages.put(player.getUniqueID(), locale));
        boolean sameFallback = chosen.equals(fallbacks.put(player.getUniqueID(), chosen));
        if (sameLanguage && sameFallback) {
            return;
        }
        QuestNet.sendBook(player, bookFor(player));
    }

    /** The text of a lang key in the player's language, or {@code fallback} when that language has none. */
    String textFor(EntityPlayerMP player, String key, String fallback) {
        String locale = languageOf(player);
        return !locale.equals(book.fallbackLocale)
                && book.translations().getOrDefault(locale, java.util.Map.of()).get(key) instanceof com.levviata.reflib.api.data.DataNode.Str s
                        ? s.value() : fallback;
    }

    /** Whether the player has the permission to edit. Editing itself also needs {@link #isEditing}. */
    public boolean canEdit(EntityPlayerMP player) {
        return Permissions.isEditor(player);
    }

    /** The permission each player's client was last told about. */
    private final java.util.Map<java.util.UUID, Boolean> sentPermission = new java.util.HashMap<>();

    private void sendPerms(EntityPlayerMP player) {
        boolean allowed = canEdit(player);
        if (!allowed && storedEditMode(player)) {
            // The permission was taken away while the player was in edit mode.
            storeEditMode(player, false);
        }
        sentPermission.put(player.getUniqueID(), allowed);
        QuestNet.sendPerms(player, allowed, isEditing(player));
    }

    /** Op, deop and permission mods fire no event, so the permission is compared with what the client was told. */
    private void checkPermissions() {
        for (EntityPlayerMP player : server.getPlayerList().getPlayers()) {
            Boolean told = sentPermission.get(player.getUniqueID());
            if (told != null && told != canEdit(player)) {
                sendPerms(player);
                sendHistory(player);
            }
        }
    }

    private static final String EDIT_MODE_TAG = "editing_mode";
    private static final String PAUSED_TAG = "progression_paused";
    /** Where edit mode was kept before {@link PlayerTags}: in the player entity's own data. */
    private static final String OLD_EDIT_MODE_TAG = "reflibquests_editing_mode";

    private boolean storedEditMode(EntityPlayerMP player) {
        return tags.getBool(player.getUniqueID(), EDIT_MODE_TAG);
    }

    private void storeEditMode(EntityPlayerMP player, boolean on) {
        tags.setBool(player.getUniqueID(), EDIT_MODE_TAG, on);
    }

    /** Moves edit mode saved by an earlier version into the player's tags. The old value is only removed once written. */
    private void migrateEditMode(EntityPlayerMP player) {
        net.minecraft.nbt.NBTTagCompound kept = player.getEntityData().getCompoundTag(net.minecraft.entity.player.EntityPlayer.PERSISTED_NBT_TAG);
        if (!kept.hasKey(OLD_EDIT_MODE_TAG)) {
            return;
        }
        UUID id = player.getUniqueID();
        if (tags.has(id, EDIT_MODE_TAG) || tags.setBool(id, EDIT_MODE_TAG, kept.getBoolean(OLD_EDIT_MODE_TAG))) {
            kept.removeTag(OLD_EDIT_MODE_TAG);
        }
    }

    public boolean isProgressionPaused(UUID player) {
        return tags.getBool(player, PAUSED_TAG);
    }

    /** While paused a player makes no progress and their rewards are held; unpausing hands those over. */
    public void setProgressionPaused(EntityPlayerMP player, boolean paused) {
        tags.setBool(player.getUniqueID(), PAUSED_TAG, paused);
        QuestNet.sendPaused(player, paused);
        if (!paused) {
            deliverHeld(player);
        }
    }

    /** Whether the player may edit right now: they have the permission and turned edit mode on. The server decides, not the client. */
    public boolean isEditing(EntityPlayerMP player) {
        return canEdit(player) && storedEditMode(player);
    }

    /** Turns the player's edit mode on or off (it stays across relogs) and tells their client. */
    public void setEditing(EntityPlayerMP player, boolean on) {
        storeEditMode(player, on && canEdit(player));
        sendPerms(player);
    }

    /** Sends the advancement list the editor's selectors show. */
    public void handleAdvancementRequest(EntityPlayerMP player) {
        if (canEdit(player)) {
            QuestNet.sendAdvancements(player, Gz.pack(com.levviata.reflibquests.io.AdvancementList.write(AdvancementCollector.collect(server))));
        }
    }

    public void handleEdit(EntityPlayerMP player, String op, String argsText) {
        if (!canEdit(player)) {
            player.sendMessage(new TextComponentString("[Quests] You need permission level 2 or the reflibquests.editor permission to edit quests."));
            sendPerms(player);
            return;
        }
        if (exporter != null) {
            if (!defer(player.getUniqueID(), () -> handleEdit(player, op, argsText))) {
                QuestNet.sendToast(player, "Server busy", "The quests are being saved; try that edit again in a moment");
            }
            return;
        }
        com.levviata.reflib.api.data.DataNode.Compound args;
        try {
            args = com.levviata.reflib.api.data.Snbt.parse(argsText);
        } catch (RuntimeException ex) {
            player.sendMessage(new TextComponentString("[Quests] Couldn't read that edit."));
            return;
        }
        if (op.equals("edit_mode")) {
            setEditing(player, args.getBool("enabled", !isEditing(player)));
            return;
        }
        if (!isEditing(player)) {
            // The client shows this in its change history, and learns the server's edit mode in the same message.
            QuestNet.sendEditRefused(player);
            return;
        }
        if (op.equals("save_theme") || op.equals("delete_theme") || op.equals("export_theme")) {
            handleThemeOp(player, op, args);
            return;
        }
        if (op.equals("save_now")) {
            saveNow(player);
            return;
        }
        if (op.equals("set_locale")) {
            handleLocale(player, args.getString("value", ""));
            return;
        }
        if ((op.equals("reset_progress") || op.equals("complete_quest")) && args.getBool("all", false)) {

            TeamProgress team = progressOf(player);
            long now = System.currentTimeMillis();
            for (com.levviata.reflibquests.model.Definitions.Quest cq : new java.util.ArrayList<>(book.allQuests())) {
                apply(team, op.equals("complete_quest") ? engine.forceComplete(team, cq.id, now, true) : resetQuest(team, cq.id));
            }
            ReflibQuestsMod.LOGGER.info("{} ran {} on the whole book", player.getName(), op);
            return;
        }
        if ((op.equals("reset_progress") || op.equals("complete_quest")) && !args.getString("chapter", "").isEmpty()) {
            com.levviata.reflibquests.model.Definitions.Chapter ch = book.chapter(args.getString("chapter", ""));
            if (ch == null) {
                player.sendMessage(new TextComponentString("[Quests] That chapter doesn't exist anymore."));
                return;
            }
            TeamProgress team = progressOf(player);
            long now = System.currentTimeMillis();
            for (com.levviata.reflibquests.model.Definitions.Quest cq : new java.util.ArrayList<>(ch.quests)) {
                apply(team, op.equals("complete_quest") ? engine.forceComplete(team, cq.id, now, args.getBool("deps", false)) : resetQuest(team, cq.id));
            }
            ReflibQuestsMod.LOGGER.info("{} ran {} on chapter {}", player.getName(), op, ch.id);
            return;
        }
        if (op.equals("reset_progress") || op.equals("complete_quest")) {
            String questId = args.getString("id", "");
            if (book.quest(questId) == null) {
                player.sendMessage(new TextComponentString("[Quests] That quest doesn't exist anymore."));
                return;
            }
            TeamProgress team = progressOf(player);
            long now = System.currentTimeMillis();
            apply(team, op.equals("complete_quest") ? engine.forceComplete(team, questId, now, args.getBool("deps", false)) : resetQuest(team, questId));
            ReflibQuestsMod.LOGGER.info("{} ran {} on {}", player.getName(), op, questId);
            return;
        }
        if (op.equals("complete_task") || op.equals("reset_task")) {
            String taskId = args.getString("id", "");
            if (book.task(taskId) == null) {
                player.sendMessage(new TextComponentString("[Quests] That task doesn't exist anymore."));
                return;
            }
            TeamProgress team = progressOf(player);
            long now = System.currentTimeMillis();
            apply(team, op.equals("complete_task") ? engine.completeTask(team, taskId, now) : engine.resetTask(team, taskId));
            ReflibQuestsMod.LOGGER.info("{} ran {} on task {}", player.getName(), op, taskId);
            return;
        }
        if (op.equals("reset_reward")) {
            String rewardId = args.getString("id", "");
            if (findReward(rewardId) == null) {
                player.sendMessage(new TextComponentString("[Quests] That reward doesn't exist anymore."));
                return;
            }
            TeamProgress team = progressOf(player);
            if (engine.resetReward(team, rewardId)) {
                markDirty(team.teamId());
            }
            held.cancel(team.teamId(), java.util.Set.of(rewardId));
            ReflibQuestsMod.LOGGER.info("{} ran {} on reward {}", player.getName(), op, rewardId);
            return;
        }
        if (op.equals("undo") || op.equals("redo")) {
            String what = op.equals("undo") ? history.undo(book) : history.redo(book);
            if (what == null) {
                player.sendMessage(new TextComponentString("[Quests] Nothing to " + op + "."));
                return;
            }
            ReflibQuestsMod.LOGGER.info("{} ran {}: {}", player.getName(), op, what);
            book.reindex();
            tracker.rebuild();
            settleItemLists();
            findInertTasks();
            pins.prune(book);
            bookDirty = true;
            changed(false);
            return;
        }
        History.Open open = History.begin(book, op, args);
        // The language the client showed when the edit was made: queued edits can arrive after the player changed it.
        String asked = args.getString("locale", "");
        String locale = asked.matches("\\w{1,16}") ? asked : languageOf(player);
        java.util.Map<String, QuestBook.Carried> flagged = new java.util.LinkedHashMap<>(book.carried);
        LangApply.Edit texts = LangApply.Edit.begin(book, locale);
        String error = null;
        boolean applied = false;
        java.util.Map<String, com.levviata.reflib.api.data.DataNode> replaced;
        try {
            error = QuestEdits.apply(this, player, op, args);
            applied = error == null;
        } finally {
            replaced = texts.finish(applied ? com.levviata.reflibquests.model.LangKeys.confirmed(op, args) : java.util.List.of());
        }
        if (error != null) {
            player.sendMessage(new TextComponentString("[Quests] Edit refused: " + error));
            return;
        }
        // An edit made in the fallback language itself makes the text it is about that language's own.
        LangApply.settleCarried(book, locale.equals(book.fallbackLocale) ? com.levviata.reflibquests.model.LangKeys.confirmed(op, args) : java.util.List.of());
        if (open != null) {
            open.carriedChanged(flagged, book.carried);
            open.locale = locale;
            open.texts.putAll(replaced);
            history.commit(book, open);
        }
        ReflibQuestsMod.LOGGER.info("{} edited the quest book: {}", player.getName(), op);
        editApplied(op);
        if (op.equals("set_task_prop") && args.getString("key", "").equals("min_submitted")) {
            settleItemLists();
        }
    }

    /**
     * Changes the fallback language. The text is saved first, into the languages it belongs to, then the lang files are read
     * again and the new fallback language's text is put into the book.
     */
    private void handleLocale(EntityPlayerMP player, String raw) {
        String value = raw.strip();
        if (!value.isEmpty() && !value.matches("[a-z]{2}_[a-z]{2}")) {
            player.sendMessage(new TextComponentString("[Quests] Edit refused: a language is written like en_us."));
            return;
        }
        String old = book.fallbackLocale;
        String next = value.isEmpty() ? "en_us" : value;
        if (next.equals(old)) {
            return;
        }
        String error = exportBook();
        if (error != null) {
            player.sendMessage(new TextComponentString("[Quests] Edit refused: the text could not be saved, so the language was not changed (" + error + ")."));
            return;
        }
        java.util.Map<String, String> before = LangApply.snapshot(book);
        book.fallbackLocale = next;
        UpstreamImporter.reloadLanguage(questFolder().toPath(), book);
        // Text the new fallback language has no entry for still says what the old one did: it is tinted, and not saved until edited.
        LangApply.carry(book, before, old);
        history.clear();
        ReflibQuestsMod.LOGGER.info("{} changed the quest fallback language: {} -> {}", player.getName(), old, next);
        changed(false);
    }

    private void handleThemeOp(EntityPlayerMP player, String op, com.levviata.reflib.api.data.DataNode.Compound args) {
        com.levviata.reflibquests.theme.ThemeFile.Scope scope = com.levviata.reflibquests.theme.ThemeFile.Scope.QUEST_BOOK;
        String name = com.levviata.reflibquests.theme.ThemeFile.cleanName(args.getString("name", ""));
        if (name.isEmpty()) {
            player.sendMessage(new TextComponentString("[Quests] That theme name won't work."));
            return;
        }
        switch (op) {
            case "save_theme" -> {
                String text = args.getString("text", "");
                if (!com.levviata.reflibquests.theme.ThemeStore.write(themeFolder(), scope, name, text)) {
                    player.sendMessage(new TextComponentString("[Quests] Couldn't save that theme."));
                    return;
                }
                book.themeFiles.put(name, text);
                player.sendMessage(new TextComponentString("[Quests] Saved the quest book theme '" + name + "'."));
            }
            case "delete_theme" -> {
                if (!com.levviata.reflibquests.theme.ThemeStore.delete(themeFolder(), scope, name)) {
                    player.sendMessage(new TextComponentString("[Quests] That theme doesn't exist."));
                    return;
                }
                book.themeFiles.remove(name);
                player.sendMessage(new TextComponentString("[Quests] Deleted the quest book theme '" + name + "'."));
            }
            default -> {
                String text = book.themeFiles.get(name);
                java.nio.file.Path out = text == null ? null : com.levviata.reflibquests.theme.ThemeStore.exportFtb(themeFolder(), text);
                player.sendMessage(new TextComponentString(out == null ? "[Quests] That theme doesn't exist."
                        : "[Quests] Exported '" + name + "' in FTB Quests format to " + out + " (Reflib-only keys are left out)."));
                return;
            }
        }
        ReflibQuestsMod.LOGGER.info("{} ran {} on theme {}", player.getName(), op, name);
        bookBytesStale = true;
        long now = System.currentTimeMillis();
        resyncAt = now;
        if (resyncFirstAt == 0) {
            resyncFirstAt = now;
        }
    }

    /** Whether the book is being written to disk; edits wait until that is done. */
    public boolean isSaving() {
        return exporter != null;
    }

    /**
     * Adds a reward table read from an inventory to the book, as one undoable edit. The player must be editing; the edit is refused
     * otherwise, like any other.
     *
     * @return whether the table was added
     */
    public boolean importTable(EntityPlayerMP player, String title, com.levviata.reflibquests.model.Definitions.RewardTable table) {
        int before = book.tables().size();
        com.levviata.reflib.api.data.DataNode.Compound args = com.levviata.reflib.api.data.DataNode.Compound.empty().with("title", title)
                .with("table", com.levviata.reflibquests.io.BookCodec.tableData(table)).with("raw", table.raw);
        handleEdit(player, "import_table", com.levviata.reflib.api.data.Snbt.printCompact(args));
        return book.tables().size() > before;
    }

    /** Every item in the game, one stack for each of its creative search variants (a stack of the item itself when it has none). */
    public java.util.List<net.minecraft.item.ItemStack> creativeListStacks() {
        java.util.List<net.minecraft.item.ItemStack> all = new java.util.ArrayList<>();
        for (net.minecraft.item.Item item : net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS) {
            net.minecraft.util.NonNullList<net.minecraft.item.ItemStack> stacks = net.minecraft.util.NonNullList.create();
            try {
                item.getSubItems(net.minecraft.creativetab.CreativeTabs.SEARCH, stacks);
            } catch (Throwable ex) {
                // A mod's broken item can throw anything, linkage errors included; it must not take the command down with it.
                if (ex instanceof VirtualMachineError) {
                    throw (VirtualMachineError) ex;
                }
                ReflibQuestsMod.LOGGER.warn("Failed to get the creative variants of {}: {}", item.getRegistryName(), ex.toString());
                stacks.clear();
            }
            if (stacks.isEmpty()) {
                stacks.add(new net.minecraft.item.ItemStack(item));
            }
            all.addAll(stacks);
        }
        return all;
    }

    /**
     * Makes a chapter with one quest, holding one item task, for each stack: sorted by item id, 40 to a row, with two rows left
     * open when the mod changes, the way FTB Quests lays out its generated chapters. Empty stacks are left out.
     *
     * @return the number of quests made; no chapter is made for none
     */
    public int generateItemChapter(java.util.List<net.minecraft.item.ItemStack> source) {
        java.util.List<net.minecraft.item.ItemStack> list = new java.util.ArrayList<>();
        for (net.minecraft.item.ItemStack stack : source) {
            if (!stack.isEmpty() && stack.getItem().getRegistryName() != null) {
                list.add(stack);
            }
        }
        if (list.isEmpty()) {
            return 0;
        }
        list.sort(java.util.Comparator.comparing(stack -> stack.getItem().getRegistryName()));
        com.levviata.reflibquests.model.BookEditor ed = new com.levviata.reflibquests.model.BookEditor(book, new java.util.Random());
        com.levviata.reflibquests.model.Definitions.Chapter chapter = ed.createChapter("Auto-generated chapter [" + list.size() + " items]");
        if (chapter == null) {
            return 0;
        }
        chapter.icon = com.levviata.reflib.api.data.DataNode.Compound.empty().with("id", "minecraft:compass");
        chapter.defaultQuestShape = "rsquare";
        int count = 0;
        int col = 0;
        int row = 0;
        String modid = null;
        for (net.minecraft.item.ItemStack stack : list) {
            net.minecraft.item.Item item = stack.getItem();
            String domain = Objects.requireNonNull(item.getRegistryName()).getNamespace();
            if (modid == null) {
                modid = domain;
            }
            if (!modid.equals(domain)) {
                modid = domain;
                col = 0;
                row += 2;
            } else if (col >= 40) {
                col = 0;
                row++;
            }
            com.levviata.reflibquests.model.Definitions.Quest q = ed.createQuest(chapter.id, col, row);
            if (q == null) {
                continue;
            }
            // The grid snapping of a placed quest would move these off the layout when the book's grid step is not a whole number.
            q.x = col;
            q.y = row;
            col++;
            q.tasks.clear();
            com.levviata.reflib.api.data.DataNode.Compound spec = com.levviata.reflib.api.data.DataNode.Compound.empty()
                    .with("id", item.getRegistryName().toString());
            if (stack.getHasSubtypes() || stack.getMetadata() != 0) {
                spec = spec.with("damage", stack.getMetadata());
            }
            String nbtText = "";
            if (stack.hasTagCompound() && !stack.getTagCompound().isEmpty()) {
                nbtText = stack.getTagCompound().toString();
                com.levviata.reflib.api.data.DataNode.Compound nbt = com.levviata.reflibquests.model.BookEditor.parseNbt(nbtText);
                if (nbt != null && !nbt.entries().isEmpty()) {
                    spec = spec.with("nbt", nbt);
                }
            }
            ed.addTask(q.id, "item", com.levviata.reflib.api.data.DataNode.Compound.empty().with("item", spec).with("count", 1));
            q.subtitle = item.getRegistryName().toString() + (stack.getMetadata() != 0 ? " @" + stack.getMetadata() : "");
            if (!nbtText.isEmpty() && nbtText.length() < com.levviata.reflibquests.model.BookEditor.MAX_LINE) {
                q.description = new java.util.ArrayList<>(java.util.List.of(nbtText));
            }
            count++;
        }
        changed(true);
        return count;
    }

    private final History history = new History();
    private boolean bookBytesStale;

    private static final java.util.Set<String> TASK_OPS = java.util.Set.of(
            "add_task", "remove_task", "task_value", "delete_quest", "delete_chapter", "create_quest", "paste_task", "paste_reward",
            "set_task_prop", "paste_items", "delete_quests", "delete_items");

    private void editApplied(String op) {
        changed(TASK_OPS.contains(op));
    }

    private void changed(boolean structural) {
        book.reindex();
        if (structural) {
            tracker.rebuild();
            findInertTasks();
            pins.prune(book);
        }
        bookDirty = true;
        long now = System.currentTimeMillis();
        if (resyncFirstAt == 0) {
            resyncFirstAt = now;
        }

        resyncAt = now - lastChangeAt > 300 ? now : now + 250;
        lastChangeAt = now;
    }

    private long lastChangeAt;

    private void flushTableSync() {
        if (resyncAt == 0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now < resyncAt && now - resyncFirstAt < 1500) {
            return;
        }
        resyncAt = 0;
        resyncFirstAt = 0;
        bookBytesStale = false;
        packBook();
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            QuestNet.sendBook(p, bookFor(p));
            QuestNet.sendPins(p, pins.pinsOf(p.getUniqueID()));
            sendHistory(p);
        }
    }

    private void sendHistory(EntityPlayerMP p) {
        QuestNet.sendHistory(p, history.undoCount(), history.redoCount(), history.undoLabel(), history.redoLabel());
    }

    private volatile Thread exporter;
    private record Deferred(UUID player, Runnable run) {}

    /** What waits for a running book save, oldest first. Bounded: see {@link #defer}. */
    private final java.util.ArrayDeque<Deferred> deferredEdits = new java.util.ArrayDeque<>();

    /**
     * Holds something back until the running save ends. Both the whole queue and one player's share of it are bounded,
     * because any player can cause a claim to wait here.
     *
     * @return false when there is no room, in which case nothing was kept
     */
    private boolean defer(@Nullable UUID player, Runnable task) {
        QuestLimits limits = QuestLimits.current();
        if (deferredEdits.size() >= limits.maxDeferred) {
            return false;
        }
        int mine = 0;
        for (Deferred d : deferredEdits) {
            if (java.util.Objects.equals(d.player(), player)) {
                mine++;
            }
        }
        if (player != null && mine >= limits.maxDeferredPerPlayer) {
            return false;
        }
        deferredEdits.add(new Deferred(player, task));
        return true;
    }

    int deferredCount() {
        return deferredEdits.size();
    }

    private void exportBookInBackground() {
        if (exporter != null || !bookDirty) {
            return;
        }
        bookDirty = false;
        Thread t = new Thread(() -> {
            try {
                writeBook();
            } finally {
                exporter = null;
            }
        }, "reflibquests-save");
        exporter = t;
        t.start();
    }

    private void waitForExport() {
        Thread t = exporter;
        if (t != null) {
            try {
                t.join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Writes the quest files now; returns null when it worked, else what went wrong. */
    public String exportBook() {
        waitForExport();
        bookDirty = false;
        return writeBook();
    }

    /** What Save Now and {@code /rquests export} do: writes the quest files and tells the sender how it went. */
    public void saveNow(ICommandSender sender) {
        if (exporter != null) {
            // Edits may be waiting for the running save to end; this save waits behind them.
            // A save asked for while one runs waits behind the edits; if the queue is full the one running will do.
            defer(sender instanceof EntityPlayerMP p ? p.getUniqueID() : null, () -> saveNow(sender));
            return;
        }
        String error = exportBook();
        boolean ok = error == null;
        String detail = ok ? questFolder().getAbsoluteFile().toPath().normalize().toString() : error;
        if (sender instanceof EntityPlayerMP player) {
            QuestNet.sendSaveResult(player, ok, detail);
        } else {
            TextComponentString head = new TextComponentString(ok ? "Success: " : "Failure: ");
            head.getStyle().setColor(ok ? TextFormatting.GREEN : TextFormatting.RED);
            sender.sendMessage(new TextComponentString("").appendSibling(head).appendSibling(new TextComponentString(detail)));
        }
    }

    private static final java.util.regex.Pattern BQ_NAME = java.util.regex.Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._-]*");

    /** A folder under {@code config/reflibquests/<kind>}; the name may hold no path separators, so it cannot leave that folder. */
    private Path bqFolder(String kind, String name) {
        if (!BQ_NAME.matcher(name).matches() || name.contains("..")) {
            throw new IllegalArgumentException("A folder name may hold letters, digits, '.', '_' and '-' only: " + name);
        }
        return configDir.toPath().resolve(kind).resolve(name);
    }

    /**
     * {@code /rquests bq_export}: writes the open book as a Better Questing database to {@code config/reflibquests/bq-export/<name>}.
     * It only reads the book. Returns the lines to show the sender.
     */
    public List<String> exportBetterQuesting(String name) {
        List<String> out = new ArrayList<>();
        try {
            waitForExport();
            Path folder = bqFolder("bq-export", name);
            BetterQuestingExporter.Result r = BetterQuestingExporter.export(book, folder);
            out.add("Wrote " + r.lines() + " quest lines, " + r.quests() + " quests, " + r.tasks() + " tasks and " + r.rewards() + " rewards to " + folder.toAbsolutePath().normalize());
            out.addAll(r.problems());
        } catch (IOException | RuntimeException ex) {
            ReflibQuestsMod.LOGGER.error("Cannot export to Better Questing: {}", ex.getMessage(), ex);
            out.add("Failure: " + ex.getMessage());
        }
        return out;
    }

    /**
     * {@code /rquests bq_import}: replaces the open book with the Better Questing database in {@code config/reflibquests/bq-import/<name>}
     * (a {@code DefaultQuests} folder, a folder that holds one, or a {@code DefaultQuests.json} / {@code QuestDatabase.json} file in it).
     * The quest folder is zipped first. Progress is not read from Better Questing and stays as it is.
     */
    public List<String> importBetterQuesting(String name) {
        List<String> out = new ArrayList<>();
        try {
            waitForExport();
            Path source = bqFolder("bq-import", name);
            if (!BetterQuestingImporter.applies(source)) {
                out.add("Failure: no Better Questing database in " + source.toAbsolutePath().normalize());
                return out;
            }
            UpstreamImporter.Result r = BetterQuestingImporter.load(source);
            if (r.quests() == 0) {
                out.addAll(r.problems());
                out.add("Failure: the database holds no quests; nothing was changed");
                return out;
            }
            if (questFolder().isDirectory()) {
                backupFolder();
            }
            UpstreamExporter.export(r.book(), questFolder().toPath());
            reload();
            out.add("Imported " + r.quests() + " quests, " + r.tasks() + " tasks and " + r.rewards() + " rewards from " + source.toAbsolutePath().normalize());
            out.addAll(r.problems());
        } catch (IOException | RuntimeException ex) {
            ReflibQuestsMod.LOGGER.error("Cannot import from Better Questing: {}", ex.getMessage(), ex);
            out.add("Failure: " + ex.getMessage());
        }
        return out;
    }

    private String writeBook() {
        long started = System.currentTimeMillis();
        try {
            if (!backedUp && questFolder().isDirectory()) {
                backupFolder();
                backedUp = true;
            }
            UpstreamExporter.export(book, questFolder().toPath());
            ReflibQuestsMod.LOGGER.info("Saved the quest book to {} ({} ms)", questFolder(), System.currentTimeMillis() - started);
            return null;
        } catch (IOException | RuntimeException ex) {
            bookDirty = true;
            ReflibQuestsMod.LOGGER.error("Cannot save the quest book: {}", ex.getMessage(), ex);
            return ex.toString();
        }
    }

    /**
     * Zips the old quest files before they are converted. These backups have a folder of their own and are never
     * deleted. A failure is only logged: the conversion itself writes nothing until the book is saved.
     */
    private void backupBeforeConversion() {
        Path backups = configDir.toPath().resolve("backups");
        Path target = backups.resolve("conversions/conversion-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()) + ".zip");
        try {
            QuestBackup.zip(questFolder().toPath(), backups, target);
            ReflibQuestsMod.LOGGER.info("Backed up the quest folder before converting it to {}", target);
        } catch (IOException | RuntimeException ex) {
            ReflibQuestsMod.LOGGER.error("Cannot back up the quest folder before converting it: {}", ex.getMessage(), ex);
        }
    }

    private void backupFolder() throws IOException {
        Path backups = configDir.toPath().resolve("backups");
        Path target = backups.resolve("quests-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()) + ".zip");
        QuestBackup.zip(questFolder().toPath(), backups, target);
        ReflibQuestsMod.LOGGER.info("Backed up the quest folder to {}", target);
        try {
            QuestBackup.prune(backups);
        } catch (IOException ex) {
            ReflibQuestsMod.LOGGER.warn("Cannot delete old quest backups: {}", ex.getMessage());
        }
    }

    public void handleTogglePin(EntityPlayerMP player, String questId) {
        if (book.quest(questId) == null) {
            return;
        }
        pins.toggle(player.getUniqueID(), questId);
        QuestNet.sendPins(player, pins.pinsOf(player.getUniqueID()));
    }

    private void loadPins() {
        Path file = dataDir().toPath().resolve("pins.snbt");
        if (Files.exists(file)) {
            try {
                pins = PinStore.fromData(DataFiles.read(file));
            } catch (IOException | IllegalArgumentException ex) {
                ReflibQuestsMod.LOGGER.error("Cannot read {}; starting with no pins (the file is left untouched): {}", file, ex.getMessage());
            }
        }
    }

    private void savePins() {
        try {
            DataFiles.write(dataDir().toPath().resolve("pins.snbt"), pins.toData());
            pins.clearDirty();
        } catch (IOException ex) {
            ReflibQuestsMod.LOGGER.error("Cannot save pins: {}", ex.getMessage());
        }
    }

    /** The world time emergency timers run on: it only advances while the world is running. */
    private long gameTime() {
        return server.getWorld(0).getTotalWorldTime();
    }

    private void sendEmergency(EntityPlayerMP player) {
        sendEmergency(player, "");
    }

    private void sendEmergency(EntityPlayerMP player, String message) {
        QuestNet.sendEmergency(player, emergency.remaining(player.getUniqueID(), book.settings, gameTime()), message);
    }

    /** Timers stay through edits of the list or the cooldowns; the store drops the ones whose entry changed. */
    private void checkEmergencyChanged() {
        DataNode items = book.settings.get(EmergencyStore.ITEMS_KEY);
        long cooldown = book.settings.getLong(EmergencyStore.COOLDOWN_KEY, EmergencyStore.DEFAULT_COOLDOWN);
        boolean same = emergencySeen && java.util.Objects.equals(items, emergencyItemsSeen) && cooldown == emergencyCooldownSeen;
        boolean first = !emergencySeen;
        emergencySeen = true;
        emergencyItemsSeen = items;
        emergencyCooldownSeen = cooldown;
        if (same || first) {
            return;
        }
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            sendEmergency(p);
        }
    }

    /**
     * Gives the player each ready entry among {@code indices}. Every entry stands on its own: one that does not fit in
     * the inventory is skipped without starting its timer, and the others are still given.
     */
    public void handleClaimEmergency(EntityPlayerMP player, int[] indices) {
        if (exporter != null) {
            // Edits sent before this claim are waiting for the save to end; the claim waits behind them.
            if (!defer(player.getUniqueID(), () -> handleClaimEmergency(player, indices))) {
                QuestNet.sendToast(player, "Server busy", "Try claiming again in a moment");
            }
            return;
        }
        DataNode.Compound settings = book.settings;
        List<DataNode.Compound> list = EmergencyStore.entries(settings);
        UUID id = player.getUniqueID();
        long now = gameTime();
        java.util.TreeSet<Integer> wanted = new java.util.TreeSet<>();
        for (int i : indices) {
            wanted.add(i);
        }
        int given = 0;
        int noRoom = 0;
        int unusable = 0;
        for (int i : wanted) {
            if (i < 0 || i >= list.size() || !emergency.ready(id, settings, i, now)) {
                continue;
            }
            DataNode.Compound entry = list.get(i);
            ItemResolver.Resolved r = ItemResolver.resolve(entry, idMap);
            if (r == null) {
                unusable++;
                continue;
            }
            net.minecraft.item.ItemStack stack = r.toStack((int) Math.min(Integer.MAX_VALUE, com.levviata.reflibquests.model.ItemEntries.entryCount(entry)));
            if (!fits(player, List.of(stack))) {
                noRoom++;
                continue;
            }
            net.minecraft.item.ItemStack give = stack.copy();
            if (!player.inventory.addItemStackToInventory(give) && !give.isEmpty()) {
                player.dropItem(give, false);
            }
            emergency.claimed(id, settings, i, now);
            given++;
        }
        StringBuilder msg = new StringBuilder();
        if (given > 0) {
            msg.append("\u00a7aClaimed ").append(given).append(given == 1 ? " item." : " items.");
        } else if (noRoom == 0 && unusable == 0) {
            msg.append("\u00a7cNot ready yet.");
        }
        if (noRoom > 0) {
            msg.append(msg.length() > 0 ? " " : "").append("\u00a7cNo room for ").append(noRoom).append(noRoom == 1 ? " item." : " items.");
        }
        if (unusable > 0) {
            msg.append(msg.length() > 0 ? " " : "").append("\u00a7c").append(unusable).append(unusable == 1 ? " item can't be given." : " items can't be given.");
        }
        sendEmergency(player, msg.toString());
    }

    /** Whether all of the stacks would fit in the player's inventory, checked on a copy of it. */
    private static boolean fits(EntityPlayerMP player, List<net.minecraft.item.ItemStack> stacks) {
        List<net.minecraft.item.ItemStack> sim = new ArrayList<>();
        for (net.minecraft.item.ItemStack s : player.inventory.mainInventory) {
            sim.add(s.copy());
        }
        for (net.minecraft.item.ItemStack give : stacks) {
            int limit = Math.min(give.getMaxStackSize(), player.inventory.getInventoryStackLimit());
            int left = give.getCount();
            for (net.minecraft.item.ItemStack slot : sim) {
                if (left > 0 && !slot.isEmpty() && slot.getCount() < limit
                        && net.minecraft.item.ItemStack.areItemsEqual(slot, give) && net.minecraft.item.ItemStack.areItemStackTagsEqual(slot, give)) {
                    int take = Math.min(limit - slot.getCount(), left);
                    slot.grow(take);
                    left -= take;
                }
            }
            for (int i = 0; i < sim.size() && left > 0; i++) {
                if (sim.get(i).isEmpty()) {
                    int take = Math.min(limit, left);
                    net.minecraft.item.ItemStack placed = give.copy();
                    placed.setCount(take);
                    sim.set(i, placed);
                    left -= take;
                }
            }
            if (left > 0) {
                return false;
            }
        }
        return true;
    }

    private void loadEmergency() {
        Path file = dataDir().toPath().resolve("emergency.snbt");
        if (Files.exists(file)) {
            try {
                emergency = EmergencyStore.fromData(DataFiles.read(file));
            } catch (IOException | IllegalArgumentException ex) {
                ReflibQuestsMod.LOGGER.error("Cannot read {}; starting with no emergency timers (the file is left untouched): {}", file, ex.getMessage());
            }
        }
    }

    private void saveEmergency() {
        try {
            DataFiles.write(dataDir().toPath().resolve("emergency.snbt"), emergency.toData());
            emergency.clearDirty();
        } catch (IOException ex) {
            ReflibQuestsMod.LOGGER.error("Cannot save emergency timers: {}", ex.getMessage());
        }
    }

    private void flushSync() {
        if (syncDirty.isEmpty()) {
            return;
        }
        for (UUID team : new ArrayList<>(syncDirty)) {
            byte[] packed = Gz.pack(ProgressCodec.write(progressOf(team)));
            for (EntityPlayerMP p : onlineMembers(team)) {
                QuestNet.sendProgress(p, packed);
            }
        }
        syncDirty.clear();
    }

    @Nullable
    public Reward findReward(String id) {
        for (Quest q : book.allQuests()) {
            for (Reward r : q.rewards) {
                if (r.id().equals(id)) {
                    return r;
                }
            }
        }
        return null;
    }

    public void handleClaim(EntityPlayerMP player, String rewardId, int choice) {
        Reward reward = findReward(rewardId);
        if (reward == null) {
            return;
        }
        switch (claim(player, reward, choice)) {
            case QUEUED:
                QuestNet.sendToast(player, "Reward held", "You get it when your progression is unpaused");
                break;
            case NEEDS_CHOICE:
                player.sendMessage(new TextComponentString("[Quests] Pick one of the options."));
                break;
            case UNSUPPORTED:
                player.sendMessage(new TextComponentString("[Quests] This reward type isn't supported yet, so it stays unclaimed."));
                break;
            case FAILED:
                player.sendMessage(new TextComponentString("[Quests] You can't claim that reward right now."));
                break;
            default:
                break;
        }
    }

    /** While above zero, claims are marked dirty and not written one by one; the batch writes once at its end. */
    private int claimBatch;

    public int claimAll(EntityPlayerMP player) {
        TeamProgress team = progressOf(player);
        int claimed = 0;
        claimBatch++;
        try {
            claimed = claimEverything(player, team);
        } finally {
            claimBatch--;
        }
        if (claimed > 0) {
            save(team.teamId());
        }
        return claimed;
    }

    private int claimEverything(EntityPlayerMP player, TeamProgress team) {
        int claimed = 0;
        for (Quest q : book.allQuests()) {
            if (!team.isCompleted(q.id)) {
                continue;
            }
            for (Reward r : q.rewards) {
                if (!r.type().equals("choice") && !r.params().getBool("exclude_from_claim_all", false)
                        && engine.canClaim(team, player.getUniqueID(), r)
                        && claimed(claim(player, r, -1))) {
                    claimed++;
                }
            }
        }
        return claimed;
    }

    private static boolean claimed(RewardGranter.Result result) {
        return result == RewardGranter.Result.GRANTED || result == RewardGranter.Result.QUEUED
                || result == RewardGranter.Result.PARTIAL;
    }

    public void handleClaimAll(EntityPlayerMP player) {
        int count = claimAll(player);
        if (count > 0 && isProgressionPaused(player.getUniqueID())) {
            QuestNet.sendToast(player, "Rewards held", count + " reward(s) wait until your progression is unpaused");
        }
    }

    public void handleCheck(EntityPlayerMP player, String taskId) {
        sendIfFailure(player, tracker.check(player, taskId));
    }

    public void handleSubmit(EntityPlayerMP player, String taskId, int entry) {
        sendIfFailure(player, tracker.submit(player, taskId, entry));
    }

    /** Only a refused check or hand-in is worth a chat line; "Checked." and "Handed in ..." are not. */
    private static void sendIfFailure(EntityPlayerMP player, String result) {
        if (!result.equals("Checked.") && !result.startsWith("Handed in ")) {
            player.sendMessage(new TextComponentString("[Quests] " + result));
        }
    }

    /**
     * Item tasks that came with an "any of these" filter, such as an ore dictionary, get an Item List instead: an ore
     * piece becomes one ore entry, any other piece the items it stands for. Each entry keeps the count the filter asked
     * for, so the task is done once one entry is full.
     */
    private void migrateFilters() {
        com.levviata.reflibquests.model.BookEditor ed = new com.levviata.reflibquests.model.BookEditor(book, new java.util.Random());
        int moved = 0;
        for (Quest q : book.allQuests()) {
            for (Task t : new java.util.ArrayList<>(q.tasks)) {
                if (!t.type().equals("item") || !(t.params().get("item") instanceof DataNode.Compound spec) || !ItemSet.isFilter(spec)) {
                    continue;
                }
                List<ItemResolver.Resolved> set = ItemSet.resolveAll(spec, idMap);
                if (set.isEmpty()) {
                    continue;
                }
                long each = t.params().has("count") ? 1 : Math.max(1, spec.getLong("count", 1));
                List<DataNode> entries = oreAndItemEntries(ItemSet.filterText(spec), each);
                if (entries == null) {
                    entries = new java.util.ArrayList<>();
                    for (ItemResolver.Resolved r : set) {
                        DataNode.Compound entry = DataNode.Compound.empty().with("id", String.valueOf(r.item().getRegistryName()));
                        if (r.meta() != net.minecraftforge.oredict.OreDictionary.WILDCARD_VALUE) {
                            entry = entry.with("damage", r.meta());
                        }
                        entries.add(each > 1 ? entry.with("count", each) : entry);
                    }
                }
                if (ed.setTaskProp(t.id(), "item_list", com.levviata.reflib.api.data.Snbt.printCompact(new DataNode.Lst(entries)))
                        == com.levviata.reflibquests.model.BookEditor.Result.OK) {
                    moved++;
                }
            }
        }
        if (moved > 0) {
            bookDirty = true;
            ReflibQuestsMod.LOGGER.info("Turned {} item filter(s) into Item Lists", moved);
        }
    }

    /**
     * The Item List entries of a filter made only of {@code ore(name)} and {@code item(id)} pieces, alone or inside
     * {@code or(...)}: each ore piece becomes one ore entry and each item piece one plain entry, in the filter's order.
     * Null when the filter has anything else in it ({@code not}, {@code tag} and so on), so it is expanded as before.
     */
    @javax.annotation.Nullable
    private List<DataNode> oreAndItemEntries(String text, long each) {
        List<DataNode> out = new java.util.ArrayList<>();
        int depth = 0;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == ',') {
                i++;
            } else if (text.startsWith("or(", i)) {
                depth++;
                i += 3;
            } else if (c == ')' && depth > 0) {
                depth--;
                i++;
            } else if (text.startsWith("ore(", i) || text.startsWith("item(", i)) {
                boolean ore = text.startsWith("ore(", i);
                int end = text.indexOf(')', i);
                if (end < 0) {
                    return null;
                }
                String arg = text.substring(i + (ore ? 4 : 5), end).strip();
                i = end + 1;
                if (ore) {
                    if (arg.isEmpty()) {
                        return null;
                    }
                    DataNode.Compound entry = DataNode.Compound.empty().with("ore", arg);
                    out.add(each > 1 ? entry.with("count", each) : entry);
                } else {
                    int brace = arg.indexOf('{');
                    ItemResolver.Resolved r = ItemResolver.resolve(new DataNode.Str(brace > 0 ? arg.substring(0, brace) : arg), idMap);
                    if (r != null) {
                        DataNode.Compound entry = DataNode.Compound.empty().with("id", String.valueOf(r.item().getRegistryName()));
                        if (r.meta() != net.minecraftforge.oredict.OreDictionary.WILDCARD_VALUE) {
                            entry = entry.with("damage", r.meta());
                        }
                        out.add(each > 1 ? entry.with("count", each) : entry);
                    }
                }
            } else {
                return null;
            }
        }
        return depth == 0 && !out.isEmpty() ? out : null;
    }

    private void findInertTasks() {
        int before = inertTasks.size();
        inertTasks.clear();
        for (Quest q : book.allQuests()) {
            for (Task t : q.tasks) {
                if (!SUPPORTED_TASKS.contains(t.type())) {
                    inertTasks.add(q.id + "/" + t.id() + ": unsupported task type '" + t.type() + "'");
                } else if (t.type().equals("stat") && TaskTracker.statOf(t.params().getString("stat", "")) == null) {
                    inertTasks.add(q.id + "/" + t.id() + ": statistic '" + t.params().getString("stat", "?") + "' is not one this game keeps");
                } else if (t.type().equals("fluid") && net.minecraftforge.fluids.FluidRegistry.getFluid(TaskTracker.fluidNameOf(t.params())) == null) {
                    inertTasks.add(q.id + "/" + t.id() + ": fluid '" + t.params().getString("fluid", "?") + "' does not exist in 1.12.2");
                } else if (t.type().equals("biome") && net.minecraftforge.fml.common.registry.ForgeRegistries.BIOMES.getValue(
                        new net.minecraft.util.ResourceLocation(t.params().getString("biome", "minecraft:none"))) == null) {
                    inertTasks.add(q.id + "/" + t.id() + ": biome '" + t.params().getString("biome", "?") + "' does not exist in 1.12.2");
                } else if (t.type().equals("structure") && !StructureProbe.known(t.params().getString("structure", ""))) {
                    inertTasks.add(q.id + "/" + t.id() + ": structure '" + t.params().getString("structure", "?") + "' is not known in 1.12.2");
                } else if (t.type().equals("interaction") && MatchKind.fromInteraction(t.params().getString("interaction_type", "block")) == null) {
                    inertTasks.add(q.id + "/" + t.id() + ": match type '" + t.params().getString("interaction_type", "block") + "' is not supported in 1.12.2");
                } else if (t.type().equals("observation") && MatchKind.fromObservation(t.params().getString("observation_type", "block")) == null) {
                    inertTasks.add(q.id + "/" + t.id() + ": match type '" + t.params().getString("observation_type", "block") + "' is not supported in 1.12.2");
                } else if (t.type().equals("interaction") && registryMissing(MatchKind.fromInteraction(t.params().getString("interaction_type", "block")),
                        t.params().getString("to_interact", ""), true)) {
                    inertTasks.add(q.id + "/" + t.id() + ": '" + t.params().getString("to_interact", "?") + "' does not exist in 1.12.2");
                } else if (t.type().equals("observation") && registryMissing(MatchKind.fromObservation(t.params().getString("observation_type", "block")),
                        t.params().getString("to_observe", ""), false)) {
                    inertTasks.add(q.id + "/" + t.id() + ": '" + t.params().getString("to_observe", "?") + "' does not exist in 1.12.2");
                } else if (t.type().equals("item") && ItemSet.isFilter(t.params().get("item"))) {

                    if (ItemSet.resolveAll(t.params().get("item"), idMap).isEmpty()) {
                        inertTasks.add(q.id + "/" + t.id() + ": none of the filter's items exist in 1.12.2");
                    }
                } else if (t.type().equals("item") && ItemResolver.resolve(t.params().get("item"), idMap) == null) {
                    inertTasks.add(q.id + "/" + t.id() + ": item '" + describe(t.params().get("item")) + "' is not known in 1.12.2 (add it to id_map.snbt)");
                }
            }
        }
        if (!inertTasks.isEmpty() && inertTasks.size() != before) {
            ReflibQuestsMod.LOGGER.warn("{} task(s) cannot progress; first: {}", inertTasks.size(), inertTasks.get(0));
        }
    }

    /** True when a block or entity name is not registered; {@code minecraft:air} counts as present for interactions (any block). */
    private boolean registryMissing(MatchKind kind, String name, boolean airIsAny) {
        if (kind == MatchKind.FLUID) {
            net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(TaskTracker.fluidName(name));
            // A fluid with no block can never be looked at.
            return fluid == null || !fluid.canBePlacedInWorld();
        }
        if (kind != MatchKind.BLOCK && kind != MatchKind.ENTITY) {
            return false;
        }
        boolean entity = kind == MatchKind.ENTITY;
        int bracket = name.indexOf('[');
        String bare = (bracket < 0 ? name : name.substring(0, bracket)).strip();
        if (!entity) {
            bare = BlockSpec.idOf(bare);
        }
        if (bare.isEmpty()) {
            return false;
        }
        if (entity) {
            return !net.minecraftforge.fml.common.registry.ForgeRegistries.ENTITIES.containsKey(
                    new net.minecraft.util.ResourceLocation(idMap.entity(bare)));
        }
        return !(airIsAny && bare.equals("minecraft:air"))
                && !net.minecraftforge.fml.common.registry.ForgeRegistries.BLOCKS.containsKey(new net.minecraft.util.ResourceLocation(bare));
    }

    private static String describe(@Nullable DataNode n) {
        if (n instanceof DataNode.Compound c) {
            return c.getString("id", "?");
        }
        return n instanceof DataNode.Str s ? s.value() : "?";
    }

    public UUID teamIdOf(UUID player) {
        return Teams.get().teamOf(player);
    }

    public TeamProgress progressOf(UUID teamId) {
        TeamProgress team = teams.get(teamId);
        if (team == null) {
            team = loadTeam(teamId);
            teams.put(teamId, team);
            // The book may have changed how many entries its Item Lists need while this team was not loaded.
            settleItemLists(team);
        }
        return team;
    }

    /** {@link #settleItemLists(TeamProgress)} for every team that is loaded. */
    private void settleItemLists() {
        for (TeamProgress team : new ArrayList<>(teams.values())) {
            settleItemLists(team);
        }
    }

    /**
     * Brings an Item List task up to the entries the team already has full, so a lower Min Submitted to Complete counts at
     * once, without waiting for the next hand-in. Progress is never lowered here.
     */
    private void settleItemLists(TeamProgress team) {
        long now = System.currentTimeMillis();
        for (Quest q : book.allQuests()) {
            for (Task t : q.tasks) {
                if (!t.type().equals("item") || !com.levviata.reflibquests.model.ItemEntries.multi(t.params())) {
                    continue;
                }
                List<ItemSet.Slot> slots = ItemSet.slots(t.params(), idMap);
                long sig = com.levviata.reflibquests.model.ItemEntries.signature(t.params());
                int full = 0;
                for (int i = 0; i < slots.size(); i++) {
                    if (team.entryProgress(t.id(), i, sig) >= slots.get(i).required()) {
                        full++;
                    }
                }
                if (full > team.taskProgress(t.id())) {
                    apply(team, engine.setTaskProgress(team, t.id(), full, now));
                }
            }
        }
    }

    public TeamProgress progressOf(EntityPlayerMP player) {
        return progressOf(teamIdOf(player.getUniqueID()));
    }

    private File dataDir() {
        File root = DimensionManager.getCurrentSaveRootDirectory();
        return new File(root == null ? new File(".") : root, "data/reflibquests");
    }

    /** Reads a team's progress; see {@link ProgressFiles} for what a damaged file costs and what is kept. */
    private TeamProgress loadTeam(UUID id) {
        ProgressFiles.Loaded loaded = ProgressFiles.load(dataDir().toPath(), id, ReflibQuestsMod.LOGGER::error);
        if (loaded.fromBackup()) {
            markDirty(id);
        }
        return loaded.progress();
    }

    public void markDirty(UUID teamId) {
        dirty.add(teamId);
        syncDirty.add(teamId);
    }

    public void saveDirty() {
        if (bookDirty) {
            exportBookInBackground();
        }
        for (UUID id : new ArrayList<>(dirty)) {
            save(id);
        }
        if (pins.isDirty()) {
            savePins();
        }
        if (emergency.isDirty()) {
            saveEmergency();
        }
        tags.saveUnsaved();
    }

    public void saveAll() {
        waitForExport();
        if (bookDirty) {
            exportBook();
        }
        saveDirty();
    }

    private void save(UUID id) {
        TeamProgress p = teams.get(id);
        if (p == null) {
            dirty.remove(id);
            return;
        }
        try {
            DataFiles.write(dataDir().toPath().resolve("team-" + id + ".snbt"), ProgressCodec.write(p));
            dirty.remove(id);
        } catch (IOException ex) {
            ReflibQuestsMod.LOGGER.error("Cannot save progress of team {}: {}", id, ex.getMessage());
        }
    }

    public List<EntityPlayerMP> onlineMembers(UUID teamId) {
        List<EntityPlayerMP> out = new ArrayList<>();
        for (UUID member : Teams.get().membersOf(teamId)) {
            EntityPlayerMP p = server.getPlayerList().getPlayerByUUID(member);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    /** Progress a player makes; ignored while their progression is paused. */
    public void setTaskProgress(EntityPlayerMP player, Task task, long value) {
        if (isProgressionPaused(player.getUniqueID())) {
            return;
        }
        TeamProgress team = progressOf(player);
        apply(team, engine.setTaskProgress(team, task.id(), value, System.currentTimeMillis()));
    }

    public void addTaskProgress(EntityPlayerMP player, Task task, long delta) {
        if (isProgressionPaused(player.getUniqueID())) {
            return;
        }
        TeamProgress team = progressOf(player);
        apply(team, engine.addTaskProgress(team, task.id(), delta, System.currentTimeMillis()));
    }

    public void apply(TeamProgress team, List<ProgressEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        markDirty(team.teamId());
        for (ProgressEvent e : events) {
            if (e instanceof ProgressEvent.TaskProgressed t) {
                MinecraftForge.EVENT_BUS.post(new QuestEvents.TaskProgress(team.teamId(), t.taskId(), t.oldValue(), t.newValue()));
            } else if (e instanceof ProgressEvent.QuestStarted s) {
                MinecraftForge.EVENT_BUS.post(new QuestEvents.QuestStarted(team.teamId(), s.questId()));
            } else if (e instanceof ProgressEvent.QuestCompleted c) {
                MinecraftForge.EVENT_BUS.post(new QuestEvents.QuestCompleted(team.teamId(), c.questId()));
                autoClaim(team, c.questId());
            } else if (e instanceof ProgressEvent.ChapterCompleted c) {
                MinecraftForge.EVENT_BUS.post(new QuestEvents.ChapterCompleted(team.teamId(), c.chapterId()));
            }
        }
    }

    private boolean autoClaims(Reward r) {
        if (book.settings.getBool("suppress_all_autoclaiming", false)) {
            return false;
        }
        String mode = r.autoClaim();
        if (mode.equals("default")) {
            mode = book.settings.getString("default_autoclaim_rewards", "disabled");
        }
        return mode.equals("enabled") || mode.equals("no_toast") || mode.equals("invisible");
    }

    private void autoClaim(TeamProgress team, String questId) {
        Quest q = book.quest(questId);
        if (q == null) {
            return;
        }
        for (Reward r : q.rewards) {
            if (autoClaims(r)) {
                // Those who can receive now go first, so a team reward isn't held for someone who is paused.
                for (EntityPlayerMP p : onlineMembers(team.teamId())) {
                    if (!isProgressionPaused(p.getUniqueID())) {
                        claim(p, r, -1);
                    }
                }
                for (UUID member : Teams.get().membersOf(team.teamId())) {
                    if (isProgressionPaused(member) && engine.canClaim(team, member, r) && rewards.precheck(r, -1) == null) {
                        hold(team, member, r, -1);
                    }
                }
            }
        }
    }

    public RewardGranter.Result claim(EntityPlayerMP player, Reward reward, int choice) {
        TeamProgress team = progressOf(player);
        if (!engine.canClaim(team, player.getUniqueID(), reward)) {
            return RewardGranter.Result.FAILED;
        }
        RewardGranter.Result early = rewards.precheck(reward, choice);
        if (early != null) {
            return early;
        }
        if (isProgressionPaused(player.getUniqueID())) {
            hold(team, player.getUniqueID(), reward, choice);
            return RewardGranter.Result.QUEUED;
        }
        if (MinecraftForge.EVENT_BUS.post(new QuestEvents.RewardClaimPre(team.teamId(), player, reward))) {
            return RewardGranter.Result.FAILED;
        }
        RewardGranter.Delivery delivery = rewards.deliver(player, reward, choice);
        if (delivery.claimed()) {
            // Whatever of a table was not given is kept first, so that the claim never stands without it.
            if (delivery.result() == RewardGranter.Result.PARTIAL) {
                keepUngiven(player, team.teamId(), reward.id(), delivery.failures());
            }
            engine.claim(team, player.getUniqueID(), reward, System.currentTimeMillis());
            markDirty(team.teamId());
            if (claimBatch == 0) {
                // The items are in the inventory now; the claim must not be lost to a crash and offered again.
                save(team.teamId());
            }
        }
        return delivery.result();
    }

    /**
     * Keeps the parts of a reward that were not given, so that none of them disappears: the ones that may work later go in
     * the player's queue as they were rolled and are tried again with the rest; the ones that never can are reported. Parts
     * that were given are not in {@code failures} and never come back.
     */
    public void keepUngiven(EntityPlayerMP player, UUID teamId, String parentReward, List<RewardTables.Failure> failures) {
        int kept = 0;
        for (RewardTables.Failure f : failures) {
            if (f.retryable() && held.add(player.getUniqueID(), RewardQueue.Held.leaf(teamId, parentReward, RewardTables.freeze(f.leaf())))) {
                kept++;
                continue;
            }
            ReflibQuestsMod.LOGGER.error("A reward could not be given to {} and is not kept ({}): {} {} {}", player.getName(),
                    f.retryable() ? "their queue is full" : f.why(), f.leaf().id(), f.leaf().type(), f.leaf().params());
            QuestNet.sendToast(player, "Reward not given", "A reward of that table could not be given; the server log says which");
        }
        if (kept > 0) {
            QuestNet.sendToast(player, "Rewards held", kept + " reward(s) could not be given now and will be given later");
        }
    }

    /** Teams that had a reward carried to a member by a repeat; their held rewards are given at the end of the tick. */
    private final Set<UUID> carriedTeams = new HashSet<>();

    /**
     * A repeat found a teammate with a reward of the finished run unclaimed. It goes in that player's held rewards, which
     * are on disk before this returns, so the repeat can go ahead without taking it from them.
     */
    private boolean carryHeld(UUID teamId, UUID member, Reward reward) {
        if (!held.add(member, new RewardQueue.Held(teamId, reward.id(), -1))) {
            ReflibQuestsMod.LOGGER.warn("Player {} has too many held rewards; the repeat of a quest waits ({})", member, reward.id());
            return false;
        }
        carriedTeams.add(teamId);
        return true;
    }

    /** Marks the reward claimed and queues it for this player, so it can't be claimed twice while it waits. */
    private boolean hold(TeamProgress team, UUID player, Reward reward, int choice) {
        // Queued first: a reward that could not be queued is not marked claimed, so it stays claimable and nothing is lost.
        if (!held.add(player, new RewardQueue.Held(team.teamId(), reward.id(), choice))) {
            ReflibQuestsMod.LOGGER.warn("Player {} has too many held rewards; {} stays unclaimed", player, reward.id());
            return false;
        }
        engine.claim(team, player, reward, System.currentTimeMillis());
        markDirty(team.teamId());
        // The queue is already on disk, so the claim has to be too.
        save(team.teamId());
        return true;
    }

    /**
     * Gives a player what was held for them in the team they are in now. Rewards earned in another team stay queued.
     * Each entry is written to disk as being delivered before it is given and taken out after, so a crash in between is
     * found on the next start (see {@link RewardQueue}). One that cannot be given stays queued and is tried again later; of
     * a table of which only some parts were given, only the parts that were not stay.
     */
    public void deliverHeld(EntityPlayerMP player) {
        UUID id = player.getUniqueID();
        if (isProgressionPaused(id) || !player.isEntityAlive()) {
            return;
        }
        UUID teamId = teamIdOf(id);
        int given = 0;
        for (RewardQueue.Held entry : held.queued(id, teamId)) {
            // A command reward may have paused the player again.
            if (isProgressionPaused(id)) {
                break;
            }
            Reward parent = findReward(entry.reward());
            Reward reward = entry.leaf() != null ? RewardTables.thaw(entry.leaf()) : parent;
            if (reward == null) {
                // The quest or its reward was removed, or the kept part cannot be read; there is nothing to give.
                ReflibQuestsMod.LOGGER.warn("Dropping a held reward of {} for player {}: its definition is gone ({})", entry.reward(), id,
                        entry.leaf() != null ? entry.leaf() : "reward not in the book");
                held.remove(id, entry);
                continue;
            }
            TeamProgress team = progressOf(teamId);
            if (parent != null && engine.isBlocked(team, parent)) {
                continue;
            }
            // Written down as being delivered; if that cannot be written, nothing is given.
            RewardQueue.Held doing = held.begin(id, entry);
            if (doing == null) {
                continue;
            }
            RewardGranter.Delivery delivery;
            try {
                delivery = MinecraftForge.EVENT_BUS.post(new QuestEvents.RewardClaimPre(teamId, player, reward))
                        ? RewardGranter.Delivery.of(RewardGranter.Result.FAILED) : rewards.deliver(player, reward, entry.choice());
            } catch (RuntimeException ex) {
                ReflibQuestsMod.LOGGER.error("Giving a held reward {} to {} failed: {}", entry.reward(), id, ex.toString());
                delivery = RewardGranter.Delivery.of(RewardGranter.Result.FAILED);
            }
            switch (delivery.result()) {
                case GRANTED -> {
                    held.finish(id, doing);
                    given++;
                }
                case PARTIAL -> {
                    List<RewardQueue.Held> left = new java.util.ArrayList<>();
                    for (RewardTables.Failure f : delivery.failures()) {
                        if (f.retryable()) {
                            left.add(RewardQueue.Held.leaf(teamId, entry.reward(), RewardTables.freeze(f.leaf())));
                        } else {
                            ReflibQuestsMod.LOGGER.error("A held reward of {} for {} cannot be given ({}): {} {}", entry.reward(), id,
                                    f.why(), f.leaf().id(), f.leaf().type());
                        }
                    }
                    // One write: the entry out, what is left of it in.
                    held.replace(id, doing, left);
                    given++;
                }
                case NEEDS_CHOICE -> {
                    held.finish(id, doing);
                    if (entry.leaf() == null && parent != null) {
                        // The reward table changed while this waited; the player picks again.
                        engine.unclaim(team, id, parent);
                        markDirty(teamId);
                    }
                }
                default -> held.release(id, doing);
            }
        }
        if (given > 0) {
            QuestNet.sendToast(player, "Held rewards", given + " reward(s) delivered");
        }
    }

    /**
     * Run once when the server starts: held rewards found mid-delivery were interrupted by a crash or a kill. One that is
     * safe to give again goes back in the queue; one with effects beyond the player's inventory (a command, a custom
     * reward) is kept as in doubt and is neither run again nor dropped, unless {@code in_doubt_command_rewards} says to.
     */
    void recoverHeldRewards() {
        for (UUID player : held.playersWithEntries()) {
            for (RewardQueue.Held h : held.recover(player, this::safeToGiveAgain)) {
                ReflibQuestsMod.LOGGER.warn("Held reward {} of player {} was being delivered when the server stopped; it is {}",
                        h.reward(), player, safeToGiveAgain(h) ? "queued again" : "kept in doubt, not given again");
            }
            tags.unload(player);
        }
    }

    private boolean safeToGiveAgain(RewardQueue.Held h) {
        Reward r = h.leaf() != null ? RewardTables.thaw(h.leaf()) : findReward(h.reward());
        return r == null || QuestLimits.current().redeliverInDoubtNonIdempotent || !RewardTables.hasSideEffects(r, rewards::tableOf);
    }

    /** What an operator decides about a player's rewards left in doubt: give them again or let them go. */
    public int resolveInDoubt(UUID player, boolean giveAgain) {
        return held.resolveInDoubt(player, giveAgain);
    }

    public List<RewardQueue.Held> heldFor(UUID player) {
        return held.of(player);
    }

    public void deliverHeld(UUID teamId) {
        for (EntityPlayerMP p : onlineMembers(teamId)) {
            deliverHeld(p);
        }
    }

    /** Resets a quest and forgets the rewards of it that were still held. */
    List<ProgressEvent> resetQuest(TeamProgress team, String questId) {
        List<ProgressEvent> events = engine.resetQuest(team, questId);
        Quest q = book.quest(questId);
        if (q != null) {
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (Reward r : q.rewards) {
                ids.add(r.id());
            }
            held.cancel(team.teamId(), ids);
        }
        return events;
    }

    /** @return false when nothing has that id */
    boolean changeProgress(UUID teamId, ChangeProgress type, String id) {
        TeamProgress team = progressOf(teamId);
        ProgressEngine.Changed changed = engine.change(team, type, id, System.currentTimeMillis());
        if (changed == null) {
            return false;
        }
        held.cancel(teamId, changed.unclaimed());
        markDirty(teamId);
        apply(team, changed.events());
        return true;
    }

    boolean hasProgress(UUID teamId) {
        return teams.containsKey(teamId) || Files.exists(dataDir().toPath().resolve("team-" + teamId + ".snbt"));
    }

    /** Every team with progress, saved or loaded, and the teams of the players online. */
    java.util.Set<UUID> allTeams() {
        java.util.Set<UUID> out = new java.util.LinkedHashSet<>(teams.keySet());
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            out.add(teamIdOf(p.getUniqueID()));
        }
        String[] names = dataDir().list();
        if (names != null) {
            for (String name : names) {
                if (name.startsWith("team-") && name.endsWith(".snbt")) {
                    try {
                        out.add(UUID.fromString(name.substring(5, name.length() - 5)));
                    } catch (IllegalArgumentException ignored) {
                        // Not a team file.
                    }
                }
            }
        }
        return out;
    }

    public void tick(int serverTick) {
        flushSync();
        while (exporter == null && !deferredEdits.isEmpty()) {
            deferredEdits.poll().run().run();
        }
        flushTableSync();
        if (serverTick % 10 == 0) {
            checkEmergencyChanged();
        }
        if (serverTick % 600 == 0) {
            saveDirty();
        }
        if (serverTick % 20 == 0) {
            checkPermissions();
            long now = System.currentTimeMillis();
            for (TeamProgress team : new ArrayList<>(teams.values())) {
                apply(team, engine.tickRepeats(team, now));
                apply(team, engine.settleAll(team, now));
            }
            for (UUID carried : new ArrayList<>(carriedTeams)) {
                // The repeat and the held rewards must reach the disk together, or a crash would carry them twice.
                save(carried);
                deliverHeld(carried);
            }
            carriedTeams.clear();
        }
    }
}
