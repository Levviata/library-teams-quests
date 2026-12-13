/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.ChapterGroup;
import com.levviata.reflibquests.model.Definitions.ProgressionMode;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.WeightedReward;

public final class QuestBook {

    public DataNode.Compound settings = DataNode.Compound.empty();
    /** The quest book themes found in the book's themes folder, by name: not saved with the quests, filled in by the server and sent to clients. */
    public java.util.Map<String, String> themeFiles = new java.util.TreeMap<>();
    public ProgressionMode progressionMode = ProgressionMode.LINEAR;
    public String fallbackLocale = "en_us";
    /** The setting that holds the editing language: not an FTB Quests key, so it is left out when a book is read there. */
    public static final String EDITING_LOCALE_KEY = "reflib_editing_locale";
    /**
     * Lang keys (see {@link LangKeys}) whose text has no translation in the editing language although the fallback language
     * has one, each with the text it had when it was flagged. Such text is shown as it is but never saved into the editing
     * language. Clients only use the keys.
     */
    public final Map<String, String> untranslated = new LinkedHashMap<>();

    private final List<ChapterGroup> groups = new ArrayList<>();
    private final List<Chapter> chapters = new ArrayList<>();
    private final Map<String, RewardTable> tables = new LinkedHashMap<>();

    private final Map<String, Map<String, DataNode>> translations = new LinkedHashMap<>();

    private final Map<String, Quest> questIndex = new LinkedHashMap<>();
    private final Map<String, Task> taskIndex = new LinkedHashMap<>();
    private final Map<String, Quest> taskOwner = new LinkedHashMap<>();
    private final Map<String, Chapter> questChapter = new LinkedHashMap<>();

    public List<ChapterGroup> groups() {
        return groups;
    }

    public List<Chapter> chapters() {
        return chapters;
    }

    public Map<String, RewardTable> tables() {
        return tables;
    }

    public Map<String, Map<String, DataNode>> translations() {
        return translations;
    }

    /** The language the quest text is shown and saved in; the fallback language unless the book says otherwise. */
    public String editingLocale() {
        String own = settings.getString(EDITING_LOCALE_KEY, "");
        return own.isBlank() ? fallbackLocale : own;
    }

    public void reindex() {
        chapters.sort(Comparator.<Chapter>comparingInt(c -> c.order).thenComparing(c -> c.id));
        questIndex.clear();
        taskIndex.clear();
        taskOwner.clear();
        questChapter.clear();
        for (Chapter c : chapters) {
            for (Quest q : c.quests) {
                questIndex.putIfAbsent(q.id, q);
                questChapter.putIfAbsent(q.id, c);
                for (Task t : q.tasks) {
                    taskIndex.putIfAbsent(t.id(), t);
                    taskOwner.putIfAbsent(t.id(), q);
                }
            }
        }
        ImageDepth.upgrade(this);
    }

    public Quest quest(String id) {
        return questIndex.get(id);
    }

    public Task task(String id) {
        return taskIndex.get(id);
    }

    /** A reward by id, whether it belongs to a quest or is an entry of a reward table. Null when there is none. */
    public Reward reward(String id) {
        for (Chapter c : chapters) {
            for (Quest q : c.quests) {
                for (Reward r : q.rewards) {
                    if (r.id().equals(id)) {
                        return r;
                    }
                }
            }
        }
        WeightedReward entry = tableEntry(id);
        return entry == null ? null : entry.reward();
    }

    /** The entry of a reward table that holds this reward id, with its weight. Null when no table has it. */
    public WeightedReward tableEntry(String rewardId) {
        for (RewardTable t : tables().values()) {
            for (WeightedReward w : t.entries) {
                if (w.reward().id().equals(rewardId)) {
                    return w;
                }
            }
        }
        return null;
    }

    public Quest questOfTask(String taskId) {
        return taskOwner.get(taskId);
    }

    public Chapter chapterOf(String questId) {
        return questChapter.get(questId);
    }

    public Chapter chapter(String id) {
        for (Chapter c : chapters) {
            if (c.id.equals(id)) {
                return c;
            }
        }
        return null;
    }

    public List<Quest> allQuests() {
        return Collections.unmodifiableList(new ArrayList<>(questIndex.values()));
    }

    public ProgressionMode effectiveMode(Quest q) {
        if (q.progressionMode != ProgressionMode.DEFAULT) {
            return q.progressionMode;
        }
        Chapter c = chapterOf(q.id);
        if (c != null && c.progressionMode != ProgressionMode.DEFAULT) {
            return c.progressionMode;
        }
        return progressionMode == ProgressionMode.DEFAULT ? ProgressionMode.LINEAR : progressionMode;
    }
}
