/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;

import com.levviata.reflibquests.ReflibQuestsMod;
import com.levviata.reflibquests.model.ChangeProgress;
import com.levviata.reflibquests.net.QuestNet;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.model.TeamProgress;

public final class QuestCommand extends CommandBase {

    private static final List<String> PLAYER = List.of("list", "info", "check", "submit", "claim", "claimall", "open_book");
    private static final List<String> ADMIN = List.of("complete", "reset", "reload", "lock", "blockrewards", "problems", "export", "delete_empty_reward_tables", "generate_chapter_with_all_items_in_game",
            "editing_mode", "pause_progression", "change_progress", "clear_item_display_cache");

    @Override
    public String getName() {
        return "rquests";
    }

    @Override
    public List<String> getAliases() {
        return List.of("rq");
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/rquests <list|info <quest>|check <task>|submit <task>|claim <reward> [choice]|claimall|open_book [player] [quest]>"
                + " (admin: complete|reset <quest|all> [player], reload, lock|blockrewards <true|false> [player], problems, export, delete_empty_reward_tables, generate_chapter_with_all_items_in_game,"
                + " editing_mode|pause_progression [true|false] [player], change_progress <reset|reset_deps|complete|complete_deps> [player|*] [id],"
                + " clear_item_display_cache)";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
        return true;
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, net.minecraft.util.math.BlockPos pos) {
        boolean editor = Permissions.isEditor(sender);
        if (args.length == 1) {
            List<String> all = new ArrayList<>(PLAYER);
            if (editor) {
                all.addAll(ADMIN);
            }
            return getListOfStringsMatchingLastWord(args, all);
        }
        String sub = args[0].toLowerCase();
        if (sub.equals("open_book")) {
            QuestServer qs = QuestServer.get();
            if (args.length == 2 && editor) {
                return getListOfStringsMatchingLastWord(args, server.getOnlinePlayerNames());
            }
            if (args.length == 3 && qs != null) {
                List<String> ids = new ArrayList<>();
                for (Quest q : qs.book().allQuests()) {
                    ids.add(q.id);
                }
                return getListOfStringsMatchingLastWord(args, ids);
            }
        }
        if (!editor) {
            return List.of();
        }
        if (sub.equals("editing_mode") || sub.equals("pause_progression")) {
            if (args.length == 2) {
                return getListOfStringsMatchingLastWord(args, "true", "false");
            }
            if (args.length == 3) {
                return getListOfStringsMatchingLastWord(args, server.getOnlinePlayerNames());
            }
        }
        if (sub.equals("change_progress")) {
            if (args.length == 2) {
                return getListOfStringsMatchingLastWord(args, ChangeProgress.ids());
            }
            if (args.length == 3) {
                List<String> who = new ArrayList<>(List.of(server.getOnlinePlayerNames()));
                who.add("*");
                return getListOfStringsMatchingLastWord(args, who);
            }
            QuestServer qs = QuestServer.get();
            if (args.length == 4 && qs != null) {
                List<String> ids = new ArrayList<>();
                for (Chapter c : qs.book().chapters()) {
                    ids.add(c.id);
                }
                for (Quest q : qs.book().allQuests()) {
                    ids.add(q.id);
                }
                return getListOfStringsMatchingLastWord(args, ids);
            }
        }
        return List.of();
    }

    @Override
    public boolean isUsernameIndex(String[] args, int index) {
        if (args.length == 0) {
            return false;
        }
        return switch (args[0].toLowerCase()) {
            case "editing_mode", "pause_progression", "change_progress" -> index == 2;
            case "open_book" -> index == 1;
            default -> false;
        };
    }

    /** Success is shown as a toast; the console and command blocks have none, so they get a line. */
    private static void done(ICommandSender sender, String title, String text) {
        if (sender instanceof EntityPlayerMP player) {
            QuestNet.sendToast(player, title, text);
        } else {
            say(sender, title + ": " + text);
        }
    }

