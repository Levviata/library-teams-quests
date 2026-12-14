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
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.model.TeamProgress;

public final class QuestCommand extends CommandBase {

    private static final List<String> PLAYER = List.of("list", "info", "check", "submit", "claim", "claimall");
    private static final List<String> ADMIN = List.of("complete", "reset", "reload", "lock", "blockrewards", "problems", "export", "delete_empty_reward_tables", "generate_chapter_with_all_items_in_game");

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
        return "/rquests <list|info <quest>|check <task>|submit <task>|claim <reward> [choice]|claimall>"
                + " (admin: complete|reset <quest|all> [player], reload, lock|blockrewards <true|false> [player], problems, export, delete_empty_reward_tables, generate_chapter_with_all_items_in_game)";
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
        if (args.length == 1) {
            List<String> all = new ArrayList<>(PLAYER);
            if (Permissions.isEditor(sender)) {
                all.addAll(ADMIN);
            }
            return getListOfStringsMatchingLastWord(args, all);
        }
        return List.of();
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
            say(sender, "§e" + (c.title.isEmpty() ? c.id : c.title) + "§r: " + done + "/" + shown);
            for (Quest q : c.quests) {
                if (QuestRules.isVisible(qs.book(), team, q)) {
                    String state = team.isCompleted(q.id) ? "§a[done]" : qs.engine().isLocked(team, q) ? "§8[locked]" : "§f[" + QuestRules.percent(team, q) + "%]";
                    say(sender, "  " + state + "§r " + (q.title.isEmpty() ? q.id : q.title) + " §7(" + q.id + ")");
                }
            }
        }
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
        say(sender, "§e" + (q.title.isEmpty() ? q.id : q.title) + "§r " + QuestRules.percent(team, q) + "%");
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
        report(sender, qs.claim(player, reward, choice, false), reward);
    }

    private void claimAll(QuestServer qs, EntityPlayerMP player, ICommandSender sender) {
        say(sender, qs.claimAll(player) + " reward(s) claimed.");
    }

    private void report(ICommandSender sender, RewardGranter.Result result, Reward reward) {
        switch (result) {
            case GRANTED:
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
            say(sender, sub + " = " + value + " for " + target.getName() + "'s team");
            return;
        }
        String questId = arg(args, 1);
        if (questId.equalsIgnoreCase("all")) {
            for (Quest cq : new ArrayList<>(qs.book().allQuests())) {
                if (sub.equals("complete")) {
                    qs.apply(team, qs.engine().forceComplete(team, cq.id, System.currentTimeMillis()));
                } else {
                    qs.apply(team, qs.engine().resetQuest(team, cq.id));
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
                    qs.apply(team, qs.engine().resetQuest(team, cq.id));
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
            qs.apply(team, qs.engine().resetQuest(team, questId));
        }
        say(sender, sub + " " + questId + " done for " + target.getName() + "'s team");
        ReflibQuestsMod.LOGGER.info("{} ran /rquests {} {}", sender.getName(), sub, questId);
    }
}
