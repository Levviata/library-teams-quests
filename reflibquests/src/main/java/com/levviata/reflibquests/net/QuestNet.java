/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.net;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.PacketBuffer;
import net.minecraftforge.fml.relauncher.Side;

import com.levviata.reflib.api.net.ReflibChannel;
import com.levviata.reflib.api.net.ReflibMessage;
import com.levviata.reflibquests.client.ClientQuests;
import com.levviata.reflibquests.game.QuestLimits;
import com.levviata.reflibquests.game.QuestServer;

public final class QuestNet {

    private static ReflibChannel channel;

    private QuestNet() {}

    public static synchronized void init() {
        if (channel != null) {
            return;
        }
        QuestLimits.use(QuestLimits.load(new java.io.File(net.minecraftforge.fml.common.Loader.instance().getConfigDir(), "reflibquests")));
        channel = ReflibChannel.create("reflibquests", "1")
                .register(SyncBook.class, Side.CLIENT, (m, c) -> ClientQuests.onBook(m.data))
                .register(SyncProgress.class, Side.CLIENT, (m, c) -> ClientQuests.onProgress(m.data))
                .register(OpenBook.class, Side.CLIENT, (m, c) -> com.levviata.reflibquests.client.ClientBootstrap.requestOpen(m.focus))
                .register(SyncPaused.class, Side.CLIENT, (m, c) -> com.levviata.reflibquests.client.ClientBootstrap.setProgressionPaused(m.paused))
                .register(ClearDisplayCache.class, Side.CLIENT, (m, c) -> com.levviata.reflibquests.client.ClientBootstrap.clearDisplayCache())
                .register(ClaimReward.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleClaim(c.sender(), m.rewardId, m.choice);
                    }
                }, limit("claim_reward"))
                .register(CheckTask.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleCheck(c.sender(), m.taskId);
                    }
                }, limit("check_task"))
                .register(SubmitTask.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleSubmit(c.sender(), m.taskId, m.entry);
                    }
                }, limit("submit_task"))
                .register(ClaimAll.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleClaimAll(c.sender());
                    }
                }, limit("claim_all"))
                .register(TogglePin.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleTogglePin(c.sender(), m.questId);
                    }
                }, limit("toggle_pin"))
                .register(SyncPins.class, Side.CLIENT, (m, c) -> ClientQuests.onPins(m.ids))
                .register(ClaimEmergency.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleClaimEmergency(c.sender(), m.indices);
                    }
                }, limit("claim_emergency"))
                .register(SyncEmergency.class, Side.CLIENT, (m, c) -> ClientQuests.onEmergency(m.remaining, m.message))
                .register(OpenScreenConfig.class, Side.CLIENT, (m, c) -> com.levviata.reflibquests.client.TaskScreenClient.openConfig(m.pos))
                .register(SaveScreenConfig.class, Side.SERVER, (m, c) -> {
                    if (c.sender() == null) {
                        return;
                    }
                    net.minecraft.util.math.BlockPos pos = net.minecraft.util.math.BlockPos.fromLong(m.pos);
                    if (c.sender().world.isBlockLoaded(pos)
                            && c.sender().world.getTileEntity(pos) instanceof com.levviata.reflibquests.screen.TileTaskScreen screen) {
                        screen.configure(c.sender(), m.settings);
                    }
                }, limit("save_screen_config"))
                .register(EditAction.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleEdit(c.sender(), m.op, m.args);
                    }
                }, limit("edit"))
                .register(ShowToast.class, Side.CLIENT, (m, c) -> com.levviata.reflibquests.client.ClientBootstrap.showToast(m.title, m.text))
                .register(SyncPerms.class, Side.CLIENT, (m, c) -> ClientQuests.onPerms(m.canEdit, m.editing, m.refused))
                .register(SyncHistory.class, Side.CLIENT, (m, c) -> ClientQuests.onHistory(m.undo, m.redo, m.undoLabel, m.redoLabel))
                .register(SaveResult.class, Side.CLIENT, (m, c) -> ClientQuests.onSaveResult(m.ok, m.detail))
                .register(ClientLanguage.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleLanguage(c.sender(), m.locale, m.fallback);
                    }
                }, limit("language"))
                .register(RequestAdvancements.class, Side.SERVER, (m, c) -> {
                    QuestServer qs = QuestServer.get();
                    if (qs != null && c.sender() != null) {
                        qs.handleAdvancementRequest(c.sender());
                    }
                }, limit("advancements"))
                .register(SyncAdvancements.class, Side.CLIENT, (m, c) -> com.levviata.reflibquests.client.ClientAdvancements.onList(m.data));
    }

    /** What a kind of request may cost the server; the values come from limits.properties. */
    private static com.levviata.reflib.api.net.MessageLimit limit(String kind) {
        QuestLimits.Rate r = QuestLimits.current().rate(kind);
        com.levviata.reflib.api.net.MessageLimit l = r.expensive()
                ? com.levviata.reflib.api.net.MessageLimit.costly() : com.levviata.reflib.api.net.MessageLimit.ordinary();
        return l.maxBytes(r.maxBytes()).rate(r.burst(), r.perSecond());
    }

    public static void openScreenConfig(EntityPlayerMP player, net.minecraft.util.math.BlockPos pos) {
        channel.sendTo(new OpenScreenConfig(pos.toLong()), player);
    }

    public static void saveScreenConfig(net.minecraft.util.math.BlockPos pos, net.minecraft.nbt.NBTTagCompound settings) {
        channel.sendToServer(new SaveScreenConfig(pos.toLong(), settings));
    }

    public static final class OpenScreenConfig implements ReflibMessage {
        long pos;

        public OpenScreenConfig() {}

        OpenScreenConfig(long pos) {
            this.pos = pos;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeLong(pos);
        }

        @Override
        public void read(PacketBuffer buf) {
            pos = buf.readLong();
        }
    }

    public static final class SaveScreenConfig implements ReflibMessage {
        long pos;
        net.minecraft.nbt.NBTTagCompound settings = new net.minecraft.nbt.NBTTagCompound();

        public SaveScreenConfig() {}

        SaveScreenConfig(long pos, net.minecraft.nbt.NBTTagCompound settings) {
            this.pos = pos;
            this.settings = settings;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeLong(pos);
            net.minecraftforge.fml.common.network.ByteBufUtils.writeTag(buf, settings);
        }

        @Override
        public void read(PacketBuffer buf) {
            pos = buf.readLong();
            net.minecraft.nbt.NBTTagCompound tag = net.minecraftforge.fml.common.network.ByteBufUtils.readTag(buf);
            settings = tag == null ? new net.minecraft.nbt.NBTTagCompound() : tag;
        }
    }

    public static void sendSaveResult(EntityPlayerMP player, boolean ok, String detail) {
        channel.sendTo(new SaveResult(ok, detail.length() > 1000 ? detail.substring(0, 1000) : detail), player);
    }

    /** How a save of the quest files went: the folder written, or what went wrong. */
    public static final class SaveResult implements ReflibMessage {
        boolean ok;
        String detail = "";

        public SaveResult() {}

        SaveResult(boolean ok, String detail) {
            this.ok = ok;
            this.detail = detail;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeBoolean(ok);
            buf.writeString(detail);
        }

        @Override
        public void read(PacketBuffer buf) {
            ok = buf.readBoolean();
            detail = buf.readString(1000);
        }
    }

    /** Opens the book on the player's client, at a quest or chapter when {@code focus} names one. */
    public static void openBook(EntityPlayerMP player, String focus) {
        channel.sendTo(new OpenBook(focus), player);
    }

    public static final class OpenBook implements ReflibMessage {
        String focus = "";

        public OpenBook() {}

        OpenBook(String focus) {
            this.focus = focus;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(focus);
        }

        @Override
        public void read(PacketBuffer buf) {
            focus = buf.readString(256);
        }
    }

    public static void sendPaused(EntityPlayerMP player, boolean paused) {
        channel.sendTo(new SyncPaused(paused), player);
    }

    public static final class SyncPaused implements ReflibMessage {
        boolean paused;

        public SyncPaused() {}

        SyncPaused(boolean paused) {
            this.paused = paused;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeBoolean(paused);
        }

        @Override
        public void read(PacketBuffer buf) {
            paused = buf.readBoolean();
        }
    }

    public static void clearDisplayCache(EntityPlayerMP player) {
        channel.sendTo(new ClearDisplayCache(), player);
    }

    public static final class ClearDisplayCache implements ReflibMessage {
        public ClearDisplayCache() {}

        @Override
        public void write(PacketBuffer buf) {}

        @Override
        public void read(PacketBuffer buf) {}
    }

    public static void sendToast(EntityPlayerMP player, String title, String text) {
        channel.sendTo(new ShowToast(title, text), player);
    }

    public static final class ShowToast implements ReflibMessage {
        String title = "";
        String text = "";

        public ShowToast() {}

        ShowToast(String title, String text) {
            this.title = title;
            this.text = text;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(title);
            buf.writeString(text);
        }

        @Override
        public void read(PacketBuffer buf) {
            title = buf.readString(256);
            text = buf.readString(1024);
        }
    }

    public static void sendHistory(EntityPlayerMP player, int undo, int redo, String undoLabel, String redoLabel) {
        channel.sendTo(new SyncHistory(undo, redo, undoLabel, redoLabel), player);
    }

    public static final class SyncHistory implements ReflibMessage {
        int undo;
        int redo;
        String undoLabel = "";
        String redoLabel = "";

        public SyncHistory() {}

        SyncHistory(int undo, int redo, String undoLabel, String redoLabel) {
            this.undo = undo;
            this.redo = redo;
            this.undoLabel = undoLabel;
            this.redoLabel = redoLabel;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(undo);
            buf.writeVarInt(redo);
            buf.writeString(undoLabel);
            buf.writeString(redoLabel);
        }

        @Override
        public void read(PacketBuffer buf) {
            undo = buf.readVarInt();
            redo = buf.readVarInt();
            undoLabel = buf.readString(256);
            redoLabel = buf.readString(256);
        }
    }

    public static void sendBook(EntityPlayerMP player, byte[] packed) {
        channel.sendTo(new SyncBook(packed), player);
    }

    public static void sendProgress(EntityPlayerMP player, byte[] packed) {
        channel.sendTo(new SyncProgress(packed), player);
    }

    public static void language(String locale, String fallback) {
        channel.sendToServer(new ClientLanguage(locale, fallback));
    }

    public static void requestAdvancements() {
        channel.sendToServer(new RequestAdvancements());
    }

    public static void sendAdvancements(EntityPlayerMP player, byte[] packed) {
        channel.sendTo(new SyncAdvancements(packed), player);
    }

    public static void claim(String rewardId, int choice) {
        channel.sendToServer(new ClaimReward(rewardId, choice));
    }

    public static void check(String taskId) {
        channel.sendToServer(new CheckTask(taskId));
    }

    public static void submit(String taskId) {
        channel.sendToServer(new SubmitTask(taskId, -1));
    }

    /** Hands in only one Item List entry of the task. */
    public static void submitEntry(String taskId, int entry) {
        channel.sendToServer(new SubmitTask(taskId, entry));
    }

    public static void claimAll() {
        channel.sendToServer(new ClaimAll());
    }

    public static void edit(String op, com.levviata.reflib.api.data.DataNode.Compound args) {
        channel.sendToServer(new EditAction(op, com.levviata.reflib.api.data.Snbt.printCompact(args)));
    }

    public static void sendPerms(EntityPlayerMP player, boolean canEdit, boolean editing) {
        channel.sendTo(new SyncPerms(canEdit, editing, false), player);
    }

    /** Tells the client its edit was refused because edit mode is off, along with the state the server has. */
    public static void sendEditRefused(EntityPlayerMP player) {
        channel.sendTo(new SyncPerms(true, false, true), player);
    }

    public static void togglePin(String questId) {
        channel.sendToServer(new TogglePin(questId));
    }

    public static void claimEmergency(int[] indices) {
        channel.sendToServer(new ClaimEmergency(indices));
    }

    public static void sendEmergency(EntityPlayerMP player, long[] remaining, String message) {
        channel.sendTo(new SyncEmergency(remaining, message), player);
    }

    public static void sendPins(EntityPlayerMP player, java.util.List<String> ids) {
        channel.sendTo(new SyncPins(ids), player);
    }

    private static void writeBlob(PacketBuffer buf, byte[] data) {
        buf.writeVarInt(data.length);
        buf.writeBytes(data);
    }

    private static byte[] readBlob(PacketBuffer buf) {
        int len = buf.readVarInt();
        if (len < 0 || len > buf.readableBytes()) {
            throw new IllegalArgumentException("bad blob length " + len);
        }
        byte[] data = new byte[len];
        buf.readBytes(data);
        return data;
    }

    public static final class SyncBook implements ReflibMessage {
        byte[] data = new byte[0];

        public SyncBook() {}

        SyncBook(byte[] data) {
            this.data = data;
        }

        @Override
        public void write(PacketBuffer buf) {
            writeBlob(buf, data);
        }

        @Override
        public void read(PacketBuffer buf) {
            data = readBlob(buf);
        }
    }

    public static final class SyncProgress implements ReflibMessage {
        byte[] data = new byte[0];

        public SyncProgress() {}

        SyncProgress(byte[] data) {
            this.data = data;
        }

        @Override
        public void write(PacketBuffer buf) {
            writeBlob(buf, data);
        }

        @Override
        public void read(PacketBuffer buf) {
            data = readBlob(buf);
        }
    }

    public static final class ClaimReward implements ReflibMessage {
        String rewardId = "";
        int choice = -1;

        public ClaimReward() {}

        ClaimReward(String rewardId, int choice) {
            this.rewardId = rewardId;
            this.choice = choice;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(rewardId);
            buf.writeVarInt(choice + 1);
        }

        @Override
        public void read(PacketBuffer buf) {
            rewardId = buf.readString(256);
            choice = buf.readVarInt() - 1;
        }
    }

    public static final class CheckTask implements ReflibMessage {
        String taskId = "";

        public CheckTask() {}

        CheckTask(String taskId) {
            this.taskId = taskId;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(taskId);
        }

        @Override
        public void read(PacketBuffer buf) {
            taskId = buf.readString(256);
        }
    }

    public static final class EditAction implements ReflibMessage {
        String op = "";
        String args = "{}";

        public EditAction() {}

        EditAction(String op, String args) {
            this.op = op;
            this.args = args;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(op);
            // As bytes, not a string: a long description or a big selection passes a string's limit.
            writeBlob(buf, args.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        @Override
        public void read(PacketBuffer buf) {
            op = buf.readString(64);
            args = new String(readBlob(buf), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    public static final class SyncPerms implements ReflibMessage {
        boolean canEdit;
        boolean editing;
        boolean refused;

        public SyncPerms() {}

        SyncPerms(boolean canEdit, boolean editing, boolean refused) {
            this.canEdit = canEdit;
            this.editing = editing;
            this.refused = refused;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeBoolean(canEdit);
            buf.writeBoolean(editing);
            buf.writeBoolean(refused);
        }

        @Override
        public void read(PacketBuffer buf) {
            canEdit = buf.readBoolean();
            editing = buf.readBoolean();
            refused = buf.readBoolean();
        }
    }

    public static final class TogglePin implements ReflibMessage {
        String questId = "";

        public TogglePin() {}

        TogglePin(String questId) {
            this.questId = questId;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(questId);
        }

        @Override
        public void read(PacketBuffer buf) {
            questId = buf.readString(256);
        }
    }

    public static final class SyncPins implements ReflibMessage {
        java.util.List<String> ids = new java.util.ArrayList<>();

        public SyncPins() {}

        SyncPins(java.util.List<String> ids) {
            this.ids = new java.util.ArrayList<>(ids);
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(ids.size());
            for (String id : ids) {
                buf.writeString(id);
            }
        }

        @Override
        public void read(PacketBuffer buf) {
            int n = buf.readVarInt();
            if (n < 0 || n > 64) {
                throw new IllegalArgumentException("bad pin count " + n);
            }
            ids = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                ids.add(buf.readString(256));
            }
        }
    }

    /** The entries a player asks to claim, by their place in the book's emergency list. */
    public static final class ClaimEmergency implements ReflibMessage {
        int[] indices = new int[0];

        public ClaimEmergency() {}

        ClaimEmergency(int[] indices) {
            this.indices = indices;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(indices.length);
            for (int i : indices) {
                buf.writeVarInt(i);
            }
        }

        @Override
        public void read(PacketBuffer buf) {
            int n = buf.readVarInt();
            if (n < 0 || n > com.levviata.reflibquests.model.EmergencyStore.MAX_ENTRIES) {
                throw new IllegalArgumentException("bad emergency claim count " + n);
            }
            indices = new int[n];
            for (int i = 0; i < n; i++) {
                indices[i] = buf.readVarInt();
            }
        }
    }

    /** Ticks until each emergency entry can be claimed again by this player, 0 when it is ready. */
    public static final class SyncEmergency implements ReflibMessage {
        long[] remaining = new long[0];
        /** What the Emergency Items screen shows in its footer for a while, or empty for nothing. */
        String message = "";

        public SyncEmergency() {}

        SyncEmergency(long[] remaining, String message) {
            this.remaining = remaining;
            this.message = message;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(remaining.length);
            for (long r : remaining) {
                buf.writeVarLong(r);
            }
            buf.writeString(message);
        }

        @Override
        public void read(PacketBuffer buf) {
            int n = buf.readVarInt();
            if (n < 0 || n > com.levviata.reflibquests.model.EmergencyStore.MAX_ENTRIES) {
                throw new IllegalArgumentException("bad emergency count " + n);
            }
            remaining = new long[n];
            for (int i = 0; i < n; i++) {
                remaining[i] = buf.readVarLong();
            }
            message = buf.readString(200);
        }
    }

    public static final class ClaimAll implements ReflibMessage {
        public ClaimAll() {}

        @Override
        public void write(PacketBuffer buf) {}

        @Override
        public void read(PacketBuffer buf) {}
    }

    public static final class ClientLanguage implements ReflibMessage {
        String locale = "";
        /** The fallback language the player chose in the preferences; empty means the book's. */
        String fallback = "";

        public ClientLanguage() {}

        ClientLanguage(String locale, String fallback) {
            this.locale = locale;
            this.fallback = fallback;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(locale);
            buf.writeString(fallback);
        }

        @Override
        public void read(PacketBuffer buf) {
            locale = buf.readString(16);
            fallback = buf.readString(16);
        }
    }

    public static final class RequestAdvancements implements ReflibMessage {
        public RequestAdvancements() {}

        @Override
        public void write(PacketBuffer buf) {}

        @Override
        public void read(PacketBuffer buf) {}
    }

    public static final class SyncAdvancements implements ReflibMessage {
        byte[] data = new byte[0];

        public SyncAdvancements() {}

        SyncAdvancements(byte[] data) {
            this.data = data;
        }

        @Override
        public void write(PacketBuffer buf) {
            writeBlob(buf, data);
        }

        @Override
        public void read(PacketBuffer buf) {
            data = readBlob(buf);
        }
    }

    public static final class SubmitTask implements ReflibMessage {
        String taskId = "";
        int entry = -1;

        public SubmitTask() {}

        SubmitTask(String taskId, int entry) {
            this.taskId = taskId;
            this.entry = entry;
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeString(taskId);
            buf.writeVarInt(entry + 1);
        }

        @Override
        public void read(PacketBuffer buf) {
            taskId = buf.readString(256);
            entry = buf.readVarInt() - 1;
        }
    }
}
