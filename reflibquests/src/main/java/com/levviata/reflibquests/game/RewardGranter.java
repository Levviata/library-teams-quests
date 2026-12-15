/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.Random;

import net.minecraft.advancements.Advancement;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.api.QuestEvents;
import com.levviata.reflibquests.io.Ids;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;

public final class RewardGranter {

    /**
     * {@code PARTIAL}: a table reward of which some parts were given and some were not. The parts that were given are not
     * to be given again; {@link Delivery#failures()} says what is left.
     */
    public enum Result { GRANTED, NEEDS_CHOICE, UNSUPPORTED, FAILED, QUEUED, PARTIAL }

    /** What giving a reward came to, and for a table that fell short, the parts that were not given. */
    public record Delivery(Result result, java.util.List<RewardTables.Failure> failures) {
        public static Delivery of(Result result) {
            return new Delivery(result, java.util.List.of());
        }

        /** Whether the reward counts as given: all of it, or part of it with the rest kept for later. */
        public boolean claimed() {
            return result == Result.GRANTED || result == Result.PARTIAL;
        }
    }

    private static final Random RANDOM = new Random();

    private final QuestServer quests;

    RewardGranter(QuestServer quests) {
        this.quests = quests;
    }

    public Result grant(EntityPlayerMP player, Reward reward, int choice) {
        return deliver(player, reward, choice).result();
    }

    /**
     * Gives a reward. A single reward is given or it is not. A table is given leaf by leaf and every leaf has its own
     * outcome: the result is {@code GRANTED} when all were given, {@code PARTIAL} when some were not (and the ones that
     * were stay given), and {@code FAILED} when nothing was given, in which case nothing has changed.
     */
    public Delivery deliver(EntityPlayerMP player, Reward reward, int choice) {
        if (!RewardTables.isTable(reward.type())) {
            return Delivery.of(grantOne(player, reward));
        }
        return fromReport(RewardTables.grant(new Leaves(player), reward, choice, RANDOM));
    }

    private static Delivery fromReport(RewardTables.Report report) {
        return switch (report.status()) {
            case GRANTED -> Delivery.of(Result.GRANTED);
            case NEEDS_CHOICE -> Delivery.of(Result.NEEDS_CHOICE);
            case PARTIAL -> new Delivery(Result.PARTIAL, report.failures());
            case FAILED -> new Delivery(Result.FAILED, report.failures());
        };
    }

    /** One single (not table) reward. */
    private Result grantOne(EntityPlayerMP player, Reward reward) {
        DataNode.Compound p = reward.params();
        switch (reward.type()) {
            case "item": {
                ItemResolver.Resolved r = ItemResolver.resolve(p.get("item"), quests.idMap());
                if (r == null) {
                    return Result.UNSUPPORTED;
                }
                ItemStack probe = r.toStack(1);
                int count = RewardMath.itemCount(com.levviata.reflibquests.model.Definitions.Task.itemCount(p),
                        p.getInt("random_bonus", 0), QuestLimits.current().maxItemRewardCount,
                        Math.max(1, probe.getMaxStackSize()), RANDOM);
                ItemStack stack = r.toStack(count);
                boolean onlyOne = p.getBool("only_one", false);

                if (onlyOne && carries(player, stack)) {
                    return Result.GRANTED;
                }
                QuestEvents.RewardItemGrant event = new QuestEvents.RewardItemGrant(quests.teamIdOf(player.getUniqueID()), player, reward,
                        stack.copy());
                if (MinecraftForge.EVENT_BUS.post(event)) {
                    return Result.FAILED;
                }
                ItemStack given = event.getStack();
                if (given.isEmpty()) {
                    return Result.GRANTED;
                }
                boolean changed = given.getItem() != stack.getItem() || given.getMetadata() != stack.getMetadata();
                if (onlyOne && changed && carries(player, given)) {
                    return Result.GRANTED;
                }
                give(player, given);
                return Result.GRANTED;
            }
            case "xp":
                player.addExperience(Math.max(1, p.getInt("xp", 1)));
                return Result.GRANTED;
            case "xp_levels":
                player.addExperienceLevel(Math.max(1, p.getInt("xp_levels", 1)));
                return Result.GRANTED;
            case "command":
                return runCommand(player, p) ? Result.GRANTED : Result.FAILED;
            case "toast":
                com.levviata.reflibquests.net.QuestNet.sendToast(player, p.getString("title", "").isEmpty() ? "Quest" : p.getString("title", ""),
                        p.getString("description", ""));
                return Result.GRANTED;
            case "advancement": {
                MinecraftServer server = player.getServer();
                Advancement adv = server == null ? null
                        : server.getAdvancementManager().getAdvancement(new ResourceLocation(p.getString("advancement", "")));
                if (adv == null) {
                    return Result.FAILED;
                }
                java.util.List<String> criteria = com.levviata.reflibquests.model.Criteria.of(p);
                if (criteria.isEmpty()) {
                    for (String c : player.getAdvancements().getProgress(adv).getRemaningCriteria()) {
                        player.getAdvancements().grantCriterion(adv, c);
                    }
                } else {
                    for (String c : criteria) {
                        player.getAdvancements().grantCriterion(adv, c);
                    }
                }
                return Result.GRANTED;
            }
            case "gamestage": {

                String stage = p.getString("stage", "");
                if (stage.isEmpty()) {
                    return Result.FAILED;
                }
                return Stages.set(player, stage, p.getBool("remove", false)) ? Result.GRANTED : Result.FAILED;
            }
            case "custom":
                MinecraftForge.EVENT_BUS.post(new QuestEvents.CustomReward(quests.teamIdOf(player.getUniqueID()), player, reward.id()));
                return Result.GRANTED;
            case "random":
            case "loot":
            case "all_table":
            case "choice":
                return deliver(player, reward, -1).result();
            default:
                return Result.UNSUPPORTED;
        }
    }

