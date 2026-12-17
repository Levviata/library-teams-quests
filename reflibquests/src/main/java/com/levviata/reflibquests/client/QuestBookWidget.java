/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import com.levviata.reflibquests.text.RichText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflib.gui.ViewTransform;
import com.levviata.reflib.gui.Widget;
import com.levviata.reflibquests.model.Definitions;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.WeightGroup;
import com.levviata.reflibquests.model.Definitions.WeightedReward;
import com.levviata.reflibquests.model.CurveType;
import com.levviata.reflibquests.model.DepPath;
import com.levviata.reflibquests.model.DependencyFocus;
import com.levviata.reflibquests.model.ImageDepth;
import com.levviata.reflibquests.model.PathClip;
import com.levviata.reflibquests.model.ProgressEngine;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Tristate;
import com.levviata.reflibquests.model.QuestRules;
import com.levviata.reflibquests.model.SliderPath;
import com.levviata.reflibquests.model.QuestSearch;
import com.levviata.reflibquests.model.TeamProgress;
import com.levviata.reflibquests.model.TextBox;
import com.levviata.reflibquests.model.WeightGroups;
import com.levviata.reflibquests.net.QuestNet;
import com.levviata.reflibquests.theme.Tok;

@SideOnly(Side.CLIENT)
final class QuestBookWidget extends Widget {

    private static final int LIST_W = 99;
    private static final int DETAIL_W = 205;
    private static final int HEADER = 22;
    private static final double GRID = 26.0;

    private static final double IMAGE_SCALE = 0.88;
    private static final double NODE = 22.0;

    private static final double DEP_LINE_PER_NODE = 0.156;

    private static final float ICON_FRACTION = 0.67f;

    private static String chapterId = "";

    /** The chapter that was open last, for the auto-pin list that follows it. */
    static String lastChapterId() {
        return chapterId;
    }
    private static String selectedQuest = "";

    private static final java.util.Set<String> SELECTION = new java.util.LinkedHashSet<>();
    private static final java.util.Set<String> IMAGE_SELECTION = new java.util.LinkedHashSet<>();
    /** The selected quest links, by link id: a link is selected on its own, apart from the quest it points to. */
    private static final java.util.Set<String> LINK_SELECTION = new java.util.LinkedHashSet<>();
    private static final List<String> COPIED = new ArrayList<>();
    private static final List<String> COPIED_IMAGES = new ArrayList<>();
    /** The copied quest links, by link id: they paste as links to their quest, laid out by their own positions. */
    private static final List<String> COPIED_LINKS = new ArrayList<>();
    private static String selectionChapter = "";

    /** The selection was made by "See all Dependencies" outside edit mode, the only way to select there. */
    private static boolean viewSelection;
    /** The quests "See all Dependencies" selected last; while they are the selection, links to them stay unmarked. */
    private static final java.util.Set<String> SHORTCUT_PICK = new java.util.LinkedHashSet<>();

    private static boolean crosshairs;
    /** The grid overlay the T key toggles on the map. */
    private static boolean showGrid;

    /** The dependency picked in the "View Dependencies" list: it becomes the selection once the quest panel is closed. */
    private static String pendingDependencyPick = "";

    private static final List<String> VIEWED = new ArrayList<>();
    private static String viewedTop = "";

    private static void syncSelection(Chapter chapter) {
        if (!chapter.id.equals(selectionChapter)) {
            SELECTION.clear();
            IMAGE_SELECTION.clear();
            LINK_SELECTION.clear();
            viewSelection = false;
            selectionChapter = chapter.id;
        }
        // A quest's panel being open, whichever way it was opened, leaves no picture selected.
        if (!selectedQuest.isEmpty()) {
            IMAGE_SELECTION.clear();
        }
    }
    private static int stateVersion = -1;
    private static final Map<String, ViewTransform> VIEWS = new HashMap<>();
    private static int listScroll;
    private static boolean listPinned;
    private static double listAnim;
    private static long listLastNanos;
    private static int listContentHeight;
    private static Rect listBar;
    private static int listBarThumb;
    private static boolean draggingListBar;

    private void scrollListTo(int mouseY) {
        if (listBar == null) {
            return;
        }
        int travel = Math.max(1, listBar.height() - listBarThumb);
        double f = Math.max(0, Math.min(1, (mouseY - listBar.y() - listBarThumb / 2.0) / travel));
        listScroll = (int) Math.round(f * Math.max(0, listContentHeight - listBar.height()));
    }
    private static final int PANEL_DETAIL = 1;
    private static final int PANEL_PROPS = 2;
    private static final int PANEL_LIST = 3;
    private static final int PANEL_SEARCH = 4;
    /** Left-button drag scrolling of the panels: which one the press started in (0 none), and the row it was on. */
    private final DragScroll panelDrag = new DragScroll();
    private int panelKind;
    private Hit pendingHit;

    private Rect searchListRect() {
        Rect win = searchWindow();
        return new Rect(win.x() + 6, win.y() + 38, win.width() - 22, win.height() - 44);
    }

    /** The scrollable panel under the mouse, or 0. Same order as the mouse wheel uses. */
    private int panelAt(int mx, int my) {
        if (searching) {
            return searchListRect().contains(mx, my) ? PANEL_SEARCH : 0;
        }
        if (propsOpen() && propsRect().contains(mx, my)) {
            return PANEL_PROPS;
        }
        if (detailOpen()) {
            return detailRect().contains(mx, my) ? PANEL_DETAIL : 0;
        }
        return listRect().contains(mx, my) ? PANEL_LIST : 0;
    }

    private int panelMax(int kind) {
        switch (kind) {
            case PANEL_DETAIL:
                return Math.max(0, detailContentHeight - detailRect().height() + 16);
            case PANEL_PROPS:
                return Math.max(0, propsContentHeight - propsRect().height() + 16);
            case PANEL_LIST:
                return Math.max(0, listContentHeight - listRect().height() + 30);
            case PANEL_SEARCH:
                return Math.max(0, searchRows.size() - searchListRect().height() / SEARCH_ROW);
            default:
                return 0;
        }
    }

    /**
     * Starts a press in a scrollable panel. With a row under the mouse, its action is held back until the button comes
     * up without a drag. False when the panel has nothing to scroll or the press is outside every panel, and the click
     * then goes ahead as it always did.
     */
    private boolean startPanelPress(int mx, int my, Hit hit) {
        int kind = panelAt(mx, my);
        if (kind == 0 || panelMax(kind) <= 0) {
            return false;
        }
        panelKind = kind;
        pendingHit = hit;
        panelDrag.press(my);
        return true;
    }

    private void dragPanel(int my) {
        int moved = panelDrag.drag(my, panelKind == PANEL_SEARCH ? SEARCH_ROW : 1);
        if (moved == 0) {
            return;
        }
        int max = panelMax(panelKind);
        switch (panelKind) {
            case PANEL_DETAIL -> detailScroll = Math.max(0, Math.min(max, detailScroll + moved));
            case PANEL_PROPS -> propsScroll = Math.max(0, Math.min(max, propsScroll + moved));
            case PANEL_LIST -> listScroll = Math.max(0, Math.min(max, listScroll + moved));
            default -> searchScroll = Math.max(0, Math.min(max, searchScroll + moved));
        }
    }

    private static String lastListChapter = "";
    private static final java.util.Set<String> EXPANDED_GROUPS = new java.util.HashSet<>();
    private static boolean searching;
    private static final TextEditor QUERY = new TextEditor("", 48);
    private static String cachedQuery = null;
    private static int cachedBookVersion = -1;
    private static TeamProgress cachedProgress;
    private static List<QuestSearch.Result> results = List.of();

    private static String linkFrom = "";
    private static int detailScroll;
    private static int descPage;
    private static int detailContentHeight;
    private static String lastDetailQuest = "";
    private static final String[] SHAPE_CYCLE = {"", "circle", "square", "diamond", "hexagon", "octagon", "pentagon", "heart", "gear", "rsquare"};

    /** The quest that was picked up to be moved, or null when the picked-up item is a picture (see movingImage). */
    private Quest movingQuest;
    private double ghostX;
    private double ghostY;

    /** Shift is held while a quest or picture is being moved: the preview follows the cursor off the grid. */
    private boolean ghostFree;

    /** Where the picked-up item stood when it was picked up; the others in the move keep their distance from it. */
    private double anchorX;
    private double anchorY;

    /** The chapter the carried items were picked up in; the one on screen may be another by the time they are placed. */
    private String moveFrom = "";

    /** The chapter and group rows of the chapter list, which stay clickable while something is carried. */
    private final List<Hit> carryHits = new ArrayList<>();

    /** The other quests and pictures that move along with the picked-up one. Locked pictures are never in here. */
    private final List<Quest> moveGroup = new ArrayList<>();
    private final List<String> moveImages = new ArrayList<>();
    /** The link that was picked up to be moved (its link id), or empty when the picked-up item is a quest or a picture. */
    private String movingLink = "";
    /** The other selected links that move along with the picked-up item, by link id. */
    private final List<String> moveLinks = new ArrayList<>();

    /** A paste being placed: the copies wait for a click while a preview follows the cursor. */
    private boolean pasting;
    private String pasteChapter = "";
    private final List<String> pasteQuests = new ArrayList<>();
    private final List<String> pastePictures = new ArrayList<>();
    private final List<String> pasteLinks = new ArrayList<>();
    private boolean pasteLink;
    private boolean pasteDeps = true;
    private double pasteMinX;
    private double pasteMinY;

    private boolean moving() {
        return movingQuest != null || !movingImage.isEmpty() || !movingLink.isEmpty() || pasting;
    }

    private static String lockedMoveText(int locked) {
        return locked == 1 ? "This image's position is locked" : "These images' positions are locked";
    }

    private static String lockedDeleteText(int locked) {
        return locked == 1 ? "Locked image was not deleted" : "Locked images were not deleted";
    }

    private int lockedSelectedImages(Chapter chapter) {
        int locked = 0;
        for (Definitions.ChapterImage img : chapter.images) {
            if (IMAGE_SELECTION.contains(img.id()) && com.levviata.reflibquests.model.BookEditor.isLocked(img)) {
                locked++;
            }
        }
        return locked;
    }

    private void startQuestMove(Quest q) {
        playClick();
        moveFrom = chapterId;
        movingQuest = q;
        movingImage = "";
        movingLink = "";
        anchorX = q.x;
        anchorY = q.y;
        ghostX = q.x;
        ghostY = q.y;
        ghostFree = false;
        pressedOnMap = false;
        collectMoveGroup(SELECTION.contains(q.id));
    }

    /** Picks a quest link up: only the link moves, the quest it points to stays where it is. */
    private void startLinkMove(Quest node) {
        String linkId = linkIds.get(node);
        if (linkId == null) {
            return;
        }
        playClick();
        movingQuest = null;
        movingImage = "";
        movingLink = linkId;
        moveFrom = chapterId;
        anchorX = node.x;
        anchorY = node.y;
        ghostX = node.x;
        ghostY = node.y;
        ghostFree = false;
        pressedOnMap = false;
        collectMoveGroup(LINK_SELECTION.contains(linkId));
    }

    /** The node a link is drawn as on the map right now, or null when it is not shown. */
    private Quest linkNode(String linkId) {
        for (Map.Entry<Quest, String> e : linkIds.entrySet()) {
            if (e.getValue().equals(linkId)) {
                return e.getKey();
            }
        }
        return null;
    }

    private static Definitions.QuestLink linkById(Chapter chapter, String linkId) {
        for (Definitions.QuestLink l : chapter.links) {
            if (l.id().equals(linkId)) {
                return l;
            }
        }
        return null;
    }

    /**
     * Picks a picture up, so it can be placed where its preview ends up. A picture whose position is locked is not picked
     * up: the move is refused with a note in the change history and the selection stays as it is.
     */
    private boolean startImageMove(Definitions.ChapterImage target) {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        boolean selected = IMAGE_SELECTION.contains(target.id());
        if (com.levviata.reflibquests.model.BookEditor.isLocked(target)) {
            ChangeLog.add(lockedMoveText(selected && chapter != null ? Math.max(1, lockedSelectedImages(chapter)) : 1), "", "");
            return false;
        }
        movingQuest = null;
        movingLink = "";
        movingImage = target.id();
        moveFrom = chapterId;
        anchorX = target.raw().getDouble("x", 0);
        anchorY = target.raw().getDouble("y", 0);
        ghostX = anchorX;
        ghostY = anchorY;
        ghostFree = false;
        pressedOnMap = false;
        collectMoveGroup(selected);
        return true;
    }

    private void collectMoveGroup(boolean anchorSelected) {
        moveGroup.clear();
        moveImages.clear();
        moveLinks.clear();
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null || !anchorSelected || SELECTION.size() + IMAGE_SELECTION.size() + LINK_SELECTION.size() <= 1) {
            return;
        }
        for (Definitions.QuestLink l : chapter.links) {
            if (LINK_SELECTION.contains(l.id()) && !l.id().equals(movingLink)) {
                moveLinks.add(l.id());
            }
        }
        for (Quest other : chapter.quests) {
            if (SELECTION.contains(other.id) && other != movingQuest) {
                moveGroup.add(other);
            }
        }
        int locked = 0;
        for (Definitions.ChapterImage img : chapter.images) {
            if (!IMAGE_SELECTION.contains(img.id()) || img.id().equals(movingImage)) {
                continue;
            }
            if (com.levviata.reflibquests.model.BookEditor.isLocked(img)) {
                locked++;
            } else {
                moveImages.add(img.id());
            }
        }
        if (locked > 0) {
            ChangeLog.add(lockedMoveText(locked), "", "");
        }
    }

    private static DataNode.Compound placed(String id, double x, double y) {
        return DataNode.Compound.empty().with("id", id).with("x", x).with("y", y);
    }

    /** Ends a move or a paste being placed: with keep the items land on the preview, without it everything stays as it was. */
    private void endMove(boolean keep) {
        if (pasting) {
            if (keep) {
                confirmPaste();
            } else {
                pasting = false;
            }
            return;
        }
        Quest q = movingQuest;
        String imageId = movingImage;
        String linkId = movingLink;
        boolean free = ghostFree;
        List<Quest> group = new ArrayList<>(moveGroup);
        List<String> others = new ArrayList<>(moveImages);
        List<String> otherLinks = new ArrayList<>(moveLinks);
        movingQuest = null;
        movingImage = "";
        movingLink = "";
        moveGroup.clear();
        moveImages.clear();
        moveLinks.clear();
        if (q == null && imageId.isEmpty() && linkId.isEmpty()) {
            return;
        }
        if (!keep) {
            return;
        }
        playClick();
        QuestBook book = ClientQuests.book();
        Chapter target = book == null ? null : currentChapter(book);
        Chapter chapter = book == null ? null : carrySource(book, target);
        boolean across = target != null && chapter != null && !target.id.equals(chapter.id);
        if (!across && ghostX == anchorX && ghostY == anchorY) {
            return;
        }
        double dx = ghostX - anchorX;
        double dy = ghostY - anchorY;
        List<DataNode> questMoves = new ArrayList<>();
        List<DataNode> imageMoves = new ArrayList<>();
        if (q != null) {
            questMoves.add(placed(q.id, q.x + dx, q.y + dy));
        }
        for (Quest other : group) {
            questMoves.add(placed(other.id, other.x + dx, other.y + dy));
        }
        List<DataNode> linkMoves = new ArrayList<>();
        List<String> linkList = new ArrayList<>();
        if (!linkId.isEmpty()) {
            linkList.add(linkId);
        }
        linkList.addAll(otherLinks);
        for (String id : linkList) {
            Definitions.QuestLink l = chapter == null ? null : linkById(chapter, id);
            if (l != null) {
                linkMoves.add(placed(id, l.x() + dx, l.y() + dy));
            }
        }
        List<String> pictures = new ArrayList<>();
        if (!imageId.isEmpty()) {
            pictures.add(imageId);
        }
        pictures.addAll(others);
        for (String id : pictures) {
            Definitions.ChapterImage img = chapter == null ? null : imageById(chapter, id);
            if (img != null && !com.levviata.reflibquests.model.BookEditor.isLocked(img)) {
                imageMoves.add(placed(id, img.raw().getDouble("x", 0) + dx, img.raw().getDouble("y", 0) + dy));
            }
        }
        if (across) {
            send("move_items", DataNode.Compound.empty().with("moves", new DataNode.Lst(questMoves)).with("images", new DataNode.Lst(imageMoves))
                    .with("links", new DataNode.Lst(linkMoves)).with("free", free).with("chapter", target.id));
        } else if (group.isEmpty() && others.isEmpty() && otherLinks.isEmpty() && q != null) {
            send("move_quest", args("id", q.id, "x", q.x + dx, "y", q.y + dy, "free", free));
        } else if (group.isEmpty() && others.isEmpty() && otherLinks.isEmpty() && imageMoves.size() == 1 && linkMoves.isEmpty()) {
            DataNode.Compound m = (DataNode.Compound) imageMoves.get(0);
            send("move_image", args("id", m.getString("id", ""), "x", m.getDouble("x", 0), "y", m.getDouble("y", 0), "free", free));
        } else if (group.isEmpty() && others.isEmpty() && otherLinks.isEmpty() && q == null && imageId.isEmpty() && linkMoves.size() == 1) {
            DataNode.Compound m = (DataNode.Compound) linkMoves.get(0);
            send("move_link", args("id", m.getString("id", ""), "x", m.getDouble("x", 0), "y", m.getDouble("y", 0), "free", free));
        } else if (!questMoves.isEmpty() || !imageMoves.isEmpty() || !linkMoves.isEmpty()) {
            send("move_items", DataNode.Compound.empty().with("moves", new DataNode.Lst(questMoves)).with("images", new DataNode.Lst(imageMoves))
                    .with("links", new DataNode.Lst(linkMoves)).with("free", free));
        }
        SELECTION.clear();
        IMAGE_SELECTION.clear();
        LINK_SELECTION.clear();
    }

    private static double[] copiedCorner(QuestBook book, List<String> quests, List<String> pictures) {
        return copiedCorner(book, quests, pictures, List.of());
    }

    /** The top-left corner of the copied group; a link counts by its own position, not by its quest's. */
    private static double[] copiedCorner(QuestBook book, List<String> quests, List<String> pictures, List<String> links) {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        boolean any = false;
        for (String id : links) {
            Definitions.QuestLink src = findLink(book, id);
            if (src != null) {
                minX = Math.min(minX, src.x());
                minY = Math.min(minY, src.y());
                any = true;
            }
        }
        for (String id : quests) {
            Quest src = book.quest(id);
            if (src != null) {
                minX = Math.min(minX, src.x);
                minY = Math.min(minY, src.y);
                any = true;
            }
        }
        for (String id : pictures) {
            Definitions.ChapterImage src = findImage(book, id);
            if (src != null) {
                minX = Math.min(minX, src.raw().getDouble("x", 0));
                minY = Math.min(minY, src.raw().getDouble("y", 0));
                any = true;
            }
        }
        return any ? new double[] {minX, minY} : null;
    }

    private static Definitions.QuestLink findLink(QuestBook book, String id) {
        for (Chapter c : book.chapters()) {
            for (Definitions.QuestLink l : c.links) {
                if (l.id().equals(id)) {
                    return l;
                }
            }
        }
        return null;
    }

    private static boolean hasCopied() {
        return !COPIED.isEmpty() || !COPIED_IMAGES.isEmpty() || !COPIED_LINKS.isEmpty();
    }

    private static Definitions.ChapterImage findImage(QuestBook book, String id) {
        for (Chapter c : book.chapters()) {
            for (Definitions.ChapterImage img : c.images) {
                if (img.id().equals(id)) {
                    return img;
                }
            }
        }
        return null;
    }

    /** Puts copies of the given quests and pictures on the chapter, the group's top-left corner on (x, y). */
    private static void sendPaste(Chapter chapter, QuestBook book, List<String> quests, List<String> pictures, List<String> links, boolean link, boolean deps, double x, double y) {
        double[] corner = copiedCorner(book, quests, pictures, links);
        if (corner == null) {
            return;
        }
        // Copied links paste as links to their quest, keeping their own place in the group.
        for (String id : links) {
            Definitions.QuestLink src = findLink(book, id);
            if (src != null) {
                send("create_link", args("chapter", chapter.id, "quest", src.linkedQuest(), "x", x + (src.x() - corner[0]), "y", y + (src.y() - corner[1])));
            }
        }
        List<DataNode> imageIds = new ArrayList<>();
        pictures.forEach(id -> imageIds.add(new DataNode.Str(id)));
        if (link) {
            for (String id : quests) {
                Quest src = book.quest(id);
                if (src != null) {
                    send("create_link", args("chapter", chapter.id, "quest", id, "x", x + (src.x - corner[0]), "y", y + (src.y - corner[1])));
                }
            }
            double[] pictureCorner = copiedCorner(book, List.of(), pictures);
            if (pictureCorner != null) {
                // Pictures are pasted as normal copies, keeping their place in the group.
                send("paste_items", args("chapter", chapter.id, "x", x + (pictureCorner[0] - corner[0]), "y", y + (pictureCorner[1] - corner[1]), "deps", deps)
                        .with("ids", new DataNode.Lst(List.of())).with("images", new DataNode.Lst(imageIds)));
            }
            return;
        }
        double[] copyCorner = copiedCorner(book, quests, pictures);
        if (copyCorner == null) {
            return;
        }
        List<DataNode> questIds = new ArrayList<>();
        quests.forEach(id -> questIds.add(new DataNode.Str(id)));
        send("paste_items", args("chapter", chapter.id, "x", x + (copyCorner[0] - corner[0]), "y", y + (copyCorner[1] - corner[1]), "deps", deps)
                .with("ids", new DataNode.Lst(questIds)).with("images", new DataNode.Lst(imageIds)));
    }

    private void confirmPaste() {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : book.chapter(pasteChapter);
        pasting = false;
        if (book == null || chapter == null) {
            return;
        }
        playClick();
        sendPaste(chapter, book, new ArrayList<>(pasteQuests), new ArrayList<>(pastePictures), new ArrayList<>(pasteLinks), pasteLink, pasteDeps, ghostX, ghostY);
    }

    /** A paste with a locked picture in it is placed by clicking, so its copies, unlocked until then, can be lined up first. */
    private void startPaste(Chapter chapter, QuestBook book, boolean link, boolean deps) {
        double[] corner = copiedCorner(book, COPIED, COPIED_IMAGES, COPIED_LINKS);
        if (corner == null) {
            return;
        }
        pasteChapter = chapter.id;
        pasteQuests.clear();
        pastePictures.clear();
        pasteLinks.clear();
        COPIED_LINKS.stream().filter(id -> findLink(book, id) != null).forEach(pasteLinks::add);
        COPIED.stream().filter(id -> book.quest(id) != null).forEach(pasteQuests::add);
        COPIED_IMAGES.stream().filter(id -> findImage(book, id) != null).forEach(pastePictures::add);
        pasteLink = link;
        pasteDeps = deps;
        pasteMinX = corner[0];
        pasteMinY = corner[1];
        movingQuest = null;
        movingImage = "";
        movingLink = "";
        moveGroup.clear();
        moveImages.clear();
        moveLinks.clear();
        pasting = true;
        updateGhost();
    }

    /** Pastes what was copied: at once, or after a preview when a picture in it is locked. */
    private void pasteCopied(Chapter chapter, QuestBook book, boolean link) {
        pasteCopied(chapter, book, link, !GuiScreen.isShiftKeyDown(), lastMouseX, lastMouseY);
    }

    private void pasteCopied(Chapter chapter, QuestBook book, boolean link, boolean deps, int mouseX, int mouseY) {
        boolean locked = false;
        for (String id : COPIED_IMAGES) {
            Definitions.ChapterImage img = findImage(book, id);
            locked |= img != null && com.levviata.reflibquests.model.BookEditor.isLocked(img);
        }
        if (locked) {
            startPaste(chapter, book, link, deps);
            return;
        }
        ViewTransform v = viewFor(chapter, mapRect());
        sendPaste(chapter, book, new ArrayList<>(COPIED), new ArrayList<>(COPIED_IMAGES), new ArrayList<>(COPIED_LINKS), link, deps,
                snapUnits(v.worldX(mouseX) / GRID), snapUnits(v.worldY(mouseY) / GRID));
    }

    /** The system clipboard text, which is what "Copy ID" fills. */
    private static String clipboardText() {
        String s = GuiScreen.getClipboardString();
        return s == null ? "" : s.strip();
    }

    /** The clipboard when the internal copy was made; a clipboard that has changed since is the newer copy. */
    private static String clipAtCopy = null;

    private static void noteInternalCopy() {
        clipAtCopy = clipboardText();
    }

    /** True when the system clipboard, not the internal copy (Ctrl+C), is the latest thing copied. */
    private static boolean clipboardWins() {
        boolean internal = hasCopied();
        return !internal || !clipboardText().equals(clipAtCopy == null ? "" : clipAtCopy);
    }

    /** The id of a quest on the clipboard when the clipboard is the latest copy, else "". */
    private static String clipboardQuest(QuestBook book) {
        String clip = clipboardText();
        return clipboardWins() && !clip.isEmpty() && book.quest(clip) != null ? clip : "";
    }

    /** The id of a task on the clipboard when the clipboard is the latest copy, else "". */
    private static String clipboardTask(QuestBook book) {
        String clip = clipboardText();
        return clipboardWins() && !clip.isEmpty() && book.task(clip) != null ? clip : "";
    }

    /** The id of a reward on the clipboard (a quest's reward or a table entry) when the clipboard is the latest copy, else "". */
    static String clipboardReward(QuestBook book) {
        String clip = clipboardText();
        return clipboardWins() && !clip.isEmpty() && book.reward(clip) != null ? clip : "";
    }

    private void pasteQuestId(Chapter chapter, QuestBook book, String questId, boolean link, boolean deps, int mouseX, int mouseY) {
        ViewTransform v = viewFor(chapter, mapRect());
        sendPaste(chapter, book, new ArrayList<>(List.of(questId)), new ArrayList<>(), new ArrayList<>(), link, deps,
                snapUnits(v.worldX(mouseX) / GRID), snapUnits(v.worldY(mouseY) / GRID));
    }

    private static String awaitChapter = "";
    private static long awaitSince;
    private static final java.util.Set<String> AWAIT_KNOWN = new java.util.HashSet<>();

    /** Makes a quest holding a copy of the task at the spot, and opens its panel once the server has made it. */
    private void pasteTaskAt(Chapter chapter, String taskId, int mouseX, int mouseY) {
        ViewTransform v = viewFor(chapter, mapRect());
        AWAIT_KNOWN.clear();
        chapter.quests.forEach(q -> AWAIT_KNOWN.add(q.id));
        awaitChapter = chapter.id;
        awaitSince = System.currentTimeMillis();
        send("paste_task", args("chapter", chapter.id, "x", snapUnits(v.worldX(mouseX) / GRID), "y", snapUnits(v.worldY(mouseY) / GRID), "task", taskId));
    }

    /** Makes a quest with no tasks holding a copy of the reward at the spot, and opens its panel once the server has made it. */
    private void pasteRewardAt(Chapter chapter, String rewardId, int mouseX, int mouseY) {
        ViewTransform v = viewFor(chapter, mapRect());
        AWAIT_KNOWN.clear();
        chapter.quests.forEach(q -> AWAIT_KNOWN.add(q.id));
        awaitChapter = chapter.id;
        awaitSince = System.currentTimeMillis();
        send("paste_reward", args("chapter", chapter.id, "x", snapUnits(v.worldX(mouseX) / GRID), "y", snapUnits(v.worldY(mouseY) / GRID), "reward", rewardId));
    }

    private void checkAwaitedQuest(QuestBook book) {
        if (awaitChapter.isEmpty()) {
            return;
        }
        Chapter c = book.chapter(awaitChapter);
        if (c == null || System.currentTimeMillis() - awaitSince > 5000) {
            awaitChapter = "";
            return;
        }
        for (Quest q : c.quests) {
            if (!AWAIT_KNOWN.contains(q.id)) {
                selectedQuest = q.id;
                awaitChapter = "";
                return;
            }
        }
    }

    /** The paste entries of the empty-spot menu: what is on the clipboard (or was copied) decides which ones show. */
    private MenuItem[] pasteEntries(QuestBook book, Chapter chapter, int mouseX, int mouseY) {
        List<MenuItem> out = new ArrayList<>();
        String clipQuest = clipboardQuest(book);
        boolean internal = clipQuest.isEmpty() && !clipboardWins() && (!COPIED.isEmpty() || !COPIED_LINKS.isEmpty());
        if (!clipQuest.isEmpty() || internal) {
            List<String> ids = internal ? new ArrayList<>(COPIED) : List.of(clipQuest);
            List<String> tip = List.of();
            Quest first = ids.size() == 1 && COPIED_LINKS.isEmpty() ? book.quest(ids.get(0)) : null;
            if (internal && ids.isEmpty() && COPIED_LINKS.size() == 1) {
                Definitions.QuestLink copiedLink = findLink(book, COPIED_LINKS.get(0));
                first = copiedLink == null ? null : book.quest(copiedLink.linkedQuest());
            }
            boolean questsCopied = !internal || !COPIED.isEmpty();
            if (first != null) {
                tip = List.of("§f\"" + RichText.stripCodes(QuestText.titlePlain(first)) + "\"", "§8" + first.id);
            }
            boolean hasDeps = ids.stream().map(book::quest).anyMatch(q -> q != null && !q.dependencies.isEmpty());
            if (questsCopied) {
                out.add(new MenuItem("Paste Quest", "", "lib:add", true,
                        () -> pasteFromMenu(chapter, book, clipQuest, internal, false, true, mouseX, mouseY), tip));
            }
            if (questsCopied && hasDeps) {
                out.add(new MenuItem("Paste Quest (no dependencies)", "", "paste:nodeps", false,
                        () -> pasteFromMenu(chapter, book, clipQuest, internal, false, false, mouseX, mouseY)));
            }
            out.add(new MenuItem("Paste Quest Link", "", "paste:link", false,
                    () -> pasteFromMenu(chapter, book, clipQuest, internal, true, true, mouseX, mouseY), tip));
        } else {
            String task = clipboardTask(book);
            if (!task.isEmpty()) {
                out.add(new MenuItem("Paste Task", "", "lib:add", true, () -> pasteTaskAt(chapter, task, mouseX, mouseY)));
            }
            String reward = clipboardReward(book);
            if (!reward.isEmpty()) {
                out.add(new MenuItem("Paste Reward", "", "lib:add", true, () -> pasteRewardAt(chapter, reward, mouseX, mouseY)));
            }
        }
        return out.toArray(new MenuItem[0]);
    }

    private void pasteFromMenu(Chapter chapter, QuestBook book, String clipQuest, boolean internal, boolean link, boolean deps, int mouseX, int mouseY) {
        if (internal) {
            pasteCopied(chapter, book, link, deps, mouseX, mouseY);
        } else {
            pasteQuestId(chapter, book, clipQuest, link, deps, mouseX, mouseY);
        }
    }

    /** The task menu of a quest panel with "Paste Task" added when a task id is on the clipboard. */
    private MenuItem[] withPasteTask(MenuItem[] types, String owner) {
        QuestBook book = ClientQuests.book();
        String task = book == null ? "" : clipboardTask(book);
        if (task.isEmpty()) {
            return types;
        }
        MenuItem[] all = java.util.Arrays.copyOf(types, types.length + 1);
        all[types.length] = new MenuItem("Paste Task", "", "lib:add", true, () -> send("paste_task", args("id", owner, "task", task)));
        return all;
    }

    /** The reward menu of a quest panel with "Paste Reward" added when a reward id is on the clipboard. */
    private MenuItem[] withPasteReward(MenuItem[] types, String owner) {
        QuestBook book = ClientQuests.book();
        String reward = book == null ? "" : clipboardReward(book);
        if (reward.isEmpty()) {
            return types;
        }
        MenuItem[] all = java.util.Arrays.copyOf(types, types.length + 1);
        all[types.length] = new MenuItem("Paste Reward", "", "lib:add", true, () -> send("paste_reward", args("id", owner, "reward", reward)));
        return all;
    }

    private double previewDx() {
        return pasting ? ghostX - pasteMinX : ghostX - anchorX;
    }

    private double previewDy() {
        return pasting ? ghostY - pasteMinY : ghostY - anchorY;
    }

    /** The chapter the carried items are still in, or the one on screen when that chapter is gone. */
    private Chapter carrySource(QuestBook book, Chapter viewed) {
        Chapter c = book.chapter(moveFrom);
        return c != null ? c : viewed;
    }

    private List<Quest> previewQuests(QuestBook book, Chapter viewed) {
        Chapter chapter = pasting ? viewed : carrySource(book, viewed);
        List<Quest> out = new ArrayList<>();
        if (pasting) {
            for (String id : pasteQuests) {
                Quest q = book.quest(id);
                if (q != null) {
                    out.add(q);
                }
            }
            for (String id : pasteLinks) {
                Quest at = linkPreview(book, id);
                if (at != null) {
                    out.add(at);
                }
            }
            return out;
        }
        if (movingQuest != null && chapter.quests.contains(movingQuest)) {
            out.add(movingQuest);
        }
        moveGroup.stream().filter(chapter.quests::contains).forEach(out::add);
        if (!movingLink.isEmpty()) {
            Quest anchor = chapter == viewed ? linkNode(movingLink) : linkPreview(book, movingLink);
            if (anchor != null) {
                out.add(anchor);
            }
        }
        for (String id : moveLinks) {
            Quest node = chapter == viewed ? linkNode(id) : linkPreview(book, id);
            if (node != null) {
                out.add(node);
            }
        }
        return out;
    }

    /** A stand-in for a link that is not drawn right now: its quest, placed where the link is. */
    private Quest linkPreview(QuestBook book, String linkId) {
        Definitions.QuestLink l = findLink(book, linkId);
        Quest orig = l == null ? null : book.quest(l.linkedQuest());
        if (orig == null) {
            return null;
        }
        Quest at = com.levviata.reflibquests.model.DeepCopy.quest(orig, orig.id);
        at.x = l.x();
        at.y = l.y();
        return at;
    }

    private List<Definitions.ChapterImage> previewImages(QuestBook book, Chapter viewed) {
        Chapter chapter = pasting ? viewed : carrySource(book, viewed);
        List<Definitions.ChapterImage> out = new ArrayList<>();
        if (pasting) {
            for (String id : pastePictures) {
                Definitions.ChapterImage img = findImage(book, id);
                if (img != null) {
                    out.add(img);
                }
            }
            return out;
        }
        if (!movingImage.isEmpty()) {
            Definitions.ChapterImage anchor = imageById(chapter, movingImage);
            if (anchor != null) {
                out.add(anchor);
            }
        }
        for (String id : moveImages) {
            Definitions.ChapterImage img = imageById(chapter, id);
            if (img != null) {
                out.add(img);
            }
        }
        return out;
    }

    /** Whether the picture is one of those being carried by a move (not by a paste). */
    private boolean carried(String imageId) {
        return !pasting && (movingImage.equals(imageId) || moveImages.contains(imageId));
    }

    private boolean boxing;

    /** A press on a picture that becomes a box when the mouse moves, and does the click's job when it does not. */
    private boolean boxPending;
    private String pendingImage = "";
    private int pendingKind;
    private static final int PRESS_PICK = 0;
    private static final int PRESS_PROPERTIES = 1;
    private static final int PRESS_COPY = 2;
    private int boxButton = 2;
    private int boxX0;
    private int boxY0;

    private Rect clip;

    private record Hit(Rect rect, Runnable action, String tip, Runnable right) {
        Hit(Rect rect, Runnable action, String tip) {
            this(rect, action, tip, null);
        }
    }

    /** {@code options}, when not null, builds the submenu a Quick Edit row opens. */
    private record MenuItem(String label, String shortcut, String icon, boolean separator, Runnable action, List<String> tip,
            Supplier<List<MenuItem>> options) {
        MenuItem(String label, String shortcut, String icon, boolean separator, Runnable action, List<String> tip) {
            this(label, shortcut, icon, separator, action, tip, null);
        }

        MenuItem(String label, String shortcut, String icon, boolean separator, Runnable action) {
            this(label, shortcut, icon, separator, action, List.of());
        }

        static MenuItem submenu(String label, Supplier<List<MenuItem>> options) {
            return new MenuItem(label, "", "settings", false, () -> { }, List.of(), options);
        }

        MenuItem withSeparator() {
            return new MenuItem(label, shortcut, icon, true, action, tip, options);
        }

        MenuItem(String label, Runnable action) {
            this(label, "", "", false, action);
        }
    }

    private static List<MenuItem> menu = List.of();
    private static int menuX;
    private static int menuY;
    /** The open Quick Edit menu, which stays open after a pick; only valid while it is {@link #menu}. */
    private static List<MenuItem> quickMenu = List.of();
    private static Supplier<List<MenuItem>> quickSource;
    /** The book version {@link #quickMenu} was built from. */
    private static int quickVersion;
    /** The menu row the keyboard has highlighted; only valid while {@link #menuCursorFor} is the open menu. */
    private static int menuCursor = -1;
    private static List<MenuItem> menuCursorFor = List.of();
    private static boolean propsOpen;
    private static int propsScroll;
    private static int propsContentHeight;
    private static String lastPropsQuest = "";

    private final List<Hit> hits = new ArrayList<>();
    /** Item task and item reward slots drawn this frame: the bookmark key works on them. */
    private final List<ItemSlot> itemSlots = new ArrayList<>();

    private record ItemSlot(Rect rect, ItemStack stack) {}

    /** A reward slot showing a reward table, whose tooltip Shift can focus. */
    private record TableSlot(Rect rect, TableTip.Content content) {}

    private final List<TableSlot> tableSlots = new ArrayList<>();
    private final TableTip.Focus tableFocus = new TableTip.Focus();

    private static final long GLIDE_NANOS = 400_000_000L;

    /** The camera on its way to the dependencies of a quest. */
    private record Glide(String chapterId, double fromX, double fromY, double toX, double toY, double fromZoom, double toZoom, long start) {}

    private Glide glide;
    private boolean pressedOnMap;
    private boolean moved;
    private double movedDistance;
    private int lastRawX;
    private int lastRawY;

    QuestBookWidget(Rect bounds) {
        super(bounds);
    }

    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    private int listWidth() {
        return (int) Math.round(listFull * listAnim);
    }

    private int listFull = LIST_W;

    private void updateListFull(FontRenderer fr, QuestBook book) {
        int need = LIST_W;
        for (Chapter c : visibleChapters(book)) {
            boolean inGroup = !c.groupId.isEmpty() && book.groups().stream().anyMatch(g -> g.id.equals(c.groupId));
            if (inGroup && !EXPANDED_GROUPS.contains(c.groupId)) {
                continue;
            }
            String name = RichText.stripCodes(c.title.isEmpty() ? c.id : c.title);

            need = Math.max(need, 15 + (inGroup ? 7 : 0) + fr.getStringWidth(name) + (CHAPTER_ALERT.getOrDefault(c.id, false) ? 20 : 14));
        }
        for (Definitions.ChapterGroup g : book.groups()) {
            Chapter parent = g.raw.getString("chapter", "").isEmpty() ? null : book.chapter(g.raw.getString("chapter", ""));
            String gname = RichText.stripCodes(parent != null ? parent.title : g.title.isEmpty() ? g.id : g.title);
            need = Math.max(need, 14 + fr.getStringWidth(gname) + 22);
        }
        listFull = Math.min(need, Math.max(LIST_W, bounds.width() - 60));
    }

    private Rect listRect() {
        return new Rect(bounds.x(), bounds.y(), listWidth(), bounds.height());
    }

    private Rect mapRect() {
        return bounds;
    }

    private Rect propsRect() {
        return new Rect(bounds.x() + bounds.width() - DETAIL_W, bounds.y(), DETAIL_W, bounds.height());
    }

    private boolean propsOpen() {
        return isEditing() && propsOpen && detailOpen();
    }

    private Rect popupRect;

    private boolean insideFocusWindow(int mx, int my) {
        return detailRect().contains(mx, my) || propsOpen() && propsRect().contains(mx, my) || popupRect != null && popupRect.contains(mx, my);
    }

    private boolean overPanel(int mx, int my) {
        return detailOpen() && detailRect().contains(mx, my) || propsOpen() && propsRect().contains(mx, my);
    }

    private static final int TITLE_MARGIN = 32;

    /** Room the title leaves at each side of the bar: the pin, and the link icon where there is one. */
    private int titleMargin(QuestBook book, Quest q) {
        if (linkFamily(book, q.id).size() < 2) {
            return TITLE_MARGIN;
        }
        Chapter home = book.chapterOf(q.id);
        Chapter viewing = currentChapter(book);
        boolean away = home != null && viewing != null && !home.id.equals(viewing.id);
        return away ? TITLE_MARGIN + 2 : TITLE_MARGIN + 14;
    }

    private static double gridStep() {
        QuestBook b = ClientQuests.book();
        return b == null ? 0.5 : com.levviata.reflibquests.model.BookEditor.gridStep(b.settings);
    }

    private static double snapUnits(double units) {
        QuestBook b = ClientQuests.book();
        double step = b == null ? 0.5 : com.levviata.reflibquests.model.BookEditor.gridStep(b.settings);
        return Math.round(units / step) * step;
    }

    private Rect detailRect() {
        QuestBook styled = ClientQuests.book();
        if (Theme.number("full_screen_quest", 0, styled == null || selectedQuest.isEmpty() ? null : styled.quest(selectedQuest)) >= 1) {
            return bounds;
        }
        int h = Math.max(70, Math.min(bounds.height() - 40, detailContentHeight));
        int cx = bounds.x() + bounds.width() / 2;
        QuestBook rb = ClientQuests.book();
        Chapter shownIn = rb == null || selectedQuest.isEmpty() ? null : rb.chapterOf(selectedQuest);
        int w = shownIn == null ? DETAIL_W : Math.min(bounds.width() - 20, Math.max(DETAIL_W, shownIn.minWindowWidth));
        if (rb != null && !selectedQuest.isEmpty() && rb.quest(selectedQuest) != null) {

            int titleNeed = Ui.width(mc().fontRenderer, QuestText.titleRainbow(rb.quest(selectedQuest))) + 2 * titleMargin(rb, rb.quest(selectedQuest));
            w = Math.min(bounds.width() - 20, Math.max(w, titleNeed));
        }
        return new Rect(cx - w / 2, bounds.y() + (bounds.height() - h) / 2, w, h);
    }

    private boolean detailOpen() {
        return !selectedQuest.isEmpty() && ClientQuests.book() != null && ClientQuests.book().quest(selectedQuest) != null;
    }

    private static List<Chapter> visibleChapters(QuestBook book) {
        List<Chapter> out = new ArrayList<>();
        for (Chapter c : book.chapters()) {
            if (!c.alwaysInvisible || isEditing()) {
                out.add(c);
            }
        }
        return out;
    }

    private static void scissor(Rect r) {
        com.levviata.reflib.gui.Draw.scissor(r);
    }

    private static void unscissor() {
        com.levviata.reflib.gui.Draw.unscissor();
    }

    private static void rect(int x, int y, int w, int h, int argb) {
        Gui.drawRect(x, y, x + w, y + h, argb);
    }

    private static double sharedZoom = 1.0;

    private static final Map<String, double[]> VIEW_MIDDLE = new HashMap<>();

    private ViewTransform viewFor(Chapter c, Rect map) {
        ViewTransform view = viewForUnsynced(c, map);

        double midX = map.x() + map.width() / 2.0;
        double midY = map.y() + map.height() / 2.0;
        double[] before = VIEW_MIDDLE.put(c.id, new double[] {midX, midY});
        if (before != null && (before[0] != midX || before[1] != midY)) {
            view.panBy(midX - before[0], midY - before[1]);
        }
        if (view.zoom() != sharedZoom) {
            view.zoomAt(map.x() + map.width() / 2.0, map.y() + map.height() / 2.0, sharedZoom / view.zoom());
        }
        return view;
    }

    private ViewTransform viewForUnsynced(Chapter c, Rect map) {
        return VIEWS.computeIfAbsent(c.id, id -> {
            ViewTransform v = new ViewTransform(0.3, 3.0);
            v.zoomAt(0, 0, sharedZoom / v.zoom());
            Quest focus = c.autofocusId.isEmpty() ? null : c.quests.stream().filter(fq -> fq.id.equals(c.autofocusId)).findFirst().orElse(null);
            if (focus != null) {
                v.centerOn(focus.x * GRID, focus.y * GRID, map.x() + map.width() / 2.0, map.y() + map.height() / 2.0);
            } else if (!c.quests.isEmpty()) {
                double minX = Double.MAX_VALUE;
                double minY = Double.MAX_VALUE;
                double maxX = -Double.MAX_VALUE;
                double maxY = -Double.MAX_VALUE;
                for (Quest q : c.quests) {
                    minX = Math.min(minX, q.x);
                    maxX = Math.max(maxX, q.x);
                    minY = Math.min(minY, q.y);
                    maxY = Math.max(maxY, q.y);
                }
                v.centerOn((minX + maxX) / 2 * GRID, (minY + maxY) / 2 * GRID, map.x() + map.width() / 2.0, map.y() + map.height() / 2.0);
            } else {
                v.centerOn(0, 0, map.x() + map.width() / 2.0, map.y() + map.height() / 2.0);
            }
            return v;
        });
    }

    private enum State { DONE, LOCKED, ACTIVE, AVAILABLE }

    private static State stateOf(QuestBook book, ProgressEngine engine, TeamProgress p, Quest q) {
        if (p.isCompleted(q.id)) {
            return State.DONE;
        }
        if (engine.isLocked(p, q)) {
            return State.LOCKED;
        }
        return p.isStarted(q.id) ? State.ACTIVE : State.AVAILABLE;
    }

    private static int colorOf(State s) {
        switch (s) {
            case DONE:
                return 0xFF2E8B3A;
            case LOCKED:
                return Theme.chrome(0xFF555560);
            case ACTIVE:
                return 0xFFC9A227;
            default:
                return 0xFF3A6EA5;
        }
    }

    private Chapter currentChapter(QuestBook book) {
        Chapter c = book.chapter(chapterId);
        return c != null && (!c.alwaysInvisible || isEditing()) ? c : null;
    }

    @Override
    protected void drawSelf(int mouseX, int mouseY, float partialTicks) {
        hits.clear();
        carryHits.clear();
        itemSlots.clear();
        tableSlots.clear();
        FontRenderer fr = mc().fontRenderer;
        QuestArt.background(bounds);
        QuestBook book = ClientQuests.book();
        TeamProgress p = ClientQuests.progress();
        ProgressEngine engine = ClientQuests.engine();
        if (book == null || p == null || engine == null) {
            fr.drawStringWithShadow("Waiting on the server for the quest book...", bounds.x() + 10, bounds.y() + 10, 0xFFFFFF);
            return;
        }
        if (stateVersion != ClientQuests.bookVersion()) {
            boolean fresh = stateVersion < 0 || ClientQuests.bookVersion() < stateVersion;
            stateVersion = ClientQuests.bookVersion();
            if (fresh) {
                VIEWS.clear();
                VIEW_MIDDLE.clear();
                chapterId = "";
                selectedQuest = "";
                listScroll = 0;
            } else {

                if (book.chapter(chapterId) == null) {
                    chapterId = "";
                }
                if (book.quest(selectedQuest) == null) {
                    selectedQuest = "";
                }
                VIEWS.keySet().removeIf(id -> book.chapter(id) == null);
            }
        }
        openCreated(book);
        takeFocus(book);
        List<Chapter> chapters = visibleChapters(book);
        if (currentChapter(book) == null) {
            chapterId = chapters.isEmpty() ? "" : chapters.get(0).id;
        }
        Chapter chapter = currentChapter(book);
        if (!selectedQuest.isEmpty() && !selectedQuest.equals(viewedTop)) {
            viewedTop = selectedQuest;
            VIEWED.add(selectedQuest);
            if (VIEWED.size() > 500) {
                VIEWED.remove(0);
            }
        }
        Rect map = mapRect();
        // Opening a quest ends a selection made outside edit mode, and so does switching to edit mode.
        if (viewSelection && (isEditing() || detailOpen())) {
            clearViewSelection();
        }
        // The dependency picked in the list stays selected on the map once the panel it opened is closed.
        if (!pendingDependencyPick.isEmpty() && !detailOpen()) {
            Quest pick = book.quest(pendingDependencyPick);
            Chapter pickChapter = pick == null ? null : book.chapterOf(pick.id);
            pendingDependencyPick = "";
            if (pick != null && pickChapter != null) {
                chapterId = pickChapter.id;
                selectionChapter = pickChapter.id;
                SELECTION.clear();
                IMAGE_SELECTION.clear();
                LINK_SELECTION.clear();
                SHORTCUT_PICK.clear();
                SHORTCUT_PICK.add(pick.id);
                SELECTION.add(pick.id);
                viewSelection = !isEditing();
            }
        }
        if (chapter == null) {
            fr.drawStringWithShadow("This book has no chapters.", map.x() + 140, map.y() + 10, 0xAAAAAA);
        } else {

            Rect visibleMap = propsOpen() ? new Rect(map.x(), map.y(), map.width() - DETAIL_W, map.height()) : map;
            applyDragFromMouse();
            stepGlide(chapter, map);
            if (pasting && !chapter.id.equals(pasteChapter)) {
                pasting = false;
            }
            scissor(visibleMap);
            drawMap(fr, book, engine, p, chapter, map);
            unscissor();
        }
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        drawChapterList(fr, book, p, chapters, mouseX, mouseY);
        drawHeader(fr, book, engine, p, mouseX, mouseY);
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        drawBottomBar(fr, mouseX, mouseY);
        if (chapter != null && detailOpen()) {

            GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
            ScaledResolution whole = new ScaledResolution(mc());

            Gui.drawRect(0, 0, whole.getScaledWidth(), whole.getScaledHeight(), 0x78000000);
            scissor(detailRect());
            drawQuestWindow(fr, book, engine, p);
            unscissor();
            if (propsOpen()) {
                GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
                scissor(propsRect());
                drawEditDetail(fr, book);
                unscissor();
            }
        }
        if (searching) {
            GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
            drawSearchResults(fr, book, p, mouseX, mouseY);
        }
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        drawMenu(fr, mouseX, mouseY);
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        List<String> tip = computeTooltip(mouseX, mouseY);
        List<String> missingText = Untranslated.takeHover(mouseX, mouseY);
        if (!missingText.isEmpty()) {
            List<String> joined = new ArrayList<>(tip == null ? List.of() : tip);
            joined.addAll(missingText);
            tip = joined;
        }
        boolean overMenu = !menu.isEmpty() && menuRect(menu).contains(mouseX, mouseY);
        ScaledResolution res = new ScaledResolution(mc());
        if (!detailOpen() || searching || !menu.isEmpty()) {
            tableFocus.cancel();
        }
        TableTip.Content table = overMenu || searching ? null : tableUnder(mouseX, mouseY);
        if (!tableFocus.draw(fr, table, mouseX, mouseY, res.getScaledWidth(), res.getScaledHeight())
                && tip != null && !tip.isEmpty() && !overMenu) {
            Ui.drawTooltip(fr, tip, mouseX, mouseY, res.getScaledWidth(), res.getScaledHeight());
        } else if (overMenu) {
            List<String> menuTip = menuTipAt(mouseX, mouseY);
            if (!menuTip.isEmpty()) {
                Ui.drawTooltip(fr, menuTip, mouseX, mouseY, res.getScaledWidth(), res.getScaledHeight());
            }
        }
    }

    private List<String> menuTipAt(int mouseX, int mouseY) {
        Rect box = menuRect(menu);
        if (!box.contains(mouseX, mouseY)) {
            return List.of();
        }
        int y = box.y() + MENU_TOP;
        for (MenuItem m : menu) {
            y += m.separator() ? MENU_SEP : 0;
            if (mouseY >= y && mouseY < y + MENU_ROW) {
                return m.action() == null ? List.of() : m.tip();
            }
            y += MENU_ROW;
        }
        return List.of();
    }

    private TableTip.Content tableUnder(int mouseX, int mouseY) {
        if (!detailOpen() || !insideFocusWindow(mouseX, mouseY)) {
            return null;
        }
        for (TableSlot slot : tableSlots) {
            if (slot.rect().contains(mouseX, mouseY)) {
                return slot.content();
            }
        }
        return null;
    }

    private void applyDragFromMouse() {
        if (boxPending && Math.abs(lastMouseX - boxX0) + Math.abs(lastMouseY - boxY0) > 4) {
            boxPending = false;
            pendingImage = "";
            boxing = true;
        }
        if (moving()) {
            updateGhost();
            return;
        }
        if (!pressedOnMap) {
            return;
        }
        if (!Mouse.isButtonDown(0)) {
            return;
        }
        double factor = new ScaledResolution(mc()).getScaleFactor();
        int rawX = Mouse.getX();
        int rawY = Mouse.getY();
        double dx = (rawX - lastRawX) / factor;
        double dy = (lastRawY - rawY) / factor;
        lastRawX = rawX;
        lastRawY = rawY;
        if (dx == 0 && dy == 0) {
            return;
        }
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter != null) {
            viewFor(chapter, mapRect()).panBy(dx, dy);
        }
        movedDistance += Math.abs(dx) + Math.abs(dy);
        if (movedDistance > 4) {
            moved = true;
            glide = null;
        }
    }

    private static void toggleSearch() {
        searching = !searching;
        if (searching) {
            QUERY.replaceAllText("");
            cachedQuery = null;
        }
    }

    private void refreshResults(QuestBook book, TeamProgress p) {
        String q = QUERY.text();
        if (!q.equals(cachedQuery) || cachedBookVersion != ClientQuests.bookVersion() || cachedProgress != p) {
            cachedQuery = q;
            cachedBookVersion = ClientQuests.bookVersion();
            cachedProgress = p;
            results = QuestSearch.search(book, p, q, 10);
        }
    }

    private void pickResult(QuestSearch.Result r) {
        QuestBook book = ClientQuests.book();
        Chapter c = book == null ? null : book.chapter(r.chapterId());
        Quest q = book == null ? null : book.quest(r.questId());
        if (c == null || q == null) {
            return;
        }
        chapterId = c.id;
        selectedQuest = q.id;
        Rect map = mapRect();
        viewFor(c, map).centerOn(q.x * GRID, q.y * GRID, map.x() + map.width() / 2.0, map.y() + map.height() / 2.0);
        searching = false;
    }

    private static List<QuestSectionRows.Line> searchRows = List.of();
    private static String rowsQuery = null;
    private static int rowsVersion = -1;
    private static TeamProgress rowsProgress;
    private static int searchScroll;
    private static final int SEARCH_ROW = QuestSectionRows.ROW;

    private void buildRows(QuestBook book, TeamProgress p) {
        String q = QUERY.text();
        if (q.equals(rowsQuery) && rowsVersion == ClientQuests.bookVersion() && rowsProgress == p) {
            return;
        }
        rowsQuery = q;
        rowsVersion = ClientQuests.bookVersion();
        rowsProgress = p;
        searchScroll = 0;
        List<String> words = new ArrayList<>();
        for (String w : q.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+")) {
            if (!w.isEmpty()) {
                words.add(w);
            }
        }
        java.util.Comparator<Quest> byTitle = java.util.Comparator.comparing(x -> RichText.stripCodes(QuestText.rawTitle(x)).toLowerCase(java.util.Locale.ROOT));
        List<QuestSectionRows.Line> all = new ArrayList<>();
        for (Chapter c : book.chapters()) {
            if (c.alwaysInvisible && !isEditing()) {
                continue;
            }
            boolean titleMatches = matches(words, QuestSectionRows.chapterName(c));
            List<Quest> found = new ArrayList<>();
            for (Quest quest : c.quests) {
                if (!QuestRules.isVisible(book, p, quest) || !QuestRules.detailsVisible(book, p, quest)) {
                    continue;
                }
                StringBuilder hay = new StringBuilder(RichText.stripCodes(QuestText.rawTitle(quest))).append('\n').append(RichText.stripCodes(quest.subtitle));
                for (String line : quest.description) {
                    hay.append('\n').append(RichText.stripCodes(line));
                }
                if (matches(words, hay.toString() + "\n" + quest.id)) {
                    found.add(quest);
                }
            }
            found.sort(byTitle);
            if (!titleMatches && found.isEmpty()) {
                continue;
            }
            all.add(new QuestSectionRows.Line(c, null));
            for (Quest quest : found) {
                all.add(new QuestSectionRows.Line(c, quest));
            }
        }
        searchRows = all;
    }

    private static boolean matches(List<String> words, String text) {
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        for (String w : words) {
            if (!lower.contains(w)) {
                return false;
            }
        }
        return true;
    }

    private void pickRow(QuestSectionRows.Line row) {
        QuestBook book = ClientQuests.book();
        if (book == null) {
            return;
        }
        if (row.header()) {
            chapterId = row.chapter().id;
            selectedQuest = "";
            searching = false;
        } else {
            pickResult(new QuestSearch.Result(row.quest().id, row.chapter().id, RichText.stripCodes(QuestText.rawTitle(row.quest())), ""));
        }
    }

    private Rect searchWindow() {
        int w = Math.min(330, bounds.width() - 40);
        int h = Math.min(260, bounds.height() - 40);
        return new Rect(bounds.x() + (bounds.width() - w) / 2, bounds.y() + (bounds.height() - h) / 2, w, h);
    }

    private void drawSearchResults(FontRenderer fr, QuestBook book, TeamProgress p, int mouseX, int mouseY) {
        buildRows(book, p);
        Rect win = searchWindow();
        Gui.drawRect(bounds.x(), bounds.y(), bounds.x() + bounds.width(), bounds.y() + bounds.height(), 0x99000000);
        Ui.window(win, 20);
        fr.drawStringWithShadow("Select Quest Object", win.x() + 7, win.y() + 7, 0xFFFFFF);
        Rect close = new Rect(win.x() + win.width() - 3 - Ui.CLOSE_SIZE, win.y() + 2, Ui.CLOSE_SIZE, Ui.CLOSE_SIZE);
        Ui.closeButton(close, close.contains(mouseX, mouseY));
        hits.add(new Hit(close, () -> searching = false, "Close"));
        Rect field = new Rect(win.x() + 6, win.y() + 20, win.width() - 26, 14);
        boolean caret = (System.currentTimeMillis() / 500) % 2 == 0;
        RewardTablesScreen.drawFieldText(fr, field, QUERY);
        Rect list = new Rect(win.x() + 6, win.y() + 38, win.width() - 26 - com.levviata.reflib.gui.Metrics.SCROLL_W, win.height() - 44);
        Ui.content(list);
        int visible = list.height() / SEARCH_ROW;
        int maxScroll = Math.max(0, searchRows.size() - visible);
        searchScroll = Math.max(0, Math.min(maxScroll, searchScroll));
        for (int i = 0; i < visible && searchScroll + i < searchRows.size(); i++) {
            QuestSectionRows.Line row = searchRows.get(searchScroll + i);
            Rect rr = new Rect(list.x() + 1, list.y() + i * SEARCH_ROW, list.width() - 2, SEARCH_ROW);
            QuestSectionRows.draw(fr, rr, row, rr.contains(mouseX, mouseY), false);
            hits.add(new Hit(rr, () -> pickRow(row), null));
        }
        if (searchRows.isEmpty() && QUERY.text().length() > 0) {
            com.levviata.reflib.gui.Draw.emptyState(list, "Nothing found.", Ui.palette());
        }

        Rect bar = new Rect(list.x() + list.width() + 3, list.y(), com.levviata.reflib.gui.Metrics.SCROLL_W, list.height());
        com.levviata.reflib.gui.Draw.scrollbar(bar, searchScroll, visible, searchRows.size(), Ui.palette(), false);
    }

    private static boolean anyClaimable(QuestBook book, ProgressEngine engine, TeamProgress p, UUID me) {
        for (Quest q : book.allQuests()) {
            if (claimable(engine, p, me, q)) {
                return true;
            }
        }
        return false;
    }

    private static boolean claimable(ProgressEngine engine, TeamProgress p, UUID me, Quest q) {
        if (me == null || !p.isCompleted(q.id)) {
            return false;
        }
        QuestBook book = ClientQuests.book();
        for (Reward r : q.rewards) {
            if (engine.canClaim(p, me, r) && (book == null || QuestText.grantable(book, r, 0))) {
                return true;
            }
        }
        return false;
    }

    private int iconButton(int x, int y, String texture, String fallback, String tip, Runnable action, int mouseX, int mouseY) {
        FontRenderer fr = mc().fontRenderer;
        boolean art = QuestArt.available() && QuestArt.has("textures/gui/" + texture + ".png");
        Rect r = new Rect(x, y, 20, 20);
        Ui.vanillaButton(r, r.contains(mouseX, mouseY));
        if (art) {
            QuestArt.quad(QuestArt.guiTexture(texture), r.x() + 2, r.y() + 2, 16, 16, 0xFFFFFFFF);
        } else {
            fr.drawStringWithShadow(fallback, r.x() + 10 - fr.getStringWidth(fallback) / 2, r.y() + 6, 0xFFFFFF);
        }
        hits.add(new Hit(r, action, tip));
        return y + 22;
    }

    private static void panelBox(Rect r, int fill) {
        Gui.drawRect(r.x(), r.y(), r.x() + r.width(), r.y() + r.height(), Theme.chrome(0xFF1B1D1E));
        Gui.drawRect(r.x() + 1, r.y() + 1, r.x() + r.width() - 1, r.y() + r.height() - 1, Theme.chrome(0xFF2B2D31));
        Gui.drawRect(r.x() + 1, r.y() + 1, r.x() + r.width() - 1, r.y() + r.height() - 1, fill);
    }

    private void drawHeader(FontRenderer fr, QuestBook book, ProgressEngine engine, TeamProgress p, int mouseX, int mouseY) {
        int left = bounds.x() + listWidth();
        if (searching) {

        } else if (isEditing() && !linkFrom.isEmpty()) {
            String text = "Click the quest that must be done first (Esc cancels)";
            fr.drawStringWithShadow(fr.trimStringToWidth(text, bounds.width() - LIST_W - 80), left + 10, bounds.y() + 8, 0xFFB050);
        }

        int x = bounds.x() + bounds.width() - 26 - (propsOpen() ? DETAIL_W : 0);
        int y = bounds.y() + 6;
        UUID me = mc().player == null ? null : mc().player.getUniqueID();
        refreshAlerts(book, engine, p, me);
        boolean claimable = anyAlert;
        int bagY = y;
        y = iconButton(x, y, "collect_rewards", "$", claimable ? "Select Rewards" : "No rewards to claim", () -> {
            if (anyAlert) {
                mc().displayGuiScreen(new RewardsScreen(mc().currentScreen));
            }
        }, mouseX, mouseY);
        if (claimable) {
            Ui.alert(x + 12, bagY - 3, 9);
        }

        Rect emergency = new Rect(x, y, 20, 20);
        Ui.vanillaButton(emergency, emergency.contains(mouseX, mouseY));
        RenderHelper.enableGUIStandardItemLighting();
        mc().getRenderItem().renderItemAndEffectIntoGUI(new ItemStack(Blocks.ENDER_CHEST), emergency.x() + 2, emergency.y() + 2);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        hits.add(new Hit(emergency, () -> mc().displayGuiScreen(new EmergencyItemsScreen(mc().currentScreen)), "Emergency Items"));
        y += 22;

        ClientPrefs.ensureLoaded();
        Rect autoPin = new Rect(x, y, 20, 20);
        Ui.vanillaButton(autoPin, autoPin.contains(mouseX, mouseY));
        if (!Ui.questsGui("pin", x + 2, y + 2, 16, 16, ClientPrefs.autoPinEnabled ? 0xFFF8BD1C : 0xFFDBDBDB)) {
            fr.drawStringWithShadow("P", x + 7, y + 6, ClientPrefs.autoPinEnabled ? 0xF8BD1C : 0xDBDBDB);
        }
        hits.add(new Hit(autoPin, () -> {
            ClientPrefs.autoPinEnabled = !ClientPrefs.autoPinEnabled;
            ClientPrefs.save();
        }, "Auto-pin: " + (ClientPrefs.autoPinEnabled ? "Enabled" : "Disabled")));
        y += 22;

        Rect keys = new Rect(x, y, 20, 20);
        Ui.vanillaButton(keys, keys.contains(mouseX, mouseY));
        if (!Ui.icon(Ui.LIBRARY, "textures/icons/keyboard.png", x + 2, y + 2, 16, 16, 0xFFFFFFFF)) {
            fr.drawStringWithShadow("K", x + 7, y + 6, 0xFFFFFF);
        }
        hits.add(new Hit(keys, () -> mc().displayGuiScreen(new KeyReferenceScreen(mc().currentScreen)), "Key Reference"));

        Rect wiki = new Rect(x, y + 22, 20, 20);
        Ui.vanillaButton(wiki, wiki.contains(mouseX, mouseY));
        if (!Ui.icon(Ui.LIBRARY, "textures/icons/info.png", x + 2, y + 24, 16, 16, 0xFFFFFFFF)) {
            fr.drawStringWithShadow("i", x + 8, y + 28, 0x55AAFF);
        }
        hits.add(new Hit(wiki, () -> { }, "Open Wiki"));

        int by = bounds.y() + bounds.height() - 26;
        Rect prefs = new Rect(x, by, 20, 20);
        Ui.vanillaButton(prefs, prefs.contains(mouseX, mouseY));
        if (mc().player != null) {
            mc().getTextureManager().bindTexture(mc().player.getLocationSkin());
            GlStateManager.color(1f, 1f, 1f, 1f);
            Gui.drawScaledCustomSizeModalRect(prefs.x() + 2, prefs.y() + 2, 8, 8, 8, 8, 16, 16, 64, 64);
            Gui.drawScaledCustomSizeModalRect(prefs.x() + 2, prefs.y() + 2, 40, 8, 8, 8, 16, 16, 64, 64);
        }
        hits.add(new Hit(prefs, () -> mc().displayGuiScreen(new PreferencesScreen(mc().currentScreen)), BookKeys.PREFERENCES.getKeyCode() == Keyboard.KEY_NONE ? "Player Preferences"
                : "Player Preferences\n\u00a77[" + BookKeys.label(BookKeys.PREFERENCES) + "]"));
        if (ClientQuests.canEdit()) {
            iconButton(x, by - 22, ClientQuests.editing() ? "editor" : "editor_white", "E", "Editing Mode for '" + (mc().player == null ? "" : mc().player.getName()) + "' " + (ClientQuests.editing() ? "Enabled" : "Disabled"), () -> {
                boolean turnOn = !ClientQuests.editing();
                if (!turnOn) {
                    // Queued edits can only be sent while edit mode is still on.
                    TableEdits.flush();
                }
                ClientQuests.onPerms(true, turnOn);
                QuestNet.edit("edit_mode", DataNode.Compound.empty().with("enabled", turnOn));
                linkFrom = "";
            }, mouseX, mouseY);
            if (ClientQuests.editing()) {
                boolean canUndo = ClientQuests.undoCount() > 0 || TableEdits.hasPending();
                boolean canRedo = ClientQuests.redoCount() > 0 && !TableEdits.hasPending();
                Rect redo = new Rect(x, by - 88, 20, 20);
                Rect undo = new Rect(x, by - 66, 20, 20);
                Ui.historyButton(redo, redo.contains(mouseX, mouseY), canRedo, true);
                Ui.historyButton(undo, undo.contains(mouseX, mouseY), canUndo, false);
                hits.add(new Hit(redo, () -> redoEdit(),
                        canRedo ? String.join("\n", ChangeLog.historyTip(false, "Ctrl + Y", ClientQuests.redoLabel())) : "Nothing to redo"));
                hits.add(new Hit(undo, () -> undoEdit(),
                        canUndo ? String.join("\n", ChangeLog.historyTip(true, "Ctrl + Z", TableEdits.hasPending() ? "" : ClientQuests.undoLabel())) : "Nothing to undo"));
                Rect cog = new Rect(x, by - 44, 20, 20);
                Ui.vanillaButton(cog, cog.contains(mouseX, mouseY));
                if (!Ui.questsGui("settings", cog.x() + 2, cog.y() + 2, 16, 16, 0xFFDBDBDB)) {
                    fr.drawStringWithShadow("S", cog.x() + 7, cog.y() + 6, 0xFFFFFF);
                }
                hits.add(new Hit(cog, () -> openMenu(lastMouseX, lastMouseY,
                        new MenuItem("Edit File", "", "settings",  false,
                                () -> mc().displayGuiScreen(new BookSettingsScreen(mc().currentScreen, ClientQuests.book()))),
                        new MenuItem("Reset Progress", "", "lib:undo", false, () -> confirmBook("Wipe your team's progress?", "reset_progress", true)),
                        new MenuItem("Complete Instantly", "", "lib:check", false, () -> confirmBook("Finish this task right now?", "complete_quest", false)),
                        new MenuItem("Edit Reward Tables", "", "collect_rewards", false,
                                () -> mc().displayGuiScreen(new RewardTablesScreen(mc().currentScreen))),
                        new MenuItem("Save Now (to Server)", "", "", false, () -> send("save_now", DataNode.Compound.empty())),
                        new MenuItem("Open Wiki", "", "", false, () -> { })), "Settings"));
            }
        }
    }

    private void confirmBook(String question, String op, boolean destructive) {
        confirmModal(question, destructive, () -> send(op, args("all", true)));
    }

    /** Asks {@code question} in the mod's one confirm dialog and runs {@code yes} only on Yes. */
    private void confirmModal(String question, boolean destructive, Runnable yes) {
        mc().displayGuiScreen(Confirm.screen(mc().currentScreen, question, yes, destructive));
    }

    private void drawChapterList(FontRenderer fr, QuestBook book, TeamProgress p, List<Chapter> chapters, int mouseX, int mouseY) {

        ClientPrefs.ensureLoaded();
        listPinned = ClientPrefs.chapterPanelPinned;
        long now = System.nanoTime();
        double dtMs = listLastNanos == 0 ? 0 : Math.min(100, (now - listLastNanos) / 1e6);
        listLastNanos = now;
        boolean focusTaken = detailOpen() || searching;
        boolean want = listPinned || !focusTaken && (mouseX < bounds.x() + 8 || listAnim > 0 && mouseX < bounds.x() + listWidth() + 6);
        listAnim = Math.max(0, Math.min(1, listAnim + (want ? 1 : -1) * dtMs / 210.0));
        if (listAnim < 1) {

            Ui.vanillaPageArrow(bounds.x() + 4, bounds.y() + bounds.height() / 2 - 8, mouseX < bounds.x() + 8, (float) (1 - listAnim));
        }
        if (listWidth() <= 0) {
            return;
        }
        updateListFull(fr, book);
        Rect r = new Rect(bounds.x() - (listFull - listWidth()), bounds.y(), listFull, bounds.height());
        Ui.sidebar(r, 18);
        Gui.drawRect(r.x() + r.width() - 1, r.y(), r.x() + r.width(), r.y() + r.height(), 0xFF000000);
        Gui.drawRect(r.x() + r.width() - 2, r.y(), r.x() + r.width() - 1, r.y() + r.height(), Theme.chrome(0xFF555555));

        hotbarRim(new Rect(r.x() + 2, r.y() + 2, r.width() - 6, 15), 0.55f);
        ItemStack bookIcon = QuestText.stackOf(book.settings.get("icon"));
        int titleX = r.x() + 16;
        if (bookIcon != null) {
            drawItem(bookIcon, r.x() + 2, r.y() + 4, 0.67f);
        }
        Ui.drawText(fr, RichText.toRainbowAware(book.settings.getString("title", "Quest Book")), titleX, r.y() + 5, 0xFFFFFF, r.width() - (titleX - r.x()) - 26);
        Rect pinBox = new Rect(r.x() + r.width() - 15, r.y() + 4, 10, 10);
        if (isEditing()) {
            Rect plusBox = new Rect(pinBox.x() - 14, r.y() + 4, 10, 10);
            if (!Ui.icon(Ui.LIBRARY, "textures/icons/add.png", plusBox.x() - 1, plusBox.y() - 1, 12, 12, 0xFFFFFFFF)) {
                fr.drawStringWithShadow("+", plusBox.x() + 2, plusBox.y() + 1, 0x7BD21E);
            }
            final int menuAtX = plusBox.x();
            final int menuAtY = plusBox.y() + 12;
            hits.add(new Hit(plusBox, () -> addMenu(menuAtX, menuAtY), "Add a chapter or group"));
        }
        if (!Ui.questsGui("pin", pinBox.x(), pinBox.y(), 10, 10, listPinned ? 0xFFF8BD1C : 0xFFDBDBDB)) {
            fr.drawStringWithShadow("P", pinBox.x() + 2, pinBox.y() + 1, listPinned ? 0xF8BD1C : 0xDBDBDB);
        }
        hits.add(new Hit(pinBox, () -> {
            listPinned = !listPinned;
            ClientPrefs.chapterPanelPinned = listPinned;
            ClientPrefs.save();
        }, listPinned ? "Unpin" : "Pin"));
        Rect body = new Rect(r.x(), r.y() + 18, r.width() - 1, r.height() - 18);
        scissor(body);
        int y = body.y() - listScroll;
        final int top = y;
        Chapter current = currentChapter(book);

        if (current != null && !current.groupId.isEmpty() && !current.id.equals(lastListChapter)) {
            EXPANDED_GROUPS.add(current.groupId);
        }
        lastListChapter = current == null ? "" : current.id;

        java.util.Set<String> parentChapters = new java.util.HashSet<>();
        for (Definitions.ChapterGroup g : book.groups()) {
            String parent = g.raw.getString("chapter", "");
            if (!parent.isEmpty() && book.chapter(parent) != null) {
                parentChapters.add(parent);
            }
        }
        List<Chapter> loose = new ArrayList<>();
        for (Chapter c : chapters) {
            if (parentChapters.contains(c.id)) {
                continue;
            }
            if (c.groupId.isEmpty() || book.groups().stream().noneMatch(g -> g.id.equals(c.groupId))) {
                loose.add(c);
            }
        }
        for (Chapter c : loose) {
            y = chapterRow(fr, book, p, c, body, y, 0, mouseX, mouseY);
        }
        for (Definitions.ChapterGroup g : book.groups()) {
            List<Chapter> inGroup = new ArrayList<>();
            for (Chapter c : chapters) {
                if (c.groupId.equals(g.id)) {
                    inGroup.add(c);
                }
            }
            if (inGroup.isEmpty() && !isEditing()) {
                continue;
            }
            boolean open = EXPANDED_GROUPS.contains(g.id);
            Rect row = new Rect(body.x() + 1, y, body.width() - 2, 17);
            Chapter parentChapter = g.raw.getString("chapter", "").isEmpty() ? null : book.chapter(g.raw.getString("chapter", ""));
            boolean groupSelected = parentChapter != null && parentChapter.id.equals(chapterId);
            if (groupSelected) {
                Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), 0xFF88898B);
                Gui.drawRect(row.x() + 1, row.y() + 1, row.x() + row.width() - 1, row.y() + row.height() - 1, Theme.chrome(0xFF4C4F55));
            } else if (row.contains(mouseX, mouseY)) {
                Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), Theme.chrome(0xFF4C5055));
            }
            // The header shows the title of the chapter it stands for, or else the group's own title.
            String headerKey = parentChapter != null ? Untranslated.chapter(parentChapter.id, "title") : Untranslated.group(g.id);
            if (untranslated(headerKey)) {
                Untranslated.wash(row, headerKey);
            }

            if (!Ui.questsGui(open ? "arrow_expanded" : "arrow_collapsed", row.x() + 3, row.y() + 4, 8, 8, 0xFFDDDDDD)) {
                fr.drawString(open ? "v" : ">", row.x() + 3, row.y() + 4, 0xBBBBBB);
            }
            String groupTitle = parentChapter != null ? parentChapter.title : g.title;
            Ui.drawText(fr, groupTitle.isEmpty() ? g.id : RichText.toRainbowAware(groupTitle), row.x() + 13, row.y() + 5,
                    parentChapter != null ? 0xFFFFFF : 0xD0D0D0, row.width() - 15);
            final String gid = g.id;
            final String parentId = parentChapter == null ? "" : parentChapter.id;
            final Definitions.ChapterGroup group = g;

            Runnable groupMenu = !isEditing() ? null : () -> openMenu(lastMouseX, lastMouseY,
                    new MenuItem("\"" + RichText.stripCodes(group.title) + "\"", "", "", false, null),
                    new MenuItem("Move", "", "lib:up", true, () -> send("move_group", args("id", gid, "by", -1))),
                    new MenuItem("Move", "", "lib:down", false, () -> send("move_group", args("id", gid, "by", 1))),
                    new MenuItem("Edit", "", "settings", false, () -> {
                        Chapter parent = group.raw.getString("chapter", "").isEmpty() ? null : ClientQuests.book().chapter(group.raw.getString("chapter", ""));
                        if (parent != null) {
                            askText("Chapter", parent.title, 120, name -> send("rename_chapter", args("id", parent.id, "title", name)));
                        } else {
                            askText("Chapter Group", group.title, 120, name -> send("rename_group", args("id", gid, "title", name)));
                        }
                    }),
                    new MenuItem("Quick Edit Properties...", "", "settings", false, () -> openQuick(lastMouseX, lastMouseY, () -> List.of(
                            menuHeader(RichText.stripCodes(group.title)),
                            MenuItem.submenu("Hold in Chapter...", () -> holdingChapterRows(gid)).withSeparator()))),
                    new MenuItem("Delete", "", "lib:remove", false, () -> send("delete_group", args("id", gid))),
                    new MenuItem("Complete Instantly", "", "lib:check", false, () -> {
                        QuestBook gb = ClientQuests.book();
                        if (gb != null) {
                            for (Chapter gc : gb.chapters()) {
                                if (gc.groupId.equals(gid)) {
                                    send("complete_quest", args("chapter", gc.id));
                                }
                            }
                        }
                    }),
                    new MenuItem("Copy ID", "", "lib:info", false, () -> GuiScreen.setClipboardString(gid)));
            Hit groupHit = new Hit(row, () -> {
                if (!parentId.isEmpty()) {
                    chapterId = parentId;
                    selectedQuest = "";
                }
                if (!EXPANDED_GROUPS.remove(gid)) {
                    EXPANDED_GROUPS.add(gid);
                }
            }, null, groupMenu);
            hits.add(groupHit);
            carryHits.add(groupHit);
            if (isEditing()) {
                Rect plus = new Rect(row.x() + row.width() - 12 - (listBar != null ? com.levviata.reflib.gui.Metrics.SCROLL_W + 3 : 0), row.y() + 3, 10, 10);
                if (!Ui.icon(Ui.LIBRARY, "textures/icons/add.png", plus.x() - 1, plus.y() - 1, 12, 12, 0xFFFFFFFF)) {
                    fr.drawStringWithShadow("+", plus.x() + 2, plus.y() + 1, 0x7BD21E);
                }
                final int promptX = plus.x();
                final int promptY = plus.y() + 12;
                hits.add(new Hit(plus, () -> mc().displayGuiScreen(new NamePrompt(mc().currentScreen, promptX, promptY, "Chapter", "", 120,
                        name -> send("create_chapter", args("title", name, "group", gid)))), "Add a chapter to this group"));
            }
            y += 17;
            if (open) {
                for (Chapter c : inGroup) {
                    y = chapterRow(fr, book, p, c, body, y, 7, mouseX, mouseY);
                }
            }
        }
        listContentHeight = y - top + 4;
        int viewH = body.height();
        listScroll = Math.max(0, Math.min(listScroll, Math.max(0, listContentHeight - viewH)));
        listBar = null;
        if (listContentHeight > viewH) {

            int bx = r.x() + r.width() - com.levviata.reflib.gui.Metrics.SCROLL_W - 2;
            listBar = new Rect(bx, body.y(), com.levviata.reflib.gui.Metrics.SCROLL_W, viewH);
            listBarThumb = com.levviata.reflib.gui.Draw.scrollbar(listBar, listScroll, viewH, listContentHeight, Ui.palette(),
                    draggingListBar).height();
        }
        unscissor();
    }

    private static void playClick() {
        mc().getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.getMasterRecord(
                net.minecraft.init.SoundEvents.UI_BUTTON_CLICK, 1.0f));
    }

    private static final net.minecraft.util.ResourceLocation WIDGETS = new net.minecraft.util.ResourceLocation("textures/gui/widgets.png");

    private static void hotbarRim(Rect r, float alpha) {
        mc().getTextureManager().bindTexture(WIDGETS);
        GlStateManager.enableBlend();
        GlStateManager.color(1f, 1f, 1f, alpha);
        int c = 3;
        Gui.drawScaledCustomSizeModalRect(r.x() + c, r.y() + r.height() - c, c, 22 + 24 - c, 24 - 2 * c, c, r.width() - 2 * c, c, 256, 256);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private void addMenu(int x, int y) {
        GuiScreen screen = mc().currentScreen;
        openMenu(x, y,
                new MenuItem("Chapter", "", "lib:add", false, () -> mc().displayGuiScreen(new NamePrompt(screen, x, y, "Chapter", "", 120,
                        name -> send("create_chapter", args("title", name))))),
                new MenuItem("Chapter Group", "", "lib:add", false, () -> mc().displayGuiScreen(new NamePrompt(screen, x, y, "Chapter Group", "", 120,
                        name -> send("create_group", args("title", name, "id", RewardTablesScreen.newId()))))));
    }

    private List<MenuItem> holdingChapterRows(String groupId) {
        QuestBook book = ClientQuests.book();
        if (book == null) {
            return null;
        }
        List<MenuItem> items = new ArrayList<>();
        items.add(new MenuItem("(no chapter)", "", "", false, () -> send("set_group_chapter", args("id", groupId, "chapter", ""))));
        for (Chapter c : book.chapters()) {
            if (c.groupId.equals(groupId)) {
                continue;
            }
            final String cid = c.id;
            items.add(new MenuItem(RichText.stripCodes(c.title.isEmpty() ? c.id : c.title), "", "", false,
                    () -> send("set_group_chapter", args("id", groupId, "chapter", cid))));
        }
        return items;
    }

    private void chooseGroup(String chapterId) {
        QuestBook book = ClientQuests.book();
        if (book == null) {
            return;
        }
        List<MenuItem> items = new ArrayList<>();
        items.add(new MenuItem("Move to which group?", "", "", false, null));
        items.add(new MenuItem("(no group)", "", "", true, () -> send("set_chapter_group", args("id", chapterId, "group", ""))));
        for (Definitions.ChapterGroup g : book.groups()) {
            final String gid = g.id;
            items.add(new MenuItem(RichText.stripCodes(g.title.isEmpty() ? g.id : g.title), "", "", false,
                    () -> send("set_chapter_group", args("id", chapterId, "group", gid))));
        }
        menu = items;
        menuX = lastMouseX;
        menuY = lastMouseY;
    }

    private static int balancedPerRow(int slots) {
        int rows = Math.max(1, (slots + 3) / 4);
        return Math.max(1, (slots + rows - 1) / rows);
    }

    private int chapterRow(FontRenderer fr, QuestBook book, TeamProgress p, Chapter c, Rect body, int y, int indent, int mouseX, int mouseY) {
        Rect row = new Rect(body.x() + 1, y, body.width() - 2, 14);
        boolean selected = c.id.equals(chapterId);
        boolean hover = row.contains(mouseX, mouseY);
        if (hover && !selected) {
            Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), Theme.chrome(0xFF4C5055));
        }
        if (selected) {

            Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), 0xFF88898B);
            Gui.drawRect(row.x() + 1, row.y() + 1, row.x() + row.width() - 1, row.y() + row.height() - 1, Theme.chrome(0xFF4C4F55));
        }
        if (untranslated(Untranslated.chapter(c.id, "title"))) {
            Untranslated.wash(row, Untranslated.chapter(c.id, "title"));
        }

        int tx = row.x() + 15 + indent;
        boolean chapterDone = p != null && QuestRules.chapterCompleted(p, c);

        boolean ownIcon = !c.icon.entries().isEmpty();
        ItemStack icon = ownIcon ? QuestText.stackOf(c.icon) : null;
        if (chapterDone) {
            if (!Ui.questsGui("check_gray", row.x() + 1 + indent, row.y() + 2, 10, 10, 0xFFFFFFFF)) {
                fr.drawString("v", row.x() + 3 + indent, row.y() + 3, 0x888888);
            }
        } else if (ownIcon) {
            if (icon != null && !icon.isEmpty()) {
                drawItem(icon, row.x() + 1 + indent, row.y() + 2, 0.67f);
            }
        } else if (!c.quests.isEmpty()) {

            drawQuestIcon(c.quests.get((int) ((System.currentTimeMillis() / 2000) % c.quests.size())), row.x() + 1 + indent, row.y() + 2, 16 * 0.67f, false);
        }
        UUID me = mc().player == null ? null : mc().player.getUniqueID();
        ProgressEngine engine = ClientQuests.engine();
        if (engine != null) {
            refreshAlerts(book, engine, p, me);
        }
        boolean alert = CHAPTER_ALERT.getOrDefault(c.id, false);
        int barRoom = listBar != null ? com.levviata.reflib.gui.Metrics.SCROLL_W + 3 : 0;
        int textRight = row.x() + row.width() - (alert ? 13 : 3) - barRoom;
        int nameColour = 0xFFFFFF;
        if (p != null) {
            if (QuestRules.chapterCompleted(p, c)) {
                nameColour = 0x00AA00;
            } else if (c.quests.stream().anyMatch(cq -> p.isStarted(cq.id) || p.isCompleted(cq.id))) {
                nameColour = 0x00AAAA;
            }
        }
        Ui.drawText(fr, c.title.isEmpty() ? c.id : RichText.toRainbowAware(c.title), tx, row.y() + 3, hover ? 0xFFFFA0 : nameColour, textRight - tx);
        if (alert) {
            Ui.alert(row.x() + row.width() - 11 - barRoom, row.y() + 3, 8);
        }
        final String id = c.id;
        Runnable rightClick = !isEditing() ? null : () -> chapterMenu(c);
        Hit chapterHit = new Hit(row, () -> {
            chapterId = id;
            selectedQuest = "";
        }, null, rightClick);
        hits.add(chapterHit);
        carryHits.add(chapterHit);
        if (isEditing() && c.quests.isEmpty()) {
            Rect cross = new Rect(row.x() + row.width() - 14 - barRoom - (alert ? 10 : 0), row.y() + 2, 10, 10);
            Ui.xIcon(cross.x(), cross.y(), 10);

        }
        return y + 14;
    }

    private void drawMap(FontRenderer fr, QuestBook book, ProgressEngine engine, TeamProgress p, Chapter chapter, Rect map) {
        ViewTransform v = viewFor(chapter, map);
        double zoom = v.zoom();
        boolean mouseOnMap = !detailOpen() && !searching && map.contains(lastMouseX, lastMouseY) && !listRect().contains(lastMouseX, lastMouseY);
        Definitions.ChapterImage overImage = null;
        if (mouseOnMap && hoverQuest.isEmpty()) {
            overImage = imageAt(chapter, v, lastMouseX, lastMouseY, true);
            if (overImage == null) {
                overImage = imageAt(chapter, v, lastMouseX, lastMouseY, false);
            }
        }
        String nowOver = overImage == null ? "" : overImage.id();
        if (!nowOver.equals(hoverImage)) {
            hoverImageSince = System.currentTimeMillis();
        }
        hoverImage = nowOver;
        refreshLinkNodes(book, chapter);
        checkAwaitedQuest(book);
        // Pictures and quests share one Z: at each value the pictures go first, then the quests. The dependency lines are
        // drawn once, before the quests of the lowest Z, so they lie under every quest and over the pictures behind them.
        List<Quest> nodes = drawOrder(chapter);
        List<Definitions.ChapterImage> images = imagesByDepth(chapter);
        java.util.TreeSet<Double> levels = new java.util.TreeSet<>();
        // Adding 0.0 makes -0 and 0 one level.
        nodes.forEach(q -> levels.add(q.z + 0.0));
        double lowestQuest = levels.isEmpty() ? Double.POSITIVE_INFINITY : levels.first();
        images.forEach(img -> levels.add(ImageDepth.of(img) + 0.0));
        List<Definitions.ChapterImage> previews = moving() ? previewImages(book, chapter) : List.of();
        previews.forEach(img -> levels.add(ImageDepth.of(img) + 0.0));
        boolean guides = false;
        boolean linesDrawn = false;
        for (double level : levels) {
            List<Definitions.ChapterImage> here = images.stream().filter(img -> ImageDepth.of(img) == level).toList();
            GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
            drawChapterImages(v, here, map);
            if (!guides && level >= lowestQuest) {
                guides = true;
                drawMoveGuides(book, chapter, v, map);
            }
            drawImagePreviews(v, previews, level, map);
            if (!linesDrawn && level >= lowestQuest) {
                linesDrawn = true;
                GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
                drawDependencyLines(book, chapter, p, v, map, zoom);
            }
            for (Quest q : nodes) {
                if (q.z != level) {
                    continue;
                }
                double size = NODE * com.levviata.reflibquests.model.Presets.size(book, q) * zoom;
                double sx = v.screenX(q.x * GRID) - size / 2;
                double sy = v.screenY(q.y * GRID) - size / 2;
                if (sx + size < map.x() || sx > map.x() + map.width() || sy + size < map.y() || sy > map.y() + map.height()
                        || !shown(book, p, q)) {
                    continue;
                }
                GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
                State state = stateOf(book, engine, p, q);
                int x = (int) Math.round(sx);
                int y = (int) Math.round(sy);
                int s = Math.max(4, (int) Math.round(size));
                boolean selected = q.id.equals(selectedQuest);
                String shape = QuestArt.shapeName(book, chapter, q);

                boolean lockedByDeps = state != State.DONE && !QuestRules.dependenciesMet(book, p, q);
                int body = lockedByDeps ? 0xFF4A4C52 : 0xFF9C9EA6;
                int edge = state == State.DONE ? 0xFF6BD36B : lockedByDeps ? 0xFF5E6066 : 0xFFC9CBD2;
                if (Theme.has("quest_completed_color", q) || Theme.has("quest_locked_color", q) || Theme.has("quest_started_color", q) || Theme.has("quest_not_started_color", q)) {
                    String themeKey = state == State.DONE ? "quest_completed_color" : lockedByDeps || state == State.LOCKED ? "quest_locked_color"
                            : state == State.ACTIVE ? "quest_started_color" : "quest_not_started_color";
                    edge = Theme.color(themeKey, edge, q);
                }

                String nodeLinkId = linkIds.get(q);
                // A link is its own item: it shares the quest's id, but is selected and moved apart from the quest.
                boolean beingMoved = nodeLinkId != null ? nodeLinkId.equals(movingLink) || moveLinks.contains(nodeLinkId)
                        : movingQuest != null && movingQuest.id.equals(q.id) || moveGroup.contains(q);
                boolean picked = nodeLinkId != null ? isEditing() && LINK_SELECTION.contains(nodeLinkId)
                        : SELECTION.contains(q.id) && (isEditing() || viewSelection);
                boolean nodeHover = nodeLinkId != null ? nodeLinkId.equals(hoverLink) : q.id.equals(hoverQuest) && hoverLink.isEmpty();
                boolean marked = selected || picked || beingMoved;
                if (!marked && nodeHover) {
                    body = lighten(body, 0.24f);
                    edge = lighten(edge, 0.24f);
                }

                if (QuestArt.hasShape(shape)) {

                    net.minecraft.util.ResourceLocation solid = Ui.opaqueShape(shape);
                    QuestArt.quad(solid != null ? solid : QuestArt.shapeTexture(shape, "background"), x, y, s, s, body);
                    QuestArt.quad(QuestArt.shapeTexture(shape, "outline"), x, y, s, s, edge);
                } else {
                    rect(x - 1, y - 1, s + 2, s + 2, edge);
                    rect(x, y, s, s, body);
                }
                if (s >= 6) {

                    float iconSize = (float) (s * ICON_FRACTION * q.iconScale);
                    drawQuestIcon(q, x + (s - iconSize) / 2f, y + (s - iconSize) / 2f, iconSize, state == State.DONE);
                }
                if (marked) {
                    // Held at its brightest under the mouse, pulsing otherwise. The badges are drawn over it.
                    drawSelectionWash(shape, x, y, s, !beingMoved && nodeHover ? 1f : questPulse());
                }

                if (lockedByDeps && s >= 14 && book.settings.getBool("show_lock_icons", ClientPrefs.showLockIcon) && !q.hideLockIcon) {
                    int lock = Math.max(7, s / 3);
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(0, 0, 400);
                    Ui.questsGui("quest_locked", x + s - lock - 1, y + s - lock - 1, lock, lock, 0xFFFFFFFF);
                    GlStateManager.popMatrix();
                }
                if (linkIds.containsKey(q) && s >= 10) {
                    int chain = Math.max(7, s / 3);
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(0, 0, 400);
                    drawChainIcon(fr, new Rect(x + 1, y + s - chain - 1, chain, chain));
                    GlStateManager.popMatrix();
                }
                if (s >= 14) {
                    UUID me = mc().player == null ? null : mc().player.getUniqueID();
                    double badge = Math.max(7, s * 0.33);

                    if (claimable(engine, p, me, q)) {
                        Ui.alert(x + s * 0.83 - badge / 2, y + s * 0.17 - badge / 2, badge);
                    } else if (state == State.DONE) {
                        Ui.check(x + s * 0.83 - badge / 2, y + s * 0.17 - badge / 2, badge, 0xFFFFFFFF);
                    }

                    if (isEditing() && !QuestRules.isVisible(book, p, q)) {
                        GlStateManager.pushMatrix();
                        GlStateManager.translate(0, 0, 400);
                        Ui.questsGui("hidden", x + s * 0.20 - badge / 2, y + s * 0.19 - badge / 2, badge, badge, 0xFFFFFFFF);
                        GlStateManager.popMatrix();
                    }
                }
            }
        }
        if (!guides) {
            drawMoveGuides(book, chapter, v, map);
        }
        syncSelection(chapter);
        if (boxing) {
            int bx0 = Math.min(boxX0, lastMouseX);
            int by0 = Math.min(boxY0, lastMouseY);
            int bx1 = Math.max(boxX0, lastMouseX);
            int by1 = Math.max(boxY0, lastMouseY);
            rect(bx0, by0, bx1 - bx0, by1 - by0, 0x33FFFFFF);
            rect(bx0, by0, bx1 - bx0, 1, 0xCCFFFFFF);
            rect(bx0, by1, bx1 - bx0, 1, 0xCCFFFFFF);
            rect(bx0, by0, 1, by1 - by0, 0xCCFFFFFF);
            rect(bx1, by0, 1, by1 - by0 + 1, 0xCCFFFFFF);
        }
        if (!imgMode.isEmpty()) {
            drawImageMode(fr, book, v, chapter);
        }
        if (!resizeQuest.isEmpty()) {
            drawResize(fr, book, v, zoom);
        }
        if (!bezierQuest.isEmpty()) {
            if (pathPress != null) {
                if (Mouse.isButtonDown(0)) {
                    if (!pathDragging && Math.abs(lastMouseX - pathPressX) + Math.abs(lastMouseY - pathPressY) >= 3) {
                        startPathDrag();
                    }
                    if (pathDragging) {
                        applyPathDrag(v);
                    }
                } else {
                    endPathPress();
                }
            }
            // Quest icons are items, drawn at about z = 200; the handles go above them so none hides behind a quest.
            GlStateManager.pushMatrix();
            GlStateManager.translate(0, 0, 300);
            drawPathEditor(fr, book, v);
            GlStateManager.popMatrix();
        }
        if (showGrid) {
            double step = gridStep();
            double spacing = step * GRID * v.zoom();
            if (spacing >= 3) {
                double fromX = Math.floor(v.worldX(map.x()) / GRID / step) * step;
                double toX = v.worldX(map.x() + map.width()) / GRID;
                double fromY = Math.floor(v.worldY(map.y()) / GRID / step) * step;
                double toY = v.worldY(map.y() + map.height()) / GRID;
                for (double ux = fromX; ux <= toX; ux += step) {
                    int gx = (int) Math.round(v.screenX(ux * GRID));
                    if (gx >= map.x() && gx < map.x() + map.width()) {
                        rect(gx, map.y(), 1, map.height(), 0x30FFFFFF);
                    }
                }
                for (double uy = fromY; uy <= toY; uy += step) {
                    int gy = (int) Math.round(v.screenY(uy * GRID));
                    if (gy >= map.y() && gy < map.y() + map.height()) {
                        rect(map.x(), gy, map.width(), 1, 0x30FFFFFF);
                    }
                }
            }
        }
        boolean showCrosshairs = crosshairs && isEditing() && mouseOnMap;
        boolean showRim = isEditing() && !moving() && !boxing && !boxPending && mouseOnMap && hoverQuest.isEmpty() && hoverImage.isEmpty() && menu.isEmpty();
        if (showCrosshairs || showRim) {
            // The preview rim is a new quest's box on the spot it would be placed. The crosshair lines are derived from
            // that same box, so they always run through its exact middle: one pixel wide for an odd box size, two for
            // an even one (an even box has no single middle pixel).
            Quest sample = new Quest("_");
            String rimShape = QuestArt.shapeName(book, chapter, sample);
            int rs = Math.max(4, (int) Math.round(NODE * sample.size * zoom));
            int placeX = (int) Math.round(v.screenX(followGrid(v.worldX(lastMouseX) / GRID) * GRID));
            int placeY = (int) Math.round(v.screenY(followGrid(v.worldY(lastMouseY) / GRID) * GRID));
            int rx = placeX - rs / 2;
            int ry = placeY - rs / 2;
            if (showCrosshairs) {
                int lineW = rs % 2 == 0 ? 2 : 1;
                rect(rx + rs / 2 - (lineW - 1), map.y(), lineW, map.height(), 0x88FFFFFF);
                rect(map.x(), ry + rs / 2 - (lineW - 1), map.width(), lineW, 0x88FFFFFF);
            }
            if (showRim) {
                if (QuestArt.hasShape(rimShape)) {
                    QuestArt.quad(QuestArt.shapeTexture(rimShape, "outline"), rx, ry, rs, rs, 0x58FFFFFF);
                } else {
                    rect(rx, ry, rs, 1, 0x58FFFFFF);
                    rect(rx, ry + rs - 1, rs, 1, 0x58FFFFFF);
                    rect(rx, ry, 1, rs, 0x58FFFFFF);
                    rect(rx + rs - 1, ry, 1, rs, 0x58FFFFFF);
                }
            }
        }
    }

    /** The white wash and rim of a quest that is selected or being moved, over its whole node and icon. */
    private static void drawSelectionWash(String shape, int x, int y, int s, float pulse) {
        int wash = Math.round(0xB3 * pulse) << 24 | 0xFFFFFF;
        int rim = (int) (80 + 175 * pulse) << 24 | 0xFFFFFF;
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        if (QuestArt.hasShape(shape)) {
            net.minecraft.util.ResourceLocation fill = Ui.whiteShape(shape, "background");
            net.minecraft.util.ResourceLocation line = Ui.whiteShape(shape, "outline");
            if (fill != null) {
                QuestArt.quad(fill, x, y, s, s, wash);
            } else if (line == null) {
                rect(x, y, s, s, wash);
            }
            if (line != null) {
                QuestArt.quad(line, x, y, s, s, rim);
            }
        } else {
            rect(x, y, s, s, wash);
            rect(x - 1, y - 1, s + 2, 1, rim);
            rect(x - 1, y + s, s + 2, 1, rim);
            rect(x - 1, y, 1, s, rim);
            rect(x + s, y, 1, s, rim);
        }
        GlStateManager.enableDepth();
        GlStateManager.enableBlend();
    }

    /** The grid while a quest or picture is being moved, and the shaded place a quest will land on. */
    private void drawMoveGuides(QuestBook book, Chapter chapter, ViewTransform v, Rect map) {
        if (moving()) {
            drawMoveGrid(v, map);
            drawMoveTarget(book, chapter, v);
        }
    }

    /**
     * Draws every dependency line of the chapter in one pass. The lines lie under all the quests and over the pictures
     * behind them, so a quest never has a line crossing over it.
     */
    private void drawDependencyLines(QuestBook book, Chapter chapter, TeamProgress p, ViewTransform v, Rect map, double zoom) {
        for (Quest q : chapter.quests) {
            double sx = v.screenX(q.x * GRID);
            double sy = v.screenY(q.y * GRID);
            if (q.dependencies.isEmpty() || !shown(book, p, q)) {
                continue;
            }
            for (String depId : q.dependencies) {
                Quest dep = book.quest(depId);
                if (dep == null || book.chapterOf(depId) != chapter || !shown(book, p, dep)) {
                    continue;
                }
                String focus = !hoverQuest.isEmpty() ? hoverQuest : selectedQuest;
                boolean touchesFocus = q.id.equals(focus) || depId.equals(focus);
                if ((q.hideDependencyLines.resolve(chapter.defaultHideDependencyLines) || dep.hideDependentLines.resolve(false)) && !touchesFocus) {
                    continue;
                }
                double dx = v.screenX(dep.x * GRID);
                double dy = v.screenY(dep.y * GRID);
                if (Math.max(sx, dx) < map.x() || Math.min(sx, dx) > map.x() + map.width()
                        || Math.max(sy, dy) < map.y() || Math.min(sy, dy) > map.y() + map.height()) {
                    continue;
                }

                int tint = 0xFF7A6B71;
                double flow = 0;
                if (q.id.equals(focus)) {
                    tint = Theme.color("dependency_line_requires_color", 0xFF00C4C4, q);
                    flow = Theme.number("dependency_line_requires_speed", 1, q);
                } else if (depId.equals(focus)) {
                    tint = Theme.color("dependency_line_required_for_color", 0xFFC4C400, q);
                    flow = Theme.number("dependency_line_required_for_speed", 1, q);
                } else if (p.isCompleted(depId)) {
                    tint = Theme.color("dependency_line_completed_color", tint, q);
                    flow = Theme.number("dependency_line_completed_speed", 0, q);
                } else if (!QuestRules.dependenciesMet(book, p, dep)) {
                    tint = Theme.color("dependency_line_unavailable_color", tint, q);
                    flow = Theme.number("dependency_line_unavailable_speed", 0, q);
                } else {
                    tint = Theme.color("dependency_line_uncompleted_color", tint, q);
                    flow = Theme.number("dependency_line_uncompleted_speed", 0, q);
                }
                drawDependency(q, depId, dx, dy, sx, sy, v, Math.max(1.0, Math.min(9.0, zoom * NODE * Theme.number("dependency_line_thickness", DEP_LINE_PER_NODE, q))), tint, flow, List.of());
            }
        }
    }

    /** The area a quest's node takes on screen, as it is drawn. */
    private PathClip.Cover nodeCover(QuestBook book, Chapter chapter, Quest q, ViewTransform v) {
        double size = NODE * com.levviata.reflibquests.model.Presets.size(book, q) * v.zoom();
        int x = (int) Math.round(v.screenX(q.x * GRID) - size / 2);
        int y = (int) Math.round(v.screenY(q.y * GRID) - size / 2);
        int s = Math.max(4, (int) Math.round(size));
        String shape = QuestArt.shapeName(book, chapter, q);
        if (QuestArt.hasShape(shape)) {
            return new PathClip.Cover(x, y, x + s, y + s, (px, py) -> Ui.shapeCovers(shape, (px - x) / s, (py - y) / s));
        }
        return new PathClip.Cover(x - 1, y - 1, x + s + 1, y + s + 1, (px, py) -> true);
    }

    private static List<Definitions.ChapterImage> imagesByDepth(Chapter chapter) {
        List<Definitions.ChapterImage> list = new ArrayList<>(chapter.images);
        list.sort(java.util.Comparator.comparingDouble(ImageDepth::of));
        return list;
    }

    private void drawMoveGrid(ViewTransform v, Rect map) {
        double u0 = v.worldX(map.x()) / GRID;
        double u1 = v.worldX(map.x() + map.width()) / GRID;
        double w0 = v.worldY(map.y()) / GRID;
        double w1 = v.worldY(map.y() + map.height()) / GRID;
        if ((u1 - u0) > 150 || (w1 - w0) > 150) {
            return;
        }

        double step = gridStep();
        if (step * GRID * v.zoom() < 3) {
            return;
        }
        for (long k = (long) Math.ceil(u0 / step); k <= (long) Math.floor(u1 / step); k++) {
            double at = k * step;
            boolean whole = Math.abs(at - Math.rint(at)) < 1e-9;
            rect((int) Math.round(v.screenX(at * GRID)), map.y(), 1, map.height(), whole ? 0x38FFFFFF : 0x18FFFFFF);
        }
        for (long k = (long) Math.ceil(w0 / step); k <= (long) Math.floor(w1 / step); k++) {
            double at = k * step;
            boolean whole = Math.abs(at - Math.rint(at)) < 1e-9;
            rect(map.x(), (int) Math.round(v.screenY(at * GRID)), map.width(), 1, whole ? 0x38FFFFFF : 0x18FFFFFF);
        }
    }

    private void drawMoveTarget(QuestBook book, Chapter chapter, ViewTransform v) {
        double dx = previewDx();
        double dy = previewDy();
        for (Quest mq : previewQuests(book, chapter)) {
            double gsize = NODE * com.levviata.reflibquests.model.Presets.size(book, mq) * v.zoom();
            int gs = Math.max(4, (int) Math.round(gsize));
            int gx = (int) Math.round(v.screenX((mq.x + dx) * GRID) - gsize / 2);
            int gy = (int) Math.round(v.screenY((mq.y + dy) * GRID) - gsize / 2);
            String gshape = QuestArt.shapeName(book, chapter, mq);
            if (QuestArt.hasShape(gshape)) {
                net.minecraft.util.ResourceLocation solid = Ui.opaqueShape(gshape);
                QuestArt.quad(solid != null ? solid : QuestArt.shapeTexture(gshape, "background"), gx, gy, gs, gs, 0x55FFFFFF);
            } else {
                rect(gx, gy, gs, gs, 0x55FFFFFF);
            }
        }
    }

    /** The see-through copies of the pictures being moved or pasted, with a pulsing white rim, drawn at the pictures' own Z. */
    private void drawImagePreviews(ViewTransform v, List<Definitions.ChapterImage> previews, double level, Rect map) {
        if (previews.isEmpty()) {
            return;
        }
        double dx = previewDx();
        double dy = previewDy();
        for (Definitions.ChapterImage img : previews) {
            if (ImageDepth.of(img) != level) {
                continue;
            }
            double[] g = drawImageBody(v, img, map, dx, dy, 1f / 3f);
            if (g != null) {
                imageRim(g, pulsingWhite());
            }
        }
    }

    private static int pulsingWhite() {
        return (int) (80 + 175 * questPulse()) << 24 | 0xFFFFFF;
    }

    /** The pulsing white wash of a picture that is selected or being moved: about 70% white at its brightest. */
    private static void imageWash(double[] g) {
        int alpha = (int) Math.round(0xB3 * questPulse());
        if (alpha <= 0) {
            return;
        }
        int w = Math.max(4, (int) Math.round(g[2]));
        int h = Math.max(4, (int) Math.round(g[3]));
        GlStateManager.pushMatrix();
        GlStateManager.translate(g[0], g[1], 0);
        GlStateManager.rotate((float) g[4], 0, 0, 1);
        rect(-w / 2, -h / 2, w, h, alpha << 24 | 0xFFFFFF);
        GlStateManager.popMatrix();
    }

    private static void imageRim(double[] g, int argb) {
        double a = Math.toRadians(g[4]);
        double cs = Math.cos(a);
        double sn = Math.sin(a);
        double w = g[2];
        double h = g[3];
        double[][] c = {{-w / 2, -h / 2}, {w / 2, -h / 2}, {w / 2, h / 2}, {-w / 2, h / 2}};
        for (int k = 0; k < 4; k++) {
            double[] p1 = c[k];
            double[] p2 = c[(k + 1) % 4];
            slantedLine(g[0] + p1[0] * cs - p1[1] * sn, g[1] + p1[0] * sn + p1[1] * cs,
                    g[0] + p2[0] * cs - p2[1] * sn, g[1] + p2[0] * sn + p2[1] * cs, 2.0, argb);
        }
    }

    private static int mixColour(int a, int b, float t) {
        int r = Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
        int g = Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private record PathKey(DepPath spec, double hx, double hy, double tx, double ty) {}

    private final Map<PathKey, double[][]> pathCache = new java.util.HashMap<>();

    private void drawDependency(Quest q, String depId, double dx, double dy, double sx, double sy, ViewTransform v, double thick, int tint, double flow,
            List<PathClip.Cover> covers) {
        QuestBook book = ClientQuests.book();
        Quest dep = book == null ? null : book.quest(depId);
        SliderPath live = bezierQuest.equals(q.id) ? bezierPaths.get(depId) : null;
        DepPath saved = live == null && dep != null ? DepPath.of(q, depId) : null;
        if (live == null && saved == null) {
            for (PathClip.Piece piece : PathClip.outside(new double[] {dx, sx}, new double[] {dy, sy}, covers)) {
                ladderLine(piece.xs()[0], piece.ys()[0], piece.xs()[1], piece.ys()[1], thick, tint, flow, piece.from());
            }
            return;
        }
        double[][] verts;
        if (live != null) {
            verts = live.vertices();
        } else {
            PathKey key = new PathKey(saved, dep.x, dep.y, q.x, q.y);
            verts = pathCache.get(key);
            if (verts == null) {
                if (pathCache.size() > 2048) {
                    pathCache.clear();
                }
                verts = saved.vertices(dep.x, dep.y, q.x, q.y);
                pathCache.put(key, verts);
            }
        }
        int n = verts[0].length;
        double[] xs = new double[n];
        double[] ys = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = v.screenX(verts[0][i] * GRID);
            ys[i] = v.screenY(verts[1][i] * GRID);
        }
        for (PathClip.Piece piece : PathClip.outside(xs, ys, covers)) {
            ladderPath(piece.xs(), piece.ys(), piece.xs().length, thick, tint, flow, piece.from());
        }
    }

    private static void ladderPath(double[] xs, double[] ys, int count, double thickness, int argb, double flow, double from) {
        if (count < 2) {
            return;
        }
        boolean chevrons = QuestArt.hasGui("dependency");
        double phase = (System.currentTimeMillis() % 10000L) / 10000.0 * 8.0;
        double[] nx = new double[count];
        double[] ny = new double[count];
        double[] vv = new double[count];
        double along = from;
        for (int i = 0; i < count; i++) {
            int a = Math.max(0, i - 1);
            int b = Math.min(count - 1, i + 1);
            double tx = xs[b] - xs[a];
            double ty = ys[b] - ys[a];
            double len = Math.sqrt(tx * tx + ty * ty);
            if (len < 1e-6) {
                tx = 1;
                ty = 0;
                len = 1;
            }
            nx[i] = -ty / len * thickness / 2;
            ny[i] = tx / len * thickness / 2;
            if (i > 0) {
                along += Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            }
            vv[i] = along / (chevrons ? thickness : thickness * 8) - flow * phase;
        }
        mc().getTextureManager().bindTexture(chevrons ? QuestArt.guiTexture("dependency") : LADDER);
        GlStateManager.disableCull();
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24 & 255) / 255f);
        net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
        net.minecraft.client.renderer.BufferBuilder bb = tess.getBuffer();
        bb.begin(GL11.GL_QUADS, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX);
        for (int i = 0; i + 1 < count; i++) {
            if (chevrons) {
                bb.pos(xs[i] + nx[i], ys[i] + ny[i], 0).tex(vv[i], 0).endVertex();
                bb.pos(xs[i + 1] + nx[i + 1], ys[i + 1] + ny[i + 1], 0).tex(vv[i + 1], 0).endVertex();
                bb.pos(xs[i + 1] - nx[i + 1], ys[i + 1] - ny[i + 1], 0).tex(vv[i + 1], 1).endVertex();
                bb.pos(xs[i] - nx[i], ys[i] - ny[i], 0).tex(vv[i], 1).endVertex();
            } else {
                bb.pos(xs[i] + nx[i], ys[i] + ny[i], 0).tex(2 / 16.0, vv[i]).endVertex();
                bb.pos(xs[i + 1] + nx[i + 1], ys[i + 1] + ny[i + 1], 0).tex(2 / 16.0, vv[i + 1]).endVertex();
                bb.pos(xs[i + 1] - nx[i + 1], ys[i + 1] - ny[i + 1], 0).tex(4 / 16.0, vv[i + 1]).endVertex();
                bb.pos(xs[i] - nx[i], ys[i] - ny[i], 0).tex(4 / 16.0, vv[i]).endVertex();
            }
        }
        tess.draw();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableCull();
    }

    private String bezierQuest = "";
    /** The paths being edited, by dependency id. */
    private final Map<String, SliderPath> bezierPaths = new java.util.LinkedHashMap<>();

    /** One control point of one of the paths being edited. */
    private record PathPoint(String dep, int index) {}

    private final java.util.Set<PathPoint> pathSelection = new java.util.LinkedHashSet<>();
    /** The point a left press landed on; it turns into a drag once the mouse has moved a few pixels. */
    private PathPoint pathPress;
    private int pathPressX;
    private int pathPressY;
    private boolean pathDragging;
    /** A Ctrl+click on a selected point deselects it on release, unless the press turned into a drag (as in lazer). */
    private PathPoint pathCtrlDeselect;
    private final Map<String, DepPath> pathDragStart = new java.util.LinkedHashMap<>();
    private double pathDragOriginX;
    private double pathDragOriginY;

    private static final int PIECE_RADIUS = 8;

    private void startBezier(Quest q) {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null) {
            return;
        }
        bezierQuest = q.id;
        bezierPaths.clear();
        pathSelection.clear();
        pathPress = null;
        pathDragging = false;
        pathCtrlDeselect = null;
        selectedQuest = "";
        for (String depId : q.dependencies) {
            Quest dep = book.quest(depId);
            if (dep == null || book.chapterOf(depId) != chapter) {
                continue;
            }
            DepPath saved = DepPath.of(q, depId);
            bezierPaths.put(depId, new SliderPath(saved == null ? DepPath.straight() : saved, dep.x, dep.y, q.x, q.y));
        }
    }

    private void endBezier(boolean accept) {
        QuestBook book = ClientQuests.book();
        Quest q = book == null ? null : book.quest(bezierQuest);
        if (accept && q != null) {
            DataNode.Compound points = DataNode.Compound.empty();
            for (Map.Entry<String, SliderPath> e : bezierPaths.entrySet()) {
                DepPath spec = e.getValue().toSpec();
                if (!spec.isDefault()) {
                    points = points.with(e.getKey(), spec.toNode());
                }
            }
            send("set_bezier", DataNode.Compound.empty().with("id", q.id).with("points", points));
        }
        bezierQuest = "";
        bezierPaths.clear();
        pathSelection.clear();
        pathPress = null;
        pathDragging = false;
        pathCtrlDeselect = null;
    }

    private SliderPath pathFrom(DepPath spec, String depId) {
        QuestBook book = ClientQuests.book();
        Quest q = book == null ? null : book.quest(bezierQuest);
        Quest dep = book == null ? null : book.quest(depId);
        return q == null || dep == null ? null : new SliderPath(spec, dep.x, dep.y, q.x, q.y);
    }

    private java.util.Set<Integer> selectedIn(String dep) {
        java.util.Set<Integer> out = new java.util.TreeSet<>();
        for (PathPoint p : pathSelection) {
            if (p.dep().equals(dep)) {
                out.add(p.index());
            }
        }
        return out;
    }

    /** The point under the mouse; later links and later points are on top, as they are drawn. */
    private PathPoint pieceAt(ViewTransform v, int mouseX, int mouseY) {
        PathPoint found = null;
        for (Map.Entry<String, SliderPath> e : bezierPaths.entrySet()) {
            SliderPath path = e.getValue();
            for (int i = 0; i < path.size(); i++) {
                if (!path.isSelectable(i)) {
                    continue;
                }
                double hx = v.screenX(path.x(i) * GRID);
                double hy = v.screenY(path.y(i) * GRID);
                if (Math.abs(mouseX - hx) <= PIECE_RADIUS && Math.abs(mouseY - hy) <= PIECE_RADIUS) {
                    found = new PathPoint(e.getKey(), i);
                }
            }
        }
        return found;
    }

    /** The position of the mouse in quest units, snapped to the grid unless Shift is held (as when moving a quest). */
    private double[] mouseUnits(ViewTransform v) {
        double mx = v.worldX(lastMouseX) / GRID;
        double my = v.worldY(lastMouseY) / GRID;
        if (!GuiScreen.isShiftKeyDown()) {
            mx = snapUnits(mx);
            my = snapUnits(my);
        }
        return new double[] {mx, my};
    }

    /** Ctrl+click and "Add Control Point": a new point in the closest segment of the closest line. Returns null when there is no line. */
    private PathPoint insertPathPoint(double x, double y) {
        String best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Map.Entry<String, SliderPath> e : bezierPaths.entrySet()) {
            double d = e.getValue().distanceTo(x, y);
            if (d < bestDistance) {
                bestDistance = d;
                best = e.getKey();
            }
        }
        if (best == null) {
            return null;
        }
        return new PathPoint(best, bezierPaths.get(best).insertNear(x, y));
    }

    private void beginPathPress(PathPoint point, int mouseX, int mouseY) {
        pathPress = point;
        pathPressX = mouseX;
        pathPressY = mouseY;
        pathDragging = false;
    }

    private void startPathDrag() {
        pathDragging = true;
        pathCtrlDeselect = null;
        pathDragStart.clear();
        for (Map.Entry<String, SliderPath> e : bezierPaths.entrySet()) {
            pathDragStart.put(e.getKey(), e.getValue().toSpec());
        }
        SliderPath grabbed = bezierPaths.get(pathPress.dep());
        pathDragOriginX = grabbed.x(pathPress.index());
        pathDragOriginY = grabbed.y(pathPress.index());
    }

    /**
     * Moves the selected points so that the grabbed one is under the mouse. Every path is built again from the state the drag
     * started with, which is how lazer keeps the types of the drag's start while dragging.
     */
    private void applyPathDrag(ViewTransform v) {
        double[] m = mouseUnits(v);
        double dx = m[0] - pathDragOriginX;
        double dy = m[1] - pathDragOriginY;
        for (Map.Entry<String, DepPath> e : pathDragStart.entrySet()) {
            SliderPath fresh = pathFrom(e.getValue(), e.getKey());
            if (fresh == null) {
                continue;
            }
            fresh.moveSelected(selectedIn(e.getKey()), dx, dy);
            fresh.ensureValidPathTypes();
            bezierPaths.put(e.getKey(), fresh);
        }
    }

    private void endPathPress() {
        if (!pathDragging && pathCtrlDeselect != null) {
            pathSelection.remove(pathCtrlDeselect);
        }
        pathPress = null;
        pathDragging = false;
        pathCtrlDeselect = null;
    }

    private void pathMousePressed(ViewTransform v, int mouseX, int mouseY, int button) {
        PathPoint hit = pieceAt(v, mouseX, mouseY);
        boolean ctrl = GuiScreen.isCtrlKeyDown();
        if (button == 1) {
            if (hit != null) {
                if (!pathSelection.contains(hit)) {
                    pathSelection.clear();
                    pathSelection.add(hit);
                }
                openMenu(mouseX, mouseY, pathPointMenu());
            } else {
                final double[] at = mouseUnits(v);
                openMenu(mouseX, mouseY, new MenuItem("Add Control Point", "Ctrl+Click", "", false, () -> {
                    PathPoint added = insertPathPoint(at[0], at[1]);
                    if (added != null) {
                        pathSelection.clear();
                        pathSelection.add(added);
                    }
                }));
            }
            return;
        }
        if (button != 0) {
            return;
        }
        if (hit != null) {
            if (ctrl && pathSelection.contains(hit)) {
                pathCtrlDeselect = hit;
            } else if (ctrl) {
                pathSelection.add(hit);
            } else {
                pathSelection.clear();
                pathSelection.add(hit);
            }
            beginPathPress(hit, mouseX, mouseY);
        } else if (ctrl) {
            double[] at = mouseUnits(v);
            PathPoint added = insertPathPoint(at[0], at[1]);
            if (added != null) {
                pathSelection.clear();
                pathSelection.add(added);
                beginPathPress(added, mouseX, mouseY);
            }
        } else {
            pathSelection.clear();
        }
    }

    private MenuItem[] pathPointMenu() {
        List<MenuItem> items = new ArrayList<>();
        int count = pathSelection.size();
        items.add(new MenuItem(count > 1 ? count + " Control Points" : "Control Point", "", "", false, null));
        boolean headSelected = false;
        boolean removable = false;
        for (PathPoint p : pathSelection) {
            SliderPath path = bezierPaths.get(p.dep());
            headSelected |= p.index() == 0;
            removable |= path != null && !path.isEnd(p.index());
        }
        boolean typable = pathSelection.stream().anyMatch(p -> bezierPaths.containsKey(p.dep()) && bezierPaths.get(p.dep()).isTypable(p.index()));
        CurveType[] types = SliderPath.EDITOR_TYPES;
        for (int i = 0; i < types.length; i++) {
            final CurveType type = types[i];
            if (!typable || type == null && headSelected) {
                continue;
            }
            boolean all = true;
            for (PathPoint p : pathSelection) {
                SliderPath path = bezierPaths.get(p.dep());
                all &= path != null && (!path.isTypable(p.index()) || path.type(p.index()) == type);
            }
            MenuItem item = new MenuItem((all ? "> " : "") + (type == null ? "Inherit" : type.label()), "Alt+" + (i + 1), "", false,
                    () -> setSelectedPointType(type));
            items.add(type == null ? item.withSeparator() : item);
        }
        if (removable) {
            items.add(new MenuItem(count > 1 ? "Delete Control Points" : "Delete Control Point", "Del", "", false, this::deleteSelectedPoints).withSeparator());
        }
        return items.toArray(new MenuItem[0]);
    }

    private void setSelectedPointType(CurveType type) {
        if (type == null && selectedHead()) {
            return;
        }
        for (Map.Entry<String, SliderPath> e : bezierPaths.entrySet()) {
            e.getValue().setType(selectedIn(e.getKey()), type);
        }
    }

    private boolean selectedHead() {
        for (PathPoint p : pathSelection) {
            if (p.index() == 0) {
                return true;
            }
        }
        return false;
    }

    private void deleteSelectedPoints() {
        boolean any = false;
        for (Map.Entry<String, SliderPath> e : bezierPaths.entrySet()) {
            any |= e.getValue().remove(selectedIn(e.getKey())) > 0;
        }
        if (any) {
            // The indices of the points that are left have moved, so nothing stays selected (as in lazer).
            pathSelection.clear();
        }
    }

    private void cycleSelectedPointType(boolean backwards) {
        if (pathSelection.size() != 1) {
            return;
        }
        PathPoint only = pathSelection.iterator().next();
        SliderPath path = bezierPaths.get(only.dep());
        if (path != null) {
            path.cycleType(only.index(), backwards);
        }
    }

    /** Handles the keys of the line editor; returns whether the key was one of them. */
    private boolean pathKey(int keyCode) {
        if (keyCode == Keyboard.KEY_DELETE) {
            deleteSelectedPoints();
            return true;
        }
        if (keyCode == Keyboard.KEY_TAB) {
            cycleSelectedPointType(GuiScreen.isShiftKeyDown());
            return true;
        }
        if (GuiScreen.isAltKeyDown() && keyCode >= Keyboard.KEY_1 && keyCode <= Keyboard.KEY_5) {
            setSelectedPointType(SliderPath.EDITOR_TYPES[keyCode - Keyboard.KEY_1]);
            return true;
        }
        return false;
    }

    /** The colours lazer gives its control points: yellow for one that inherits, red for linear and B\u00e9zier, purple for perfect, pink for B-spline. */
    private static int pieceColour(CurveType type) {
        if (type == null) {
            return 0xFFFFCC22;
        }
        switch (type) {
            case PERFECT:
                return 0xFF6644CC;
            case BSPLINE:
                return 0xFFFF99CC;
            default:
                return 0xFFED1121;
        }
    }

    /** Lazer's {@code Lighten(1)}: the colour times two, to white at most. */
    private static int lighten(int argb) {
        int r = Math.min(255, (argb >> 16 & 255) * 2);
        int g = Math.min(255, (argb >> 8 & 255) * 2);
        int b = Math.min(255, (argb & 255) * 2);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private void drawPathEditor(FontRenderer fr, QuestBook book, ViewTransform v) {
        for (SliderPath path : bezierPaths.values()) {
            for (int i = 0; i + 1 < path.size(); i++) {
                lineBetween(v.screenX(path.x(i) * GRID), v.screenY(path.y(i) * GRID),
                        v.screenX(path.x(i + 1) * GRID), v.screenY(path.y(i + 1) * GRID), 0xAAFFFFFF);
            }
        }
        PathPoint hover = menu.isEmpty() ? pieceAt(v, lastMouseX, lastMouseY) : null;
        for (Map.Entry<String, SliderPath> e : bezierPaths.entrySet()) {
            SliderPath path = e.getValue();
            for (int i = 0; i < path.size(); i++) {
                if (!path.isSelectable(i)) {
                    continue;
                }
                PathPoint point = new PathPoint(e.getKey(), i);
                boolean selected = pathSelection.contains(point);
                boolean hovered = point.equals(hover);
                int hx = (int) v.screenX(path.x(i) * GRID);
                int hy = (int) v.screenY(path.y(i) * GRID);
                int colour = path.isTypable(i) ? pieceColour(path.type(i)) : 0xFFBBBBBB;
                if (selected) {
                    rect(hx - 7, hy - 7, 15, 15, 0xFFFFFFFF);
                }
                rect(hx - 5, hy - 5, 11, 11, 0xFF000000);
                rect(hx - 4, hy - 4, 9, 9, selected || hovered ? lighten(colour) : colour);
            }
        }
        if (hover != null) {
            SliderPath path = bezierPaths.get(hover.dep());
            String label = !path.isTypable(hover.index()) ? "End point"
                    : path.type(hover.index()) == null ? "Inherit" : path.type(hover.index()).label();
            fr.drawStringWithShadow(label, (int) v.screenX(path.x(hover.index()) * GRID) + 10, (int) v.screenY(path.y(hover.index()) * GRID) - 4, 0xFFFFFF);
        }
        String hint = "Line Editing | [Enter] Accept | [Esc] Cancel";
        fr.drawStringWithShadow(hint, bounds.x() + bounds.width() - fr.getStringWidth(hint) - 34, bounds.y() + 6, 0xFFFFFF);
        String keys = "Ctrl+Click: add / select | Right-click: menu | Del: remove | Tab, Alt+1-5: type | Shift: no snap";
        fr.drawStringWithShadow(keys, bounds.x() + bounds.width() - fr.getStringWidth(keys) - 34, bounds.y() + 18, 0xFFFFFF);
    }

    private static void lineBetween(double x1, double y1, double x2, double y2, int argb) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f);
        GL11.glLineWidth(1.5f);
        net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
        net.minecraft.client.renderer.BufferBuilder bb = tess.getBuffer();
        bb.begin(GL11.GL_LINES, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION);
        bb.pos(x1, y1, 0).endVertex();
        bb.pos(x2, y2, 0).endVertex();
        tess.draw();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableTexture2D();
    }

    private String resizeQuest = "";
    private double resizeBefore;
    private boolean resizeGrab;

    private void startResize(Quest q) {
        resizeQuest = q.id;
        resizeBefore = q.size;
        resizeGrab = false;
        selectedQuest = "";
    }

    private static String sizeText(double v) {
        return new java.math.BigDecimal(v).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private void endResize(boolean accept) {
        QuestBook book = ClientQuests.book();
        Quest q = book == null ? null : book.quest(resizeQuest);
        if (q != null) {
            double now = q.size;
            q.size = resizeBefore;
            if (accept && now != resizeBefore) {
                q.size = now;
                send("set_prop", args("id", q.id, "key", "size", "value", String.valueOf(now)));
            }
        }
        resizeQuest = "";
        resizeGrab = false;
    }

    private void drawResize(FontRenderer fr, QuestBook book, ViewTransform v, double zoom) {
        Quest q = book.quest(resizeQuest);
        if (q == null) {
            resizeQuest = "";
            return;
        }
        double cx = v.screenX(q.x * GRID);
        double cy = v.screenY(q.y * GRID);
        if (resizeGrab && Mouse.isButtonDown(0)) {
            double base = NODE * zoom;
            double size = 2 * Math.max(lastMouseX - cx, lastMouseY - cy) / base;
            if (!GuiScreen.isCtrlKeyDown()) {
                size = Math.round(size * 16.0) / 16.0;
            }
            q.size = Math.max(0.0625, Math.min(64.0, size));
        }
        double half = NODE * q.size * zoom / 2;
        if (!Ui.icon(Ui.LIBRARY, "textures/icons/marker.png", cx + half - 8, cy + half - 8, 16, 16, 0xFFFFFFFF)) {
            rect((int) (cx + half) - 3, (int) (cy + half) - 3, 7, 7, 0xFF66CCFF);
        }
        String l1 = "Size: " + sizeText(q.size) + " x " + sizeText(q.size);
        String l2 = "Ctrl: no snapping (1/16 steps)";
        String l3 = "Esc: cancel";
        int w = Math.max(fr.getStringWidth(l1), Math.max(fr.getStringWidth(l2), fr.getStringWidth(l3))) + 12;
        int bx = bounds.x() + bounds.width() - w - 34;
        int by = bounds.y() + 6;
        Gui.drawRect(bx, by, bx + w, by + 38, 0xE0101010);
        fr.drawStringWithShadow(l1, bx + 6, by + 4, 0xFFFFFF);
        fr.drawStringWithShadow(l2, bx + 6, by + 15, GuiScreen.isCtrlKeyDown() ? 0xFFFF55 : 0xFFFFFF);
        fr.drawStringWithShadow(l3, bx + 6, by + 26, 0xFFFFFF);
    }

    private boolean overResizeDot(ViewTransform v, int mouseX, int mouseY) {
        QuestBook book = ClientQuests.book();
        Quest q = book == null ? null : book.quest(resizeQuest);
        if (q == null) {
            return false;
        }
        double half = NODE * com.levviata.reflibquests.model.Presets.size(ClientQuests.book(), q) * v.zoom() / 2;
        double hx = v.screenX(q.x * GRID) + half;
        double hy = v.screenY(q.y * GRID) + half;
        return Math.abs(mouseX - hx) <= 9 && Math.abs(mouseY - hy) <= 9;
    }

    private static float questPulse() {
        float t = (System.currentTimeMillis() % 2000L) / 2000f;
        return t < 0.5f ? t * 2f : 2f - t * 2f;
    }

    private static int lighten(int argb, float amount) {
        int r = (argb >> 16 & 255) + Math.round((255 - (argb >> 16 & 255)) * amount);
        int g = (argb >> 8 & 255) + Math.round((255 - (argb >> 8 & 255)) * amount);
        int b = (argb & 255) + Math.round((255 - (argb & 255)) * amount);
        return argb & 0xFF000000 | Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
    }

    private static String hoverQuest = "";
    /** The link id of the link under the mouse, or empty: a link shares its quest's id, so hoverQuest alone cannot tell them apart. */
    private static String hoverLink = "";
    private static String hoverImage = "";
    private static long hoverImageSince;
    /** The picture that was picked up to be moved, or empty when the picked-up item is a quest (see movingQuest). */
    private String movingImage = "";

    private double[] imageGeo(Definitions.ChapterImage img, ViewTransform v) {
        DataNode.Compound raw = img.raw();
        String tex = raw.getString("image", "");
        boolean words = TextBox.is(raw);
        if (tex.isEmpty() && !words || raw.getBool("dev", false) && !isEditing()) {
            return null;
        }
        net.minecraft.util.ResourceLocation loc;
        try {
            loc = new net.minecraft.util.ResourceLocation(words ? "missingno" : tex);
        } catch (RuntimeException ex) {
            return null;
        }
        if (!words && !DescriptionView.textureExists(mc(), loc) && paintingArt(tex) == null) {
            return null;
        }
        return new double[] {v.screenX(raw.getDouble("x", 0) * GRID), v.screenY(raw.getDouble("y", 0) * GRID),
            raw.getDouble("width", 1) * GRID * IMAGE_SCALE * v.zoom(), raw.getDouble("height", 1) * GRID * IMAGE_SCALE * v.zoom(),
            raw.getDouble("rotation", 0)};
    }

    @javax.annotation.Nullable
    private static net.minecraft.entity.item.EntityPainting.EnumArt paintingArt(String tex) {
        int colon = tex.indexOf(':');
        String name = colon < 0 ? tex : tex.substring(colon + 1);
        if (name.indexOf('/') >= 0 || name.indexOf('.') >= 0) {
            return null;
        }
        for (net.minecraft.entity.item.EntityPainting.EnumArt art : net.minecraft.entity.item.EntityPainting.EnumArt.values()) {
            if (art.title.equalsIgnoreCase(name.replace("_", ""))) {
                return art;
            }
        }
        return null;
    }

    private static final net.minecraft.util.ResourceLocation PAINTING_SHEET =
            new net.minecraft.util.ResourceLocation("textures/painting/paintings_kristoffer_zetterstrand.png");

    /** Whether clicking the picture does anything: always while editing, otherwise only with a click action. */
    private boolean takesClicks(Definitions.ChapterImage img) {
        return isEditing() || !img.raw().getCompound("click_action").getString("type", "").isEmpty();
    }

    private Definitions.ChapterImage imageAt(Chapter chapter, ViewTransform v, int mx, int my, boolean clickable) {
        List<Definitions.ChapterImage> list = imagesByDepth(chapter);
        for (int i = list.size() - 1; i >= 0; i--) {
            double[] g = imageGeo(list.get(i), v);
            if (g == null || clickable && !takesClicks(list.get(i))) {
                continue;
            }
            double a = Math.toRadians(g[4]);
            double dx = mx - g[0];
            double dy = my - g[1];
            double lx = dx * Math.cos(a) + dy * Math.sin(a);
            double ly = -dx * Math.sin(a) + dy * Math.cos(a);
            if (Math.abs(lx) <= g[2] / 2 && Math.abs(ly) <= g[3] / 2) {
                return list.get(i);
            }
        }
        return null;
    }

    private void imageMenu(Definitions.ChapterImage target) {
        List<MenuItem> items = new ArrayList<>();
        boolean words = TextBox.is(target.raw());
        items.add(new MenuItem(words ? textLabel(target) : target.raw().getString("image", "?"), "", "", false, null));
        if (words) {
            items.add(new MenuItem("Edit Text", "", "lib:art", false, () -> editText(target)));
        }
        items.add(new MenuItem("Edit", "", "settings", true, () -> mc().displayGuiScreen(new ImagePropertiesScreen(mc().currentScreen, target))));
        items.add(new MenuItem("Move", "", "lib:up", false, () -> startImageMove(target)));
        items.add(new MenuItem("Resize", "", "lib:resize", false, () -> startImageMode("resize", target)));
        items.add(new MenuItem("Rotate", "", "lib:refresh", false, () -> startImageMode("rotate", target)));
        items.add(new MenuItem("Copy ID", "", "lib:info", false, () -> GuiScreen.setClipboardString(target.id())));
        items.add(new MenuItem("Delete", "", "lib:remove", false, () -> {
            if (com.levviata.reflibquests.model.BookEditor.isLocked(target)) {
                ChangeLog.add(lockedDeleteText(1), "", "");
            } else {
                send("delete_image", args("id", target.id()));
            }
        }));
        menu = items;
        menuX = lastMouseX;
        menuY = lastMouseY;
    }

    /** The start of a text object's words, to name it by. */
    private static String textLabel(Definitions.ChapterImage target) {
        String words = TextBox.read(target.raw().getCompound(TextBox.KEY)).text().replace('\n', ' ').strip();
        return words.length() > 24 ? words.substring(0, 24) + "..." : words;
    }

    private static final double TEXT_WIDTH = 7;
    private static final double TEXT_HEIGHT = 2;
    private String lastTextClick = "";
    private long lastTextClickAt;

    private void editText(Definitions.ChapterImage image) {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null) {
            return;
        }
        DataNode.Compound raw = image.raw();
        DataNode.Compound before = TextBox.read(raw.getCompound(TextBox.KEY)).write();
        double x = raw.getDouble("x", 0);
        double y = raw.getDouble("y", 0);
        double width = raw.getDouble("width", TEXT_WIDTH);
        double height = raw.getDouble("height", TEXT_HEIGHT);
        String id = image.id();
        mc().displayGuiScreen(new TextBoxScreen(mc().currentScreen, id, viewFor(chapter, mapRect()), GRID, GRID * IMAGE_SCALE,
                TextBox.read(raw.getCompound(TextBox.KEY)), x, y, width, height, raw.getDouble("rotation", 0),
                com.levviata.reflibquests.model.BookEditor.isLocked(image), done -> {
                    // A text object with no words left is removed, as an empty box is in a paint program.
                    if (done.box().isBlank()) {
                        // A locked object is never deleted, here as anywhere else.
                        if (com.levviata.reflibquests.model.BookEditor.isLocked(image)) {
                            ChangeLog.add(lockedDeleteText(1), "", "");
                            return;
                        }
                        send("delete_image", args("id", id));
                        return;
                    }
                    DataNode.Compound props = DataNode.Compound.empty();
                    DataNode.Compound after = done.box().write();
                    if (!after.equals(before)) {
                        props = props.with(TextBox.KEY, after);
                    }
                    props = changed(props, "x", x, done.x());
                    props = changed(props, "y", y, done.y());
                    props = changed(props, "width", width, done.width());
                    props = changed(props, "height", height, done.height());
                    if (!props.entries().isEmpty()) {
                        send("set_image_props", DataNode.Compound.empty().with("id", id).with("props", props));
                    }
                }));
    }

    private static DataNode.Compound changed(DataNode.Compound props, String key, double before, double after) {
        return Math.abs(after - before) < 1e-4 ? props : props.with(key, String.valueOf(Math.round(after * 10000) / 10000.0));
    }

    /** A box of the default size appears with its top left corner where the menu was opened, ready to type in. */
    private void createTextAt(int mouseX, int mouseY) {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null) {
            return;
        }
        ViewTransform v = viewFor(chapter, mapRect());
        double unit = GRID * IMAGE_SCALE;
        double x = (v.worldX(mouseX) + TEXT_WIDTH * unit / 2) / GRID;
        double y = (v.worldY(mouseY) + TEXT_HEIGHT * unit / 2) / GRID;
        String chapterId = chapter.id;
        mc().displayGuiScreen(new TextBoxScreen(mc().currentScreen, "", v, GRID, unit, TextBox.read(DataNode.Compound.empty()),
                x, y, TEXT_WIDTH, TEXT_HEIGHT, 0, false, done -> {
                    if (!done.box().isBlank()) {
                        send("create_text", DataNode.Compound.empty().with("chapter", chapterId).with("x", done.x()).with("y", done.y())
                                .with("width", done.width()).with("height", done.height()).with(TextBox.KEY, done.box().write()));
                    }
                }));
    }

    private String imgMode = "";
    private String imgModeId = "";
    private Definitions.ChapterImage imgBefore;
    private boolean imgGrab;

    private void startImageMode(String mode, Definitions.ChapterImage img) {
        imgMode = mode;
        imgModeId = img.id();
        imgBefore = img;
        imgGrab = false;
    }

    private Definitions.ChapterImage imageById(Chapter c, String id) {
        for (Definitions.ChapterImage i : c.images) {
            if (i.id().equals(id)) {
                return i;
            }
        }
        return null;
    }

    private void replaceImageRaw(Chapter c, String id, DataNode.Compound raw) {
        for (int i = 0; i < c.images.size(); i++) {
            if (c.images.get(i).id().equals(id)) {
                c.images.set(i, new Definitions.ChapterImage(id, raw));
                return;
            }
        }
    }

    private void endImageMode(boolean accept) {
        QuestBook book = ClientQuests.book();
        Chapter c = book == null ? null : currentChapter(book);
        Definitions.ChapterImage now = c == null ? null : imageById(c, imgModeId);
        if (c != null && now != null && imgBefore != null) {
            if (accept) {
                DataNode.Compound props = DataNode.Compound.empty();
                for (String key : List.of("width", "height", "rotation")) {
                    double before = imgBefore.raw().getDouble(key, key.equals("rotation") ? 0 : 1);
                    double after = now.raw().getDouble(key, before);
                    if (before != after) {
                        props = props.with(key, after);
                    }
                }
                if (!props.entries().isEmpty()) {
                    send("set_image_props", args("id", imgModeId).with("props", props));
                }
            } else {
                replaceImageRaw(c, imgModeId, imgBefore.raw());
            }
        }
        imgMode = "";
        imgModeId = "";
        imgBefore = null;
        imgGrab = false;
    }

    private static String degrees(double d) {
        return new java.math.BigDecimal(d).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private double[] imageHandle(Definitions.ChapterImage img, ViewTransform v) {
        DataNode.Compound raw = img.raw();
        double cx = v.screenX(raw.getDouble("x", 0) * GRID);
        double cy = v.screenY(raw.getDouble("y", 0) * GRID);
        double w = raw.getDouble("width", 1) * GRID * IMAGE_SCALE * v.zoom();
        double h = raw.getDouble("height", 1) * GRID * IMAGE_SCALE * v.zoom();
        if (imgMode.equals("resize")) {
            return new double[] {cx + w / 2, cy + h / 2};
        }
        double a = Math.toRadians(raw.getDouble("rotation", 0));
        double r = h / 2 + 14;
        return new double[] {cx + Math.sin(a) * r, cy - Math.cos(a) * r};
    }

    private void drawImageMode(FontRenderer fr, QuestBook book, ViewTransform v, Chapter chapter) {
        Definitions.ChapterImage img = imageById(chapter, imgModeId);
        if (img == null) {
            imgMode = "";
            return;
        }
        DataNode.Compound raw = img.raw();
        double cx = v.screenX(raw.getDouble("x", 0) * GRID);
        double cy = v.screenY(raw.getDouble("y", 0) * GRID);
        boolean ctrl = GuiScreen.isCtrlKeyDown();
        if (imgGrab && Mouse.isButtonDown(0)) {
            if (imgMode.equals("resize")) {
                double unit = GRID * IMAGE_SCALE * v.zoom();
                double nw = 2 * (lastMouseX - cx) / unit;
                double nh = 2 * (lastMouseY - cy) / unit;
                if (!ctrl) {
                    nw = Math.round(nw * 16.0) / 16.0;
                    nh = Math.round(nh * 16.0) / 16.0;
                }
                replaceImageRaw(chapter, imgModeId, raw.with("width", Math.max(0.0625, Math.min(200, nw))).with("height", Math.max(0.0625, Math.min(200, nh))));
            } else {
                double angle = Math.toDegrees(Math.atan2(lastMouseY - cy, lastMouseX - cx)) + 90;
                if (!ctrl) {
                    angle = Math.round(angle / 15.0) * 15.0;
                }
                angle = ((angle % 360) + 360) % 360;
                replaceImageRaw(chapter, imgModeId, raw.with("rotation", angle));
            }
            img = imageById(chapter, imgModeId);
            raw = img.raw();
        }
        double[] handle = imageHandle(img, v);
        if (!Ui.icon(Ui.LIBRARY, "textures/icons/marker.png", handle[0] - 8, handle[1] - 8, 16, 16, 0xFFFFFFFF)) {
            rect((int) handle[0] - 3, (int) handle[1] - 3, 7, 7, 0xFF66CCFF);
        }
        String l1 = imgMode.equals("resize")
                ? "Size: " + degrees(raw.getDouble("width", 1)) + " x " + degrees(raw.getDouble("height", 1))
                : "Rotation: " + degrees(raw.getDouble("rotation", 0)) + "\u00b0";
        String l2 = imgMode.equals("resize") ? "Ctrl: no snapping (1/16 steps)" : "Ctrl: no snapping (15\u00b0 steps)";
        int w = Math.max(fr.getStringWidth(l1), Math.max(fr.getStringWidth(l2), fr.getStringWidth("Esc: cancel"))) + 12;
        int bx = bounds.x() + bounds.width() - w - 34;
        int by = bounds.y() + 6;
        Gui.drawRect(bx, by, bx + w, by + 38, 0xE0101010);
        fr.drawStringWithShadow(l1, bx + 6, by + 4, 0xFFFFFF);
        fr.drawStringWithShadow(l2, bx + 6, by + 15, ctrl ? 0xFFFF55 : 0xFFFFFF);
        fr.drawStringWithShadow("Esc: cancel", bx + 6, by + 26, 0xFFFFFF);
    }

    private static final Map<String, Boolean> CHAPTER_ALERT = new HashMap<>();
    private static boolean anyAlert;
    private static long alertRefreshAt;
    private static TeamProgress alertProgress;
    private static int alertVersion = -1;

    private static void refreshAlerts(QuestBook book, ProgressEngine engine, TeamProgress p, UUID me) {
        long now = System.currentTimeMillis();
        if (now < alertRefreshAt && alertProgress == p && alertVersion == ClientQuests.bookVersion()) {
            return;
        }
        alertRefreshAt = now + 300;
        alertProgress = p;
        alertVersion = ClientQuests.bookVersion();
        CHAPTER_ALERT.clear();
        anyAlert = false;
        for (Chapter c : book.chapters()) {
            boolean a = false;
            for (Quest q : c.quests) {
                if (claimable(engine, p, me, q)) {
                    a = true;
                    break;
                }
            }
            CHAPTER_ALERT.put(c.id, a);
            anyAlert |= a;
        }
    }
    private static final net.minecraft.util.ResourceLocation LADDER = new net.minecraft.util.ResourceLocation("textures/blocks/ladder.png");

    private static void ladderLine(double x1, double y1, double x2, double y2, double thickness, int argb, double flow, double from) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5) {
            return;
        }
        double nx = -dy / len * thickness / 2;
        double ny = dx / len * thickness / 2;
        boolean chevrons = QuestArt.hasGui("dependency");
        double repeats = len / (chevrons ? thickness : thickness * 8);
        double phase = (System.currentTimeMillis() % 10000L) / 10000.0 * 8.0;
        double v0 = from / (chevrons ? thickness : thickness * 8) - flow * phase;
        double v1 = v0 + repeats;
        mc().getTextureManager().bindTexture(chevrons ? QuestArt.guiTexture("dependency") : LADDER);
        GlStateManager.disableCull();
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24 & 255) / 255f);
        net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
        net.minecraft.client.renderer.BufferBuilder bb = tess.getBuffer();
        bb.begin(GL11.GL_QUADS, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX);
        if (chevrons) {
            bb.pos(x1 + nx, y1 + ny, 0).tex(v0, 0).endVertex();
            bb.pos(x2 + nx, y2 + ny, 0).tex(v1, 0).endVertex();
            bb.pos(x2 - nx, y2 - ny, 0).tex(v1, 1).endVertex();
            bb.pos(x1 - nx, y1 - ny, 0).tex(v0, 1).endVertex();
        } else {
            bb.pos(x1 + nx, y1 + ny, 0).tex(2 / 16.0, v0).endVertex();
            bb.pos(x2 + nx, y2 + ny, 0).tex(2 / 16.0, v1).endVertex();
            bb.pos(x2 - nx, y2 - ny, 0).tex(4 / 16.0, v1).endVertex();
            bb.pos(x1 - nx, y1 - ny, 0).tex(4 / 16.0, v0).endVertex();
        }
        tess.draw();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableCull();
    }

    private void drawChapterImages(ViewTransform v, List<Definitions.ChapterImage> list, Rect map) {
        if (list.isEmpty()) {
            return;
        }
        for (Definitions.ChapterImage img : list) {
            double[] g = drawImageBody(v, img, map, 0, 0, 1f);
            if (g == null || !isEditing()) {
                continue;
            }
            String id = img.id();
            boolean picked = IMAGE_SELECTION.contains(id) || carried(id);
            if (picked) {
                imageWash(g);
                imageRim(g, pulsingWhite());
            }
            if (boxing && boxOver(img, g)) {
                imageRim(g, 0xFFFFFFFF);
            } else if (!picked && id.equals(hoverImage) && !moving()) {
                imageRim(g, 0xFFFFFFFF);
            }
        }
    }

    /** Whether the selection box being dragged would select the picture: it touches it, unless it lies inside a locked one. */
    private boolean boxOver(Definitions.ChapterImage img, double[] g) {
        return boxSelects(img, g, Math.min(boxX0, lastMouseX), Math.min(boxY0, lastMouseY), Math.max(boxX0, lastMouseX), Math.max(boxY0, lastMouseY));
    }

    private static boolean boxSelects(Definitions.ChapterImage img, double[] g, double x0, double y0, double x1, double y1) {
        if (!com.levviata.reflibquests.model.ImageBox.touches(g[0], g[1], g[2], g[3], g[4], x0, y0, x1, y1)) {
            return false;
        }
        return !(com.levviata.reflibquests.model.BookEditor.isLocked(img)
                && com.levviata.reflibquests.model.ImageBox.inside(g[0], g[1], g[2], g[3], g[4], x0, y0, x1, y1));
    }

    /**
     * Draws one picture, moved by (shiftX, shiftY) world units and with its see-through amount scaled by alphaScale.
     * Returns where it was drawn as {centre x, centre y, width, height, rotation}, or null when it is not drawn.
     */
    @javax.annotation.Nullable
    private double[] drawImageBody(ViewTransform v, Definitions.ChapterImage img, Rect map, double shiftX, double shiftY, float alphaScale) {
        Minecraft mc = mc();
        DataNode.Compound raw = img.raw();
        String tex = raw.getString("image", "");
        boolean words = TextBox.is(raw);
        if (tex.isEmpty() && !words || raw.getBool("dev", false) && !isEditing()) {
            return null;
        }
        if (words && img.id().equals(TextBoxScreen.editingId)) {
            return null;
        }
        net.minecraft.util.ResourceLocation loc;
        try {
            loc = new net.minecraft.util.ResourceLocation(tex);
        } catch (RuntimeException ex) {
            return null;
        }
        double w = raw.getDouble("width", 1) * GRID * IMAGE_SCALE * v.zoom();
        double h = raw.getDouble("height", 1) * GRID * IMAGE_SCALE * v.zoom();
        double cx = v.screenX((raw.getDouble("x", 0) + shiftX) * GRID);
        double cy = v.screenY((raw.getDouble("y", 0) + shiftY) * GRID);
        double reach = Math.max(w, h) * 0.75;
        net.minecraft.entity.item.EntityPainting.EnumArt art = paintingArt(tex);
        if (cx + reach < map.x() || cx - reach > map.x() + map.width() || cy + reach < map.y() || cy - reach > map.y() + map.height()
                || !words && !DescriptionView.textureExists(mc, loc) && art == null) {
            return null;
        }
        double[] where = {cx, cy, w, h, raw.getDouble("rotation", 0)};
        if (words) {
            double zoom = v.zoom();
            GlStateManager.pushMatrix();
            GlStateManager.translate(cx, cy, 0);
            GlStateManager.rotate((float) raw.getDouble("rotation", 0), 0, 0, 1);
            GlStateManager.translate(-w / 2, -h / 2, 0);
            GlStateManager.scale(zoom, zoom, 1);
            if (untranslated("image." + img.id() + ".text")) {
                Untranslated.wash(0, 0, (int) Math.round(w / zoom), (int) Math.round(h / zoom));
            }
            TextBoxRenderer.draw(TextBox.read(raw.getCompound(TextBox.KEY)), w / zoom, h / zoom, alphaScale);
            GlStateManager.popMatrix();
            return where;
        }
        int alpha = Math.max(0, Math.min(255, Math.round(Math.max(0, Math.min(255, raw.getInt("alpha", 255))) * alphaScale)));
        if (art != null && !DescriptionView.textureExists(mc, loc)) {
            GlStateManager.pushMatrix();
            GlStateManager.translate(cx, cy, 0);
            GlStateManager.rotate((float) raw.getDouble("rotation", 0), 0, 0, 1);
            mc.getTextureManager().bindTexture(PAINTING_SHEET);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GlStateManager.enableBlend();
            GlStateManager.color(1f, 1f, 1f, alpha / 255f);
            float u0 = art.offsetX / 256f;
            float v0 = art.offsetY / 256f;
            float u1 = (art.offsetX + art.sizeX) / 256f;
            float v1 = (art.offsetY + art.sizeY) / 256f;
            net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
            net.minecraft.client.renderer.BufferBuilder buf = tess.getBuffer();
            buf.begin(GL11.GL_QUADS, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX);
            buf.pos(-w / 2, h / 2, 0).tex(u0, v1).endVertex();
            buf.pos(w / 2, h / 2, 0).tex(u1, v1).endVertex();
            buf.pos(w / 2, -h / 2, 0).tex(u1, v0).endVertex();
            buf.pos(-w / 2, -h / 2, 0).tex(u0, v0).endVertex();
            tess.draw();
            GlStateManager.color(1f, 1f, 1f, 1f);
            GlStateManager.popMatrix();
            return where;
        }
        GlStateManager.pushMatrix();
        GlStateManager.translate(cx, cy, 0);
        GlStateManager.rotate((float) raw.getDouble("rotation", 0), 0, 0, 1);

        mc.getTextureManager().bindTexture(loc);
        boolean sprite = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH) <= 128
                && GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT) <= 128;
        if (sprite) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        }
        QuestArt.quad(loc, -w / 2, -h / 2, w, h, alpha << 24 | 0xFFFFFF, !sprite);
        GlStateManager.popMatrix();
        return where;
    }

    private static void slantedLine(double x1, double y1, double x2, double y2, double thickness, int argb) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5) {
            return;
        }
        double nx = -dy / len * thickness / 2;
        double ny = dx / len * thickness / 2;
        GlStateManager.disableCull();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24 & 255) / 255f);
        net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
        net.minecraft.client.renderer.BufferBuilder bb = tess.getBuffer();
        bb.begin(GL11.GL_QUADS, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION);
        bb.pos(x1 + nx, y1 + ny, 0).endVertex();
        bb.pos(x2 + nx, y2 + ny, 0).endVertex();
        bb.pos(x2 - nx, y2 - ny, 0).endVertex();
        bb.pos(x1 - nx, y1 - ny, 0).endVertex();
        tess.draw();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableTexture2D();
        GlStateManager.enableCull();
    }

    private static void line(double x1, double y1, double x2, double y2, int thickness, int color) {
        int ax = (int) Math.round(Math.min(x1, x2));
        int bx = (int) Math.round(Math.max(x1, x2));
        int ay = (int) Math.round(Math.min(y1, y2));
        int by = (int) Math.round(Math.max(y1, y2));
        int h = thickness / 2;
        Gui.drawRect(ax - h, ay - h, bx + thickness - h, by + thickness - h, color);
    }

    private static void drawItem(ItemStack stack, float x, float y, float scale) {
        String image = QuestText.imageOf(stack);
        if (image != null) {
            ImageCatalog.draw(mc(), image, x, y, 16 * scale);
            return;
        }
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, 0);

        GlStateManager.scale(scale, scale, Math.min(scale, 1f));
        RenderHelper.enableGUIStandardItemLighting();
        mc().getRenderItem().zLevel = 100f;
        mc().getRenderItem().renderItemAndEffectIntoGUI(stack, 0, 0);
        mc().getRenderItem().zLevel = 0f;
        RenderHelper.disableStandardItemLighting();
        GlStateManager.popMatrix();
    }

    private void drawDetail(FontRenderer fr, QuestBook book, ProgressEngine engine, TeamProgress p) {
        Quest q = book.quest(selectedQuest);
        Rect r = detailRect();

        ScaledResolution whole = new ScaledResolution(mc());
        Gui.drawRect(0, 0, whole.getScaledWidth(), whole.getScaledHeight(), Theme.color(Tok.SCREEN_DIM));
        Ui.shadow(r);
        Ui.window(r, 0);
        if (!selectedQuest.equals(lastDetailQuest)) {
            lastDetailQuest = selectedQuest;
            detailScroll = 0;
            descPage = 0;
        }
        clip = r;
        int x = r.x() + 8;
        int w = r.width() - 16;
        final int top = r.y() + 8 - detailScroll;
        int y = top;
        boolean details = QuestRules.detailsVisible(book, p, q);
        State state = stateOf(book, engine, p, q);
        fr.drawStringWithShadow(fr.trimStringToWidth(QuestText.title(q), w - 34), x, y, 0xFFFFA0);
        drawPinButton(fr, q, r.x() + r.width() - 38, r.y() + 4);
        Rect closeBox = new Rect(r.x() + r.width() - 14, r.y() + 4, 10, 12);
        fr.drawStringWithShadow("x", closeBox.x() + 2, closeBox.y() + 2, 0xFF5555);
        hits.add(new Hit(closeBox, () -> selectedQuest = "", "Close"));
        y += 12;
        if (!q.subtitle.isEmpty() && details) {
            fr.drawStringWithShadow(fr.trimStringToWidth(RichText.toSectionCodes(q.subtitle), w), x, y, 0xAAAAAA);
            y += 12;
        }
        String stateText = state == State.DONE ? "Completed" : state == State.LOCKED ? "Locked"
                : state == State.ACTIVE ? "In progress " + QuestRules.percent(p, q) + "%" : "Available";
        fr.drawStringWithShadow(stateText, x, y, state == State.LOCKED ? 0xFF555555 : colorOf(state) | 0xFF000000);
        y += 14;
        if (!details) {
            fr.drawStringWithShadow("Details stay hidden until this quest is available.", x, y, 0x888888);
            detailContentHeight = y + 12 - top;
            clip = null;
            return;
        }
        if (!q.description.isEmpty()) {
            DescriptionView.Layout lay = DescriptionView.layout(fr, q.description, descPage, w);
            if (lay.pages() > 1) {
                descPage = Math.max(0, Math.min(lay.pages() - 1, descPage));
                y = pageControls(fr, x, y, lay.pages());
            }
            final QuestBook shownBook = book;
            DescriptionView.draw(fr, lay, x, y, lastMouseX, lastMouseY, (box, click, hover) ->
                    addHit(new Rect(box[0], box[1], box[2], box[3]), click == null ? () -> { } : () -> onLink(shownBook, click),
                            !hover.isEmpty() ? hover : click.value()));
            y += lay.height() + 4;
        }
        fr.drawStringWithShadow("Tasks", x, y, 0xFFFFFF);
        y += 12;
        for (Task t : q.tasks) {
            boolean done = QuestRules.taskDone(p, t);
            String text = QuestText.task(t) + (t.optionalTask() ? " (optional)" : "");
            for (String wrapped : fr.listFormattedStringToWidth(text, w - 4)) {
                fr.drawString(wrapped, x + 4, y, done ? 0x00AA00 : 0xDDDDDD);
                y += 10;
            }
            if (t.maxProgress() > 1) {
                long have = Math.min(p.taskProgress(t.id()), t.maxProgress());
                int barW = w - 60;
                rect(x + 4, y, barW, 5, Theme.chrome(0xFF33333D));
                rect(x + 4, y, (int) (barW * have / (double) t.maxProgress()), 5, 0xFF3C9A4A);
                fr.drawString(have + "/" + t.maxProgress(), x + 8 + barW, y - 2, 0xAAAAAA);
                y += 9;
            }
            if (!done && !p.isCompleted(q.id) && QuestRules.canProgress(book, p, q)) {
                if (t.type().equals("checkmark")) {
                    y = button(fr, x + 4, y, "Check", () -> QuestNet.check(t.id()));
                } else if (t.type().equals("item") && consumes(book, t) && !t.params().getBool("task_screen_only", false)) {
                    y = button(fr, x + 4, y, "Submit Items", () -> QuestNet.submit(t.id()));
                }
            }
            y += 3;
        }
        y += 4;
        fr.drawStringWithShadow("Rewards", x, y, 0xFFFFFF);
        y += 12;
        UUID me = mc().player == null ? null : mc().player.getUniqueID();
        for (Reward rw : shownRewards(q)) {
            boolean claimed = me != null && p.isClaimed(rw.id(), me);
            boolean ready = me != null && engine.canClaim(p, me, rw);
            String text = QuestText.reward(rw) + (claimed ? " (claimed)" : "");
            for (String wrapped : fr.listFormattedStringToWidth(text, w - 4)) {
                fr.drawString(wrapped, x + 4, y, claimed ? 0x777777 : 0xDDDDDD);
                y += 10;
            }
            if (ready && rw.type().equals("choice")) {
                RewardTable table = book.tables().get(QuestText.tableId(rw));
                if (table != null) {
                    y = choiceButtons(fr, x + 8, y, table, "Take: ", index -> QuestNet.claim(rw.id(), index));
                }
            } else if (ready) {
                y = button(fr, x + 4, y, "Claim", () -> QuestNet.claim(rw.id(), -1));
            }
            y += 3;
        }
        detailContentHeight = y + 8 - top;
        clip = null;
    }

    private static String depPopup = "";

    private static String dependantsOfQuest = "";
    private static int dependantsVersion = -1;
    private static List<Quest> dependantsCache = List.of();

    private static List<Quest> dependantsOf(QuestBook book, Quest q) {
        if (q.id.equals(dependantsOfQuest) && dependantsVersion == ClientQuests.bookVersion()) {
            return dependantsCache;
        }
        List<Quest> out = new ArrayList<>();
        for (Quest other : book.allQuests()) {
            if (other.dependencies.contains(q.id)) {
                out.add(other);
            }
        }
        dependantsOfQuest = q.id;
        dependantsVersion = ClientQuests.bookVersion();
        dependantsCache = out;
        return out;
    }

    /** Draws what the task's slot shows (without its count and type badge) in a square of {@code size} pixels. */
    static void drawTaskLook(Task t, float x, float y, float size) {
        net.minecraftforge.fluids.Fluid fluid = QuestText.flatIconOf(t);
        if (fluid != null && fluid.getStill() != null) {
            if (!QuestArt.taskFluid(fluid, x, y, size)) {
                ImageCatalog.draw(mc(), fluid.getStill().getNamespace() + ":textures/" + fluid.getStill().getPath() + ".png", x, y, size, fluid.getColor());
                if (fluid != QuestText.ENERGY_ICON) {
                    QuestArt.tank(x, y, size);
                }
            }
            return;
        }
        ItemStack stack = QuestText.linkedStack(t);
        if (stack != null) {
            drawItem(stack, x, y, size / 16f);
        } else if (t.type().equals("custom")) {
            Ui.icon(Ui.LIBRARY, "textures/icons/color_hsb.png", x, y, size, size, 0xFFFFFFFF);
        } else if (t.type().equals("gamestage") && t.params().getCompound("icon").entries().isEmpty()) {
            Ui.icon(Ui.LIBRARY, "textures/icons/controller.png", x, y, size, size, 0xFFFFFFFF);
        } else if (t.type().equals("checkmark")) {
            TeamProgress p = ClientQuests.progress();
            Ui.mapCheck(x, y, size, p != null && QuestRules.taskDone(p, t));
        } else {
            Ui.missingItem(x, y, size);
        }
    }

    private void drawQuestIcon(Quest q, float x, float y, float size, boolean done) {
        Task linked = q.iconTask();
        if (linked != null) {
            drawTaskLook(linked, x, y, size);
            return;
        }

        if (!q.icon.entries().isEmpty() && !q.icon.entries().containsKey("task")) {
            ItemStack s = QuestText.stackOf(q.icon);
            if (s != null && !s.isEmpty()) {
                drawItem(s, x, y, size / 16f);
            } else {
                Ui.missingItem(x, y, size);
            }
            return;
        }
        if (q.tasks.isEmpty()) {
            return;
        }

        Task first = q.tasks.get((int) ((System.currentTimeMillis() / 2000) % q.tasks.size()));
        ItemStack named = QuestText.taskIcon(first);
        net.minecraftforge.fluids.Fluid fluid = QuestText.flatIconOf(first);
        if (QuestArt.taskFluid(fluid, x, y, size)) {
            return;
        }
        if (named != null && (!first.type().equals("item") || SlotIcons.own(first.params()) != null)) {
            drawItem(named, x, y, size / 16f);
        } else if (first.type().equals("custom")) {
            Ui.icon(Ui.LIBRARY, "textures/icons/color_hsb.png", x, y, size, size, 0xFFFFFFFF);
        } else if (first.type().equals("gamestage") && first.params().getCompound("icon").entries().isEmpty()) {
            Ui.icon(Ui.LIBRARY, "textures/icons/controller.png", x, y, size, size, 0xFFFFFFFF);
        } else if (first.type().equals("checkmark")) {
            Ui.mapCheck(x, y, size, done);
        } else if (first.type().equals("item")) {
            ItemStack s = QuestText.stackOf(first.params().get("item"));
            if (s != null && !s.isEmpty()) {
                drawItem(s, x, y, size / 16f);
            } else {
                Ui.missingItem(x, y, size);
            }
        } else {
            ItemStack s = QuestText.iconOf(q);
            if (s != null && !s.isEmpty()) {
                drawItem(s, x, y, size / 16f);
            }
        }
    }

    private static void countText(FontRenderer fr, String text, int x, int y) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 17 - fr.getStringWidth(text) * 0.62f, y + 17 - 8 * 0.62f, 300);
        GlStateManager.scale(0.62f, 0.62f, 1f);
        fr.drawStringWithShadow(text, 0, 0, 0xFFFFFF);
        GlStateManager.popMatrix();
    }

    private void iconBox(FontRenderer fr, String label, int x, int y) {
        Ui.box(new Rect(x, y, 18, 18), Theme.chrome(0xFF2E323B));
        fr.drawStringWithShadow(label, x + 9 - fr.getStringWidth(label) / 2, y + 5, 0xCCCCCC);
    }

    /**
     * Small type badge in the top left corner of a 16x16 slot whose icon is drawn at (x + 1, y + 1). The top right is
     * kept free for the done, claimed and alert marks. Sprites come from the player-supplied FTB jars; a missing sprite
     * or an unknown spec draws nothing.
     */
    private void drawTypeBadge(String spec, int x, int y) {
        if (spec == null) {
            return;
        }
        int colon = spec.indexOf(':');
        String kind = colon < 0 ? "" : spec.substring(0, colon);
        String name = colon < 0 ? spec : spec.substring(colon + 1);
        // Items in the GUI are drawn at about z = 200 (drawItem sets zLevel 100), so flat sprites go to 300 to stay on
        // top of them; the done, claimed and alert marks sit at 400.
        // The badge sits where the done, claimed and alert marks sit on the right: its top 3 pixels above the slot, its left edge
        // 1 pixel outside the slot, the mirror of the marks' right edge.
        final int bx = x - 1;
        final int by = y - 3;
        GlStateManager.pushMatrix();
        switch (kind) {
            case "lib":
                GlStateManager.translate(0, 0, 300);
                Ui.icon(Ui.LIBRARY, "textures/icons/" + name + ".png", bx, by, 8, 8, 0xFFFFFFFF);
                break;
            case "task":
                GlStateManager.translate(0, 0, 300);
                Ui.icon(Ui.QUESTS, "textures/tasks/" + name + ".png", bx, by, 8, 8, 0xFFFFFFFF);
                break;
            case "shape":
                if (name.equals("equals")) {
                    GlStateManager.translate(0, 0, 300);
                    drawEqualsBadge(bx, by);
                }
                break;
            case "item": {
                net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(name);
                if (item != null) {
                    GlStateManager.translate(0, 0, 150);
                    drawItem(new ItemStack(item), bx, by, 0.5f);
                }
                break;
            }
            default:
                break;
        }
        GlStateManager.popMatrix();
    }

    /** A white "=" with a one pixel drop shadow, inside the 8x8 badge box whose top left corner is (x, y). */
    private static void drawEqualsBadge(int x, int y) {
        int shadow = 0xB0000000;
        for (int bar = 0; bar < 2; bar++) {
            int top = y + 1 + bar * 4;
            Gui.drawRect(x + 2, top + 1, x + 8, top + 3, shadow);
            Gui.drawRect(x + 1, top, x + 7, top + 2, 0xFFFFFFFF);
        }
    }

    private void drawTaskIcon(FontRenderer fr, Task t, boolean done, int x, int y) {
        drawTaskIconBody(fr, t, done, x, y);
        drawTypeBadge(SlotIcons.taskBadge(t), x, y);
    }

    private void drawTaskIconBody(FontRenderer fr, Task t, boolean done, int x, int y) {
        net.minecraftforge.fluids.Fluid fluid = QuestText.flatIconOf(t);
        net.minecraft.util.ResourceLocation fluidStill = fluid == null ? null : fluid.getStill();
        ItemStack own = SlotIcons.own(t.params());
        ItemStack named = own != null ? own : (t.type().equals("item") || t.type().equals("checkmark") ? null : QuestText.taskIcon(t));
        if (fluidStill != null) {
            boolean energyIcon = fluid == QuestText.ENERGY_ICON && QuestArt.energy(x + 1, y + 1, 16, 0xFFFFFFFF);
            if (!energyIcon && !QuestArt.taskFluid(fluid, x + 1, y + 1, 16)) {
                ImageCatalog.draw(mc(), fluidStill.getNamespace() + ":textures/" + fluidStill.getPath() + ".png", x + 1, y + 1, 16, fluid.getColor());
                if (fluid != QuestText.ENERGY_ICON) {
                    QuestArt.tank(x + 1, y + 1, 16);
                }
            }
            if (t.type().equals("forge_energy")) {
                countText(fr, QuestText.energy(t.maxProgress()), x + 1, y + 1);
            } else {
                long mb = t.params().get("fluid") instanceof DataNode.Compound fc ? fc.getLong("amount", 1000) : 1000;
                countText(fr, mb % 1000 == 0 ? mb / 1000 + " B" : mb + " mB", x + 1, y + 1);
            }
        } else if (named != null) {
            drawItem(named, x + 1, y + 1, 1f);
            if (t.type().equals("kill") && t.maxProgress() > 1) {
                countText(fr, String.valueOf(t.maxProgress()), x + 1, y + 1);
            } else if (t.type().equals("fluid")) {
                long mb = t.params().get("fluid") instanceof DataNode.Compound fc ? fc.getLong("amount", 1000) : 1000;
                countText(fr, mb % 1000 == 0 ? mb / 1000 + " B" : mb + " mB", x + 1, y + 1);
            } else if (t.type().equals("forge_energy")) {
                countText(fr, QuestText.energy(t.maxProgress()), x + 1, y + 1);
            } else if (t.type().equals("xp")) {
                countText(fr, String.valueOf(t.maxProgress()), x + 1, y + 1);
            } else if (t.type().equals("item") && t.maxProgress() > 1) {
                countText(fr, String.valueOf(t.maxProgress()), x + 1, y + 1);
            }
        } else if (t.type().equals("custom")) {
            Ui.icon(Ui.LIBRARY, "textures/icons/color_hsb.png", x + 1, y + 1, 16, 16, 0xFFFFFFFF);
        } else if (t.type().equals("gamestage") && t.params().getCompound("icon").entries().isEmpty()) {
            Ui.icon(Ui.LIBRARY, "textures/icons/controller.png", x + 1, y + 1, 16, 16, 0xFFFFFFFF);
        } else if (t.type().equals("checkmark")) {
            if (done ? !Ui.taskCheck(x + 1, y + 1, 16, true) : !Ui.questsGui("check_gray", x + 1, y + 1, 16, 16, 0xFFFFFFFF)) {
                iconBox(fr, "v", x, y);
            }
        } else if (t.type().equals("item")) {
            ItemStack s = QuestText.stackOf(t.params().get("item"));
            if (s == null) {
                if (!Ui.missingItem(x + 1, y + 1, 16)) {
                    iconBox(fr, "?", x, y);
                }
            } else {
                drawItem(s, x + 1, y + 1, 1f);
            }
            if (t.maxProgress() > 1) {
                countText(fr, String.valueOf(t.maxProgress()), x + 1, y + 1);
            }
        } else {
            iconBox(fr, t.type().isEmpty() ? "?" : t.type().substring(0, 1).toUpperCase(java.util.Locale.ROOT), x, y);
        }
    }

    private void slotHover(int x, int y) {
        if (lastMouseX >= x - 1 && lastMouseX < x + 19 && lastMouseY >= y - 1 && lastMouseY < y + 19 && !(!menu.isEmpty() && menuRect(menu).contains(lastMouseX, lastMouseY))) {
            Gui.drawRect(x - 1, y - 1, x + 19, y + 19, Theme.chrome(0xFF1B1D1E));
            Gui.drawRect(x, y, x + 18, y + 18, 0x42000000);
        }
    }

    private void drawRewardIcon(FontRenderer fr, Reward rw, int x, int y) {
        drawRewardIconBody(fr, rw, x, y);
        drawTypeBadge(SlotIcons.rewardBadge(rw), x, y);
    }

    private void drawRewardIconBody(FontRenderer fr, Reward rw, int x, int y) {
        DataNode.Compound pm = rw.params();
        ItemStack custom = SlotIcons.own(pm);
        if (custom != null) {
            drawItem(custom, x + 1, y + 1, 1f);
            if (rw.type().equals("item")) {
                int shown = (int) Math.min(Integer.MAX_VALUE, Task.itemCount(pm));
                if (shown > 1) {
                    countText(fr, String.valueOf(shown), x + 1, y + 1);
                }
            } else if (rw.type().equals("xp") || rw.type().equals("xp_levels")) {
                countText(fr, "+" + Math.max(1, pm.getInt(rw.type(), 1)), x + 1, y + 1);
            }
            return;
        }
        switch (rw.type()) {
            case "item": {
                ItemStack s = QuestText.stackOf(pm.get("item"));
                if (s == null) {
                    if (!Ui.missingItem(x + 1, y + 1, 16)) {
                        iconBox(fr, "?", x, y);
                    }
                } else {
                    drawItem(s, x + 1, y + 1, 1f);
                }
                int count = (int) Math.min(Integer.MAX_VALUE, Task.itemCount(pm));
                if (count > 1) {
                    countText(fr, String.valueOf(count), x + 1, y + 1);
                }
                break;
            }
            case "xp":
            case "xp_levels":
                drawItem(new ItemStack(net.minecraft.init.Items.EXPERIENCE_BOTTLE), x + 1, y + 1, 1f);
                countText(fr, "+" + Math.max(1, pm.getInt(rw.type(), 1)), x + 1, y + 1);
                break;
            case "choice":
            case "random":
            case "loot":
            case "all_table": {

                QuestBook qb = ClientQuests.book();
                RewardTable table = qb == null ? null : qb.tables().get(com.levviata.reflibquests.io.Ids.tableId(pm));
                if (table != null && !table.entries.isEmpty() && !table.entries.get(0).reward().type().equals(rw.type())) {
                    Reward first = table.entries.get(0).reward();
                    if (first.type().equals("xp") || first.type().equals("xp_levels")) {
                        drawItem(new ItemStack(net.minecraft.init.Items.EXPERIENCE_BOTTLE), x + 1, y + 1, 1f);
                    } else {
                        drawRewardIconBody(fr, first, x, y);
                    }
                } else {
                    net.minecraft.block.Block emptyTable = switch (rw.type()) {
                        case "choice" -> net.minecraft.init.Blocks.HOPPER;
                        case "random" -> net.minecraft.init.Blocks.DISPENSER;
                        case "all_table" -> net.minecraft.init.Blocks.ENDER_CHEST;
                        default -> net.minecraft.init.Blocks.CHEST;
                    };
                    drawItem(new ItemStack(emptyTable), x + 1, y + 1, 1f);
                }
                break;
            }
            case "advancement":
                drawItem(QuestText.advancementIcon(pm.getString("advancement", "")), x + 1, y + 1, 1f);
                break;
            case "toast":
                drawItem(new ItemStack(net.minecraft.init.Items.SIGN), x + 1, y + 1, 1f);
                break;
            default: {
                if (rw.type().equals("command")) {
                    drawItem(new ItemStack(net.minecraft.init.Blocks.COMMAND_BLOCK), x + 1, y + 1, 1f);
                } else if (rw.type().equals("gamestage") && Ui.icon(Ui.LIBRARY, "textures/icons/controller.png", x + 1, y + 1, 16, 16, 0xFFFFFFFF)) {

                } else if (rw.type().equals("custom") && Ui.icon(Ui.LIBRARY, "textures/icons/color_hsb.png", x + 1, y + 1, 16, 16, 0xFFFFFFFF)) {

                } else {
                    iconBox(fr, rw.type().isEmpty() ? "?" : rw.type().substring(0, 1).toUpperCase(java.util.Locale.ROOT), x, y);
                }
            }
        }
    }

    static String itemTip(ItemStack stack, boolean recipeHint) {
        return itemTip(stack, recipeHint, 1);
    }

    static String itemTip(ItemStack stack, boolean recipeHint, int count) {
        return itemTip(stack, recipeHint, count, "");
    }

    static String itemTip(ItemStack stack, boolean recipeHint, int count, String underName) {
        StringBuilder sb = new StringBuilder();
        List<String> lines = stack.getTooltip(mc().player, mc().gameSettings.advancedItemTooltips
                ? net.minecraft.client.util.ITooltipFlag.TooltipFlags.ADVANCED : net.minecraft.client.util.ITooltipFlag.TooltipFlags.NORMAL);
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(i == 0 && count > 1 ? "§f" + count + "x §r" + lines.get(i) : lines.get(i));
            if (i == 0 && !underName.isEmpty()) {
                sb.append('\n').append(underName);
            }
        }
        net.minecraft.util.ResourceLocation name = stack.getItem().getRegistryName();
        if (name != null) {
            net.minecraftforge.fml.common.ModContainer mod = net.minecraftforge.fml.common.Loader.instance().getIndexedModList().get(name.getNamespace());
            String modName = mod != null ? mod.getName() : name.getNamespace().equals("minecraft") ? "Minecraft" : name.getNamespace();
            sb.append("\n§9§o").append(modName);
        }
        if (recipeHint && JeiBridge.available()) {
            sb.append("\n§eClick to see the recipe(s)");
            sb.append("\n§7Press ").append(JeiBridge.bookmarkKeyName()).append(" to Bookmark in JEI");
        }
        return sb.toString();
    }

    private static TableTip.Content tableTip(RewardTable table, Reward rw) {
        String custom = rw.params().getString("title", "");
        String head = !custom.isEmpty() ? RichText.toRainbowAware(custom) : table.title.isEmpty() ? QuestText.reward(rw) : RichText.toRainbowAware(table.title);
        return TableTip.content(table, head, 14, "...%d More. Press Shift to Inspect");
    }

    private static String inlineKind = "";
    private static String inlineQuest = "";
    private static TextEditor INLINE = new TextEditor("", 4000);
    private static int inlineScroll;

    private MenuItem[] editMenu(Quest q) {
        return new MenuItem[] {
            new MenuItem("Title", "[T]", "lib:notes", false, () -> startInline("title", q)),
            new MenuItem("Subtitle", "[S]", "lib:notes", false, () -> startInline("subtitle", q)),
            new MenuItem("Description", "[D]", "lib:notes", false, () -> mc().displayGuiScreen(new DescriptionEditorScreen(mc().currentScreen, q))),
            new MenuItem("Add Text Line", "[L]", "lib:notes", true, () -> startInline("line", q)),
            new MenuItem("Add Page Break", "[P]", "pagebreak", false, () -> appendPage(q)),
            new MenuItem("Add Image", "[I]", "lib:art", false, () -> mc().displayGuiScreen(
                    new InsertDialogs.ImageDialog(mc().currentScreen, tag -> appendLine(q, tag)))),
            new MenuItem("Quest Properties", "[Q]", "settings", true, () -> mc().displayGuiScreen(new QuestPropertiesScreen(mc().currentScreen, q)))
        };
    }

    private static void startInline(String kind, Quest q) {
        inlineKind = kind;
        inlineQuest = q.id;
        inlineScroll = 0;
        INLINE = new TextEditor(codesAsTyped(kind.equals("title") ? q.title : kind.equals("subtitle") ? q.subtitle : ""), 4000);
    }

    static String codesAsTyped(String text) {
        return text.replace('§', '&');
    }

    private static boolean inlineOn(String kind, Quest q) {
        return inlineKind.equals(kind) && q.id.equals(inlineQuest);
    }

    private static void addLocalLines(Quest q, List<String> add) {
        List<String> lines = new ArrayList<>(q.description);
        lines.addAll(add);
        q.description = lines;
        List<DataNode> out = new ArrayList<>();
        for (String l : add) {
            out.add(new DataNode.Str(l));
        }
        TableEdits.queue("add_lines", DataNode.Compound.empty().with("id", q.id).with("lines", new DataNode.Lst(out)));
    }

    private static void appendLine(Quest q, String line) {
        addLocalLines(q, List.of(line));
    }

    private static void commitInline() {
        QuestBook book = ClientQuests.book();
        Quest q = book == null ? null : book.quest(inlineQuest);
        String kind = inlineKind;
        String text = INLINE.text();
        inlineKind = "";
        if (q == null) {
            return;
        }
        if (kind.equals("title")) {
            q.title = text.strip();
            TableEdits.queue("set_title", DataNode.Compound.empty().with("id", q.id).with("text", text));
        } else if (kind.equals("subtitle")) {
            q.subtitle = text.strip();
            TableEdits.queue("set_subtitle", DataNode.Compound.empty().with("id", q.id).with("text", text));
        } else if (kind.equals("line") && !text.isEmpty()) {
            appendLine(q, text);
        }
    }

    private void drawInlineField(FontRenderer fr, int x, int y, int w) {
        com.levviata.reflib.gui.Draw.fieldBox(new Rect(x, y, w, 13), Ui.palette(), true);
        String text = INLINE.text();
        int caretX = fr.getStringWidth(text.substring(0, INLINE.caret()));
        int room = w - 10;

        if (caretX - inlineScroll > room) {
            inlineScroll = caretX - room;
        } else if (caretX < inlineScroll) {
            inlineScroll = caretX;
        }
        int first = 0;
        while (first < text.length() && fr.getStringWidth(text.substring(0, first + 1)) <= inlineScroll) {
            first++;
        }
        String visible = fr.trimStringToWidth(text.substring(first), w - 8);
        int base = x + 4;
        if (INLINE.hasSelection()) {
            int s0 = Math.max(first, INLINE.selStart());
            int s1 = Math.min(first + visible.length(), INLINE.selEnd());
            if (s1 > s0) {
                int x0 = base + fr.getStringWidth(text.substring(first, s0));
                int x1 = base + fr.getStringWidth(text.substring(first, s1));
                Gui.drawRect(x0, y + 1, x1, y + 12, 0xAA3A6FD0);
            }
        }
        fr.drawStringWithShadow(visible, base, y + 3, 0xFFFFFF);
        if ((System.currentTimeMillis() / 500) % 2 == 0) {
            int cx = base + fr.getStringWidth(text.substring(first, Math.max(first, INLINE.caret())));
            Gui.drawRect(cx, y + 2, cx + 1, y + 11, 0xFFFFFFFF);
        }
    }

    private void drawQuestWindow(FontRenderer fr, QuestBook book, ProgressEngine engine, TeamProgress p) {
        Quest q = book.quest(selectedQuest);
        Rect r = detailRect();
        if (!selectedQuest.equals(lastDetailQuest)) {
            lastDetailQuest = selectedQuest;
            detailScroll = 0;
            descPage = 0;
            depPopup = "";
        }
        final int right = r.x() + r.width();
        boolean details = QuestRules.detailsVisible(book, p, q);
        UUID me = mc().player == null ? null : mc().player.getUniqueID();

        final int bar = 20;
        Ui.window(r, bar);
        drawQuestIcon(q, r.x() + 5, r.y() + 3, 14, p.isCompleted(q.id));
        if (inlineOn("title", q)) {
            drawInlineField(fr, r.x() + 24, r.y() + 4, r.width() - 64);
        } else {
            String title = QuestText.titleRainbow(q);
            final int margin = titleMargin(book, q);
            int maxTitle = r.width() - 2 * margin;
            int fullWidth = Ui.width(fr, title);
            if (untranslated(Untranslated.quest(q.id, "title"))) {
                // Only as wide as the text itself (or its window, while a long title scrolls).
                int shownWidth = Math.min(fullWidth, maxTitle);
                int left = fullWidth <= maxTitle ? r.x() + r.width() / 2 - fullWidth / 2 : r.x() + margin;
                Untranslated.wash(left - 2, r.y() + 5, shownWidth + 4, 12, Untranslated.quest(q.id, "title"));
            }
            if (fullWidth <= maxTitle) {
                Ui.drawText(fr, title, r.x() + r.width() / 2 - fullWidth / 2, r.y() + 7, 0xBBBBBB, maxTitle, false);
            } else {
                int diff = fullWidth - maxTitle;
                double travel = diff / 18.0;
                double cycle = 2 * (travel + 1.6);
                double t = (System.currentTimeMillis() / 1000.0) % cycle;
                double leg = t < travel + 1.6 ? t : cycle - t;
                double frac = Math.max(0, Math.min(1, (leg - 0.8) / travel));
                scissor(new Rect(r.x() + margin, r.y() + 1, maxTitle, 18));
                Ui.drawText(fr, title, r.x() + margin - (int) Math.round(diff * frac), r.y() + 7, 0xBBBBBB, Integer.MAX_VALUE, false);
                scissor(detailRect());
            }
        }
        boolean pinned = ClientQuests.pins().contains(q.id);
        Rect pinBox = new Rect(right - 28, r.y() + 5, 10, 10);
        if (!Ui.questsGui("pin", pinBox.x(), pinBox.y(), 10, 10, pinned ? 0xFFF8BD1C : 0xFFDBDBDB)) {
            fr.drawStringWithShadow("P", pinBox.x() + 2, pinBox.y() + 1, pinned ? 0xF8BD1C : 0xDBDBDB);
        }
        final String qid = q.id;
        hits.add(new Hit(pinBox, () -> QuestNet.togglePin(qid), pinned ? "Unpin" : "Pin"));
        Rect closeBox = new Rect(right - 15, r.y() + 5, 10, 10);
        Ui.xIconLikePin(closeBox.x(), closeBox.y(), 10);
        hits.add(new Hit(closeBox, () -> selectedQuest = "", "Close"));
        if (linkFamily(book, q.id).size() > 1) {
            Chapter home = book.chapterOf(q.id);
            Chapter viewing = currentChapter(book);
            if (home != null && viewing != null && !home.id.equals(viewing.id)) {
                // A link in another chapter: the icon sits at the left and goes to the original.
                Rect jump = new Rect(r.x() + 18, r.y() + 5, 10, 10);
                drawChainIcon(fr, jump);
                final double qx = q.x;
                final double qy = q.y;
                hits.add(new Hit(jump, () -> focusLink(home, qx, qy), "Go to Linked Quest (in chapter: §e" + chapterName(home) + "§r)"));
            } else {
                Rect view = new Rect(pinBox.x() - 12, r.y() + 5, 10, 10);
                drawChainIcon(fr, view);
                hits.add(new Hit(view, () -> depPopup = depPopup.equals("links") ? "" : "links", "View Quest Link(s)"));
            }
        }

        Rect content = new Rect(r.x() + 1, r.y() + bar + 1, r.width() - 2, r.height() - bar - 2);
        scissor(content);
        clip = content;
        final int top = content.y() - detailScroll;
        int y = top;

        int taskSlots = q.tasks.size() + (isEditing() ? 1 : 0);
        final List<Reward> shownRewards = shownRewards(q);
        int rewardSlots = shownRewards.size() + (isEditing() ? 1 : 0);

        int taskPer = balancedPerRow(taskSlots);
        int rewardPer = balancedPerRow(rewardSlots);
        int taskRows = (taskSlots + taskPer - 1) / taskPer;
        int rewardRows = (rewardSlots + rewardPer - 1) / rewardPer;
        int rows = Math.max(1, Math.max(taskRows, rewardRows));
        int secH = 18 + rows * 21 + 4;
        int mid = r.x() + r.width() / 2;
        Ui.content(new Rect(r.x() + 1, y, r.width() - 2, secH));
        Gui.drawRect(mid, y, mid + 1, y + secH, Theme.color(Tok.WINDOW_BORDER));
        Gui.drawRect(r.x() + 1, y + secH, right - 1, y + secH + 1, Theme.color(Tok.WINDOW_BORDER));
        boolean hasDeps = !q.dependencies.isEmpty();
        List<Quest> dependants = dependantsOf(book, q);
        Rect left = new Rect(r.x() + 1, y + 3, 16, 16);

        double arrow = 13;
        int leeway = 4;
        double leftX = left.x() + (16 - arrow) / 2;
        double leftY = left.y() + (16 - arrow) / 2;

        // White when at least one dependency is unlocked, near black when all are locked or there are none.
        int leftTint = QuestRules.anyDependencyUnlocked(book, p, q) ? 0xFFFFFFFF : 0xFF1B1D1E;
        if (hasDeps && !p.isCompleted(q.id) && !QuestRules.dependenciesMet(book, p, q)) {
            leftTint = mixColour(leftTint, 0xFFAA0000, (float) (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 400.0)));
        }
        if (!Ui.questsGui("arrow_left", leftX, leftY, arrow, arrow, leftTint)) {
            fr.drawString("<", left.x() + 5, left.y() + 4, hasDeps ? 0xFFFFFF : 0x555555);
        }
        Rect rightArrow = new Rect(right - 17, y + 3, 16, 16);
        double rightX = rightArrow.x() + (16 - arrow) / 2;
        double rightY = rightArrow.y() + (16 - arrow) / 2;
        if (!Ui.questsGui("arrow_right", rightX, rightY, arrow, arrow, !dependants.isEmpty() ? 0xFFFFFFFF : 0xFF1B1D1E)) {
            fr.drawString(">", rightArrow.x() + 5, rightArrow.y() + 4, !dependants.isEmpty() ? 0xFFFFFF : 0x555555);
        }
        int hitSize = (int) Math.ceil(arrow) + 2 * leeway;
        Rect leftHit = new Rect((int) Math.round(leftX) - leeway, (int) Math.round(leftY) - leeway, hitSize, hitSize);
        Rect rightHit = new Rect((int) Math.round(rightX) - leeway, (int) Math.round(rightY) - leeway, hitSize, hitSize);
        boolean several = shownDependencies(book, p, q).size() > 1;
        final Quest opened = q;
        String leftTip = !hasDeps ? "No Dependencies" : several ? "View Dependencies\n\u00a77[Shift+Left Click] See all Dependencies" : "View Dependencies";
        hits.add(new Hit(leftHit, () -> {
            if (several && GuiScreen.isShiftKeyDown()) {
                selectDependencies(opened);
            } else {
                depPopup = hasDeps ? (depPopup.equals("deps") ? "" : "deps") : "";
            }
        }, leftTip));
        hits.add(new Hit(rightHit, () -> depPopup = !dependants.isEmpty() ? (depPopup.equals("dependants") ? "" : "dependants") : "", !dependants.isEmpty() ? "View Dependants" : "No Dependants"));
        String th = "Tasks";
        String rh = "Rewards";
        fr.drawStringWithShadow(th, r.x() + r.width() / 4 - fr.getStringWidth(th) / 2, y + 5, 0x6B6BFF);
        fr.drawStringWithShadow(rh, mid + r.width() / 4 - fr.getStringWidth(rh) / 2, y + 5, 0xFFAA00);
        boolean canWork = !p.isCompleted(q.id) && QuestRules.canProgress(book, p, q) && QuestRules.dependenciesMet(book, p, q);
        for (int i = 0; i < q.tasks.size(); i++) {
            Task t = q.tasks.get(i);
            int inRow = Math.min(taskPer, taskSlots - (i / taskPer) * taskPer);
            int sx = r.x() + r.width() / 4 - (inRow * 20 - 2) / 2 + (i % taskPer) * 20;
            int sy = y + 18 + (i / taskPer) * 21;
            boolean done = QuestRules.taskDone(p, t);
            slotHover(sx, sy);
            drawTaskIcon(fr, t, done, sx, sy);
            // A checkmark task draws its tick as the body; once it has another icon the tick moves to the top right,
            // gray until the task is done.
            boolean checkmark = t.type().equals("checkmark");
            boolean tickIsBody = checkmark && SlotIcons.own(t.params()) == null;
            if (!tickIsBody) {
                if (done) {
                    Ui.check(sx + 10, sy - 3, 9, 0xFFFFFFFF);
                } else if (checkmark) {
                    Ui.checkGray(sx + 10, sy - 3, 9);
                }
            }
            StringBuilder tip = new StringBuilder();
            Runnable act = () -> { };
            ItemStack bookmarkable = ItemStack.EMPTY;

            String progressLine = t.maxProgress() > 1 || com.levviata.reflibquests.model.ItemEntries.multi(t.params()) ? "§2" + Math.min(p.taskProgress(t.id()), t.maxProgress()) + " / " + t.maxProgress() : "";
            if (t.type().equals("item")) {
                DataNode spec = t.params().get("item");
                List<com.levviata.reflibquests.game.ItemResolver.Resolved> set = com.levviata.reflibquests.game.ItemSet.resolveAll(spec, ClientQuests.idMap());
                boolean collection = com.levviata.reflibquests.game.ItemSet.isFilter(spec) || set.size() > 1;
                boolean hand = !done && canWork && consumes(book, t) && !t.params().getBool("task_screen_only", false);
                if (collection) {
                    String name = t.params().getString("title", "");
                    if (name.isEmpty()) {
                        name = spec instanceof DataNode.Lst list ? QuestText.listTitle(list) : com.levviata.reflibquests.game.ItemSet.suggestedName(spec);
                    }
                    tip.append(name.isEmpty() ? "Any of these items" : RichText.toRainbowAware(name));
                    if (!progressLine.isEmpty()) {
                        tip.append('\n').append(progressLine);
                    }
                    tip.append("\n§eClick to see valid items");
                    final List<ItemStack> shown = new ArrayList<>();
                    for (com.levviata.reflibquests.game.ItemResolver.Resolved res : set) {
                        shown.add(res.toStack(1));
                    }
                    final String taskName = name.isEmpty() ? QuestText.title(q) : RichText.toRainbowAware(name);
                    final boolean submit = hand;
                    final String tid = t.id();
                    if (spec instanceof DataNode.Lst) {
                        // An Item List: one cell per entry, with what has been handed in of each.
                        final List<com.levviata.reflibquests.game.ItemSet.Slot> slots = com.levviata.reflibquests.game.ItemSet.slots(t.params(), ClientQuests.idMap());
                        final List<ItemStack> cells = new ArrayList<>();
                        final long[] need = new long[slots.size()];
                        final List<DataNode> listed = com.levviata.reflibquests.model.ItemEntries.list(t.params());
                        final List<String> oreNames = new ArrayList<>();
                        final List<List<ItemStack>> oreMembers = new ArrayList<>();
                        for (int k = 0; k < slots.size(); k++) {
                            List<com.levviata.reflibquests.game.ItemResolver.Resolved> items = slots.get(k).items();
                            DataNode listedEntry = k < listed.size() ? listed.get(k) : null;
                            String oreName = com.levviata.reflibquests.model.OreLists.oreOf(listedEntry);
                            oreNames.add(oreName);
                            oreMembers.add(oreName == null ? null : com.levviata.reflibquests.model.OreLists.stacks(oreName));
                            cells.add(items.isEmpty() ? QuestText.missing(QuestText.entryLabel(listedEntry)) : items.get(0).toStack(1));
                            need[k] = slots.get(k).required();
                        }
                        final boolean perEntry = com.levviata.reflibquests.model.ItemEntries.multi(t.params());
                        final long sig = com.levviata.reflibquests.model.ItemEntries.signature(t.params());
                        act = () -> mc().displayGuiScreen(ValidItemsScreen.forEntries(mc().currentScreen, taskName, cells, tid, submit, need,
                                k -> perEntry ? ClientQuests.progress().entryProgress(tid, k, sig) : ClientQuests.progress().taskProgress(tid),
                                oreNames, oreMembers));
                    } else {
                        act = () -> mc().displayGuiScreen(new ValidItemsScreen(mc().currentScreen, taskName, shown, tid, submit));
                    }
                } else {
                    ItemStack one = QuestText.stackOf(spec);
                    if (one != null && jeiEnabled(book, q)) {
                        bookmarkable = one;
                    }
                    tip.append(one == null ? QuestText.task(t) : itemTip(one, jeiEnabled(book, q), (int) Math.min(Integer.MAX_VALUE, t.maxProgress()), progressLine));
                    if (t.params().getBool("task_screen_only", false)) {
                        tip.append("\n§eTask Screen only");
                    }
                    if (hand) {
                        tip.append("\n§7Click to submit items");
                        act = () -> QuestNet.submit(t.id());
                    } else if (one != null && jeiEnabled(book, q)) {
                        final ItemStack recipeOf = one;
                        act = () -> JeiBridge.showRecipes(recipeOf);
                    }
                }
            } else if (t.type().equals("xp")) {
                boolean points = t.params().getBool("points", false);
                long xpLeft = t.maxProgress() - p.taskProgress(t.id());
                long have = mc().player == null ? 0 : points ? mc().player.experienceTotal : mc().player.experienceLevel;
                tip.append("§f").append(points ? "XP: " : "XP Levels: ").append("§c").append(t.maxProgress());
                tip.append("\n§2").append(Math.min(p.taskProgress(t.id()), t.maxProgress())).append(" / ").append(t.maxProgress());
                if (!done && canWork) {
                    tip.append("\n\n§e§nClick to submit");
                    act = () -> QuestNet.submit(t.id());
                }
            } else if (t.type().equals("fluid")) {
                long mb = t.maxProgress();
                String amount = mb % 1000 == 0 ? mb / 1000 + " B" : mb + " mB";
                String fname = com.levviata.reflibquests.game.TaskTrackerNames.fluidLabel(t.params());
                long got = Math.min(p.taskProgress(t.id()), mb);
                tip.append("§f").append(amount).append(" of ").append(fname);
                tip.append("\n§2").append(got).append(" mB / ").append(amount).append(" §7[").append(mb == 0 ? 0 : got * 100 / mb).append("%]");
                if (!done && canWork) {
                    tip.append("\n\n§e§nClick to submit");
                    act = () -> QuestNet.submit(t.id());
                }
            } else if (t.type().equals("forge_energy")) {
                long feGot = Math.min(p.taskProgress(t.id()), t.maxProgress());
                tip.append("§f").append(QuestText.energy(t.maxProgress())).append(" FE");
                tip.append("\n§2").append(QuestText.energy(feGot)).append(" / ").append(QuestText.energy(t.maxProgress()))
                        .append(" §7[").append(t.maxProgress() == 0 ? 0 : feGot * 100 / t.maxProgress()).append("%]");
                if (!done && canWork) {
                    tip.append("\n\n§e§nClick to submit");
                    act = () -> QuestNet.submit(t.id());
                }
            } else if (t.type().equals("dimension")) {
                tip.append("§fVisit Dimension: §2").append(QuestText.dimensionName(t.params().getString("dimension", "?")));
            } else {
                tip.append(QuestText.task(t));
                if (!done && canWork && t.type().equals("checkmark")) {
                    act = () -> QuestNet.check(t.id());
                }
            }
            if (t.optionalTask()) {
                tip.append("\n§7[Optional Task]");
            }
            if (t.type().equals("observation") && t.maxProgress() > 1) {
                tip.append("\n§d").append(Math.min(p.taskProgress(t.id()), t.maxProgress())).append(" / ").append(t.maxProgress());
            } else if (t.maxProgress() > 1 && !t.type().equals("item") && !t.type().equals("fluid") && !t.type().equals("xp") && !t.type().equals("forge_energy")) {
                tip.append("\n§7").append(Math.min(p.taskProgress(t.id()), t.maxProgress())).append(" / ").append(t.maxProgress());
            }
            final String taskId = t.id();
            final Task taskRef = t;
            if (!bookmarkable.isEmpty()) {
                itemSlots.add(new ItemSlot(new Rect(sx, sy, 18, 18), bookmarkable));
            }
            addHitR(new Rect(sx, sy, 18, 18), act, tip.toString(), !isEditing() ? null
                    : () -> taskMenu(q, taskRef));
        }
        if (isEditing()) {
            int i = q.tasks.size();
            int inRow = Math.min(taskPer, taskSlots - (i / taskPer) * taskPer);
            int sx = r.x() + r.width() / 4 - (inRow * 20 - 2) / 2 + (i % taskPer) * 20;
            int sy = y + 18 + (i / taskPer) * 21;
            Rect plus = new Rect(sx, sy, 18, 18);
            if (!Ui.icon(Ui.LIBRARY, "textures/icons/add.png", sx + 1, sy + 1, 16, 16, 0xFFFFFFFF)) {
                iconBox(fr, "+", sx, sy);
            }
            final String owner = q.id;
            addHit(plus, () -> openMenu(lastMouseX, lastMouseY, withPasteTask(taskTypeMenu(a -> sendAdd("add_task", a.with("id", owner))), owner)),
                    "Add a task");
        }
        for (int i = 0; i < shownRewards.size(); i++) {
            Reward rw = shownRewards.get(i);
            int inRow = Math.min(rewardPer, rewardSlots - (i / rewardPer) * rewardPer);
            int sx = mid + r.width() / 4 - (inRow * 20 - 2) / 2 + (i % rewardPer) * 20;
            int sy = y + 18 + (i / rewardPer) * 21;
            boolean claimed = me != null && p.isClaimed(rw.id(), me);
            boolean ready = me != null && engine.canClaim(p, me, rw);
            slotHover(sx, sy);
            drawRewardIcon(fr, rw, sx, sy);
            if (claimed) {
                Ui.check(sx + 9, sy - 3, 10, 0xFFFFFFFF);
            } else if (ready) {
                Ui.alert(sx + 11, sy - 3, 8);
            }
            String tip;
            TableTip.Content tableContent = null;
            ItemStack rewardStack = rw.type().equals("item") ? QuestText.stackOf(rw.params().get("item")) : null;
            if (rw.type().equals("xp") || rw.type().equals("xp_levels")) {
                tip = "\u00a7f" + (rw.type().equals("xp") ? "XP: " : "XP Levels: ") + "\u00a7a+" + Math.max(1, rw.params().getInt(rw.type(), 1));
            } else if (rewardStack != null) {
                tip = itemTip(rewardStack, jeiEnabled(book, q));
            } else if (rw.type().equals("choice") || rw.type().equals("random") || rw.type().equals("loot") || rw.type().equals("all_table")) {
                RewardTable table = book.tables().get(QuestText.tableId(rw));
                tip = QuestText.reward(rw);
                if (table != null) {
                    tableContent = tableTip(table, rw);
                }
            } else if (rw.type().equals("custom") && rw.params().getString("title", "").isEmpty()) {
                tip = "Custom";
            } else {
                tip = QuestText.reward(rw);
            }
            tip += ready && !claimed ? "\n§eClick to claim" : "";
            final Reward target = rw;
            final ItemStack recipeOf = rewardStack;
            Runnable act = ready ? (rw.type().equals("choice") ? () -> openChoice(book, q, target)
                    : () -> QuestNet.claim(target.id(), -1))
                    : recipeOf != null && jeiEnabled(book, q) ? () -> JeiBridge.showRecipes(recipeOf) : () -> { };
            final String rewardId = rw.id();
            Rect slot = new Rect(sx, sy, 18, 18);
            if (tableContent != null) {
                if (ready && !claimed) {
                    tableContent.foot().add("\u00a7eClick to claim");
                }
                tableSlots.add(new TableSlot(slot, tableContent));
                tip = null;
            }
            if (recipeOf != null && jeiEnabled(book, q)) {
                itemSlots.add(new ItemSlot(slot, recipeOf));
            }
            addHitR(slot, act, tip, !isEditing() ? null
                    : () -> rewardMenu(q, target));
        }
        if (isEditing()) {
            int i = shownRewards.size();
            int inRow = Math.min(rewardPer, rewardSlots - (i / rewardPer) * rewardPer);
            int sx = mid + r.width() / 4 - (inRow * 20 - 2) / 2 + (i % rewardPer) * 20;
            int sy = y + 18 + (i / rewardPer) * 21;
            Rect plus = new Rect(sx, sy, 18, 18);
            if (!Ui.icon(Ui.LIBRARY, "textures/icons/add.png", sx + 1, sy + 1, 16, 16, 0xFFFFFFFF)) {
                iconBox(fr, "+", sx, sy);
            }
            final String owner = q.id;
            addHit(plus, () -> openMenu(lastMouseX, lastMouseY, withPasteReward(rewardTypeMenu(owner), owner)),
                    "Add a reward");
        }
        y += secH + 1;

        final int bodyTop = y;
        int pages = 1;
        if (!details) {
            fr.drawStringWithShadow("Details stay hidden until this quest is available.", r.x() + 6, y + 6, 0x888888);
            y += 20;
        } else {
            String subText = !q.subtitle.isEmpty() ? RichText.toRainbowAware(q.subtitle)
                    : isEditing() ? "[No Subtitle]" : "";
            if (inlineOn("subtitle", q)) {
                drawInlineField(fr, r.x() + 6, y + 3, r.width() - 12);
                y += 18;
            } else if (!subText.isEmpty()) {
                if (!q.subtitle.isEmpty() && untranslated(Untranslated.quest(q.id, "quest_subtitle"))) {
                    Untranslated.wash(r.x() + 4, y + 1, r.width() - 8, 13, Untranslated.quest(q.id, "quest_subtitle"));
                }
                String sub = "§o" + subText;
                int sw = Math.min(Ui.width(fr, sub), r.width() - 12);
                Ui.drawText(fr, sub, r.x() + r.width() / 2 - sw / 2, y + 4, 0xAAAAAA, r.width() - 12);
                y += 16;
            }
            boolean textHidden = !isEditing() && !p.isCompleted(q.id) && textHiddenRule(book, q);

            boolean eye = isEditing() && !p.isCompleted(q.id) && textHiddenRule(book, q);
            if (eye) {

                Rect eyeBox = new Rect(r.x() + 3, bodyTop + 2, 11, 11);
                if (!Ui.questsGui("hidden", eyeBox.x(), eyeBox.y(), 10.7, 10.7, 0xFFA0A0A0)) {
                    Ui.icon(Ui.LIBRARY, "textures/icons/visibility_show.png", eyeBox.x(), eyeBox.y(), 11, 11, 0xFFA0A0A0);
                }
                addHit(eyeBox, () -> { }, "Hidden until the quest is completed (you only see it in edit mode)");
            }
            if (!q.description.isEmpty() && !textHidden) {
                y += 4;
                int dw = r.width() - 14 - (eye ? 14 : 0);
                DescriptionView.Layout lay = DescriptionView.layout(fr, q.description, descPage, dw);
                pages = lay.pages();
                descPage = Math.max(0, Math.min(pages - 1, descPage));
                final QuestBook shownBook = book;
                if (untranslated(Untranslated.quest(q.id, "quest_desc"))) {
                    Untranslated.wash(r.x() + 4 + (eye ? 14 : 0), y - 2, dw + 6, lay.height() + 4, Untranslated.quest(q.id, "quest_desc"));
                }
                DescriptionView.draw(fr, lay, r.x() + 7 + (eye ? 14 : 0), y, lastMouseX, lastMouseY, (box, click, hover) ->
                        addHit(new Rect(box[0], box[1], box[2], box[3]), click == null ? () -> { } : () -> onLink(shownBook, click),
                                !hover.isEmpty() ? hover : click.value()));
                y += lay.height() + 2;
            }
            if (inlineOn("line", q)) {
                drawInlineField(fr, r.x() + 6, y + 2, r.width() - 12);
                y += 18;
            }
        }

        if (details && !q.guidePage.isEmpty()) {

            String readMore = "Read more here...";
            int lw = 14 + fr.getStringWidth(readMore);
            int lx = mid - lw / 2;
            Rect lineBox = new Rect(lx, y + 4, lw, 12);
            boolean over = lineBox.contains(lastMouseX, lastMouseY);
            drawItem(new ItemStack(net.minecraft.init.Items.BOOK), lx, y + 3, 0.65f);
            fr.drawStringWithShadow(readMore, lx + 14, y + 6, over ? 0xFFFF55 : 0xFFFFFF);
            addHit(lineBox, () -> { }, null);
            y += 20;
        }
        if (details && (isEditing() || pages > 1)) {
            int rowY = y + 2;
            if (isEditing()) {

                Rect btn = new Rect(mid - 28, rowY, 56, 14);
                Ui.vanillaButton(btn, btn.contains(lastMouseX, lastMouseY));
                Ui.questsGui("settings", btn.x() + 5, btn.y() + 3, 8, 8, 0xFFFFFFFF);
                fr.drawStringWithShadow("Edit", btn.x() + 15, btn.y() + 3, 0xFFFFFF);
                fr.drawStringWithShadow("\u25BC", btn.x() + 39, btn.y() + 3, 0xFFFFFF);
                final Quest edited = q;
                addHit(btn, () -> openMenu(btn.x(), btn.y() + 18, editMenu(edited)), "Edit this quest");
            }
            if (pages > 1) {

                int last = pages - 1;
                String counter = (descPage + 1) + "/" + pages;
                int cw = fr.getStringWidth(counter);
                int rx = right - 6;
                int by = rowY + 1;
                if (descPage < last) {
                    Rect rb = new Rect(rx - 20, by, 20, 15);
                    pageArrow(fr, rb, "right", ">");
                    addHit(rb, () -> descPage++, "Next page");
                    rx -= 23;
                }
                fr.drawStringWithShadow(counter, rx - cw, by + 4, 0xAAAAAA);
                rx -= cw + 4;
                if (descPage > 0) {
                    Rect lb = new Rect(rx - 20, by, 20, 15);
                    pageArrow(fr, lb, "left", "<");
                    addHit(lb, () -> descPage--, "Previous page");
                }
            }
            y = rowY + 20;
        }

        boolean bare = details && q.subtitle.isEmpty() && !q.optional
                && (q.description.isEmpty() || !isEditing() && !p.isCompleted(q.id) && textHiddenRule(ClientQuests.book(), q)) 
                && !isEditing() && !inlineOn("line", q);
        detailContentHeight = bare ? y - top + bar + 1 : y + 4 - top + bar + 1;
        clip = null;

        unscissor();
        if (!depPopup.isEmpty()) {
            GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
            if (depPopup.equals("links")) {
                drawLinkPopup(fr, book, q, r);
            } else {
                drawDependencyPopup(fr, book, p, q, r, y, dependants);
            }
        }
        scissor(detailRect());
    }

    private void pageArrow(FontRenderer fr, Rect box, String icon, String fallback) {
        Ui.vanillaButton(box, box.contains(lastMouseX, lastMouseY));
        if (!Ui.icon(Ui.LIBRARY, "textures/icons/" + icon + ".png", box.x() + 4, box.y() + 1, 12, 12, 0xFFFFFFFF)) {
            fr.drawStringWithShadow(fallback, box.x() + 8, box.y() + 4, 0xFFFFFF);
        }
    }

    private static void appendPage(Quest q) {
        addLocalLines(q, List.of(RichText.PAGE_BREAK, "(new page placeholder text)"));
    }

    private record LinkEntry(Chapter chapter, double x, double y) {}

    /** The original quest and each of its links, in the order of the chapters they sit in. */
    private static List<LinkEntry> linkFamily(QuestBook book, String questId) {
        List<LinkEntry> out = new ArrayList<>();
        Quest q = book.quest(questId);
        Chapter home = book.chapterOf(questId);
        if (q == null || home == null) {
            return out;
        }
        for (Chapter c : book.chapters()) {
            if (c == home) {
                out.add(new LinkEntry(c, q.x, q.y));
            }
            for (Definitions.QuestLink l : c.links) {
                if (l.linkedQuest().equals(questId)) {
                    out.add(new LinkEntry(c, l.x(), l.y()));
                }
            }
        }
        return out;
    }

    /** The direct dependencies of a quest that can be seen: hidden quests and chapters count only in edit mode. */
    private static List<Quest> shownDependencies(QuestBook book, TeamProgress p, Quest q) {
        List<Chapter> chapters = visibleChapters(book);
        List<Quest> out = new ArrayList<>();
        for (String id : q.dependencies) {
            Quest d = book.quest(id);
            if (d != null && shown(book, p, d) && chapters.contains(book.chapterOf(id))) {
                out.add(d);
            }
        }
        return out;
    }

    private static String chapterName(Chapter c) {
        String name = RichText.stripCodes(c.title).strip();
        return name.isEmpty() ? c.id : name;
    }

    private void drawChainIcon(FontRenderer fr, Rect box) {
        if (!Ui.questsGui("chain_link", box.x(), box.y(), box.width(), box.height(), 0xFFFFFFFF)) {
            fr.drawStringWithShadow("L", box.x() + 2, box.y() + 1, 0xDBDBDB);
        }
    }

    /** Opens the chapter and centres the map on a quest or on one of its links. */
    private void focusLink(Chapter chapter, double x, double y) {
        glide = null;
        chapterId = chapter.id;
        selectedQuest = "";
        Rect map = mapRect();
        viewFor(chapter, map).centerOn(x * GRID, y * GRID, map.x() + map.width() / 2.0, map.y() + map.height() / 2.0);
    }

    /** The dropdown of the link icon: the original and each link, as "title: chapter". */
    private void drawLinkPopup(FontRenderer fr, QuestBook book, Quest q, Rect r) {
        List<LinkEntry> family = linkFamily(book, q.id);
        if (family.size() < 2) {
            depPopup = "";
            return;
        }
        String title = RichText.stripCodes(QuestText.titlePlain(q));
        int w = 40;
        for (LinkEntry e : family) {
            w = Math.max(w, 22 + fr.getStringWidth(title + ": " + chapterName(e.chapter())) + 8);
        }
        int h = 4 + family.size() * MENU_ROW;
        int x = r.x() + r.width() - 33;
        int y = r.y() + 2;
        popupRect = new Rect(x, y, w, h);
        Ui.shadow(popupRect);
        Ui.popup(popupRect);
        int ry = y + 2;
        for (LinkEntry e : family) {
            Rect row = new Rect(x + 1, ry, w - 2, MENU_ROW);
            boolean hover = row.contains(lastMouseX, lastMouseY);
            drawQuestIcon(q, x + 6, ry + 1, Ui.rowIcon(MENU_ROW), false);
            String head = title + ": ";
            fr.drawStringWithShadow(head, x + 22, ry + 4, hover ? 0xFFFF55 : 0xFFFFFF);
            fr.drawStringWithShadow(chapterName(e.chapter()), x + 22 + fr.getStringWidth(head), ry + 4, 0xFFFF55);
            final LinkEntry target = e;
            hits.add(new Hit(row, () -> {
                depPopup = "";
                focusLink(target.chapter(), target.x(), target.y());
            }, null));
            ry += MENU_ROW;
        }
    }

    /** Closes the quest, selects its dependencies in one chapter and glides the map over to them. */
    private void selectDependencies(Quest q) {
        QuestBook book = ClientQuests.book();
        TeamProgress p = ClientQuests.progress();
        if (book == null || p == null) {
            return;
        }
        List<Quest> deps = shownDependencies(book, p, q);
        Map<String, DependencyFocus.Candidate> chapters = new java.util.LinkedHashMap<>();
        for (Quest d : deps) {
            Chapter c = book.chapterOf(d.id);
            chapters.computeIfAbsent(c.id, id -> new DependencyFocus.Candidate(id, RichText.stripCodes(c.title.isEmpty() ? id : c.title),
                    (int) c.quests.stream().filter(cq -> p.isCompleted(cq.id)).count(), c.quests.size()));
        }
        String target = DependencyFocus.chapter(new ArrayList<>(chapters.values()), chapterId);
        Chapter chapter = target == null ? null : book.chapter(target);
        if (chapter == null) {
            return;
        }
        selectedQuest = "";
        depPopup = "";
        chapterId = chapter.id;
        selectionChapter = chapter.id;
        SELECTION.clear();
        IMAGE_SELECTION.clear();
        LINK_SELECTION.clear();
        SHORTCUT_PICK.clear();
        List<Quest> picked = deps.stream().filter(d -> book.chapterOf(d.id).id.equals(chapter.id)).toList();
        picked.forEach(d -> SHORTCUT_PICK.add(d.id));
        SELECTION.addAll(SHORTCUT_PICK);
        viewSelection = !isEditing();
        double x = picked.stream().mapToDouble(d -> d.x * GRID).average().orElse(0);
        double y = picked.stream().mapToDouble(d -> d.y * GRID).average().orElse(0);
        Rect map = mapRect();
        double midX = map.x() + map.width() / 2.0;
        double midY = map.y() + map.height() / 2.0;
        // The view starts where this chapter's camera was left.
        ViewTransform view = viewFor(chapter, map);
        List<double[]> nodes = picked.stream().map(d -> new double[] {d.x * GRID - x, d.y * GRID - y,
                NODE * com.levviata.reflibquests.model.Presets.size(book, d) / 2}).toList();
        // The room is kept clear of the chapter list on the left and the bars above and below.
        double zoom = DependencyFocus.fitZoom(view.zoom(), nodes, map.width() / 2.0 - listWidth() - 8, map.height() / 2.0 - HEADER - 8);
        glide = new Glide(chapter.id, view.worldX(midX), view.worldY(midY), x, y, view.zoom(), Math.max(0.3, zoom), System.nanoTime());
    }

    private void stepGlide(Chapter chapter, Rect map) {
        if (glide == null) {
            return;
        }
        if (!glide.chapterId().equals(chapter.id) || detailOpen()) {
            glide = null;
            return;
        }
        double t = Math.max(0, Math.min(1, (System.nanoTime() - glide.start()) / (double) GLIDE_NANOS));
        double midX = map.x() + map.width() / 2.0;
        double midY = map.y() + map.height() / 2.0;
        ViewTransform v = viewFor(chapter, map);
        v.zoomAt(midX, midY, (glide.fromZoom() + (glide.toZoom() - glide.fromZoom()) * t) / v.zoom());
        sharedZoom = v.zoom();
        v.centerOn(glide.fromX() + (glide.toX() - glide.fromX()) * t, glide.fromY() + (glide.toY() - glide.fromY()) * t, midX, midY);
        if (t >= 1) {
            glide = null;
        }
    }

    private static void clearViewSelection() {
        SELECTION.clear();
        viewSelection = false;
    }

    private static String focusOnOpen = "";

    /** Makes the next drawn book go to this quest or chapter. */
    static void focusOnOpen(String id) {
        focusOnOpen = id;
    }

    private void takeFocus(QuestBook book) {
        if (focusOnOpen.isEmpty()) {
            return;
        }
        String id = focusOnOpen;
        focusOnOpen = "";
        if (book.quest(id) != null) {
            focusQuest(id);
            return;
        }
        for (Chapter c : visibleChapters(book)) {
            if (c.id.equals(id)) {
                chapterId = id;
                selectedQuest = "";
            }
        }
    }

    private void focusQuest(String questId) {
        QuestBook book = ClientQuests.book();
        glide = null;
        Quest q = book == null ? null : book.quest(questId);
        Chapter c = q == null ? null : book.chapterOf(questId);
        if (q == null || c == null) {
            return;
        }
        chapterId = c.id;
        selectedQuest = q.id;
        Rect map = mapRect();
        viewFor(c, map).centerOn(q.x * GRID, q.y * GRID, map.x() + map.width() / 2.0, map.y() + map.height() / 2.0);
    }

    private static void drawRichTitle(FontRenderer fr, String raw, int x, int y, int maxWidth, boolean hover) {
        List<RichText.Line> lines = RichText.parseEntry(raw);
        int cx = x;
        if (!lines.isEmpty()) {
            for (RichText.Element e : lines.get(0).elements()) {
                if (!(e instanceof RichText.Span span) || cx - x >= maxWidth) {
                    continue;
                }
                int rgb = span.rgb() == RichText.NO_COLOR ? 0xFFFFFF : span.rgb();
                if (hover) {
                    rgb = span.rgb() == RichText.NO_COLOR ? 0xFFFF6B : saturate(rgb);
                }
                if (span.rainbow()) {
                    String text = RichText.RAINBOW_MARK + DescriptionView.prefix(span) + span.text();
                    Ui.drawText(fr, text, cx, y, 0xFFFFFFFF, maxWidth - (cx - x));
                    cx += Math.min(Ui.width(fr, text), maxWidth - (cx - x));
                    continue;
                }
                String piece = fr.trimStringToWidth(DescriptionView.prefix(span) + span.text(), maxWidth - (cx - x));
                fr.drawStringWithShadow(piece, cx, y, 0xFF000000 | rgb);
                cx += fr.getStringWidth(piece);
            }
        }
    }

    private static int saturate(int rgb) {
        float[] hsb = java.awt.Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
        float s = hsb[1] >= 0.6f ? hsb[1] * 0.78f : Math.min(1f, hsb[1] * 1.35f + 0.1f);
        return java.awt.Color.HSBtoRGB(hsb[0], s, Math.min(1f, hsb[2] * 1.05f)) & 0xFFFFFF;
    }

    private void drawDependencyPopup(FontRenderer fr, QuestBook book, TeamProgress p, Quest q, Rect r, int sectionY, List<Quest> dependants) {
        List<Quest> list = new ArrayList<>();
        int hidden = 0;
        if (depPopup.equals("deps")) {
            for (String id : q.dependencies) {
                Quest d = book.quest(id);
                if (d != null && shown(book, p, d)) {
                    list.add(d);
                } else {
                    hidden++;
                }
            }
        } else {
            for (Quest d : dependants) {
                if (shown(book, p, d)) {
                    list.add(d);
                } else {
                    hidden++;
                }
            }
        }
        int w = 80;
        for (Quest d : list) {
            w = Math.max(w, Ui.width(fr, QuestText.title(d)) + 12);
        }
        w = Math.min(w, 230);
        int h = 6 + (list.size() + (hidden > 0 ? 1 : 0)) * 14;
        int x = depPopup.equals("deps") ? r.x() + 14 : r.x() + r.width() - w - 14;
        int y = r.y() + 44;
        popupRect = new Rect(x, y, w, h);
        Ui.popup(popupRect);
        int ly = y + 4;
        for (Quest d : list) {
            Rect row = new Rect(x + 1, ly - 1, w - 2, 13);
            if (row.contains(lastMouseX, lastMouseY)) {
                Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), 0x40FFFFFF);
            }
            drawRichTitle(fr, QuestText.rawTitle(d), x + 5, ly + 1, w - 10, row.contains(lastMouseX, lastMouseY));
            final String id = d.id;
            final boolean fromDependencies = depPopup.equals("deps");
            hits.add(new Hit(row, () -> {
                depPopup = "";
                focusQuest(id);
                if (fromDependencies) {
                    pendingDependencyPick = id;
                }
            }, null));
            ly += 14;
        }
        if (hidden > 0) {
            fr.drawStringWithShadow("+ " + hidden + " hidden", x + 5, ly + 1, 0xFFFFFF);
        }
    }

    private int pageControls(FontRenderer fr, int x, int y, int pages) {
        String label = "Page " + (descPage + 1) + "/" + pages;
        int bw = 14;
        Ui.vanillaButton(new Rect(x, y, bw, 12), descPage > 0 && new Rect(x, y, bw, 12).contains(lastMouseX, lastMouseY), descPage > 0);
        fr.drawString("<", x + 4, y + 2, 0xFFFFFF);
        if (descPage > 0) {
            addHit(new Rect(x, y, bw, 12), () -> descPage--, null);
        }
        fr.drawString(label, x + bw + 6, y + 2, 0xAAAAAA);
        int nx = x + bw + 12 + fr.getStringWidth(label);
        Ui.vanillaButton(new Rect(nx, y, bw, 12), descPage < pages - 1 && new Rect(nx, y, bw, 12).contains(lastMouseX, lastMouseY), descPage < pages - 1);
        fr.drawString(">", nx + 4, y + 2, 0xFFFFFF);
        if (descPage < pages - 1) {
            addHit(new Rect(nx, y, bw, 12), () -> descPage++, null);
        }
        return y + 16;
    }

    private boolean runImageAction(QuestBook book, Definitions.ChapterImage image) {
        DataNode.Compound click = image.raw().getCompound("click_action");
        String type = click.getString("type", "");
        String data = click.getString("data", "").trim();
        if (type.isEmpty()) {
            return false;
        }
        playClick();
        switch (type) {
            case "open_uri" -> onLink(book, new RichText.Click("open_url", data));
            case "open_quest" -> onLink(book, new RichText.Click("change_page", data));
            case "show_recipe" -> {
                net.minecraft.item.Item item = net.minecraft.item.Item.REGISTRY.getObject(new net.minecraft.util.ResourceLocation(data));
                if (item == null || !JeiBridge.available() || !JeiBridge.showRecipes(new ItemStack(item))) {
                    notice("No recipes to show for " + data);
                }
            }
            case "run_command" -> {
                String command = data.startsWith("/") ? data.substring(1) : data;
                if (command.isEmpty() || mc().player == null) {
                    notice("This image has no command to run");
                } else {
                    // Sent as the player's own chat command, so it runs with the player's own permission.
                    mc().player.sendChatMessage("/" + command);
                }
            }
            case "custom_event", "show_docs" -> notice("This click action (" + type + ") is not available in 1.12.2");
            default -> notice("This click action (" + type + ") is not available in 1.12.2");
        }
        return true;
    }

    private void onLink(QuestBook book, RichText.Click click) {
        String value = click.value() == null ? "" : click.value().trim();
        if (click.action().equals("change_page")) {
            Quest target = book.quest(value);
            if (target != null) {
                selectedQuest = target.id;
            } else {
                notice("Unknown quest link");
            }
        } else if (click.action().equals("open_url")) {
            String lower = value.toLowerCase(java.util.Locale.ROOT);
            if (!(lower.startsWith("http://") || lower.startsWith("https://"))) {
                notice("Link blocked: only http and https links open");
                return;
            }
            final GuiScreen back = mc().currentScreen;
            final String url = value;
            mc().displayGuiScreen(new net.minecraft.client.gui.GuiConfirmOpenLink((result, id) -> {
                if (result) {
                    try {
                        java.awt.Desktop.getDesktop().browse(new java.net.URI(url));
                    } catch (Exception ignored) {

                    }
                }
                mc().displayGuiScreen(back);
            }, url, 0, false));
        }
    }

    private static void notice(String text) {
        if (mc().player != null) {
            mc().player.sendStatusMessage(new net.minecraft.util.text.TextComponentString("§c" + text), true);
        }
    }

    private void drawPinButton(FontRenderer fr, Quest q, int x, int y) {
        boolean pinned = ClientQuests.pins().contains(q.id);
        boolean art = QuestArt.available() && QuestArt.has("textures/gui/pin.png");
        int w = art ? 16 : fr.getStringWidth(pinned ? "Unpin" : "Pin") + 8;
        Rect r = new Rect(art ? x : x - w + 16, y, w, 16);
        boolean hover = r.contains(lastMouseX, lastMouseY);
        Gui.drawRect(r.x(), r.y(), r.x() + r.width(), r.y() + r.height(), hover ? Theme.chrome(0xFF4A4A68) : pinned ? 0xFF5A4A1A : Theme.chrome(0xFF2A2A3A));
        if (art) {
            QuestArt.quad(QuestArt.guiTexture("pin"), r.x(), r.y(), 16, 16, pinned ? 0xFFFFFFFF : 0x99FFFFFF);
        } else {
            fr.drawStringWithShadow(pinned ? "Unpin" : "Pin", r.x() + 4, r.y() + 4, 0xFFFFFF);
        }
        final String id = q.id;
        hits.add(new Hit(r, () -> QuestNet.togglePin(id), pinned ? "Unpin" : "Pin"));
    }

    private static boolean isEditing() {
        return ClientQuests.editing();
    }

    /** Whether this lang key is text the editing language has no translation for, and the editor is in edit mode to see it. */
    private static boolean untranslated(String key) {
        return isEditing() && Untranslated.flagged(key);
    }

    private static boolean shown(QuestBook book, TeamProgress p, Quest q) {
        return isEditing() || QuestRules.isVisible(book, p, q);
    }

    private void addHitR(Rect r, Runnable action, String tip, Runnable right) {
        if (clip == null || (r.y() + r.height() > clip.y() && r.y() < clip.y() + clip.height())) {
            hits.add(new Hit(r, action, tip, right));
        }
    }

    private void drawBottomBar(FontRenderer fr, int mouseX, int mouseY) {
        if (!isEditing()) {
            return;
        }
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        int right = bounds.x() + bounds.width();
        int numbersRight = right - 30;
        int left = bounds.x() + listWidth();
        int stripH = 12;
        int stripY = bounds.y() + bounds.height() - stripH;
        ChangeLog.draw(fr, left, stripY, right - left);
        Gui.drawRect(left, stripY, right, stripY + stripH, 0x4D000000);
        if (chapter == null) {
            return;
        }
        ViewTransform v = viewFor(chapter, mapRect());
        Rect map = mapRect();
        double cx = v.worldX(map.x() + map.width() / 2.0) / GRID;
        double cy = v.worldY(map.y() + map.height() / 2.0) / GRID;
        boolean free = freeMove();
        double mx = free ? v.worldX(mouseX) / GRID : snapUnits(v.worldX(mouseX) / GRID);
        double my = free ? v.worldY(mouseY) / GRID : snapUnits(v.worldY(mouseY) / GRID);
        int selected = SELECTION.isEmpty() && IMAGE_SELECTION.isEmpty() ? (chapter.quests.stream().anyMatch(q -> q.id.equals(selectedQuest)) ? 1 : 0)
                : (int) chapter.quests.stream().filter(q -> SELECTION.contains(q.id)).count()
                        + (int) chapter.images.stream().filter(img -> IMAGE_SELECTION.contains(img.id())).count();
        ClientPrefs.ensureLoaded();
        String lang = ClientPrefs.localeOverride.isEmpty()
                ? mc().gameSettings.language.toLowerCase(java.util.Locale.ROOT) + " [Auto]"
                : ClientPrefs.localeOverride + " [Manual]";
        GlStateManager.pushMatrix();
        GlStateManager.translate(left + 6, stripY + 4, 0);
        GlStateManager.scale(0.5f, 0.5f, 1f);
        int x = 0;
        String[] parts = {
            String.format(java.util.Locale.ROOT, "Cursor: [%+.2f, %+.2f]", mx, my),
            "Selected: " + selected + "/" + (chapter.quests.size() + chapter.images.size()),
            "Lang: " + lang,
        };
        String center = String.format(java.util.Locale.ROOT, "Center: [%.2f, %.2f]", cx, cy);
        int room = Math.round((numbersRight - 6 - (left + 6)) / 0.5f) - fr.getStringWidth(center) - 40;
        for (String part : parts) {
            if (x + fr.getStringWidth(part) > room) {
                break;
            }
            fr.drawStringWithShadow(part, x, 0, 0xFFFFFF);
            x += fr.getStringWidth(part) + 40;
        }
        GlStateManager.popMatrix();
        GlStateManager.pushMatrix();
        GlStateManager.scale(0.5f, 0.5f, 1f);
        fr.drawStringWithShadow(center, (numbersRight - 6) / 0.5f - fr.getStringWidth(center), (stripY + 4) / 0.5f, 0xFFFFFF);
        GlStateManager.popMatrix();
    }

    private static boolean jeiEnabled(QuestBook book, Quest q) {
        return JeiBridge.available() && !q.disableJei.resolve(book.settings.getBool("default_quest_disable_jei", false));
    }

    private void undoEdit() {
        if (ClientQuests.undoCount() > 0 || TableEdits.hasPending()) {
            ChangeLog.add("Undo", "", TableEdits.hasPending() ? "" : ClientQuests.undoLabel());
            ChangeLog.noteUndo();
            send("undo", DataNode.Compound.empty());
        }
    }

    private void redoEdit() {
        if (ClientQuests.redoCount() > 0 && !TableEdits.hasPending()) {
            ChangeLog.add("Redo", "", ClientQuests.redoLabel());
            ChangeLog.noteRedo();
            send("redo", DataNode.Compound.empty());
        }
    }

    private static final List<String> SHAPE_LABELS_Q = List.of("Default", "Circle", "Square", "Diamond", "Rounded Square", "Pentagon", "Hexagon", "Octagon", "Heart", "Gear", "<None>");
    private static final List<String> SHAPE_VALUES_Q = List.of("", "circle", "square", "diamond", "rsquare", "pentagon", "hexagon", "octagon", "heart", "gear", "none");
    private static final List<String> TRI_LABELS = List.of("default", "true", "false");
    private static final List<String> TRI_VALUES = List.of("default", "true", "false");

    private MenuItem quickSwitch(Quest q, String label, String key, boolean on) {
        return new MenuItem(label, "", on ? "lib:check" : "lib:check@dim", false,
                () -> send("set_prop", args("id", q.id, "key", key, "value", String.valueOf(!on))));
    }

    private MenuItem quickChoice(Quest q, String label, String key, List<String> labels, List<String> values, String current) {
        return MenuItem.submenu(label, () -> optionRows(label, "set_prop", q.id, key, labels, values, current));
    }

    /** The rows of a Quick Edit submenu, with the current value checked. */
    private static List<MenuItem> optionRows(String label, String op, String id, String key, List<String> labels, List<String> values,
            String current) {
        List<MenuItem> options = new ArrayList<>();
        options.add(menuHeader(label));
        for (int i = 0; i < labels.size(); i++) {
            final String value = values.get(i);
            options.add(new MenuItem(labels.get(i), "", value.equalsIgnoreCase(current) ? "lib:check" : "", i == 0,
                    () -> send(op, args("id", id, "key", key, "value", value))));
        }
        return options;
    }

    /** Opens a Quick Edit menu. {@code source} builds its rows again after each change, and returns null once its subject is gone. */
    private static void openQuick(int x, int y, Supplier<List<MenuItem>> source) {
        List<MenuItem> items = source.get();
        if (items == null) {
            return;
        }
        quickSource = source;
        quickVersion = ClientQuests.bookVersion();
        quickMenu = items;
        menu = items;
        menuX = x;
        menuY = y;
    }

    /** Runs a picked row. A Quick Edit menu is put back afterwards; a row with a submenu opens it. */
    private void runMenuItem(List<MenuItem> open, MenuItem m) {
        boolean quick = open == quickMenu;
        if (quick && m.options() != null) {
            Supplier<List<MenuItem>> parent = quickSource;
            String label = m.label();
            openQuick(lastMouseX, lastMouseY, () -> {
                List<MenuItem> rows = parent.get();
                if (rows != null) {
                    for (MenuItem row : rows) {
                        if (row.options() != null && row.label().equals(label)) {
                            return row.options().get();
                        }
                    }
                }
                return null;
            });
            return;
        }
        m.action().run();
        if (quick && menu.isEmpty()) {
            menu = open;
        }
    }

    /** Builds the open Quick Edit menu again once the book changes, keeping its glass panes and highlighted row. */
    private void refreshQuickMenu() {
        if (menu.isEmpty() || menu != quickMenu || quickVersion == ClientQuests.bookVersion()) {
            return;
        }
        quickVersion = ClientQuests.bookVersion();
        List<MenuItem> items = quickSource.get();
        if (items == null) {
            menu = List.of();
            return;
        }
        if (items.size() == menu.size()) {
            if (menuGlassFor == menu) {
                menuGlassFor = items;
            }
            if (menuCursorFor == menu) {
                menuCursorFor = items;
            }
        }
        quickMenu = items;
        menu = items;
    }

    private MenuItem quickTri(Quest q, String label, String key, Tristate now) {
        return quickChoice(q, label, key, TRI_LABELS, TRI_VALUES, now.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void quickProperties(Quest target, int x, int y) {
        String id = target.id;
        openQuick(x, y, () -> {
            QuestBook book = ClientQuests.book();
            Quest now = book == null ? null : book.quest(id);
            return now == null ? null : questRows(now);
        });
    }

    private List<MenuItem> questRows(Quest q) {
        List<MenuItem> items = new ArrayList<>();
        items.add(new MenuItem(RichText.stripCodes(QuestText.titlePlain(q)), "", "", false, null));
        MenuItem first = quickSwitch(q, "Disable Completion Toast", "disable_toast", q.disableToast);
        items.add(first.withSeparator());
        items.add(quickChoice(q, "Shape", "shape", SHAPE_LABELS_Q, SHAPE_VALUES_Q, q.shape.isEmpty() || q.shape.equals("default") ? "" : q.shape));
        List<String> presetLabels = new ArrayList<>();
        presetLabels.add("None");
        QuestBook presetBook = ClientQuests.book();
        if (presetBook != null) {
            presetLabels.addAll(presetBook.settings.getCompound("presets").entries().keySet());
        }
        items.add(quickChoice(q, "Visual Preset", "preset", presetLabels, presetLabels, q.preset.isEmpty() ? "None" : q.preset));
        items.add(quickTri(q, "Hide Until Dependencies Are Done", "hide_deps_complete", q.hideUntilDepsComplete));
        items.add(quickTri(q, "Hide Until Dependencies Show Up", "hide_deps_visible", q.hideUntilDepsVisible));
        items.add(quickSwitch(q, "Invisible Until Completed", "invisible", q.invisible));
        items.add(quickTri(q, "Hide Details Until You Can Start", "hide_details", q.hideDetailsUntilStartable));
        items.add(quickTri(q, "Hide Text Until Done", "hide_text_until_complete", q.hideTextUntilComplete));
        items.add(quickSwitch(q, "Hide Lock Icon", "hide_lock_icon", q.hideLockIcon));
        items.add(quickChoice(q, "Dependency Requirement", "dependency_requirement",
                List.of("All Completed", "One Completed", "All Started", "One Started"),
                List.of("ALL_COMPLETED", "ONE_COMPLETED", "ALL_STARTED", "ONE_STARTED"), q.dependencyMode.name()));
        items.add(quickTri(q, "Hide Dependency Lines", "hide_dep_lines", q.hideDependencyLines));
        items.add(quickSwitch(q, "Hide Dependent Lines", "hide_dependent_lines", q.hideDependentLines == Tristate.TRUE));
        items.add(quickTri(q, "Disable JEI Recipe", "disable_jei", q.disableJei));
        items.add(quickTri(q, "Repeatable Quest", "repeatable", q.canRepeat));
        items.add(quickSwitch(q, "Optional Quest", "optional", q.optional));
        items.add(quickSwitch(q, "Ignore reward blocking", "ignore_reward_blocking", q.ignoreRewardBlocking));
        items.add(quickChoice(q, "Progression Mode", "progression_mode", List.of("Default", "Linear", "Flexible"),
                List.of("DEFAULT", "LINEAR", "FLEXIBLE"), q.progressionMode.name()));
        items.add(quickTri(q, "Sequential Task Completion", "sequential", q.requireSequentialTasks));
        return items;
    }

    private static MenuItem menuHeader(String text) {
        return new MenuItem("\"" + text + "\"", "", "", false, null);
    }

    private void taskMenu(Quest q, Task t) {
        TeamProgress p = ClientQuests.progress();
        boolean done = p != null && QuestRules.taskDone(p, t);
        int at = q.tasks.indexOf(t);
        List<MenuItem> items = new ArrayList<>();
        items.add(menuHeader(RichText.stripCodes(QuestText.taskTitle(t))));
        // The separator under the title goes before the first option; the Convert option takes it when it is shown
        boolean ore = t.type().equals("item") && !com.levviata.reflibquests.model.OreLists.namesOf(t.params().get("item")).isEmpty();
        if (ore) {
            items.add(new MenuItem("Convert to Ore Dictionary item", "", "lib:undo", true, () -> chooseOre(t)));
        }
        if (q.tasks.size() > 1) {
            items.add(new MenuItem("Move Left", "", "lib:left", !ore, () -> {
                if (at > 0) {
                    send("move_task", args("id", t.id(), "by", -1));
                }
            }));
            items.add(new MenuItem("Move Right", "", "lib:right", false, () -> {
                if (at < q.tasks.size() - 1) {
                    send("move_task", args("id", t.id(), "by", 1));
                }
            }));
        }
        // The task's id on the clipboard is what the paste entries look for
        items.add(new MenuItem("Copy Task", "", "lib:add_gray", q.tasks.size() <= 1 && !ore,
                () -> GuiScreen.setClipboardString(t.id())));
        QuestBook book = ClientQuests.book();
        String copied = book == null ? "" : clipboardTask(book);
        if (!copied.isEmpty()) {
            items.add(new MenuItem("Paste Task", "", "lib:add", false, () -> send("paste_task", args("id", q.id, "task", copied))));
        }
        items.add(new MenuItem("Make Task Icon the Quest Icon", "", "settings", false,
                () -> send("set_icon", args("kind", "quest", "id", q.id, "mode", "task", "task", t.id()))));
        items.add(new MenuItem("Edit", "", "settings", false, () -> mc().displayGuiScreen(new TaskRewardScreen(mc().currentScreen, t, null))));
        items.add(new MenuItem("Quick Edit Properties...", "", "settings", false, () -> quickTask(q, t)));
        items.add(new MenuItem("Delete", "", "lib:remove", false, () -> send("remove_task", args("id", t.id()))));
        if (done) {
            items.add(new MenuItem("Reset Progress", "", "lib:undo", false, () -> send("reset_task", args("id", t.id()))));
        } else {
            items.add(new MenuItem("Complete Instantly", "", "lib:check", false, () -> send("complete_task", args("id", t.id()))));
        }
        items.add(new MenuItem("Copy ID", "", "lib:info", false, () -> GuiScreen.setClipboardString(t.id())));
        menu = items;
        menuX = lastMouseX;
        menuY = lastMouseY;
    }

    private void chooseOre(Task t) {
        final List<String> names = com.levviata.reflibquests.model.OreLists.namesOf(t.params().get("item"));
        final List<List<ItemStack>> members = new ArrayList<>();
        for (String name : names) {
            List<ItemStack> group = new ArrayList<>();
            for (DataNode.Compound spec : com.levviata.reflibquests.model.OreLists.members(name)) {
                ItemStack stack = QuestText.stackOf(spec);
                if (stack != null) {
                    group.add(stack);
                }
            }
            members.add(group);
        }
        mc().displayGuiScreen(ValidItemsScreen.forOreDictionary(mc().currentScreen, names, members,
                index -> send("set_task_prop", args("id", t.id(), "key", "item_ore", "value", names.get(index)))));
    }

    private void rewardMenu(Quest q, Reward rw) {
        int at = q.rewards.indexOf(rw);
        List<MenuItem> items = new ArrayList<>();
        items.add(menuHeader(RichText.stripCodes(QuestText.reward(rw))));
        if (q.rewards.size() > 1) {
            items.add(new MenuItem("Move Left", "", "lib:left", true, () -> {
                if (at > 0) {
                    send("move_reward", args("id", rw.id(), "by", -1));
                }
            }));
            items.add(new MenuItem("Move Right", "", "lib:right", false, () -> {
                if (at < q.rewards.size() - 1) {
                    send("move_reward", args("id", rw.id(), "by", 1));
                }
            }));
        }
        items.add(new MenuItem("Edit", "", "settings", q.rewards.size() <= 1, () -> mc().displayGuiScreen(new TaskRewardScreen(mc().currentScreen, null, rw))));
        items.add(new MenuItem("Quick Edit Properties...", "", "settings", false, () -> quickReward(rw)));
        if (com.levviata.reflibquests.model.BookEditor.TABLE_REWARD_TYPES.contains(rw.type())) {
            final String tableToEdit = com.levviata.reflibquests.io.Ids.tableId(rw.params());
            items.add(new MenuItem("Edit Reward Table", "", "settings", false, () -> mc().displayGuiScreen(new RewardTablesScreen(mc().currentScreen, tableToEdit))));
        }
        // "Copy ID" puts the reward's id on the clipboard, which is what the paste entries look for
        QuestBook book = ClientQuests.book();
        String copiedReward = book == null ? "" : clipboardReward(book);
        if (!copiedReward.isEmpty()) {
            items.add(new MenuItem("Paste Reward", "", "lib:add", false, () -> send("paste_reward", args("id", q.id, "reward", copiedReward))));
        }
        items.add(new MenuItem("Delete", "", "lib:remove", false, () -> send("remove_reward", args("id", rw.id()))));
        items.add(new MenuItem("Reset Progress", "", "lib:undo", false, () -> send("reset_reward", args("id", rw.id()))));
        items.add(new MenuItem("Copy ID", "", "lib:info", false, () -> GuiScreen.setClipboardString(rw.id())));
        menu = items;
        menuX = lastMouseX;
        menuY = lastMouseY;
    }

    private MenuItem quickList(String label, String sendOp, String id, String key, List<String> labels, List<String> values, String current) {
        return MenuItem.submenu(label, () -> optionRows(label, sendOp, id, key, labels, values, current));
    }

    private void quickTask(Quest q, Task task) {
        String id = task.id();
        openQuick(lastMouseX, lastMouseY, () -> {
            QuestBook book = ClientQuests.book();
            Task now = book == null ? null : book.task(id);
            return now == null ? null : taskRows(now);
        });
    }

    private List<MenuItem> taskRows(Task t) {
        List<MenuItem> items = new ArrayList<>();
        items.add(menuHeader(RichText.stripCodes(QuestText.taskTitle(t))));
        boolean toastOff = t.params().getBool("disable_toast", false);
        items.add(new MenuItem("Disable Completion Toast", "", toastOff ? "lib:check" : "lib:check@dim", true,
                () -> send("set_task_prop", args("id", t.id(), "key", "disable_toast", "value", String.valueOf(!toastOff)))));
        boolean optional = t.optionalTask();
        items.add(new MenuItem("Optional Task", "", optional ? "lib:check" : "lib:check@dim", false,
                () -> send("set_task_prop", args("id", t.id(), "key", "optional_task", "value", String.valueOf(!optional)))));
        if (List.of("item", "fluid", "kill", "observation", "interaction").contains(t.type())) {
            items.add(quickList("NBT Mode", "set_task_prop", t.id(), com.levviata.reflibquests.game.NbtMode.KEY,
                    List.of("Ignore", "Match", "Contain"), List.of("ignore", "match", "contain"),
                    com.levviata.reflibquests.game.NbtMode.of(t.params()).value()));
        }
        if (t.type().equals("item") || t.type().equals("observation") || t.type().equals("interaction")) {
            items.add(quickList("Ignore Metadata", "set_task_prop", t.id(), "ignore_metadata", List.of("false", "true"), List.of("false", "true"),
                    String.valueOf(t.params().getBool("ignore_metadata", false))));
        }
        if (t.type().equals("item") && com.levviata.reflibquests.game.ItemSet.resolveAll(t.params().get("item"), ClientQuests.idMap()).stream().anyMatch(r -> r.item().isDamageable())) {
            items.add(quickList("Ignore Damage", "set_task_prop", t.id(), "ignore_damage", List.of("false", "true"), List.of("false", "true"),
                    String.valueOf(t.params().getBool("ignore_damage", true))));
        }
        if (t.type().equals("item")) {
            items.add(quickList("Consume Items", "set_task_prop", t.id(), "consume_items", TRI_LABELS, TRI_VALUES, triOf(t, "consume_items")));
            items.add(quickList("Only Detect From Crafting", "set_task_prop", t.id(), "only_from_crafting", TRI_LABELS, TRI_VALUES, triOf(t, "only_from_crafting")));
        }
        return items;
    }

    private static String triOf(Task t, String key) {
        return !t.params().has(key) ? "default" : t.params().getBool(key, false) ? "true" : "false";
    }

    private MenuItem rewardSwitch(Reward rw, String label, String key, boolean first) {
        boolean on = rw.params().getBool(key, false);
        return new MenuItem(label, "", on ? "lib:check" : "lib:check@dim", first,
                () -> send("set_reward_prop", args("id", rw.id(), "key", key, "value", String.valueOf(!on))));
    }

    private void quickReward(Reward reward) {
        String id = reward.id();
        openQuick(lastMouseX, lastMouseY, () -> {
            QuestBook book = ClientQuests.book();
            if (book != null) {
                for (Quest q : book.allQuests()) {
                    for (Reward now : q.rewards) {
                        if (now.id().equals(id)) {
                            return rewardRows(now);
                        }
                    }
                }
            }
            return null;
        });
    }

    private List<MenuItem> rewardRows(Reward rw) {
        List<MenuItem> items = new ArrayList<>();
        items.add(menuHeader(RichText.stripCodes(QuestText.reward(rw))));
        String team = !rw.params().has("team_reward") ? "default" : rw.params().getBool("team_reward", false) ? "true" : "false";
        MenuItem first = quickList("Per-Team Reward", "set_reward_prop", rw.id(), "team_reward", TRI_LABELS, TRI_VALUES, team);
        items.add(first.withSeparator());
        List<String> labels = List.of("Default", "Disabled", "Enabled", "Enabled, No Toast", "Enabled, Invisible");
        List<String> values = List.of("default", "disabled", "enabled", "no_toast", "invisible");
        items.add(quickList("Auto-claim", "set_reward_prop", rw.id(), "auto", labels, values, rw.params().getString("auto", "default")));
        items.add(rewardSwitch(rw, "Skip on Claim All", "exclude_from_claim_all", false));
        items.add(rewardSwitch(rw, "Ignore reward blocking", "ignore_reward_blocking", false));
        items.add(rewardSwitch(rw, "No Blur on Reward Screen", "disable_reward_screen_blur", false));
        items.add(rewardSwitch(rw, "Only One", "only_one", false));
        return items;
    }

    private static final Map<String, Object[]> CHAPTER_ICON_CACHE = new HashMap<>();

    private List<Reward> shownRewards(Quest q) {
        QuestBook book = ClientQuests.book();
        if (isEditing() || book == null) {
            return q.rewards;
        }
        List<Reward> out = new ArrayList<>();
        for (Reward r : q.rewards) {
            if (!QuestText.hiddenReward(book, r)) {
                out.add(r);
            }
        }
        return out;
    }

    static void clearDisplayCache() {
        CHAPTER_ICON_CACHE.clear();
    }

    private static Object chapterIconFromQuests(Chapter c) {
        long now = System.currentTimeMillis();
        Object[] cached = CHAPTER_ICON_CACHE.get(c.id);
        if (cached == null || now - (Long) cached[0] > 2000 || (Integer) cached[1] != c.quests.size()) {
            List<Object> icons = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Quest q : c.quests) {
                net.minecraftforge.fluids.Fluid fluid = QuestText.iconFluid(q);
                if (fluid != null) {
                    if (seen.add("fluid/" + fluid.getName()) && icons.size() < 40) {
                        icons.add(fluid);
                    }
                    continue;
                }
                ItemStack s = QuestText.iconOf(q);
                if (s != null && !s.isEmpty() && seen.add(s.getItem().getRegistryName() + "/" + s.getMetadata()) && icons.size() < 40) {
                    icons.add(s);
                }
            }
            cached = new Object[] {now, c.quests.size(), icons};
            CHAPTER_ICON_CACHE.put(c.id, cached);
        }
        @SuppressWarnings("unchecked")
        List<Object> icons = (List<Object>) cached[2];
        return icons.isEmpty() ? null : icons.get((int) ((now / 1200) % icons.size()));
    }

    private void chapterMenu(Chapter c) {
        QuestBook book = ClientQuests.book();
        TeamProgress p = ClientQuests.progress();
        if (book == null) {
            return;
        }
        final String id = c.id;
        List<Chapter> siblings = new ArrayList<>();
        for (Chapter o : book.chapters()) {
            if (o.groupId.equals(c.groupId)) {
                siblings.add(o);
            }
        }
        int at = siblings.indexOf(c);
        boolean canUp = at > 0;
        boolean canDown = at >= 0 && at < siblings.size() - 1;
        boolean done = p != null && QuestRules.chapterCompleted(p, c);
        List<MenuItem> items = new ArrayList<>();
        items.add(menuHeader(RichText.stripCodes(c.title.isEmpty() ? c.id : c.title)));
        items.add(new MenuItem("Move", "", canUp ? "lib:up" : "lib:up@off", true, canUp ? () -> send("move_chapter", args("id", id, "by", -1)) : () -> { }));
        items.add(new MenuItem("Move", "", canDown ? "lib:down" : "lib:down@off", false, canDown ? () -> send("move_chapter", args("id", id, "by", 1)) : () -> { }));
        items.add(new MenuItem("Change Group", "", "lib:color_rgb", false, () -> chooseGroup(id)));
        items.add(new MenuItem("Edit", "", "settings", false, () -> mc().displayGuiScreen(new ChapterPropertiesScreen(mc().currentScreen, c))));
        items.add(new MenuItem("Quick Edit Properties...", "", "settings", false, () -> quickChapter(c)));
        items.add(new MenuItem("Delete", "", "lib:remove", false, () -> {
            Runnable doDelete = () -> {
                send("delete_chapter", args("id", id));
                if (id.equals(chapterId)) {
                    chapterId = "";
                    selectedQuest = "";
                }
            };
            if (c.quests.isEmpty()) {
                doDelete.run();
            } else {
                confirmModal("Delete chapter \"" + RichText.stripCodes(c.title.isEmpty() ? c.id : c.title) + "\"?", true, doDelete);
            }
        }));
        items.add(new MenuItem("Reset Progress", "", "lib:undo", false, () -> send("reset_progress", args("chapter", id))));
        items.add(new MenuItem("Complete Instantly", "", "lib:check", false, () -> send("complete_quest", args("chapter", id))));
        items.add(new MenuItem("Copy ID", "", "lib:info", false, () -> GuiScreen.setClipboardString(id)));
        menu = items;
        menuX = lastMouseX;
        menuY = lastMouseY;
    }

    private MenuItem chapterSwitch(Chapter c, String label, String key, boolean on) {
        return new MenuItem(label, "", on ? "lib:check" : "lib:check@dim", false,
                () -> send("set_chapter_prop", args("id", c.id, "key", key, "value", String.valueOf(!on))));
    }

    private void quickChapter(Chapter chapter) {
        String id = chapter.id;
        openQuick(lastMouseX, lastMouseY, () -> {
            QuestBook book = ClientQuests.book();
            Chapter now = book == null ? null : book.chapter(id);
            return now == null ? null : chapterRows(now);
        });
    }

    private List<MenuItem> chapterRows(Chapter c) {
        List<MenuItem> items = new ArrayList<>();
        items.add(menuHeader(RichText.stripCodes(c.title.isEmpty() ? c.id : c.title)));
        MenuItem first = chapterSwitch(c, "Disable Completion Toast", "disable_toast", c.disableToast);
        items.add(first.withSeparator());
        items.add(chapterList(c, "Default Quest Shape", "shape", SHAPE_LABELS_Q, SHAPE_VALUES_Q,
                c.defaultQuestShape.equals("default") ? "" : c.defaultQuestShape));
        items.add(chapterSwitch(c, "Always Invisible", "always_invisible", c.alwaysInvisible));
        items.add(chapterSwitch(c, "Hide Dependency Lines by Default", "hide_dep_lines", c.defaultHideDependencyLines));
        items.add(chapterSwitch(c, "Hide Details Until You Can Start", "hide_details", c.hideQuestDetailsUntilStartable));
        items.add(chapterSwitch(c, "Hide Until Dependencies Show Up", "hide_deps_visible", c.hideQuestUntilDepsVisible));
        items.add(chapterSwitch(c, "Hide Until Dependencies Are Done", "hide_deps_complete", c.hideQuestUntilDepsComplete));
        items.add(chapterSwitch(c, "Hide Text Until Done", "hide_text", c.hideTextUntilComplete));
        items.add(chapterList(c, "Default 'Progression Mode'", "progression_mode", List.of("Default", "Linear", "Flexible"),
                List.of("DEFAULT", "LINEAR", "FLEXIBLE"), c.progressionMode.name()));
        items.add(chapterSwitch(c, "Default 'Repeatable Quest'", "repeatable", c.defaultRepeatable));
        items.add(chapterList(c, "Item Tasks Consume Items by Default", "consume_items", TRI_LABELS, TRI_VALUES,
                c.defaultConsumeItems.name().toLowerCase(java.util.Locale.ROOT)));
        items.add(chapterSwitch(c, "Sequential Task Completion", "sequential", c.requireSequentialTasks));
        return items;
    }

    private MenuItem chapterList(Chapter c, String label, String key, List<String> labels, List<String> values, String current) {
        return MenuItem.submenu(label, () -> optionRows(label, "set_chapter_prop", c.id, key, labels, values, current));
    }

    private void questMenu(Quest target, int x, int y) {
        TeamProgress p = ClientQuests.progress();
        boolean done = p != null && p.isCompleted(target.id);
        List<MenuItem> items = new ArrayList<>();
        items.add(new MenuItem("\"" + QuestText.titlePlain(target) + "\"", "", "", false, null));
        items.add(new MenuItem("Edit", "", "settings", true, () -> mc().displayGuiScreen(new QuestPropertiesScreen(mc().currentScreen, target))));
        items.add(new MenuItem("Move", "", "lib:up", false, () -> startQuestMove(target)));
        if (target.preset.isEmpty()) {
            items.add(new MenuItem("Resize", "", "lib:resize", false, () -> startResize(target)));
        }
        items.add(new MenuItem("Quick Edit Properties...", "", "settings", false, () -> quickProperties(target, lastMouseX, lastMouseY)));
        items.add(new MenuItem("Add Dependency", "", "lib:add", false, () -> linkFrom = target.id));
        items.add(new MenuItem("Delete", "", "lib:remove", false, () -> confirmModal("Delete quest \"" + QuestText.titlePlain(target) + "\"?", true, () -> {
            send("delete_quest", args("id", target.id));
            if (target.id.equals(selectedQuest)) {
                selectedQuest = "";
            }
        })));
        items.add(new MenuItem("Reset Progress", "", "lib:undo", false, () -> send("reset_progress", args("id", target.id))));
        if (!done) {
            items.add(new MenuItem("Complete Instantly", "", "lib:check", false, () -> send("complete_quest", args("id", target.id))));
            if (!target.dependencies.isEmpty()) {
                items.add(new MenuItem("Complete Instantly (+Dependencies)", "", "lib:check", false,
                        () -> send("complete_quest", args("id", target.id, "deps", true))));
            }
        }
        Chapter focusChapter = ClientQuests.book() == null ? null : ClientQuests.book().chapter(chapterId);
        if (focusChapter != null) {
            boolean focused = target.id.equals(focusChapter.autofocusId);
            final String fcId = focusChapter.id;
            items.add(new MenuItem(focused ? "Clear Autofocused Quest" : "Make This the Autofocus Quest", "", "lib:marker", false,
                    () -> send("set_chapter_prop", args("id", fcId, "key", "autofocus", "value", focused ? "" : target.id))));
        }
        QuestBook bezBook = ClientQuests.book();
        boolean hasDeps = bezBook != null && target.dependencies.stream().anyMatch(d -> bezBook.chapterOf(d) == bezBook.chapterOf(target.id));
        if (hasDeps) {
            items.add(new MenuItem("Edit B\u00e9zier Control Points", "", "lib:star", false, () -> startBezier(target)));
        }
        if (!target.depControlPts.isEmpty() || !target.depPaths.isEmpty()) {
            items.add(new MenuItem("Clear B\u00e9zier Control Points", "", "", false,
                    () -> send("set_bezier", DataNode.Compound.empty().with("id", target.id).with("points", DataNode.Compound.empty()))));
        }
        items.add(new MenuItem("Copy ID", "", "lib:info", false, () -> GuiScreen.setClipboardString(target.id)));
        menu = items;
        menuX = x;
        menuY = y;
    }

    private static MenuItem typeItem(String label, String icon, Runnable action) {
        return new MenuItem(label, "", icon, false, action);
    }

    /** The Stage row of the add menus: greyed out, and doing nothing, without Game Stages. */
    private static MenuItem stageItem(Runnable action) {
        return com.levviata.reflibquests.game.Stages.available() ? typeItem("Stage", "lib:controller", action)
                : typeItem("Stage", "lib:controller@off", () -> { });
    }

    private static void askNumber(String title, int initial, java.util.function.IntConsumer created) {
        ScaledResolution res = new ScaledResolution(mc());
        int px = Mouse.getX() / res.getScaleFactor();
        int py = (mc().displayHeight - Mouse.getY()) / res.getScaleFactor();
        mc().displayGuiScreen(new NamePrompt(mc().currentScreen, px + 7, py + 12, title, String.valueOf(initial), 9, text -> {
            try {
                int n = Integer.parseInt(text.trim());
                if (n > 0) {
                    created.accept(n);
                }
            } catch (NumberFormatException ignored) {

            }
        }));
    }

    private static void pickItem(java.util.function.Consumer<ItemStack> chosen) {
        mc().displayGuiScreen(SelectorScreen.items(mc().currentScreen, chosen));
    }

    private static DataNode.Compound fluidSpec(String name, long amount, String nbt) {
        DataNode.Compound spec = DataNode.Compound.empty().with("fluid", "minecraft:" + name).with("amount", amount);
        DataNode.Compound data = nbt == null || nbt.isBlank() ? null : com.levviata.reflibquests.model.BookEditor.parseNbt(nbt);
        return data == null || data.entries().isEmpty() ? spec : spec.with("nbt", data);
    }

    static DataNode.Compound itemSpec(ItemStack stack) {
        DataNode.Compound spec = DataNode.Compound.empty().with("id", String.valueOf(stack.getItem().getRegistryName()));
        if (stack.getMetadata() != 0) {
            spec = spec.with("damage", stack.getMetadata());
        }
        if (stack.hasTagCompound() && !stack.getTagCompound().isEmpty()) {
            spec = spec.with("nbt", com.levviata.reflib.api.data.Snbt.parse(stack.getTagCompound().toString()));
        }
        return com.levviata.reflibquests.model.ItemCaps.split(spec);
    }

    private static MenuItem typeOff(String label, String icon) {
        return new MenuItem(label, "", icon + "@off", false, () -> { });
    }

    private static MenuItem[] taskTypeMenu(java.util.function.Consumer<DataNode.Compound> add) {
        return new MenuItem[] {
            typeItem("Item", "item:diamond", () -> mc().displayGuiScreen(SelectorScreen.items(mc().currentScreen, true,
                    (stack, n) -> add.accept(args("type", "item", "item", itemSpec(stack), "count", n))))),
            typeItem("Custom", "lib:color_hsb", () -> add.accept(args("type", "custom"))),
            typeItem("XP", "item:experience_bottle", () -> askNumber("XP", 1,
                    n -> add.accept(args("type", "xp", "params", args("value", n, "points", false))))),
            typeItem("Visit Dimension", "item:ender_eye", () -> add.accept(args("type", "dimension", "params", args("dimension", "minecraft:the_nether")))),
            typeItem("Stat", "item:iron_sword", () -> add.accept(args("type", "stat", "params", args("stat", "minecraft:mob_kills", "value", 1)))),
            typeItem("Kill Entity", "item:diamond_sword", () -> add.accept(args("type", "kill", "params", args("entity", "minecraft:zombie", "value", 100)))),
            typeItem("Location", "item:compass", () -> add.accept(args("type", "location"))),
            typeItem("Checkmark", "check_gray", () -> add.accept(args("type", "checkmark"))),
            typeItem("Advancement", "item:wheat", () -> add.accept(args("type", "advancement", "params", args("advancement", "minecraft:story/root")))),
            typeItem("Observation", "item:painting", () -> add.accept(args("type", "observation", "params", args("observation_type", "block", "to_observe", "minecraft:stone", "timer", 0)))),
            typeItem("Visit Biome", "item:sapling", () -> add.accept(args("type", "biome", "params", args("biome", "minecraft:plains")))),
            typeItem("Find Structure", "item:paper", () -> add.accept(args("type", "structure", "params", args("structure", "minecraft:village")))),
            stageItem(() -> askText("Stage", "",
                    s -> add.accept(args("type", "gamestage", "params", args("stage", s))))),
            typeItem("Fluid", "task:tank", () -> mc().displayGuiScreen(SelectorScreen.fluids(mc().currentScreen, true,
                    (name, amount, nbt) -> add.accept(args("type", "fluid", "params", args("fluid", fluidSpec(name, amount, nbt))))))),
            typeItem("Interaction", "item:diamond_pickaxe", () -> add.accept(args("type", "interaction"))),
            typeItem("Forge Energy", "sprite:energy", () -> askNumber("Forge Energy", 1,
                    n -> add.accept(args("type", "forge_energy", "params", args("value", n))))),
        };
    }

    private MenuItem[] rewardTypeMenu(String owner) {
        return new MenuItem[] {
            typeItem("Item", "item:diamond", () -> pickItem(stack -> sendAdd("add_reward", args("id", owner, "type", "item", "item", itemSpec(stack))))),
            typeItem("Choice Reward", "lib:color_rgb", () -> chooseTable(owner, "choice")),
            typeItem("All Table Reward", "lib:color_hsb", () -> chooseTable(owner, "all_table")),
            typeItem("Random Reward", "lib:dice", () -> chooseTable(owner, "random")),
            typeItem("Loot Reward", "lib:money_bag", () -> chooseTable(owner, "loot")),
            typeItem("Command", "item:command_block", () -> sendAdd("add_reward", args("id", owner, "type", "command", "params", args("command", "/say Hi, @p!")))),
            typeItem("Custom", "lib:color_hsb", () -> sendAdd("add_reward", args("id", owner, "type", "custom"))),
            typeItem("XP", "item:experience_bottle", () -> askNumber("XP", 100,
                    n -> sendAdd("add_reward", args("id", owner, "type", "xp", "params", args("xp", n))))),
            typeItem("XP Levels", "item:experience_bottle", () -> askNumber("XP Levels", 5,
                    n -> sendAdd("add_reward", args("id", owner, "type", "xp_levels", "params", args("xp_levels", n))))),
            typeItem("Advancement", "item:wheat", () -> sendAdd("add_reward", args("id", owner, "type", "advancement", "params", args("advancement", "minecraft:story/root")))),
            typeItem("Toast", "item:sign", () -> sendAdd("add_reward", args("id", owner, "type", "toast", "params", args("description", "Well done!")))),
            stageItem(() -> askText("Stage", "",
                    s -> sendAdd("add_reward", args("id", owner, "type", "gamestage", "params", args("stage", s))))),
        };
    }

    private static void askText(String title, String initial, java.util.function.Consumer<String> created) {
        askText(title, initial, 100, created);
    }

    private static void askText(String title, String initial, int maxLength, java.util.function.Consumer<String> created) {
        ScaledResolution res = new ScaledResolution(mc());
        int px = Mouse.getX() / res.getScaleFactor();
        int py = (mc().displayHeight - Mouse.getY()) / res.getScaleFactor();
        mc().displayGuiScreen(new NamePrompt(mc().currentScreen, px + 7, py + 12, title, initial, maxLength, text -> {
            if (!text.isBlank()) {
                created.accept(text.strip());
            }
        }));
    }

    private void chooseTable(String owner, String type) {
        mc().displayGuiScreen(new SelectRewardTableScreen(mc().currentScreen,
                tid -> sendAdd("add_reward", args("id", owner, "type", type, "params", args("table_id", tid)))));
    }

    private void openMenu(int x, int y, MenuItem... items) {
        menu = List.of(items);
        menuX = x;
        menuY = y;
    }

    private Rect menuRect(List<MenuItem> items) {
        FontRenderer fr = mc().fontRenderer;
        int w = 40;
        int h = MENU_TOP + MENU_BOTTOM;
        for (MenuItem m : items) {
            int icon = m.icon().isEmpty() && m.action() != null ? 0 : 16;
            int shortcut = m.shortcut().isEmpty() ? 0 : fr.getStringWidth(m.shortcut()) + 10;
            w = Math.max(w, icon + fr.getStringWidth(m.label()) + shortcut + 16 + 2 * (MENU_SIDE - 1));
            h += MENU_ROW + (m.separator() ? MENU_SEP : 0);
        }
        int x = Math.min(menuX, bounds.x() + bounds.width() - w - 2);
        int y = Math.min(menuY, bounds.y() + bounds.height() - h - 2);
        return new Rect(x, y, w, h);
    }

    private static final int MENU_ROW = 13;
    /**
     * The rows draw their text 4 pixels under the row's top and leave 2 under it, so the text is not centered in its row. The
     * band a separator takes makes up for it: 3 pixels above the 3 pixel line and 1 below it leave 5 pixels between the text
     * above and the line, and 5 between the line and the text below.
     */
    private static final int MENU_SEP_ABOVE = 3;
    private static final int MENU_SEP = MENU_SEP_ABOVE + 3 + 1;
    /** The hotbar frame takes 3 pixels inside the menu; the rows start 3 pixels in from the sides. */
    private static final int MENU_SIDE = Ui.FRAME;
    /** The first row starts one pixel below the frame, and the last row ends one pixel above it. */
    private static final int MENU_TOP = Ui.FRAME + 1;
    /** The room under the last row: its text leaves 2 pixels under it, so 2 more than above the first row give 5 on both ends. */
    private static final int MENU_BOTTOM = MENU_TOP + 2;

    /** The random glass pane behind the open menu, rolled each time a menu opens. */
    private final List<Glass.Pick> menuGlass = new ArrayList<>();
    private List<MenuItem> menuGlassFor = List.of();

    /** The glass pane under the keyboard-highlighted row of the open menu. */
    private final Glass.Pick menuPane = new Glass.Pick();

    private void drawMenu(FontRenderer fr, int mouseX, int mouseY) {
        refreshQuickMenu();
        if (menu.isEmpty()) {
            return;
        }
        Rect box = menuRect(menu);
        Ui.shadow(box);
        if (menuGlassFor != menu) {
            menuGlassFor = menu;
            menuGlass.clear();
            for (int i = 0; i < menu.size(); i++) {
                Glass.Pick pick = new Glass.Pick();
                pick.roll();
                menuGlass.add(pick);
            }
        }
        List<int[]> bands = new ArrayList<>();
        boolean[] headers = new boolean[menu.size()];
        int by = box.y() + MENU_TOP;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem m = menu.get(i);
            int top = by;
            by += MENU_ROW + (m.separator() ? MENU_SEP : 0);
            bands.add(new int[] {top, by});
            headers[i] = m.action() == null;
        }
        Ui.glassMenuRows(box, bands, headers, menuGlass);
        int y = box.y() + MENU_TOP;
        for (MenuItem m : menu) {
            if (m.separator()) {
                Ui.hotbarLine(box.x() + MENU_SIDE, y + MENU_SEP_ABOVE - 1, box.width() - 2 * MENU_SIDE, 0.55f);
                y += MENU_SEP;
            }
            Rect row = new Rect(box.x() + MENU_SIDE, y, box.width() - 2 * MENU_SIDE, MENU_ROW);
            boolean off = m.icon().endsWith("@off");
            boolean keyed = menuCursorFor == menu && menu.indexOf(m) == menuCursor;
            boolean hover = m.action() != null && !off && (row.contains(mouseX, mouseY) || keyed);
            if (keyed && hover) {
                Ui.keyHighlight(row, menuPane, menu.indexOf(m), 1);
            } else if (hover) {
                com.levviata.reflib.gui.Draw.hoverOverlay(row);
            }
            int tx = row.x() + 5;
            if (m.action() == null) {
                tx += 16;
            } else if (!m.icon().isEmpty()) {
                String iconName = m.icon();
                int iconColor = 0xFFFFFFFF;
                if (iconName.endsWith("@dim")) {
                    iconName = iconName.substring(0, iconName.length() - 4);
                    iconColor = 0x66FFFFFF;
                } else if (off) {
                    iconName = iconName.substring(0, iconName.length() - 4);
                    iconColor = 0x66FFFFFF;
                }
                if (iconName.startsWith("item:")) {
                    net.minecraft.item.Item menuItem = net.minecraft.item.Item.getByNameOrId(iconName.substring(5));
                    if (menuItem != null) {
                        drawItem(new ItemStack(menuItem), tx, y + 1, 0.6875f);
                    }
                } else if (iconName.equals("sprite:energy")) {
                    if (!QuestArt.energy(tx, y + 1, Ui.rowIcon(MENU_ROW), iconColor)) {
                        QuestArt.fluid(QuestText.ENERGY_ICON.getStill(), tx + 1, y + 2, 9, iconColor);
                    }
                } else if (iconName.startsWith("task:")) {
                    if (iconName.equals("task:tank")) {
                        // The tank texture is a frame with a clear inside: the water fills the whole icon box under it. With no
                        // FTB Quests assets supplied there is no tank, and nothing is drawn.
                        if (Ui.has(Ui.QUESTS, "textures/tasks/tank.png")) {
                            QuestArt.fluid(net.minecraftforge.fluids.FluidRegistry.WATER.getStill(), tx, y + 1, Ui.rowIcon(MENU_ROW), iconColor);
                            QuestArt.tank(tx, y + 1, Ui.rowIcon(MENU_ROW));
                        }
                    } else if (!Ui.icon(Ui.QUESTS, "textures/tasks/" + iconName.substring(5) + ".png", tx, y + 1, Ui.rowIcon(MENU_ROW), Ui.rowIcon(MENU_ROW), iconColor)) {
                        drawItem(new ItemStack(net.minecraft.init.Items.BUCKET), tx, y + 1, 0.6875f);
                    }
                } else if (iconName.startsWith("gui:")) {
                    Ui.icon(Ui.LIBRARY, "textures/gui/" + iconName.substring(4) + ".png", tx, y + 1, Ui.rowIcon(MENU_ROW), Ui.rowIcon(MENU_ROW), iconColor);
                } else if (iconName.startsWith("paste:")) {
                    Ui.plus(iconName.substring(6), tx, y + 1, Ui.rowIcon(MENU_ROW));
                } else if (iconName.startsWith("lib:")) {
                    Ui.icon(Ui.LIBRARY, "textures/icons/" + iconName.substring(4) + ".png", tx, y + 1, Ui.rowIcon(MENU_ROW), Ui.rowIcon(MENU_ROW), iconColor);
                } else {
                    Ui.questsGui(iconName, tx, y + 1, Ui.rowIcon(MENU_ROW), Ui.rowIcon(MENU_ROW), iconColor);
                }
                tx += 16;
            }
            fr.drawStringWithShadow(m.label(), tx, y + 4, off ? 0x8A8D96 : hover ? Ui.HOVER_TEXT : 0xFFFFFF);
            if (!m.shortcut().isEmpty()) {
                fr.drawString(m.shortcut(), row.x() + row.width() - fr.getStringWidth(m.shortcut()) - 5, y + 4, 0x6F7384);
            }
            y += MENU_ROW;
        }
    }

    private void addHit(Rect r, Runnable action, String tip) {
        if (clip == null || (r.y() + r.height() > clip.y() && r.y() < clip.y() + clip.height())) {
            hits.add(new Hit(r, action, tip));
        }
    }

    private static DataNode.Compound args(Object... pairs) {
        DataNode.Compound c = DataNode.Compound.empty();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            String key = (String) pairs[i];
            Object v = pairs[i + 1];
            if (v instanceof String str) {
                c = c.with(key, str);
            } else if (v instanceof Integer n) {
                c = c.with(key, n);
            } else if (v instanceof Long n) {
                c = c.with(key, n);
            } else if (v instanceof Double d) {
                c = c.with(key, d);
            } else if (v instanceof Boolean b) {
                c = c.with(key, b);
            } else if (v instanceof DataNode n) {
                c = c.with(key, n);
            }
        }
        return c;
    }

    private static void send(String op, DataNode.Compound args) {
        TableEdits.send(op, args);
    }

    private String pendingOwner = "";
    private boolean pendingTask;
    private java.util.Set<String> pendingKnown = java.util.Set.of();
    private long pendingUntil;

    private void sendAdd(String op, DataNode.Compound args) {
        QuestBook book = ClientQuests.book();
        Quest owner = book == null ? null : book.quest(args.getString("id", ""));
        if (owner != null) {
            pendingTask = op.equals("add_task");
            pendingKnown = new java.util.HashSet<>();
            if (pendingTask) {
                owner.tasks.forEach(t -> pendingKnown.add(t.id()));
            } else {
                owner.rewards.forEach(r -> pendingKnown.add(r.id()));
            }
            pendingOwner = owner.id;
            pendingUntil = System.currentTimeMillis() + 15_000L;
        }
        send(op, args);
    }

    private void openCreated(QuestBook book) {
        if (pendingOwner.isEmpty()) {
            return;
        }
        Quest owner = book.quest(pendingOwner);
        if (owner == null || System.currentTimeMillis() > pendingUntil) {
            pendingOwner = "";
            return;
        }
        if (pendingTask) {
            for (Task t : owner.tasks) {
                if (!pendingKnown.contains(t.id())) {
                    pendingOwner = "";
                    mc().displayGuiScreen(new TaskRewardScreen(mc().currentScreen, t, null));
                    return;
                }
            }
        } else {
            for (Reward r : owner.rewards) {
                if (!pendingKnown.contains(r.id())) {
                    pendingOwner = "";
                    mc().displayGuiScreen(new TaskRewardScreen(mc().currentScreen, null, r));
                    return;
                }
            }
        }
    }

    private void updateGhost() {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null || !moving()) {
            return;
        }
        double factor = new ScaledResolution(mc()).getScaleFactor();
        double px = Mouse.getX() / factor;
        double py = (mc().displayHeight - Mouse.getY()) / factor;
        ViewTransform v = viewFor(chapter, mapRect());
        ghostFree = freeMove();
        ghostX = ghostFree ? v.worldX(px) / GRID : snapUnits(v.worldX(px) / GRID);
        ghostY = ghostFree ? v.worldY(py) / GRID : snapUnits(v.worldY(py) / GRID);
    }

    /** Snaps a position in quest units to the book's grid scale, or leaves it as it is while Shift frees a move. */
    private double followGrid(double units) {
        return freeMove() ? units : snapUnits(units);
    }

    /**
     * Shift while moving quests or pictures turns grid snapping off. A paste being placed is left out: Shift already
     * means "skip dependencies" for a paste.
     */
    private boolean freeMove() {
        return (movingQuest != null || !movingImage.isEmpty() || !movingLink.isEmpty()) && !pasting && GuiScreen.isShiftKeyDown();
    }

    private void pickImageAt(int mouseX, int mouseY) {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null) {
            return;
        }
        ViewTransform v = viewFor(chapter, mapRect());
        final double wx = v.worldX(mouseX) / GRID;
        final double wy = v.worldY(mouseY) / GRID;
        final String chapterId = chapter.id;
        mc().displayGuiScreen(SelectorScreen.images(mc().currentScreen, chosen -> sendNewImage(chapterId, chosen, wx, wy)));
    }

    private void sendNewImage(String chapterId, String image, double x, double y) {
        double w = 1;
        double h = 1;
        net.minecraft.entity.item.EntityPainting.EnumArt art = paintingArt(image);
        if (art != null) {
            w = art.sizeX / 64.0;
            h = art.sizeY / 64.0;
        }
        send("create_image", args("chapter", chapterId, "image", image, "x", x, "y", y, "width", w, "height", h));
    }

    private void createQuestAt(int mouseX, int mouseY, DataNode.Compound task) {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null) {
            return;
        }
        ViewTransform v = viewFor(chapter, mapRect());

        mc().displayGuiScreen(TaskRewardScreen.forDraft(mc().currentScreen,
                new TaskRewardScreen.Draft(chapter.id, v.worldX(mouseX) / GRID, v.worldY(mouseY) / GRID, task)));
    }

    private int inlineButton(FontRenderer fr, int x, int y, String label, boolean on, Runnable action) {
        int w = fr.getStringWidth(label) + 8;
        Rect r = new Rect(x, y, w, 12);
        boolean hover = r.contains(lastMouseX, lastMouseY);
        if ("x".equals(label)) {
            Ui.closeButton(r, hover);
            addHit(r, action, null);
            return x + w + 3;
        }
        Ui.vanillaButton(r, hover);
        if (on) {
            Gui.drawRect(r.x() + 1, r.y() + 1, r.x() + r.width() - 1, r.y() + r.height() - 1, 0x663C7A46);
        }
        fr.drawStringWithShadow(label, x + 4, y + 2, 0xFFFFFF);
        addHit(r, action, null);
        return x + w + 3;
    }

    private void drawEditDetail(FontRenderer fr, QuestBook book) {
        Quest q = book.quest(selectedQuest);
        if (!selectedQuest.equals(lastPropsQuest)) {
            lastPropsQuest = selectedQuest;
            propsScroll = 0;
        }
        Rect r = propsRect();
        Ui.window(r, 0);
        clip = r;
        int x = r.x() + 8;
        int w = r.width() - 16;
        int top = r.y() + 8 - propsScroll;
        int y = top;
        Untranslated.washIf(Untranslated.quest(q.id, "title"), x - 2, y - 1, w + 4, 11);
        Ui.drawText(fr, QuestText.title(q), x, y, 0xFFD060, w);
        y += 12;
        if (!q.subtitle.isEmpty()) {
            Untranslated.washIf(Untranslated.quest(q.id, "quest_subtitle"), x - 2, y - 1, w + 4, 11);
            Ui.drawText(fr, RichText.toRainbowAware(q.subtitle), x, y, 0xAAAAAA, w);
            y += 12;
        }
        final Quest quest = q;
        y = button(fr, x, y, "Edit text", () -> mc().displayGuiScreen(TextEditScreen.forQuest(quest)));

        int bx = x;
        bx = inlineButton(fr, bx, y, "Optional", q.optional, () -> send("set_flag", args("id", quest.id, "flag", "optional", "value", !quest.optional)));
        bx = inlineButton(fr, bx, y, "Hidden", q.invisible, () -> send("set_flag", args("id", quest.id, "flag", "invisible", "value", !quest.invisible)));
        bx = inlineButton(fr, bx, y, "Repeat", q.canRepeat == Tristate.TRUE, () -> send("set_flag", args("id", quest.id, "flag", "repeatable", "value", quest.canRepeat != Tristate.TRUE)));
        y += 15;
        bx = x;
        inlineButton(fr, bx, y, "Ordered tasks", q.requireSequentialTasks == Tristate.TRUE, () -> send("set_flag", args("id", quest.id, "flag", "sequential", "value", quest.requireSequentialTasks != Tristate.TRUE)));
        y += 15;
        y = button(fr, x, y, "Shape: " + (q.shape.isEmpty() ? "default" : q.shape), () -> {
            int at = 0;
            for (int i = 0; i < SHAPE_CYCLE.length; i++) {
                if (SHAPE_CYCLE[i].equals(quest.shape)) {
                    at = i;
                }
            }
            send("set_shape", args("id", quest.id, "shape", SHAPE_CYCLE[(at + 1) % SHAPE_CYCLE.length]));
        });

        fr.drawStringWithShadow("Needs (finish first)", x, y, 0xFFFFFF);
        y += 11;
        for (String depId : q.dependencies) {
            Quest dep = book.quest(depId);
            String name = dep == null ? depId : QuestText.title(dep);
            Ui.drawText(fr, name, x + 4, y + 2, 0xDDDDDD, w - 26, false);
            inlineButton(fr, x + w - 22, y, "x", false, () -> send("toggle_dep", args("id", quest.id, "dep", depId)));
            y += 14;
        }
        y = button(fr, x, y, linkFrom.equals(q.id) ? "Pick the quest on the map..." : "+ Add or remove dependency", () -> linkFrom = linkFrom.equals(quest.id) ? "" : quest.id);

        fr.drawStringWithShadow("Tasks", x, y, 0xFFFFFF);
        y += 11;
        for (Task t : q.tasks) {
            List<String> taskLines = fr.listFormattedStringToWidth(QuestText.task(t), w - 8);
            Untranslated.washIf(Untranslated.task(t.id()), x + 2, y - 1, w - 4, taskLines.size() * 10);
            for (String wrapped : taskLines) {
                fr.drawString(wrapped, x + 4, y, 0xDDDDDD);
                y += 10;
            }
            int tx = x + 4;
            if (t.type().equals("item") || t.type().equals("xp") || t.type().equals("kill")) {
                final Task task = t;
                tx = inlineButton(fr, tx, y, "-", false, () -> send("task_value", args("id", task.id(), "value", Math.max(1, task.maxProgress() - (GuiScreen.isShiftKeyDown() ? 10 : 1)))));
                tx = inlineButton(fr, tx, y, "+", false, () -> send("task_value", args("id", task.id(), "value", task.maxProgress() + (GuiScreen.isShiftKeyDown() ? 10 : 1))));
                fr.drawString(String.valueOf(t.maxProgress()), tx + 2, y + 2, 0xAAAAAA);
                tx += 40;
            }
            final String taskId = t.id();
            inlineButton(fr, x + w - 22, y, "x", false, () -> send("remove_task", args("id", taskId)));
            y += 15;
        }
        int ax = x;
        ax = inlineButton(fr, ax, y, "+ Check", false, () -> send("add_task", args("id", quest.id, "type", "checkmark")));
        ax = inlineButton(fr, ax, y, "+ Held item", false, () -> send("add_task", args("id", quest.id, "type", "item")));
        inlineButton(fr, ax, y, "+ XP", false, () -> send("add_task", args("id", quest.id, "type", "xp", "params", args("value", 5, "points", false))));
        y += 18;

        fr.drawStringWithShadow("Rewards", x, y, 0xFFFFFF);
        y += 11;
        for (var rw : q.rewards) {
            for (String wrapped : fr.listFormattedStringToWidth(QuestText.reward(rw), w - 28)) {
                fr.drawString(wrapped, x + 4, y + 2, 0xDDDDDD);
                y += 10;
            }
            final String rewardId = rw.id();
            inlineButton(fr, x + w - 22, y - 12, "x", false, () -> send("remove_reward", args("id", rewardId)));
            y += 4;
        }
        ax = x;
        ax = inlineButton(fr, ax, y, "+ Held item", false, () -> send("add_reward", args("id", quest.id, "type", "item")));
        ax = inlineButton(fr, ax, y, "+ 10 XP", false, () -> send("add_reward", args("id", quest.id, "type", "xp", "params", args("xp", 10))));
        inlineButton(fr, ax, y, "+ XP level", false, () -> send("add_reward", args("id", quest.id, "type", "xp_levels", "params", args("xp_levels", 1))));
        y += 22;

        y = button(fr, x, y, "Delete quest", () -> confirmModal("Delete quest \"" + QuestText.titlePlain(quest) + "\"?", true, () -> {
            send("delete_quest", args("id", quest.id));
            selectedQuest = "";
        }));
        fr.drawString("Hold an item, then use '+ Held item'", x, y + 2, 0x777788);
        y += 14;
        propsContentHeight = y - top;
        clip = null;
    }

    private static boolean consumes(QuestBook book, Task t) {
        if (t.params().has("consume_items")) {
            return t.params().getBool("consume_items", false);
        }
        boolean fallback = book.settings.getBool("default_consume_items", false);
        Quest owner = book.questOfTask(t.id());
        Chapter in = owner == null ? null : book.chapterOf(owner.id);
        return in == null ? fallback : in.defaultConsumeItems.resolve(fallback);
    }

    private static boolean textHiddenRule(QuestBook book, Quest q) {
        Chapter in = book.chapterOf(q.id);
        return q.hideTextUntilComplete.resolve(in != null && in.hideTextUntilComplete);
    }

    /** The buttons of a choice reward, by weight group and then the groupless entries. Returns where they end. */
    /** Opens the window that offers the entries of a choice reward: one is selected and then claimed. */
    private void openChoice(QuestBook book, Quest q, Reward rw) {
        final String owner = rw.id();
        ValidItemsScreen window = RewardsScreen.choiceWindow(mc().currentScreen, book, q, rw, index -> QuestNet.claim(owner, index));
        if (window != null) {
            mc().displayGuiScreen(window);
        }
    }

    private int choiceButtons(FontRenderer fr, int x, int y, RewardTable table, String prefix, java.util.function.IntConsumer claim) {
        boolean grouped = false;
        for (WeightGroup g : table.groups) {
            List<WeightedReward> members = WeightGroups.members(table, g);
            if (members.isEmpty()) {
                continue;
            }
            grouped = true;
            Ui.drawText(fr, "\u00a7" + Integer.toHexString(g.color() & 15) + RichText.toRainbowAware(g.title()), x, y + 1, 0xFFFFFFFF,
                    Integer.MAX_VALUE);
            y += 12;
            for (WeightedReward wr : members) {
                y = choiceButton(fr, x, y, table, wr, prefix, claim);
            }
        }
        List<WeightedReward> loose = WeightGroups.loose(table);
        if (grouped && !loose.isEmpty()) {
            y += 5;
        }
        for (WeightedReward wr : loose) {
            y = choiceButton(fr, x, y, table, wr, prefix, claim);
        }
        return y;
    }

    private int choiceButton(FontRenderer fr, int x, int y, RewardTable table, WeightedReward wr, String prefix,
                             java.util.function.IntConsumer claim) {
        // The server is told the entry's place in the table, whatever order the buttons are in.
        int at = 0;
        while (at < table.entries.size() - 1 && table.entries.get(at) != wr) {
            at++;
        }
        final int index = at;
        return button(fr, x, y, prefix + QuestText.reward(wr.reward()), () -> claim.accept(index));
    }

    private int button(FontRenderer fr, int x, int y, String label, Runnable action) {
        int w = fr.getStringWidth(label) + 10;
        Rect r = new Rect(x, y, w, 12);
        boolean hover = r.contains(lastMouseX, lastMouseY);
        Ui.vanillaButton(r, hover);
        fr.drawStringWithShadow(label, x + 5, y + 2, 0xFFFFFF);
        addHit(r, action, null);
        return y + 15;
    }

    private int lastMouseX;
    private int lastMouseY;

    @Override
    public void draw(int mouseX, int mouseY, float partialTicks) {
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        super.draw(mouseX, mouseY, partialTicks);
    }

    private List<Quest> drawOrder(Chapter chapter) {
        List<Quest> order = new ArrayList<>(chapter.quests);
        order.addAll(linkNodes);
        order.sort(java.util.Comparator.<Quest>comparingDouble(q -> q.z).thenComparingDouble(q -> com.levviata.reflibquests.model.Presets.size(ClientQuests.book(), q)));
        return order;
    }

    private final List<Quest> linkNodes = new ArrayList<>();
    private final Map<Quest, String> linkIds = new java.util.IdentityHashMap<>();

    private void refreshLinkNodes(QuestBook book, Chapter chapter) {
        linkNodes.clear();
        linkIds.clear();
        int n = 0;
        for (Definitions.QuestLink l : chapter.links) {
            Quest orig = book.quest(l.linkedQuest());
            if (orig == null || n++ >= 200) {
                continue;
            }
            Quest copy = com.levviata.reflibquests.model.DeepCopy.quest(orig, orig.id);
            copy.x = l.x();
            copy.y = l.y();
            double own = l.raw().getDouble("size", 0);
            copy.size = own > 0 ? own : orig.size;
            copy.dependencies.clear();
            copy.depControlPts = new java.util.LinkedHashMap<>();
            copy.depPaths = new java.util.LinkedHashMap<>();
            linkNodes.add(copy);
            linkIds.put(copy, l.id());
        }
    }

    private void linkMenu(Quest link) {
        final String linkId = linkIds.get(link);
        List<MenuItem> items = new ArrayList<>();
        items.add(menuHeader(RichText.stripCodes(QuestText.titlePlain(link))));
        items.add(new MenuItem("Edit Linked Quest", "", "settings", true, () -> focusQuest(link.id)));
        items.add(new MenuItem("Move", "", "lib:up", false, () -> startLinkMove(link)));
        items.add(new MenuItem("Delete", "", "lib:remove", false, () -> send("delete_link", args("id", linkId))));
        items.add(new MenuItem("Copy ID", "", "lib:info", false, () -> GuiScreen.setClipboardString(linkId)));
        menu = items;
        menuX = lastMouseX;
        menuY = lastMouseY;
    }

    private Quest questAt(int mx, int my) {
        QuestBook book = ClientQuests.book();
        TeamProgress p = ClientQuests.progress();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null || p == null) {
            return null;
        }
        Rect map = mapRect();
        if (!map.contains(mx, my) || listRect().contains(mx, my) || overPanel(mx, my)) {
            return null;
        }
        ViewTransform v = viewFor(chapter, map);
        List<Quest> order = drawOrder(chapter);
        for (int i = order.size() - 1; i >= 0; i--) {
            Quest q = order.get(i);
            double size = Math.max(4, NODE * com.levviata.reflibquests.model.Presets.size(book, q) * v.zoom());
            double cx = v.screenX(q.x * GRID);
            double cy = v.screenY(q.y * GRID);
            if (shapeContains(QuestArt.shapeName(book, chapter, q), mx - cx, my - cy, size) && shown(book, p, q)) {
                // A picture with a higher Z takes the pointer from the quest; at the same Z the quest keeps it.
                Definitions.ChapterImage over = imageAt(chapter, v, mx, my, true);
                return over != null && ImageDepth.of(over) > q.z ? null : q;
            }
        }
        return null;
    }

    private static boolean shapeContains(String shape, double dx, double dy, double size) {
        double lean = size >= 30 ? 4 : 1;
        double half = size / 2 + lean;
        double ax = Math.abs(dx);
        double ay = Math.abs(dy);
        switch (shape) {
            case "diamond":
                return ax + ay <= half * 1.0 + lean;
            case "hexagon": {
                return ay <= half && ax <= half * 0.866 && ay <= half - ax * 0.577 + lean;
            }
            case "square":
            case "rsquare":
            case "none":
                return ax <= half && ay <= half;
            default:
                return ax * ax + ay * ay <= half * half;
        }
    }

    @Override
    protected boolean onClick(int mouseX, int mouseY, int button) {
        if (tableFocus.press(mouseX, mouseY, button)) {
            return true;
        }
        // A book key bound to a mouse button. Left and right stay with the book, or it could not be clicked any more.
        if (button >= 2 && inlineKind.isEmpty() && BookKeys.boundToMouse(button - 100) && onKey((char) 0, button - 100)) {
            return true;
        }
        if (!imgMode.isEmpty()) {
            QuestBook ib = ClientQuests.book();
            Chapter ic = ib == null ? null : currentChapter(ib);
            Definitions.ChapterImage target = ic == null ? null : imageById(ic, imgModeId);
            if (button == 0 && target != null) {
                double[] h = imageHandle(target, viewFor(ic, mapRect()));
                if (Math.abs(mouseX - h[0]) <= 9 && Math.abs(mouseY - h[1]) <= 9) {
                    imgGrab = true;
                }
            }
            return true;
        }
        if (!resizeQuest.isEmpty()) {
            QuestBook rb = ClientQuests.book();
            Chapter rc = rb == null ? null : currentChapter(rb);
            if (button == 0 && rc != null && overResizeDot(viewFor(rc, mapRect()), mouseX, mouseY)) {
                resizeGrab = true;
            }
            return true;
        }
        if (!bezierQuest.isEmpty() && menu.isEmpty()) {
            QuestBook bk = ClientQuests.book();
            Chapter ch = bk == null ? null : currentChapter(bk);
            if (ch != null) {
                pathMousePressed(viewFor(ch, mapRect()), mouseX, mouseY, button);
            }
            return true;
        }
        if (!inlineKind.isEmpty()) {
            inlineKind = "";
            return true;
        }
        if (moving()) {
            // A left click in the chapter list changes chapter without letting go of what is carried.
            if (button == 0 && !pasting && listRect().contains(mouseX, mouseY)) {
                for (Hit h : carryHits) {
                    if (h.rect().contains(mouseX, mouseY)) {
                        playClick();
                        h.action().run();
                        break;
                    }
                }
                return true;
            }

            endMove(button == 0 || button == 2);
            if (button == 1) {
                selectedQuest = "";
            }
            return true;
        }
        if (listBar != null && !detailOpen() && !searching && listBar.contains(mouseX, mouseY) && listWidth() > 0) {
            draggingListBar = true;
            scrollListTo(mouseY);
            return true;
        }
        if (!menu.isEmpty()) {
            List<MenuItem> open = menu;
            menu = List.of();
            Rect box = menuRect(open);
            if (open == quickMenu && box.contains(mouseX, mouseY)) {
                // Only a click outside, or Esc, closes a Quick Edit menu.
                menu = open;
            }
            if (box.contains(mouseX, mouseY) && button == 0) {
                int y = box.y() + MENU_TOP;
                for (MenuItem m : open) {
                    y += m.separator() ? MENU_SEP : 0;
                    if (mouseY >= y && mouseY < y + MENU_ROW) {
                        if (m.action() != null) {
                            if (!m.icon().endsWith("@off")) {
                                playClick();
                            }
                            menu = List.of();
                            runMenuItem(open, m);
                        }
                        break;
                    }
                    y += MENU_ROW;
                }
            }
            return true;
        }
        if (detailOpen() && !searching && !insideFocusWindow(mouseX, mouseY)) {

            selectedQuest = "";
            depPopup = "";
            return true;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.rect().contains(mouseX, mouseY)) {
                if (button == 0) {
                    if (startPanelPress(mouseX, mouseY, h)) {
                        return true;
                    }
                    playClick();
                    h.action().run();
                } else if (button == 1 && h.right() != null) {
                    h.right().run();
                }
                return true;
            }
        }
        if (button == 0) {
            startPanelPress(mouseX, mouseY, null);
        }
        if (searching) {
            return true;
        }
        if (button == 0 && !isEditing() && mapRect().contains(mouseX, mouseY) && !listRect().contains(mouseX, mouseY)
                && !overPanel(mouseX, mouseY) && questAt(mouseX, mouseY) == null) {

            Chapter onChapter = currentChapter(ClientQuests.book());
            Definitions.ChapterImage clicked = onChapter == null ? null : imageAt(onChapter, viewFor(onChapter, mapRect()), mouseX, mouseY, true);
            if (clicked != null && runImageAction(ClientQuests.book(), clicked)) {
                return true;
            }
        }
        if (isEditing() && mapRect().contains(mouseX, mouseY) && !listRect().contains(mouseX, mouseY)
                && !overPanel(mouseX, mouseY)) {
            Quest hit = questAt(mouseX, mouseY);
            if (button == 1) {
                Chapter here = currentChapter(ClientQuests.book());
                Definitions.ChapterImage image = hit == null && here != null ? imageAt(here, viewFor(here, mapRect()), mouseX, mouseY, true) : null;
                if (image != null) {
                    imageMenu(image);
                } else if (hit == null) {
                    final int cx = mouseX;
                    final int cy = mouseY;

                    MenuItem[] types = taskTypeMenu(task -> createQuestAt(cx, cy, task));
                    MenuItem[] pastes = here == null ? new MenuItem[0] : pasteEntries(ClientQuests.book(), here, cx, cy);
                    MenuItem[] all = java.util.Arrays.copyOf(types, types.length + 2 + pastes.length);
                    all[types.length] = new MenuItem("Image", "", "lib:art", false, () -> pickImageAt(cx, cy));
                    all[types.length + 1] = new MenuItem("Text", "", "lib:info", false, () -> createTextAt(cx, cy));
                    System.arraycopy(pastes, 0, all, types.length + 2, pastes.length);
                    openMenu(mouseX, mouseY, all);
                } else if (linkIds.containsKey(hit)) {
                    linkMenu(hit);
                } else {
                    questMenu(hit, mouseX, mouseY);
                }
                return true;
            }
            if (button == 0 && hit != null && !linkFrom.isEmpty()) {
                if (!hit.id.equals(linkFrom)) {
                    send("toggle_dep", args("id", linkFrom, "dep", hit.id));
                }
                linkFrom = "";
                return true;
            }

            if (button == 2 && hit != null) {
                if (linkIds.containsKey(hit)) {
                    startLinkMove(hit);
                } else {
                    startQuestMove(hit);
                }
                return true;
            }
            if (button == 2) {
                Chapter here = currentChapter(ClientQuests.book());
                Definitions.ChapterImage image = here == null ? null : imageAt(here, viewFor(here, mapRect()), mouseX, mouseY, true);
                if (image != null) {
                    // Picks the picture up when the button comes back up without the mouse having moved; moving it makes a box.
                    pressOnImage(image, 2, PRESS_PICK, mouseX, mouseY);
                    return true;
                }
                boxing = true;
                boxButton = 2;
                boxX0 = mouseX;
                boxY0 = mouseY;
                return true;
            }
            boolean alt = Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU);
            if (button == 0 && alt && hit == null) {
                Chapter here = currentChapter(ClientQuests.book());
                Definitions.ChapterImage image = here == null ? null : imageAt(here, viewFor(here, mapRect()), mouseX, mouseY, true);
                if (image != null) {
                    // Right Alt copies the picture and Left Alt opens its properties, unless the mouse moves: then it is a box.
                    pressOnImage(image, 0, Keyboard.isKeyDown(Keyboard.KEY_RMENU) ? PRESS_COPY : PRESS_PROPERTIES, mouseX, mouseY);
                    return true;
                }
                boxing = true;
                boxButton = 0;
                boxX0 = mouseX;
                boxY0 = mouseY;
                return true;
            }
            if (button == 0 && Keyboard.isKeyDown(Keyboard.KEY_RMENU) && hit != null) {

                COPIED.clear();
                COPIED_IMAGES.clear();
                COPIED_LINKS.clear();
                String hitLink = linkIds.get(hit);
                if (hitLink != null) {
                    COPIED_LINKS.add(hitLink);
                } else {
                    COPIED.add(hit.id);
                }
                noteInternalCopy();
                mc().getToastGui().add(new QuestToast("Copied object:", QuestText.titlePlain(hit), null, true));
                return true;
            }
            if (button == 0 && Keyboard.isKeyDown(Keyboard.KEY_LMENU) && hit != null) {
                mc().displayGuiScreen(new QuestPropertiesScreen(mc().currentScreen, hit));
                return true;
            }
        }
        if (mapRect().contains(mouseX, mouseY) && !listRect().contains(mouseX, mouseY)
                && !overPanel(mouseX, mouseY)) {
            if (button != 0) {
                return true;
            }
            pressedOnMap = true;
            moved = false;
            movedDistance = 0;
            lastRawX = Mouse.getX();
            lastRawY = Mouse.getY();
            return true;
        }
        return overPanel(mouseX, mouseY) || listRect().contains(mouseX, mouseY);
    }

    private void pressOnImage(Definitions.ChapterImage image, int button, int kind, int mouseX, int mouseY) {
        boxPending = true;
        pendingImage = image.id();
        pendingKind = kind;
        boxButton = button;
        boxX0 = mouseX;
        boxY0 = mouseY;
    }

    /** What a press on a picture does when the button comes back up without the mouse having moved. */
    private void finishImagePress() {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        Definitions.ChapterImage image = chapter == null ? null : imageById(chapter, pendingImage);
        int kind = pendingKind;
        boxPending = false;
        pendingImage = "";
        if (image == null) {
            return;
        }
        if (kind == PRESS_PICK) {
            if (startImageMove(image)) {
                playClick();
            }
        } else if (kind == PRESS_PROPERTIES) {
            mc().displayGuiScreen(new ImagePropertiesScreen(mc().currentScreen, image));
        } else {
            copyImage(image);
        }
    }

    /** Copies just this picture, and says which one: its title, or "Image X (ID)" with X the pictures selected (1 at least). */
    private void copyImage(Definitions.ChapterImage image) {
        COPIED.clear();
        COPIED_IMAGES.clear();
        COPIED_LINKS.clear();
        COPIED_IMAGES.add(image.id());
        noteInternalCopy();
        String title = RichText.stripCodes(image.raw().getString("title", "")).strip();
        String shown = title.isEmpty() ? "Image " + Math.max(1, IMAGE_SELECTION.size()) + " (" + image.id() + ")" : title;
        mc().getToastGui().add(new QuestToast("Copied object:", shown, null, true));
    }

    @Override
    protected boolean onDrag(int mouseX, int mouseY, int button, int dx, int dy) {
        if (tableFocus.drag(mouseY)) {
            return true;
        }
        if (panelKind != 0) {
            dragPanel(mouseY);
            return true;
        }
        if (draggingListBar) {
            scrollListTo(mouseY);
            return true;
        }
        return pressedOnMap;
    }

    @Override
    protected boolean onRelease(int mouseX, int mouseY, int button) {
        if (tableFocus.release()) {
            return true;
        }
        if (panelKind != 0 && button == 0) {
            boolean dragged = panelDrag.release();
            Hit held = pendingHit;
            panelKind = 0;
            pendingHit = null;
            if (!dragged && held != null) {
                playClick();
                held.action().run();
            }
            return true;
        }
        if (draggingListBar) {
            draggingListBar = false;
            return true;
        }
        if (boxPending && button == boxButton) {
            finishImagePress();
            return true;
        }
        if (boxing && button == boxButton) {
            boxing = false;
            QuestBook book = ClientQuests.book();
            Chapter chapter = book == null ? null : currentChapter(book);
            if (chapter != null) {
                ViewTransform v = viewFor(chapter, mapRect());
                int x0 = Math.min(boxX0, mouseX);
                int x1 = Math.max(boxX0, mouseX);
                int y0 = Math.min(boxY0, mouseY);
                int y1 = Math.max(boxY0, mouseY);
                boolean toggle = GuiScreen.isCtrlKeyDown();
                if (!toggle) {
                    SELECTION.clear();
                    IMAGE_SELECTION.clear();
                    LINK_SELECTION.clear();
                }
                for (Definitions.ChapterImage img : chapter.images) {
                    double[] g = imageGeo(img, v);
                    if (g == null || !boxSelects(img, g, x0, y0, x1, y1)) {
                        continue;
                    }
                    if (toggle && !IMAGE_SELECTION.add(img.id())) {
                        IMAGE_SELECTION.remove(img.id());
                    } else if (!toggle) {
                        IMAGE_SELECTION.add(img.id());
                    }
                }
                for (Quest q : chapter.quests) {
                    double qx = v.screenX(q.x * GRID);
                    double qy = v.screenY(q.y * GRID);
                    if (qx >= x0 && qx <= x1 && qy >= y0 && qy <= y1) {
                        if (toggle && !SELECTION.add(q.id)) {
                            SELECTION.remove(q.id);
                        } else if (!toggle) {
                            SELECTION.add(q.id);
                        }
                    }
                }
                for (Quest node : linkNodes) {
                    String nodeId = linkIds.get(node);
                    double qx = v.screenX(node.x * GRID);
                    double qy = v.screenY(node.y * GRID);
                    if (nodeId != null && qx >= x0 && qx <= x1 && qy >= y0 && qy <= y1) {
                        if (toggle && !LINK_SELECTION.add(nodeId)) {
                            LINK_SELECTION.remove(nodeId);
                        } else if (!toggle) {
                            LINK_SELECTION.add(nodeId);
                        }
                    }
                }
            }
            return true;
        }
        if (!imgMode.isEmpty()) {
            if (imgGrab && button == 0) {
                endImageMode(true);
            }
            return true;
        }
        if (!resizeQuest.isEmpty()) {
            if (resizeGrab && button == 0) {
                endResize(true);
            }
            return true;
        }
        if (!bezierQuest.isEmpty()) {
            endPathPress();
            return true;
        }
        if (!pressedOnMap || button != 0) {
            return false;
        }
        pressedOnMap = false;
        if (!moved) {
            Quest q = questAt(mouseX, mouseY);
            if (q != null) {
                playClick();
            } else if (viewSelection) {
                clearViewSelection();
            }
            if (isEditing() && GuiScreen.isCtrlKeyDown() && q != null) {
                String clickedLink = linkIds.get(q);
                if (clickedLink != null) {
                    if (!LINK_SELECTION.remove(clickedLink)) {
                        LINK_SELECTION.add(clickedLink);
                    }
                } else if (!SELECTION.remove(q.id)) {
                    SELECTION.add(q.id);
                }
                return true;
            }
            if (isEditing() && q == null) {
                Chapter here = ClientQuests.book() == null ? null : currentChapter(ClientQuests.book());
                Definitions.ChapterImage clicked = here == null ? null : imageAt(here, viewFor(here, mapRect()), mouseX, mouseY, true);
                if (clicked != null) {
                    playClick();
                    if (TextBox.is(clicked.raw()) && !GuiScreen.isCtrlKeyDown()) {
                        long now = System.currentTimeMillis();
                        boolean twice = clicked.id().equals(lastTextClick) && now - lastTextClickAt < 400;
                        lastTextClick = twice ? "" : clicked.id();
                        lastTextClickAt = now;
                        if (twice) {
                            editText(clicked);
                            return true;
                        }
                    }
                    if (GuiScreen.isCtrlKeyDown()) {
                        if (!IMAGE_SELECTION.remove(clicked.id())) {
                            IMAGE_SELECTION.add(clicked.id());
                        }
                    } else {
                        SELECTION.clear();
                        IMAGE_SELECTION.clear();
                        LINK_SELECTION.clear();
                        IMAGE_SELECTION.add(clicked.id());
                    }
                    selectedQuest = "";
                    return true;
                }
            }
            selectedQuest = q == null ? "" : q.id;
            // A link in another chapter only opens its panel; the left link icon is what goes to the original.
            if (q != null && !linkIds.containsKey(q)) {
                Chapter owner = ClientQuests.book() == null ? null : ClientQuests.book().chapterOf(q.id);
                if (owner != null && !owner.id.equals(chapterId)) {
                    focusQuest(q.id);
                }
            }
        }
        return true;
    }

    @Override
    protected boolean onScroll(int mouseX, int mouseY, int delta) {
        if (tableFocus.wheel(delta)) {
            return true;
        }
        QuestBook book = ClientQuests.book();
        if (book == null) {
            return false;
        }
        if (searching) {
            searchScroll -= Integer.signum(delta) * 3;
            return true;
        }
        if (propsOpen() && propsRect().contains(mouseX, mouseY)) {
            int max = Math.max(0, propsContentHeight - propsRect().height() + 16);
            propsScroll = Math.max(0, Math.min(max, propsScroll - Integer.signum(delta) * 24));
            return true;
        }
        if (detailOpen() && detailRect().contains(mouseX, mouseY)) {
            int max = Math.max(0, detailContentHeight - detailRect().height() + 16);
            detailScroll = Math.max(0, Math.min(max, detailScroll - Integer.signum(delta) * 24));
            return true;
        }
        if (detailOpen()) {
            return true;
        }
        if (listRect().contains(mouseX, mouseY)) {
            int max = Math.max(0, listContentHeight - listRect().height() + 30);
            listScroll = Math.max(0, Math.min(max, listScroll - Integer.signum(delta) * 18));
            return true;
        }
        Chapter chapter = currentChapter(book);
        if (chapter != null && mapRect().contains(mouseX, mouseY)) {
            ViewTransform zv = viewFor(chapter, mapRect());
            glide = null;

            if (ClientPrefs.oldScrollWheel || GuiScreen.isCtrlKeyDown()) {
                zv.zoomAt(mouseX, mouseY, delta > 0 ? 1.15 : 1 / 1.15);
                sharedZoom = zv.zoom();
            } else {
                double stepPx = GRID * zv.zoom();
                double move = delta > 0 ? stepPx : -stepPx;
                if (GuiScreen.isShiftKeyDown()) {
                    zv.panBy(move, 0);
                } else {
                    zv.panBy(0, move);
                }
            }
            return true;
        }
        return false;
    }

    @Override
    protected List<String> tooltip(int mouseX, int mouseY) {
        return null;
    }

    private List<String> computeTooltip(int mouseX, int mouseY) {
        Quest hovered = questAt(mouseX, mouseY);
        hoverQuest = hovered == null ? "" : hovered.id;
        hoverLink = hovered == null ? "" : linkIds.getOrDefault(hovered, "");
        QuestBook book = ClientQuests.book();
        TeamProgress p = ClientQuests.progress();
        ProgressEngine engine = ClientQuests.engine();
        if (book == null || p == null || engine == null || pressedOnMap && moved) {
            return null;
        }
        boolean focused = detailOpen() && !searching;
        for (Hit h : hits) {
            if (h.tip() != null && h.rect().contains(mouseX, mouseY) && (!focused || insideFocusWindow(mouseX, mouseY))) {
                return List.of(h.tip().split("\n"));
            }
        }
        if (detailOpen() || searching) {
            return null;
        }
        Quest q = questAt(mouseX, mouseY);
        if (q == null) {
            if (hoverImage.isEmpty() || moving()) {
                return null;
            }
            Chapter here = currentChapter(book);
            for (Definitions.ChapterImage img : here == null ? List.<Definitions.ChapterImage>of() : here.images) {
                if (img.id().equals(hoverImage)) {
                    String location = img.raw().getString("image", "");
                    List<String> out = new ArrayList<>();
                    DataNode hover = img.raw().get("hover");
                    if (hover instanceof DataNode.Lst list) {
                        for (DataNode line : list.items()) {
                            if (line instanceof DataNode.Str str) {
                                out.add(RichText.toRainbowAware(str.value()));
                            }
                        }
                    } else if (hover instanceof DataNode.Str str && !str.value().isEmpty()) {
                        for (String line : str.value().split("\n")) {
                            out.add(RichText.toRainbowAware(line));
                        }
                    }
                    boolean words = TextBox.is(img.raw());
                    if (out.isEmpty() && words) {
                        return null;
                    }
                    if (out.isEmpty()) {
                        String file = location.substring(location.lastIndexOf('/') + 1);
                        out.add(RichText.toRainbowAware(file.contains(".") ? file.substring(0, file.lastIndexOf('.')) : file));
                    }
                    if (isEditing() && !words) {
                        out.add("§7" + location);
                    }
                    return out;
                }
            }
            return null;
        }
        List<String> lines = new ArrayList<>();
        boolean details = QuestRules.detailsVisible(book, p, q);
        if (BookKeys.held(BookKeys.EXTENDED_INFO)) {

            String idShown = linkIds.containsKey(q) ? (isEditing() ? linkIds.get(q) : null) : q.id;
            if (idShown != null) {
                lines.add("\u00a78" + idShown);
            }
            java.text.SimpleDateFormat when = new java.text.SimpleDateFormat("dd MMM yyyy, HH:mm:ss", java.util.Locale.ENGLISH);
            Long startedAt = p.startedAt(q.id);
            Long completedAt = p.completedAt(q.id);
            if (startedAt != null) {
                lines.add("\u00a7fStarted: \u00a77" + when.format(new java.util.Date(startedAt)));
            }
            if (completedAt != null) {
                lines.add("\u00a7fCompleted: \u00a77" + when.format(new java.util.Date(completedAt)));
            }
        }
        lines.add("§f" + (details ? QuestText.title(q) : "???"));
        if (details && !q.subtitle.isEmpty()) {
            lines.add("§7" + RichText.toRainbowAware(q.subtitle));
        }
        if (q.optional) {
            lines.add("\u00a77[Optional Quest]");
        }
        if (QuestRules.repeatable(book, q)) {
            lines.add("\u00a77[Repeatable Quest]");
        }
        State s = stateOf(book, engine, p, q);
        if (s != State.DONE && !QuestRules.dependenciesMet(book, p, q)) {
            lines.add("§8Locked");
        }
        return lines;
    }

    private boolean generalKey(int keyCode) {
        QuestBook book = ClientQuests.book();
        if (book == null) {
            return false;
        }
        if (keyCode == Keyboard.KEY_T && !detailOpen() && !searching && !GuiScreen.isCtrlKeyDown()
                && !Keyboard.isKeyDown(Keyboard.KEY_LMENU) && !Keyboard.isKeyDown(Keyboard.KEY_RMENU)) {
            showGrid = !showGrid;
            return true;
        }
        if (!detailOpen() && !searching && (BookKeys.zoomOut(keyCode) || BookKeys.zoomIn(keyCode) || BookKeys.zoomReset(keyCode))) {

            Chapter zoomed = currentChapter(book);
            glide = null;
            if (zoomed != null) {
                Rect zm = mapRect();
                ViewTransform zv = viewFor(zoomed, zm);
                double cx = zm.x() + zm.width() / 2.0;
                double cy = zm.y() + zm.height() / 2.0;
                if (BookKeys.zoomReset(keyCode)) {
                    zv.zoomAt(cx, cy, 1.0 / zv.zoom());
                } else {
                    zv.zoomAt(cx, cy, BookKeys.zoomOut(keyCode) ? 1 / 1.15 : 1.15);
                }
                sharedZoom = zv.zoom();
            }
            return true;
        }
        if (BookKeys.pressed(BookKeys.NEXT_CHAPTER, keyCode) || BookKeys.pressed(BookKeys.PREVIOUS_CHAPTER, keyCode)) {
            List<Chapter> chapters = visibleChapters(book);
            if (chapters.isEmpty()) {
                return true;
            }
            int at = 0;
            for (int i = 0; i < chapters.size(); i++) {
                if (chapters.get(i).id.equals(chapterId)) {
                    at = i;
                }
            }
            int next = (at + (BookKeys.pressed(BookKeys.PREVIOUS_CHAPTER, keyCode) ? -1 : 1) + chapters.size()) % chapters.size();
            chapterId = chapters.get(next).id;
            selectedQuest = "";
            return true;
        }
        if (!GuiScreen.isCtrlKeyDown() && (keyCode == Keyboard.KEY_LEFT || keyCode == Keyboard.KEY_RIGHT
                || keyCode == Keyboard.KEY_UP || keyCode == Keyboard.KEY_DOWN)) {
            Chapter chapter = currentChapter(book);
            glide = null;
            if (chapter != null) {

                Rect map = mapRect();
                ViewTransform v = viewFor(chapter, map);
                double mx = map.x() + map.width() / 2.0;
                double my = map.y() + map.height() / 2.0;
                double dx = keyCode == Keyboard.KEY_LEFT ? -gridStep() : keyCode == Keyboard.KEY_RIGHT ? gridStep() : 0;
                double dy = keyCode == Keyboard.KEY_UP ? -gridStep() : keyCode == Keyboard.KEY_DOWN ? gridStep() : 0;
                v.centerOn(v.worldX(mx) + dx * GRID, v.worldY(my) + dy * GRID, mx, my);
            }
            return true;
        }
        if (BookKeys.pressed(BookKeys.RECENTER, keyCode) && !chapterId.isEmpty()) {
            glide = null;
            VIEWS.remove(chapterId);
            return true;
        }
        return false;
    }

    private boolean selectionKey(int keyCode) {
        QuestBook book = ClientQuests.book();
        Chapter chapter = book == null ? null : currentChapter(book);
        if (chapter == null) {
            return false;
        }
        syncSelection(chapter);
        boolean ctrl = GuiScreen.isCtrlKeyDown();
        SELECTION.removeIf(id -> chapter.quests.stream().noneMatch(q -> q.id.equals(id)) && book.quest(id) == null);
        IMAGE_SELECTION.removeIf(id -> chapter.images.stream().noneMatch(img -> img.id().equals(id)));
        LINK_SELECTION.removeIf(id -> chapter.links.stream().noneMatch(l -> l.id().equals(id)));
        boolean anySelected = !SELECTION.isEmpty() || !IMAGE_SELECTION.isEmpty();
        boolean anyLinkSelected = !LINK_SELECTION.isEmpty();
        if (BookKeys.pressed(BookKeys.SELECT_ALL, keyCode)) {
            chapter.quests.forEach(q -> SELECTION.add(q.id));
            chapter.images.forEach(img -> IMAGE_SELECTION.add(img.id()));
            chapter.links.forEach(l -> LINK_SELECTION.add(l.id()));
            return true;
        }
        if ((anySelected || anyLinkSelected) && (keyCode == Keyboard.KEY_ESCAPE || BookKeys.pressed(BookKeys.SELECT_NONE, keyCode))) {
            SELECTION.clear();
            IMAGE_SELECTION.clear();
            LINK_SELECTION.clear();
            return true;
        }
        if ((anySelected || anyLinkSelected) && (keyCode == Keyboard.KEY_LEFT || keyCode == Keyboard.KEY_RIGHT
                || keyCode == Keyboard.KEY_UP || keyCode == Keyboard.KEY_DOWN)) {

            double stepX = keyCode == Keyboard.KEY_LEFT ? -gridStep() : keyCode == Keyboard.KEY_RIGHT ? gridStep() : 0;
            double stepY = keyCode == Keyboard.KEY_UP ? -gridStep() : keyCode == Keyboard.KEY_DOWN ? gridStep() : 0;
            List<DataNode> moves = new ArrayList<>();
            for (Quest q : chapter.quests) {
                if (SELECTION.contains(q.id)) {
                    moves.add(DataNode.Compound.empty().with("id", q.id).with("x", q.x + stepX).with("y", q.y + stepY));
                }
            }
            // Locked pictures stay where they are while the rest of the selection moves.
            List<DataNode> imageMoves = new ArrayList<>();
            int locked = 0;
            for (Definitions.ChapterImage img : chapter.images) {
                if (!IMAGE_SELECTION.contains(img.id())) {
                    continue;
                }
                if (com.levviata.reflibquests.model.BookEditor.isLocked(img)) {
                    locked++;
                } else {
                    imageMoves.add(placed(img.id(), img.raw().getDouble("x", 0) + stepX, img.raw().getDouble("y", 0) + stepY));
                }
            }
            if (locked > 0) {
                ChangeLog.add(lockedMoveText(locked), "", "");
            }
            List<DataNode> linkMoves = new ArrayList<>();
            for (Definitions.QuestLink l : chapter.links) {
                if (LINK_SELECTION.contains(l.id())) {
                    linkMoves.add(placed(l.id(), l.x() + stepX, l.y() + stepY));
                }
            }
            if (imageMoves.isEmpty() && linkMoves.isEmpty() && !moves.isEmpty()) {
                send("move_quests", DataNode.Compound.empty().with("moves", new DataNode.Lst(moves)));
            } else if (!imageMoves.isEmpty() || !linkMoves.isEmpty()) {
                send("move_items", DataNode.Compound.empty().with("moves", new DataNode.Lst(moves)).with("images", new DataNode.Lst(imageMoves))
                        .with("links", new DataNode.Lst(linkMoves)));
            }
            return true;
        }
        if (BookKeys.pressed(BookKeys.COPY, keyCode)) {
            COPIED.clear();
            COPIED_IMAGES.clear();
            COPIED_LINKS.clear();
            if (anySelected || anyLinkSelected) {
                COPIED.addAll(SELECTION);
                COPIED_IMAGES.addAll(IMAGE_SELECTION);
                COPIED_LINKS.addAll(LINK_SELECTION);
            } else if (!hoverLink.isEmpty()) {
                COPIED_LINKS.add(hoverLink);
            } else if (!hoverQuest.isEmpty()) {
                COPIED.add(hoverQuest);
            } else if (!hoverImage.isEmpty()) {
                COPIED_IMAGES.add(hoverImage);
            }
            noteInternalCopy();
            return hasCopied();
        }
        if (BookKeys.pressed(BookKeys.PASTE, keyCode) && !clipboardQuest(book).isEmpty()) {
            boolean altDown = Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU);
            pasteQuestId(chapter, book, clipboardQuest(book), altDown, !GuiScreen.isShiftKeyDown(), lastMouseX, lastMouseY);
            return true;
        }
        if (BookKeys.pressed(BookKeys.PASTE, keyCode) && hasCopied()
                && (Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU))) {

            pasteCopied(chapter, book, true);
            return true;
        }
        if (BookKeys.pressed(BookKeys.PASTE, keyCode) && hasCopied()) {
            pasteCopied(chapter, book, false);
            return true;
        }
        boolean alt = Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU);
        if (alt && !hoverQuest.isEmpty() && (keyCode == Keyboard.KEY_C || keyCode == Keyboard.KEY_R)) {

            send(keyCode == Keyboard.KEY_C ? "complete_quest" : "reset_progress", args("id", hoverQuest));
            return true;
        }
        if (BookKeys.pressed(BookKeys.TOGGLE_CROSSHAIRS, keyCode)) {
            crosshairs = !crosshairs;
            return true;
        }
        if (ctrl && keyCode == Keyboard.KEY_S) {
            send("save_now", DataNode.Compound.empty());
            return true;
        }
        if (BookKeys.pressed(BookKeys.DELETE, keyCode) && (anySelected || anyLinkSelected || !hoverQuest.isEmpty() || !hoverImage.isEmpty())) {
            final List<String> doomed = new ArrayList<>(SELECTION);
            final List<String> doomedImages = new ArrayList<>(IMAGE_SELECTION);
            final List<String> doomedLinks = new ArrayList<>(LINK_SELECTION);
            if (doomed.isEmpty() && doomedImages.isEmpty() && doomedLinks.isEmpty()) {
                if (!hoverLink.isEmpty()) {
                    // Only the link goes, never the quest it points to.
                    doomedLinks.add(hoverLink);
                } else if (!hoverQuest.isEmpty()) {
                    doomed.add(hoverQuest);
                } else {
                    doomedImages.add(hoverImage);
                }
            }
            // Locked pictures are kept: they are left out of the count and of the delete.
            final List<String> deletable = new ArrayList<>();
            int lockedCount = 0;
            for (String id : doomedImages) {
                Definitions.ChapterImage img = imageById(chapter, id);
                if (img == null) {
                    continue;
                }
                if (com.levviata.reflibquests.model.BookEditor.isLocked(img)) {
                    lockedCount++;
                } else {
                    deletable.add(id);
                }
            }
            final int locked = lockedCount;
            if (doomed.isEmpty() && deletable.isEmpty() && doomedLinks.isEmpty()) {
                if (locked > 0) {
                    ChangeLog.add(lockedDeleteText(locked), "", "");
                }
                return true;
            }
            Runnable doDelete = () -> {
                List<DataNode> doomedIds = new ArrayList<>();
                doomed.forEach(id -> doomedIds.add(new DataNode.Str(id)));
                if (doomedLinks.size() == 1 && doomed.isEmpty() && deletable.isEmpty()) {
                    send("delete_link", args("id", doomedLinks.get(0)));
                } else if (deletable.isEmpty() && doomedLinks.isEmpty()) {
                    send("delete_quests", DataNode.Compound.empty().with("ids", new DataNode.Lst(doomedIds)));
                } else {
                    List<DataNode> imageIds = new ArrayList<>();
                    deletable.forEach(id -> imageIds.add(new DataNode.Str(id)));
                    List<DataNode> linkIdList = new ArrayList<>();
                    doomedLinks.forEach(id -> linkIdList.add(new DataNode.Str(id)));
                    send("delete_items", DataNode.Compound.empty().with("ids", new DataNode.Lst(doomedIds)).with("images", new DataNode.Lst(imageIds))
                            .with("links", new DataNode.Lst(linkIdList)));
                }
                if (locked > 0) {
                    ChangeLog.add(lockedDeleteText(locked), "", "");
                }
                SELECTION.clear();
                IMAGE_SELECTION.clear();
                LINK_SELECTION.clear();
                selectedQuest = "";
            };
            if (GuiScreen.isShiftKeyDown()) {
                doDelete.run();
            } else {
                List<String> parts = new ArrayList<>();
                if (!doomed.isEmpty()) {
                    parts.add(doomed.size() + " quest" + (doomed.size() == 1 ? "" : "s"));
                }
                if (!deletable.isEmpty()) {
                    parts.add(deletable.size() + " image" + (deletable.size() == 1 ? "" : "s"));
                }
                if (!doomedLinks.isEmpty()) {
                    parts.add(doomedLinks.size() + " link" + (doomedLinks.size() == 1 ? "" : "s"));
                }
                String what = String.join(" and ", parts);
                confirmModal("Delete " + what + "?", true, doDelete);
            }
            return true;
        }
        return false;
    }

    @Override
    protected boolean onKey(char typed, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE && tableFocus.focused()) {
            tableFocus.cancel();
            return true;
        }
        if (tableFocus.key(keyCode)) {
            return true;
        }
        for (ItemSlot slot : itemSlots) {
            if (slot.rect().contains(lastMouseX, lastMouseY) && JeiBridge.matches("bookmark", keyCode, Keyboard.KEY_A)) {
                JeiBridge.bookmark(slot.stack());
                return true;
            }
        }
        if (keyCode == Keyboard.KEY_ESCAPE && !menu.isEmpty()) {
            menu = List.of();
            return true;
        }
        if (!menu.isEmpty() && (keyCode == Keyboard.KEY_UP || keyCode == Keyboard.KEY_DOWN)) {
            // Up and Down walk the rows that can be used, wrapping around.
            int step = keyCode == Keyboard.KEY_UP ? -1 : 1;
            int at = menuCursorFor == menu ? menuCursor : -1;
            for (int n = 0; n < menu.size(); n++) {
                at = at < 0 ? (step > 0 ? 0 : menu.size() - 1) : Math.floorMod(at + step, menu.size());
                MenuItem m = menu.get(at);
                if (m.action() != null && !m.icon().endsWith("@off")) {
                    menuCursor = at;
                    menuCursorFor = menu;
                    break;
                }
            }
            return true;
        }
        if (!menu.isEmpty() && (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER)
                && menuCursorFor == menu && menuCursor >= 0 && menuCursor < menu.size()) {
            List<MenuItem> open = menu;
            MenuItem chosen = open.get(menuCursor);
            menu = List.of();
            playClick();
            runMenuItem(open, chosen);
            return true;
        }
        if (!imgMode.isEmpty()) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                endImageMode(false);
            }
            return true;
        }
        if (!resizeQuest.isEmpty()) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                endResize(false);
            }
            return true;
        }
        if (!bezierQuest.isEmpty()) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                endBezier(true);
            } else if (keyCode == Keyboard.KEY_ESCAPE) {
                endBezier(false);
            } else {
                pathKey(keyCode);
            }
            return true;
        }
        if ((boxing || boxPending) && keyCode == Keyboard.KEY_ESCAPE) {
            boxing = false;
            boxPending = false;
            pendingImage = "";
            return true;
        }
        if (keyCode == Keyboard.KEY_ESCAPE && !linkFrom.isEmpty()) {
            linkFrom = "";
            return true;
        }
        if (moving() && keyCode == Keyboard.KEY_ESCAPE) {
            endMove(false);
            return true;
        }
        if (keyCode == Keyboard.KEY_ESCAPE && viewSelection && !SELECTION.isEmpty() && !detailOpen() && !searching) {
            clearViewSelection();
            return true;
        }
        if (keyCode == Keyboard.KEY_ESCAPE && detailOpen() && inlineKind.isEmpty() && !searching) {
            selectedQuest = "";
            return true;
        }
        if (isEditing() && inlineKind.isEmpty() && !moving() && !searching && GuiScreen.isCtrlKeyDown()
                && (keyCode == Keyboard.KEY_Z || keyCode == Keyboard.KEY_Y)) {
            if (keyCode == Keyboard.KEY_Z) {
                undoEdit();
            } else {
                redoEdit();
            }
            return true;
        }
        if (isEditing() && inlineKind.isEmpty() && !moving() && !searching && menu.isEmpty() && selectionKey(keyCode)) {
            return true;
        }
        if (inlineKind.isEmpty() && !moving() && !searching && menu.isEmpty() && !detailOpen() && generalKey(keyCode)) {
            return true;
        }
        if (keyCode == Keyboard.KEY_BACK && inlineKind.isEmpty() && !searching && menu.isEmpty()) {
            if (!ClientPrefs.backspaceHistory) {

                if (detailOpen()) {
                    selectedQuest = "";
                } else {
                    mc().displayGuiScreen(null);
                }
            } else if (detailOpen()) {

                if (!VIEWED.isEmpty()) {
                    VIEWED.remove(VIEWED.size() - 1);
                }
                selectedQuest = VIEWED.isEmpty() ? "" : VIEWED.get(VIEWED.size() - 1);
                viewedTop = selectedQuest;
            } else {
                mc().displayGuiScreen(null);
            }
            return true;
        }
        if (!inlineKind.isEmpty()) {
            boolean shift = GuiScreen.isShiftKeyDown();
            if (keyCode == Keyboard.KEY_ESCAPE) {
                inlineKind = "";
            } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitInline();
            } else if (GuiScreen.isCtrlKeyDown()) {
                switch (keyCode) {
                    case Keyboard.KEY_Z -> INLINE.undo();
                    case Keyboard.KEY_Y -> INLINE.redo();
                    case Keyboard.KEY_A -> INLINE.selectAll();
                    case Keyboard.KEY_C -> {
                        if (INLINE.hasSelection()) {
                            GuiScreen.setClipboardString(INLINE.selected());
                        }
                    }
                    case Keyboard.KEY_X -> {
                        if (INLINE.hasSelection()) {
                            GuiScreen.setClipboardString(INLINE.selected());
                            INLINE.deleteSelection();
                        }
                    }
                    case Keyboard.KEY_V -> INLINE.insert(GuiScreen.getClipboardString().replace("\n", " "), false);
                    default -> { }
                }
            } else {
                switch (keyCode) {
                    case Keyboard.KEY_LEFT -> INLINE.left(shift);
                    case Keyboard.KEY_RIGHT -> INLINE.right(shift);
                    case Keyboard.KEY_HOME -> INLINE.setCaret(0, shift);
                    case Keyboard.KEY_END -> INLINE.setCaret(INLINE.text().length(), shift);
                    case Keyboard.KEY_BACK -> INLINE.backspace();
                    case Keyboard.KEY_DELETE -> INLINE.delete();
                    default -> {
                        if (ChatAllowedCharacters.isAllowedCharacter(typed)) {
                            INLINE.insert(String.valueOf(typed));
                        }
                    }
                }
            }
            return true;
        }
        if (isEditing() && detailOpen() && !searching && !GuiScreen.isCtrlKeyDown()) {
            Quest edited = ClientQuests.book() == null ? null : ClientQuests.book().quest(selectedQuest);
            if (edited != null) {
                MenuItem[] items = editMenu(edited);
                int pick = keyCode == Keyboard.KEY_T ? 0 : keyCode == Keyboard.KEY_S ? 1 : keyCode == Keyboard.KEY_D ? 2
                        : keyCode == Keyboard.KEY_L ? 3 : keyCode == Keyboard.KEY_P ? 4 : keyCode == Keyboard.KEY_I ? 5
                        : keyCode == Keyboard.KEY_Q ? 6 : -1;
                if (pick >= 0) {
                    items[pick].action().run();
                    return true;
                }
            }
        }
        if (BookKeys.pressed(BookKeys.PREFERENCES, keyCode) && !(searching && BookKeys.typesText(BookKeys.PREFERENCES, typed))) {
            mc().displayGuiScreen(new PreferencesScreen(mc().currentScreen));
            return true;
        }
        if (BookKeys.pressed(BookKeys.SEARCH, keyCode) && !(searching && BookKeys.typesText(BookKeys.SEARCH, typed))) {
            toggleSearch();
            return true;
        }
        if (!searching) {
            return false;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            searching = false;
        } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            if (!searchRows.isEmpty()) {
                pickRow(searchRows.stream().filter(r -> !r.header()).findFirst().orElse(searchRows.get(0)));
            }
        } else {
            RewardTablesScreen.typeInto(QUERY, typed, keyCode, false);
        }
        return true;
    }
}
