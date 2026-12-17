/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;

import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.model.TeamProgress;

@SideOnly(Side.CLIENT)
public final class ClientBootstrap {

    private static final KeyBinding OPEN = new KeyBinding("Open quest book", Keyboard.KEY_J, "Reflib Quests");

    static String openKeyName() {
        return Keyboard.getKeyName(OPEN.getKeyCode());
    }
    private static volatile boolean openNextTick;

    private static final int DONE_GREEN = 0x55FF55;
    private static final Map<String, Boolean> WAS_DONE = new HashMap<>();
    /** How long a pinned quest that was just completed stays, all green, and then how long it takes to fade out. */
    private static final long CELEBRATE_HOLD_MS = 3000;
    private static final long CELEBRATE_FADE_MS = 500;
    private static final Map<String, Long> DONE_AT = new HashMap<>();
    private static List<String> autoShown = List.of();

    private ClientBootstrap() {}

    public static void init() {
        ClientRegistry.registerKeyBinding(OPEN);
        BookKeys.register();
        ((net.minecraft.client.resources.IReloadableResourceManager) Minecraft.getMinecraft().getResourceManager())
                .registerReloadListener(manager -> Themes.refresh());
        com.levviata.reflibquests.LootCrates.clientBook = () -> ClientQuests.ready() ? ClientQuests.book() : null;
        MinecraftForge.EVENT_BUS.register(new ClientBootstrap());
        MinecraftForge.EVENT_BUS.register(new InventoryBookButton());
        ClientCommandHandler.instance.registerCommand(new CommandBase() {
            @Override
            public String getName() {
                return "rqbook";
            }

            @Override
            public String getUsage(ICommandSender sender) {
                return "/rqbook";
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
            public void execute(MinecraftServer server, ICommandSender sender, String[] args) {

                openNextTick = true;
            }
        });
    }

    /** Builds the item selector's list once the game has loaded. The selector is package-private, so the mod class comes through here. */
    public static void warmItemCatalog() {
        SelectorScreen.warmItems();
    }

    public static void showToast(String title, String text) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player == null) {
            return;
        }
        ClientPrefs.ensureLoaded();
        notifyPlayer(mc, ClientPrefs.rewardNotification, new QuestToast(title, text, null), text);
    }

    public static void requestOpen() {
        openNextTick = true;
    }

    /** The quest or chapter the next opening of the book goes to; empty for where it was left. */
    private static String openFocus = "";

    public static void requestOpen(String focus) {
        openFocus = focus;
        openNextTick = true;
    }

    /** While paused, a reward marked claimed is being held, not received. */
    private static boolean progressionPaused;

    public static void setProgressionPaused(boolean paused) {
        progressionPaused = paused;
    }

    /** Drops what was worked out about shown items, so it is worked out again. */
    public static void clearDisplayCache() {
        QuestText.clearDisplayCache();
        TableTip.clearDisplayCache();
        QuestBookWidget.clearDisplayCache();
    }

    @SubscribeEvent
    public void onModels(net.minecraftforge.client.event.ModelRegistryEvent event) {
        net.minecraftforge.client.model.ModelLoader.setCustomModelResourceLocation(com.levviata.reflibquests.ReflibQuestsMod.LOOT_CRATE, 0,
                new net.minecraft.client.renderer.block.model.ModelResourceLocation(com.levviata.reflibquests.ReflibQuestsMod.LOOT_CRATE.getRegistryName(), "inventory"));
        net.minecraftforge.client.model.ModelLoader.setCustomModelResourceLocation(com.levviata.reflibquests.ReflibQuestsMod.PARTIAL_BUCKET, 0,
                new net.minecraft.client.renderer.block.model.ModelResourceLocation(com.levviata.reflibquests.ReflibQuestsMod.PARTIAL_BUCKET.getRegistryName(), "inventory"));
        net.minecraft.client.renderer.color.ItemColors colors = Minecraft.getMinecraft().getItemColors();
        if (colors != null) {
            colors.registerItemColorHandler((stack, layer) -> com.levviata.reflibquests.LootCrates.color(stack), com.levviata.reflibquests.ReflibQuestsMod.LOOT_CRATE);
        }
        net.minecraftforge.client.model.ModelLoader.setCustomModelResourceLocation(com.levviata.reflibquests.ReflibQuestsMod.QUEST_BOOK, 0,
                new net.minecraft.client.renderer.block.model.ModelResourceLocation(com.levviata.reflibquests.ReflibQuestsMod.QUEST_BOOK.getRegistryName(), "inventory"));
    }

    static void open() {
        Minecraft mc = Minecraft.getMinecraft();
        // Used once, whether or not the book may be opened now.
        String focus = openFocus;
        openFocus = "";
        if (!ClientQuests.ready()) {
            if (mc.player != null) {
                mc.player.sendMessage(new TextComponentString("[Quests] No quest book from the server. Is Reflib Quests installed there?"));
            }
            return;
        }
        if (ClientQuests.book() != null && ClientQuests.book().settings.getBool("disable_gui", false) && !ClientQuests.canEdit()) {
            mc.getToastGui().add(QuestToast.blocked("The quest book is disabled"));
            return;
        }
        com.levviata.reflibquests.model.TeamProgress mine = ClientQuests.progress();
        if (mine != null && mine.isLocked()) {
            String lock = ClientQuests.book() == null ? "" : ClientQuests.book().settings.getString("lock_message", "").strip();
            mc.getToastGui().add(QuestToast.blocked(lock.isEmpty() ? "Quests locked!" : com.levviata.reflibquests.text.RichText.toSectionCodes(lock)));
            return;
        }
        QuestBookWidget.focusOnOpen(focus);
        mc.displayGuiScreen(new QuestScreen());
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent event) {
        if (OPEN.isPressed() && Minecraft.getMinecraft().currentScreen == null) {
            open();
        }
        cycleTrackerIfPressed();
    }

    /** A key bound to a mouse button arrives here instead. */
    @SubscribeEvent
    public void onMouseKey(InputEvent.MouseInputEvent event) {
        cycleTrackerIfPressed();
    }

    private static void cycleTrackerIfPressed() {
        if (!BookKeys.CYCLE_TRACKER.isPressed()) {
            return;
        }
        ClientPrefs.ensureLoaded();
        List<String> modes = ClientPrefs.TRACKER_MODES;
        ClientPrefs.trackerVisibility = modes.get((modes.indexOf(ClientPrefs.trackerVisibility) + 1) % modes.size());
        ClientPrefs.save();
        Minecraft.getMinecraft().getToastGui().add(new QuestToast("Pinned Tracker", ClientPrefs.trackerVisibility, null, true));
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && openNextTick) {
            openNextTick = false;
            open();
        }
        if (event.phase == TickEvent.Phase.END) {
            checkToasts();
            TableEdits.tick();
        }
    }

    private static final java.util.Set<String> DONE_SEEN = new java.util.HashSet<>();
    private static final java.util.Set<String> CHAPTERS_SEEN = new java.util.HashSet<>();
    private static final java.util.Set<String> CLAIMED_SEEN = new java.util.HashSet<>();
    private static boolean toastsPrimed;
    private static int toastBookVersion = -1;
    private static int toastTicks;

    private static void notifyPlayer(Minecraft mc, String style, QuestToast toast, String chat) {
        if (style.equals("Toast")) {
            QuestToast.live++;
            mc.getToastGui().add(toast);
        }
    }

    private static void checkToasts() {
        Minecraft mc = Minecraft.getMinecraft();
        ClientPrefs.ensureLoaded();
        if (!ClientQuests.ready() || mc.player == null) {
            toastsPrimed = false;
            return;
        }
        if (++toastTicks % 5 != 0) {
            return;
        }
        QuestBook book = ClientQuests.book();
        TeamProgress p = ClientQuests.progress();
        if (book == null || p == null) {
            return;
        }
        java.util.UUID me = mc.player.getUniqueID();
        boolean quiet = !toastsPrimed || toastBookVersion != ClientQuests.bookVersion();
        toastsPrimed = true;
        toastBookVersion = ClientQuests.bookVersion();
        if (quiet) {
            CHAPTERS_SEEN.clear();
            DONE_SEEN.clear();
            CLAIMED_SEEN.clear();
        }
        for (com.levviata.reflibquests.model.Definitions.Chapter ch : book.chapters()) {
            if (ch.quests.isEmpty() || !com.levviata.reflibquests.model.QuestRules.chapterCompleted(p, ch)) {
                CHAPTERS_SEEN.remove(ch.id);
            } else if (CHAPTERS_SEEN.add(ch.id) && !quiet && !ch.disableToast && !book.settings.getBool("disable_toast", false)) {
                net.minecraft.item.ItemStack chIcon = ch.icon.entries().isEmpty() ? null : QuestText.stackOf(ch.icon);
                net.minecraftforge.fluids.Fluid chFluid = null;
                com.levviata.reflibquests.model.Definitions.Task chTask = null;
                if (chIcon == null && !ch.quests.isEmpty()) {
                    chIcon = QuestText.iconOf(ch.quests.get(0));
                    chFluid = QuestText.iconFluid(ch.quests.get(0));
                    chTask = ch.quests.get(0).iconTask();
                }
                QuestToast chapterToast = new QuestToast("Chapter completed!", com.levviata.reflibquests.text.RichText.stripCodes(ch.title.isEmpty() ? ch.id : ch.title), chIcon);
                chapterToast.fluid = chFluid;
                chapterToast.task = chTask;
                chapterToast.titleColor = 0xFF55FF;
                notifyPlayer(mc, ClientPrefs.completionNotification, chapterToast, "Chapter completed: " + com.levviata.reflibquests.text.RichText.stripCodes(ch.title));
                if (ClientPrefs.completionSounds && !ClientPrefs.completionNotification.equals("None")) {
                    mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.getMasterRecord(net.minecraft.init.SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f));
                }
            }
        }
        for (Quest q : book.allQuests()) {
            com.levviata.reflibquests.model.Definitions.Chapter toastChapter = book.chapterOf(q.id);
            if (!p.isCompleted(q.id)) {
                DONE_SEEN.remove(q.id);
            }
            if (p.isCompleted(q.id) && DONE_SEEN.add(q.id) && !quiet && !q.disableToast && (toastChapter == null || !toastChapter.disableToast) && !book.settings.getBool("disable_toast", false)) {
                QuestToast questToast = new QuestToast("Quest completed!", QuestText.title(q), QuestText.iconOf(q));
                questToast.fluid = QuestText.iconFluid(q);
                questToast.task = q.iconTask();
                notifyPlayer(mc, ClientPrefs.completionNotification, questToast,
                        "Quest completed: " + QuestText.titlePlain(q));
                if (ClientPrefs.completionSounds && !ClientPrefs.completionNotification.equals("None") && QuestToast.live <= 1) {
                    mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.getMasterRecord(net.minecraft.init.SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f));
                }
            }
            for (com.levviata.reflibquests.model.Definitions.Reward rw : q.rewards) {
                if (!p.isClaimed(rw.id(), me)) {
                    CLAIMED_SEEN.remove(rw.id());
                }
                if (p.isClaimed(rw.id(), me) && CLAIMED_SEEN.add(rw.id()) && !quiet && !progressionPaused && !QuestText.silentReward(book, rw)) {
                    String text = rw.type().equals("xp") ? "XP: \u00a7a+" + Math.max(1, rw.params().getInt("xp", 1)) : QuestText.reward(rw);
                    net.minecraft.item.ItemStack icon = rw.type().startsWith("xp")
                            ? new net.minecraft.item.ItemStack(net.minecraft.init.Items.EXPERIENCE_BOTTLE)
                            : rw.type().equals("item") ? QuestText.stackOf(rw.params().get("item")) : null;
                    notifyPlayer(mc, ClientPrefs.rewardNotification, new QuestToast("Reward Collected!", text, icon), "Reward collected: " + text);
                }
            }
        }
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        ClientQuests.clear();
        progressionPaused = false;
        WAS_DONE.clear();
        DONE_AT.clear();
        autoShown = List.of();
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.getType() != RenderGameOverlayEvent.ElementType.TEXT || !ClientQuests.ready()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        ClientPrefs.ensureLoaded();
        boolean auto = ClientPrefs.autoPinEnabled;
        long now = System.currentTimeMillis();
        List<String> pins;
        if (auto) {
            pins = withAutoCelebration(ClientQuests.autoPins(QuestBookWidget.lastChapterId()), now);
        } else {
            pins = ClientQuests.pins();
            autoShown = List.of();
        }
        if (pins.isEmpty() || mc.currentScreen != null || mc.gameSettings.showDebugInfo) {
            return;
        }
        QuestBook book = ClientQuests.book();
        TeamProgress p = ClientQuests.progress();
        FontRenderer fr = mc.fontRenderer;
        ClientPrefs.ensureLoaded();
        if (ClientPrefs.trackerVisibility.equals("Hidden")) {
            return;
        }
        float sc = (float) ClientPrefs.pinnedScaling;
        boolean leftSide = ClientPrefs.pinnedPosition.equals("Left");
        int right = (int) (event.getResolution().getScaledWidth() / sc) - ClientPrefs.pinnedXInset;
        // Auto-pin keeps a tenth of the (scaled) screen height free above and below the list; what would not fit is left out.
        int screenH = (int) (event.getResolution().getScaledHeight() / sc);
        int margin = auto ? screenH / 10 : 0;
        int bottomLimit = auto ? screenH - margin : Integer.MAX_VALUE;
        int y = Math.max(ClientPrefs.pinnedYInset, margin);
        net.minecraft.client.renderer.GlStateManager.pushMatrix();
        net.minecraft.client.renderer.GlStateManager.scale(sc, sc, 1f);
        net.minecraft.client.renderer.GlStateManager.enableBlend();
        if (auto) {
            String header = "Pinned Quests: " + ClientQuests.autoPinTitle();
            Ui.drawText(fr, header, leftSide ? ClientPrefs.pinnedXInset : right - Ui.width(fr, header), y, 0xFFFFFF55, Integer.MAX_VALUE);
            y += 12;
        }
        WAS_DONE.keySet().retainAll(pins);
        for (String id : pins) {
            Quest q = book.quest(id);
            if (q == null) {
                continue;
            }
            boolean done = p.isCompleted(id);

            Boolean wasDone = WAS_DONE.put(id, done);
            if (!done) {
                DONE_AT.remove(id);
            } else if (wasDone != null && !wasDone) {
                DONE_AT.putIfAbsent(id, now);
            }
            Long doneAt = done ? DONE_AT.get(id) : null;
            long sinceDone = doneAt == null ? 0 : now - doneAt;
            boolean celebrating = doneAt != null && sinceDone < CELEBRATE_HOLD_MS + CELEBRATE_FADE_MS;
            int alpha = celebrating ? Math.max(8, (int) (255 - 255 * Math.max(0, sinceDone - CELEBRATE_HOLD_MS) / CELEBRATE_FADE_MS)) : 255;
            if (done && !celebrating || !done && !QuestRules.isVisible(book, p, q)) {
                continue;
            }
            boolean details = QuestRules.detailsVisible(book, p, q);
            if (y + blockHeight(q, p, details, celebrating) > bottomLimit) {
                break;
            }
            String title = details ? QuestText.title(q) : "???";
            int titleColor = celebrating ? DONE_GREEN : 0xFFD060;
            int titleW = Ui.width(fr, title);
            Ui.drawText(fr, title, (leftSide ? ClientPrefs.pinnedXInset : right - titleW), y, titleColor | alpha << 24, Integer.MAX_VALUE);
            if (celebrating && ClientPrefs.trackerVisibility.equals("Quests only")) {
                drawCheck(fr, (leftSide ? ClientPrefs.pinnedXInset : right - titleW) - 12, y - 1, alpha);
            }
            y += 10;
            if (!details || ClientPrefs.trackerVisibility.equals("Quests only")) {
                y += 4;
                continue;
            }
            int shown = 0;
            for (Task t : q.tasks) {
                if (!celebrating && QuestRules.taskDone(p, t)) {
                    continue;
                }
                if (shown++ >= 3) {
                    break;
                }
                if (celebrating) {
                    // The x/x count turns into a green check, and the whole line goes green with the title.
                    String line = QuestText.task(t);
                    int lineX = leftSide ? ClientPrefs.pinnedXInset : right - fr.getStringWidth(line) - 12;
                    fr.drawStringWithShadow(line, lineX, y, DONE_GREEN | alpha << 24);
                    drawCheck(fr, lineX + fr.getStringWidth(line) + 2, y - 1, alpha);
                    y += 10;
                    continue;
                }
                long have = Math.min(p.taskProgress(t.id()), t.maxProgress());
                String text = QuestText.task(t) + (t.maxProgress() > 1 ? "  " + have + "/" + t.maxProgress() : "");
                fr.drawStringWithShadow(text, (leftSide ? ClientPrefs.pinnedXInset : right - fr.getStringWidth(text)), y, 0xDDDDDD);
                y += 10;
            }
            y += 4;
        }
        net.minecraft.client.renderer.GlStateManager.popMatrix();
    }

    /** The height the quest takes in the tracker: its title, the task lines that are shown (at most 3) and the gap. */
    private static int blockHeight(Quest q, TeamProgress p, boolean details, boolean celebrating) {
        int lines = 1;
        if (details && !ClientPrefs.trackerVisibility.equals("Quests only")) {
            int tasks = 0;
            for (Task t : q.tasks) {
                if (celebrating || !QuestRules.taskDone(p, t)) {
                    tasks++;
                }
            }
            lines += Math.min(tasks, 3);
        }
        return lines * 10 + 4;
    }

    private static void drawCheck(FontRenderer fr, int x, int y) {
        drawCheck(fr, x, y, 255);
    }

    private static void drawCheck(FontRenderer fr, int x, int y, int alpha) {
        if (QuestArt.available() && QuestArt.has("textures/gui/check_gray.png")) {
            QuestArt.quad(QuestArt.guiTexture("check_gray"), x, y, 10, 10, alpha << 24 | 0x55FF55);
        } else {
            fr.drawStringWithShadow(fr.getStringWidth("✔") > 0 ? "✔" : "v", x + 1, y + 1, DONE_GREEN | alpha << 24);
        }
    }

    /**
     * The quests auto-pin lists, plus those from the last frame that were just completed: they stay for
     * {@link #CELEBRATE_HOLD_MS} all green, then fade for {@link #CELEBRATE_FADE_MS}, and then leave the list.
     */
    private static List<String> withAutoCelebration(List<String> available, long now) {
        TeamProgress p = ClientQuests.progress();
        java.util.Set<String> listed = new java.util.HashSet<>(available);
        List<String> out = new java.util.ArrayList<>(available);
        for (int i = 0; i < autoShown.size(); i++) {
            String id = autoShown.get(i);
            if (listed.contains(id) || !p.isCompleted(id)) {
                continue;
            }
            long at = DONE_AT.computeIfAbsent(id, k -> now);
            if (now < at + CELEBRATE_HOLD_MS + CELEBRATE_FADE_MS) {
                out.add(Math.min(i, out.size()), id);
            }
        }
        DONE_AT.keySet().retainAll(out);
        autoShown = out;
        return out;
    }
}