    /** Lets the table walker give single rewards, one failing reward never taking the others down with it. */
    private final class Leaves implements RewardTables.Backend {
        private final EntityPlayerMP player;

        Leaves(EntityPlayerMP player) {
            this.player = player;
        }

        @Override
        public RewardTable table(Reward tableReward) {
            return quests.book().tables().get(Ids.tableId(tableReward.params()));
        }

        @Override
        public RewardTables.Outcome grantLeaf(Reward leaf) {
            try {
                return switch (grantOne(player, leaf)) {
                    case GRANTED -> RewardTables.Outcome.GRANTED;
                    case UNSUPPORTED -> RewardTables.Outcome.UNSUPPORTED;
                    case NEEDS_CHOICE -> RewardTables.Outcome.NEEDS_CHOICE;
                    default -> RewardTables.Outcome.FAILED;
                };
            } catch (RuntimeException ex) {
                com.levviata.reflibquests.ReflibQuestsMod.LOGGER.error("Reward {} ({}) failed: {}", leaf.id(), leaf.type(), ex.toString());
                return RewardTables.Outcome.FAILED;
            }
        }
    }

    /**
     * What a claim already knows before anything is given: {@code FAILED} when the reward's table is missing and
     * {@code NEEDS_CHOICE} when a choice reward has no valid choice yet, otherwise null.
     */
    Result precheck(Reward reward, int choice) {
        switch (reward.type()) {
            case "random":
            case "loot":
            case "all_table":
            case "choice": {
                RewardTable table = quests.book().tables().get(Ids.tableId(reward.params()));
                if (table == null) {
                    return Result.FAILED;
                }
                return reward.type().equals("choice") && (choice < 0 || choice >= table.entries.size()) ? Result.NEEDS_CHOICE : null;
            }
            default:
                return null;
        }
    }

    /** Opens a loot table the way a crate does. What could not be given is in the result, for the caller to keep. */
    public Delivery openCrate(EntityPlayerMP player, RewardTable table) {
        return fromReport(RewardTables.openCrate(new Leaves(player), table, RANDOM));
    }

    /** The table a table-type reward points to, for deciding whether giving it again could do harm. */
    RewardTable tableOf(Reward reward) {
        return quests.book().tables().get(Ids.tableId(reward.params()));
    }

    private static boolean carries(EntityPlayerMP player, ItemStack wanted) {
        for (java.util.List<ItemStack> inv : java.util.List.of(player.inventory.mainInventory, player.inventory.armorInventory,
                player.inventory.offHandInventory)) {
            for (ItemStack s : inv) {
                if (!s.isEmpty() && s.getItem() == wanted.getItem() && s.getMetadata() == wanted.getMetadata()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Gives the stack in pieces the size the item stacks to, so that no stack bigger than the game allows is made. */
    private static void give(EntityPlayerMP player, ItemStack stack) {
        int left = stack.getCount();
        int piece = Math.max(1, stack.getMaxStackSize());
        // The count is bounded by the caller, but an event may have replaced the stack: bound it here too.
        left = Math.min(left, piece * RewardMath.MAX_STACKS);
        while (left > 0) {
            ItemStack part = stack.copy();
            part.setCount(Math.min(piece, left));
            left -= part.getCount();
            if (!player.addItemStackToInventory(part)) {
                player.dropItem(part, false);
            }
        }
    }

    /** @return false when there was no server to run the command on */
    private boolean runCommand(EntityPlayerMP player, DataNode.Compound p) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        String command = p.getString("command", "").replace("@p", player.getName());
        int level = Math.max(0, Math.min(4, p.getInt("permission_level", 0)));
        boolean silent = p.getBool("silent", false);
        server.getCommandManager().executeCommand(new RewardSender(server, player, level, silent), command);
        String feedback = p.getString("feedback_message", "");
        if (!feedback.isEmpty()) {
            player.sendMessage(new TextComponentString(feedback));
        }
        return true;
    }

    private static final class RewardSender implements ICommandSender {
        private final MinecraftServer server;
        private final EntityPlayerMP player;
        private final int level;
        private final boolean silent;

        RewardSender(MinecraftServer server, EntityPlayerMP player, int level, boolean silent) {
            this.server = server;
            this.player = player;
            this.level = level;
            this.silent = silent;
        }

        @Override
        public String getName() {
            return "Quest reward";
        }

        @Override
        public boolean canUseCommand(int permLevel, String commandName) {
            return permLevel <= level;
        }

        @Override
        public World getEntityWorld() {
            return player.world;
        }

        @Override
        public MinecraftServer getServer() {
            return server;
        }

        @Override
        public BlockPos getPosition() {
            return player.getPosition();
        }

        @Override
        public net.minecraft.entity.Entity getCommandSenderEntity() {
            return player;
        }

        @Override
        public boolean sendCommandFeedback() {
            return !silent;
        }

        @Override
        public void sendMessage(ITextComponent component) {
            if (!silent) {
                player.sendMessage(component);
            }
        }
    }
}