    private void editingMode(MinecraftServer server, QuestServer qs, ICommandSender sender, String[] args) throws CommandException {
        EntityPlayerMP target = args.length > 2 ? getPlayer(server, sender, args[2]) : getCommandSenderAsPlayer(sender);
        boolean on = args.length > 1 ? parseBoolean(args[1]) : !qs.isEditing(target);
        qs.setEditing(target, on);
        if (on && !qs.isEditing(target)) {
            say(sender, "Edit mode stayed off: " + target.getName() + " has no permission to edit quests.");
            return;
        }
        done(sender, on ? "Edit mode on" : "Edit mode off", target.getName());
    }

    private void pauseProgression(MinecraftServer server, QuestServer qs, ICommandSender sender, String[] args) throws CommandException {
        EntityPlayerMP target = args.length > 2 ? getPlayer(server, sender, args[2]) : getCommandSenderAsPlayer(sender);
        boolean paused = args.length > 1 ? parseBoolean(args[1]) : !qs.isProgressionPaused(target.getUniqueID());
        qs.setProgressionPaused(target, paused);
        done(sender, paused ? "Progression paused" : "Progression resumed", target.getName());
        ReflibQuestsMod.LOGGER.info("{} set progression paused to {} for {}", sender.getName(), paused, target.getName());
    }

    private void openBook(MinecraftServer server, QuestServer qs, ICommandSender sender, String[] args) throws CommandException {
        String playerName = args.length > 1 ? args[1] : null;
        String focus = args.length > 2 ? args[2] : "";
        // With one argument, anything that is not an online player or a selector is read as the quest.
        if (args.length == 2 && !args[1].startsWith("@") && server.getPlayerList().getPlayerByUsername(args[1]) == null
                && (qs.book().quest(args[1]) != null || qs.book().chapter(args[1]) != null)) {
            playerName = null;
            focus = args[1];
        }
        EntityPlayerMP target = playerName != null ? getPlayer(server, sender, playerName) : getCommandSenderAsPlayer(sender);
        if (target != sender && !Permissions.isEditor(sender)) {
            throw new CommandException("Only quest editors can open the book for someone else.");
        }
        if (!focus.isEmpty()) {
            Quest quest = qs.book().quest(focus);
            if (quest == null && qs.book().chapter(focus) == null) {
                throw new CommandException("Unknown quest " + focus);
            }
            if (quest != null && !qs.isEditing(target)) {
                TeamProgress team = qs.progressOf(target);
                if (!QuestRules.isVisible(qs.book(), team, quest) || !QuestRules.detailsVisible(qs.book(), team, quest)) {
                    throw new CommandException(target.getName() + " can't see that quest yet.");
                }
            }
        }
        QuestNet.openBook(target, focus);
    }

    private void changeProgress(MinecraftServer server, QuestServer qs, ICommandSender sender, String[] args) throws CommandException {
        ChangeProgress type = ChangeProgress.byId(arg(args, 1));
        if (type == null) {
            throw new WrongUsageException("/rquests change_progress <" + String.join("|", ChangeProgress.ids()) + "> [player|*] [id]");
        }
        String who = args.length > 2 ? args[2] : null;
        String id = args.length > 3 ? args[3] : "";
        java.util.Set<UUID> teams = new java.util.LinkedHashSet<>();
        if ("*".equals(who)) {
            teams.addAll(qs.allTeams());
        } else if (who == null) {
            teams.add(qs.teamIdOf(getCommandSenderAsPlayer(sender).getUniqueID()));
        } else if (who.startsWith("@") || server.getPlayerList().getPlayerByUsername(who) != null) {
            teams.add(qs.teamIdOf(getPlayer(server, sender, who).getUniqueID()));
        } else {
            // Someone offline, as long as their team has progress.
            com.mojang.authlib.GameProfile profile = server.getPlayerProfileCache().getGameProfileForUsername(who);
            UUID team = profile == null ? null : qs.teamIdOf(profile.getId());
            if (team == null || !qs.hasProgress(team)) {
                throw new CommandException("No quest progress for a player called " + who);
            }
            teams.add(team);
        }
        for (UUID team : teams) {
            if (!qs.changeProgress(team, type, id)) {
                throw new CommandException("Nothing has the id " + id);
            }
        }
        done(sender, "Progress changed", type.id() + " " + (id.isEmpty() ? "everything" : id) + " for " + teams.size() + " team(s)");
        ReflibQuestsMod.LOGGER.info("{} ran /rquests change_progress {}", sender.getName(), String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)));
    }

    private static void say(ICommandSender sender, String text) {
        sender.sendMessage(new TextComponentString(text));
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        QuestServer qs = QuestServer.get();
        if (qs == null) {
            throw new CommandException("Quests are not loaded");
        }
        if (args.length == 0) {
            throw new WrongUsageException(getUsage(sender));
        }
        String sub = args[0].toLowerCase();
        if (ADMIN.contains(sub) && !Permissions.isEditor(sender)) {
            throw new CommandException("You need permission level 2 or the reflibquests.editor permission for /rquests " + sub);
        }
        switch (sub) {
            case "editing_mode":
                editingMode(server, qs, sender, args);
                return;
            case "pause_progression":
                pauseProgression(server, qs, sender, args);
                return;
            case "open_book":
                openBook(server, qs, sender, args);
                return;
            case "change_progress":
                changeProgress(server, qs, sender, args);
                return;
            case "clear_item_display_cache":
                for (EntityPlayerMP player : server.getPlayerList().getPlayers()) {
                    QuestNet.clearDisplayCache(player);
                }
                done(sender, "Item display cache", "Cleared for everyone online");
                return;
            case "reload":
                qs.reload();
                say(sender, "Reloaded: " + qs.book().chapters().size() + " chapters, " + qs.book().allQuests().size() + " quests.");
                return;
            case "export":
                qs.saveNow(sender);
                return;
            case "problems":
                say(sender, qs.inertTasks().isEmpty() ? "No inert tasks." : qs.inertTasks().size() + " inert task(s):");
                for (int i = 0; i < Math.min(15, qs.inertTasks().size()); i++) {
                    say(sender, " - " + qs.inertTasks().get(i));
                }
                List<String> broken = qs.dependencyProblems();
                if (!broken.isEmpty()) {
                    say(sender, broken.size() + " dependency problem(s):");
                    for (int i = 0; i < Math.min(15, broken.size()); i++) {
                        say(sender, " - " + broken.get(i));
                    }
                }
                return;
            case "generate_chapter_with_all_items_in_game":
                say(sender, "Generated a chapter with " + qs.generateItemChapter() + " item quests.");
                return;
            case "delete_empty_reward_tables":
                deleteEmptyTables(qs, getCommandSenderAsPlayer(sender), sender);
                return;
            case "list":
                list(qs, getCommandSenderAsPlayer(sender), sender);
                return;
            case "info":
                info(qs, getCommandSenderAsPlayer(sender), sender, arg(args, 1));
                return;
            case "check":
                say(sender, qs.tracker().check(getCommandSenderAsPlayer(sender), arg(args, 1)));
                return;
            case "submit":
                say(sender, qs.tracker().submit(getCommandSenderAsPlayer(sender), arg(args, 1)));
                return;
            case "claim":
                claim(qs, getCommandSenderAsPlayer(sender), sender, arg(args, 1), args.length > 2 ? parseInt(args[2], 1) - 1 : -1);
                return;
            case "claimall":
                claimAll(qs, getCommandSenderAsPlayer(sender), sender);
                return;
            case "complete":
            case "reset":
            case "lock":
            case "blockrewards":
                admin(server, qs, sender, sub, args);
                return;
            default:
                throw new WrongUsageException(getUsage(sender));
        }
    }

    private static String arg(String[] args, int i) throws WrongUsageException {
        if (args.length <= i) {
            throw new WrongUsageException("Missing argument");
        }
        return args[i];
    }

    private void list(QuestServer qs, EntityPlayerMP player, ICommandSender sender) {
        TeamProgress team = qs.progressOf(player);
        for (Chapter c : qs.book().chapters()) {
            int done = 0;
            int shown = 0;
            for (Quest q : c.quests) {
                if (QuestRules.isVisible(qs.book(), team, q)) {
                    shown++;
                    if (team.isCompleted(q.id)) {
                        done++;
                    }
                }
            }
            String chapterName = title(qs, sender, "chapter." + c.id + ".title", c.title);
            say(sender, "§e" + (chapterName.isEmpty() ? c.id : chapterName) + "§r: " + done + "/" + shown);
            for (Quest q : c.quests) {
                if (QuestRules.isVisible(qs.book(), team, q)) {
                    String state = team.isCompleted(q.id) ? "§a[done]" : qs.engine().isLocked(team, q) ? "§8[locked]" : "§f[" + QuestRules.percent(team, q) + "%]";
                    String questName = title(qs, sender, "quest." + q.id + ".title", q.title);
                    say(sender, "  " + state + "§r " + (questName.isEmpty() ? q.id : questName) + " §7(" + q.id + ")");
                }
            }
        }
    }

    private static String title(QuestServer qs, ICommandSender sender, String key, String fallback) {
        return sender instanceof EntityPlayerMP p ? qs.textFor(p, key, fallback) : fallback;
    }

    private void info(QuestServer qs, EntityPlayerMP player, ICommandSender sender, String id) {
        Quest q = qs.book().quest(id);
        if (q == null) {
            say(sender, "Unknown quest '" + id + "'.");
            return;
        }
        TeamProgress team = qs.progressOf(player);
        if (!QuestRules.isVisible(qs.book(), team, q)) {
            say(sender, "Unknown quest '" + id + "'.");
            return;
        }
        String name = title(qs, player, "quest." + q.id + ".title", q.title);
        say(sender, "§e" + (name.isEmpty() ? q.id : name) + "§r " + QuestRules.percent(team, q) + "%");
        if (!QuestRules.detailsVisible(qs.book(), team, q)) {
            say(sender, "  (details hidden until this quest is available)");
            return;
        }
        for (String line : q.description) {
            say(sender, "  " + line);
        }
        for (Task t : q.tasks) {
            say(sender, "  task " + t.id() + " [" + t.type() + "]: " + team.taskProgress(t.id()) + "/" + t.maxProgress());
        }
        for (Reward r : q.rewards) {
            say(sender, "  reward " + r.id() + " [" + r.type() + "]" + (team.isClaimed(r.id(), player.getUniqueID()) ? " claimed" : qs.engine().canClaim(team, player.getUniqueID(), r) ? " ready" : ""));
        }
    }

    private void claim(QuestServer qs, EntityPlayerMP player, ICommandSender sender, String rewardId, int choice) {
        Reward reward = findReward(qs, rewardId);
        if (reward == null) {
            say(sender, "Unknown reward '" + rewardId + "'.");
            return;
        }
        report(sender, qs.claim(player, reward, choice), reward);
    }

    private void claimAll(QuestServer qs, EntityPlayerMP player, ICommandSender sender) {
        int count = qs.claimAll(player);
        if (count > 0 && qs.isProgressionPaused(player.getUniqueID())) {
            done(sender, "Rewards held", count + " reward(s) wait until your progression is unpaused");
            return;
        }
        say(sender, count + " reward(s) claimed.");
    }

    private void report(ICommandSender sender, RewardGranter.Result result, Reward reward) {
        switch (result) {
            case GRANTED:
                break;
            case QUEUED:
                done(sender, "Reward held", "You get it when your progression is unpaused");
                break;
            case NEEDS_CHOICE:
                say(sender, "Choose one: /rquests claim " + reward.id() + " <number>");
                break;
            case UNSUPPORTED:
                say(sender, "This reward type isn't supported yet (" + reward.type() + ") so it stays unclaimed.");
                break;
            default:
                say(sender, "You can't claim that reward right now.");
        }
    }

    private static Reward findReward(QuestServer qs, String id) {
        for (Quest q : qs.book().allQuests()) {
            for (Reward r : q.rewards) {
                if (r.id().equals(id)) {
                    return r;
                }
            }
        }
        return null;
    }

    private void deleteEmptyTables(QuestServer qs, EntityPlayerMP player, ICommandSender sender) {
        int deleted = 0;
        int kept = 0;
        for (com.levviata.reflibquests.model.Definitions.RewardTable t : new ArrayList<>(qs.book().tables().values())) {
            if (!t.entries.isEmpty()) {
                continue;
            }
            qs.handleEdit(player, "delete_table", com.levviata.reflib.api.data.Snbt.printCompact(com.levviata.reflib.api.data.DataNode.Compound.empty().with("id", t.id)));
            if (qs.book().tables().containsKey(t.id)) {
                kept++;
            } else {
                deleted++;
            }
        }
        say(sender, "Deleted " + deleted + " empty reward table(s)" + (kept > 0 ? "; " + kept + " empty one(s) are still used by a quest and were kept." : "."));
    }

    private void admin(MinecraftServer server, QuestServer qs, ICommandSender sender, String sub, String[] args) throws CommandException {
        boolean isFlag = sub.equals("lock") || sub.equals("blockrewards");
        String targetName = args.length > 2 ? args[2] : null;
        EntityPlayerMP target = targetName != null ? getPlayer(server, sender, targetName) : getCommandSenderAsPlayer(sender);
        TeamProgress team = qs.progressOf(target);
        UUID teamId = team.teamId();
        if (isFlag) {
            boolean value = parseBoolean(arg(args, 1));
            if (sub.equals("lock")) {
                team.setLocked(value);
            } else {
                team.setRewardsBlocked(value);
            }
            qs.markDirty(teamId);
            if (!value && sub.equals("blockrewards")) {
                qs.deliverHeld(teamId);
            }
            say(sender, sub + " = " + value + " for " + target.getName() + "'s team");
            return;
        }
        String questId = arg(args, 1);
        if (questId.equalsIgnoreCase("all")) {
            for (Quest cq : new ArrayList<>(qs.book().allQuests())) {
                if (sub.equals("complete")) {
                    qs.apply(team, qs.engine().forceComplete(team, cq.id, System.currentTimeMillis()));
                } else {
                    qs.apply(team, qs.resetQuest(team, cq.id));
                }
            }
            say(sender, sub + " all quests done for " + target.getName() + "'s team");
            ReflibQuestsMod.LOGGER.info("{} ran /rquests {} on every quest", sender.getName(), sub);
            return;
        }
        com.levviata.reflibquests.model.Definitions.Chapter wholeChapter = qs.book().chapter(questId);
        if (qs.book().quest(questId) == null && wholeChapter != null) {

            for (com.levviata.reflibquests.model.Definitions.Quest cq : new java.util.ArrayList<>(wholeChapter.quests)) {
                if (sub.equals("complete")) {
                    qs.apply(team, qs.engine().forceComplete(team, cq.id, System.currentTimeMillis()));
                } else {
                    qs.apply(team, qs.resetQuest(team, cq.id));
                }
            }
            say(sender, sub + " chapter " + questId + " done for " + target.getName() + "'s team");
            ReflibQuestsMod.LOGGER.info("{} ran /rquests {} on chapter {}", sender.getName(), sub, questId);
            return;
        }
        if (qs.book().quest(questId) == null) {
            throw new CommandException("Unknown quest " + questId);
        }
        if (sub.equals("complete")) {
            qs.apply(team, qs.engine().forceComplete(team, questId, System.currentTimeMillis()));
        } else {
            qs.apply(team, qs.resetQuest(team, questId));
        }
        say(sender, sub + " " + questId + " done for " + target.getName() + "'s team");
        ReflibQuestsMod.LOGGER.info("{} ran /rquests {} {}", sender.getName(), sub, questId);
    }
}
