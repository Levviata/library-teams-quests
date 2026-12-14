/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 *
 * The rules of this class follow osu!lazer's slider editing (https://github.com/ppy/osu, Copyright (c) ppy Pty Ltd, MIT Licence):
 * SliderPath, PathControlPoint, PathControlPointVisualiser and SliderSelectionBlueprint. Where a rule differs because the line
 * joins two quests instead of being a free slider, the comment says so.
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * The line from a dependency to the quest that needs it, as a list of control points that is being edited.
 *
 * <p>The first control point (index 0) sits on the dependency and the last one on the quest. They follow the quests, can be moved
 * away from them and cannot be removed. The type of the
 * first point is the type of the first segment, so it can be changed but never be "inherit".
 *
 * <p>The rules, as in lazer: a point with a type starts a segment of that type that runs up to the next point with a type (that
 * point is shared) or to the last point; a point without a type (null, "inherit") belongs to the segment before it.
 */
public final class SliderPath {

    /**
     * Lazer works in screen pixels of its playfield and its tolerances are in pixels. A quest unit is {@code 26} pixels of the
     * map at zoom 1 (the map's grid), so the points are scaled by this before they are approximated.
     */
    public static final double PIXELS_PER_UNIT = 26.0;

    /** The types Tab and Alt+1 to Alt+5 walk through, in lazer's order; null is "inherit". */
    public static final CurveType[] EDITOR_TYPES = {CurveType.LINEAR, CurveType.BEZIER, CurveType.PERFECT, CurveType.BSPLINE, null};

    private static final class Point {
        double x;
        double y;
        CurveType type;

        Point(double x, double y, CurveType type) {
            this.x = x;
            this.y = y;
            this.type = type;
        }
    }

    private final List<Point> points = new ArrayList<>();
    private double headX;
    private double headY;
    private double tailX;
    private double tailY;

    /** A path from the saved form, between the dependency at (hx, hy) and the quest at (tx, ty). */
    public SliderPath(DepPath spec, double hx, double hy, double tx, double ty) {
        headX = hx;
        headY = hy;
        tailX = tx;
        tailY = ty;
        points.add(new Point(hx + spec.from().x(), hy + spec.from().y(), spec.head()));
        for (DepPath.Pt p : spec.inner()) {
            points.add(new Point(p.x(), p.y(), p.type()));
        }
        points.add(new Point(tx + spec.to().x(), ty + spec.to().y(), null));
    }

    /** Tells the path where the two quests are now; the first and the last point move with them. */
    public void setEnds(double hx, double hy, double tx, double ty) {
        Point head = points.get(0);
        head.x += hx - headX;
        head.y += hy - headY;
        Point tail = points.get(points.size() - 1);
        tail.x += tx - tailX;
        tail.y += ty - tailY;
        headX = hx;
        headY = hy;
        tailX = tx;
        tailY = ty;
    }

    /** The saved form; the two ends are stored relative to their quests. */
    public DepPath toSpec() {
        List<DepPath.Pt> inner = new ArrayList<>();
        for (int i = 1; i < points.size() - 1; i++) {
            Point p = points.get(i);
            inner.add(new DepPath.Pt(p.x, p.y, p.type));
        }
        Point head = points.get(0);
        Point tail = points.get(points.size() - 1);
        return new DepPath(head.type, inner, new DepPath.Offset(head.x - headX, head.y - headY),
                new DepPath.Offset(tail.x - tailX, tail.y - tailY));
    }

    public int size() {
        return points.size();
    }

    public double x(int i) {
        return points.get(i).x;
    }

    public double y(int i) {
        return points.get(i).y;
    }

    /** The type of the point; null when it inherits the segment before it. */
    public CurveType type(int i) {
        return points.get(i).type;
    }

    /** Whether the point is the first or the last one, which belong to the quests. */
    public boolean isEnd(int i) {
        return i == 0 || i == points.size() - 1;
    }

    /** Whether the point can be selected and dragged, which every point can. */
    public boolean isSelectable(int i) {
        return i >= 0 && i < points.size();
    }

    /** Whether the point has a type to change: every point but the last one, which starts no segment. */
    public boolean isTypable(int i) {
        return i >= 0 && i < points.size() - 1;
    }

    // ---------------------------------------------------------------------------------------------------------------------
    // The path

    /** The polyline the points make, as {@code {xs, ys}} in the units of the quests. */
    public double[][] vertices() {
        int n = points.size();
        double[][] scaled = new double[n][];
        for (int i = 0; i < n; i++) {
            scaled[i] = new double[] {points.get(i).x * PIXELS_PER_UNIT, points.get(i).y * PIXELS_PER_UNIT};
        }
        List<double[]> path = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < n; i++) {
            if (points.get(i).type == null && i < n - 1) {
                continue;
            }
            // This point ends the segment that started at `start`.
            double[][] segment = Arrays.copyOfRange(scaled, start, i + 1);
            CurveType type = points.get(start).type == null ? CurveType.LINEAR : points.get(start).type;
            if (segment.length == 1) {
                path.add(segment[0]);
            } else if (segment.length > 1) {
                List<double[]> sub = subPath(segment, type);
                // The first vertex is the last one of the segment before when they are the same.
                boolean skipFirst = !path.isEmpty() && !sub.isEmpty() && Arrays.equals(path.get(path.size() - 1), sub.get(0));
                for (int j = skipFirst ? 1 : 0; j < sub.size(); j++) {
                    path.add(sub.get(j));
                }
            }
            start = i;
        }
        double[][] out = new double[2][path.size()];
        for (int i = 0; i < path.size(); i++) {
            out[0][i] = path.get(i)[0] / PIXELS_PER_UNIT;
            out[1][i] = path.get(i)[1] / PIXELS_PER_UNIT;
        }
        return out;
    }

    private static List<double[]> subPath(double[][] segment, CurveType type) {
        switch (type) {
            case LINEAR:
                return CurveMath.linear(segment);
            case PERFECT:
                if (segment.length == 3) {
                    CurveMath.Arc arc = CurveMath.Arc.of(segment[0], segment[1], segment[2]);
                    // A near-straight arc needs a radius so large that it is better drawn as a B\u00e9zier curve (lazer's limit).
                    if (arc.valid() && arc.pointCount() < 1000) {
                        List<double[]> sub = CurveMath.arc(segment);
                        if (!sub.isEmpty()) {
                            return sub;
                        }
                    }
                }
                break;
            case BSPLINE:
                return CurveMath.bspline(segment, CurveType.BSPLINE_DEGREE);
            default:
                break;
        }
        // A B\u00e9zier curve, and what a perfect curve falls back to when it is not three points on a circle.
        return CurveMath.bspline(segment, segment.length);
    }

    // ---------------------------------------------------------------------------------------------------------------------
    // Segments and types

    /**
     * The points of the segment the point belongs to, as indices: the point that starts the segment, the points that inherit it,
     * and the point that ends it (the next one with a type, which also starts the next segment). Lazer's {@code PointsInSegment}.
     */
    public List<Integer> pointsInSegment(int index) {
        boolean found = false;
        List<Integer> current = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            if (points.get(i).type != null) {
                if (!found) {
                    current.clear();
                } else {
                    current.add(i);
                    break;
                }
            }
            current.add(i);
            if (i == index) {
                found = true;
            }
        }
        return current;
    }

    /**
     * Corrects types that cannot work, as lazer's {@code EnsureValidPathTypes}: a perfect curve needs exactly three points, so
     * one with more becomes a B\u00e9zier curve. (Lazer also turns an arc wider than its playfield into a B\u00e9zier curve; the map has
     * no such limit, so that rule is left out.)
     */
    public void ensureValidPathTypes() {
        List<Integer> current = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            if (points.get(i).type != null) {
                current.add(i);
                ensureValidSegment(current);
                current.clear();
            }
            current.add(i);
        }
        ensureValidSegment(current);
    }

    private void ensureValidSegment(List<Integer> segment) {
        if (segment.isEmpty()) {
            return;
        }
        Point first = points.get(segment.get(0));
        if (first.type == CurveType.PERFECT && segment.size() > 3) {
            first.type = CurveType.BEZIER;
        }
    }

    private CurveType[] types() {
        CurveType[] out = new CurveType[points.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = points.get(i).type;
        }
        return out;
    }

    /**
     * Gives every selected point the type (null for "inherit"), as lazer's {@code updatePathTypeOfSelectedPieces}. A perfect
     * curve cannot be made out of four or more points, so the segment is split into one three point arc and a segment of the
     * previous type. Nothing happens when "inherit" is asked for and the first point is selected, because the first point must
     * have a type. Returns whether any type changed.
     */
    public boolean setType(Collection<Integer> selected, CurveType type) {
        if (type == null && selected.contains(0)) {
            return false;
        }
        CurveType[] before = types();
        for (int index : new TreeSet<>(selected)) {
            if (!isTypable(index)) {
                continue;
            }
            List<Integer> segment = pointsInSegment(index);
            int indexInSegment = segment.indexOf(index);
            if (type == CurveType.PERFECT) {
                int third = indexInSegment + 2;
                if (segment.size() > third + 1) {
                    points.get(segment.get(third)).type = points.get(segment.get(0)).type;
                }
            }
            points.get(index).type = type;
        }
        ensureValidPathTypes();
        return !Arrays.equals(before, types());
    }

    /**
     * What Tab does with one selected point: the next type in {@link #EDITOR_TYPES} (the one before when {@code backwards}), until
     * the point really has it. The first point has no "inherit". Returns whether the type changed.
     */
    public boolean cycleType(int index, boolean backwards) {
        if (!isTypable(index)) {
            return false;
        }
        List<CurveType> valid = new ArrayList<>(Arrays.asList(EDITOR_TYPES));
        if (index == 0) {
            valid.removeIf(t -> t == null);
        }
        CurveType original = points.get(index).type;
        int current = valid.indexOf(original);
        if (current < 0 && backwards) {
            current = 0;
        }
        // Setting a type can be undone by ensureValidPathTypes, in which case the next one is tried; every type is tried once.
        for (int tries = 0; tries < valid.size(); tries++) {
            current = (valid.size() + current + (backwards ? -1 : 1)) % valid.size();
            setType(List.of(index), valid.get(current));
            if (points.get(index).type == valid.get(current)) {
                break;
            }
        }
        return points.get(index).type != original;
    }

    // ---------------------------------------------------------------------------------------------------------------------
    // Points

    /**
     * Inserts a new point, without a type, into the segment of the control polyline that is closest to (x, y), as lazer does for
     * Ctrl+click and for "Add control point". Returns its index.
     */
    public int insertNear(double x, double y) {
        int insertionIndex = 0;
        double minDistance = Double.MAX_VALUE;
        for (int i = 0; i < points.size() - 1; i++) {
            double dist = distanceToSegment(x, y, points.get(i), points.get(i + 1));
            if (dist < minDistance) {
                insertionIndex = i + 1;
                minDistance = dist;
            }
        }
        points.add(insertionIndex, new Point(x, y, null));
        ensureValidPathTypes();
        return insertionIndex;
    }

    /** How far (x, y) is from the closest segment of the control polyline, the measure {@link #insertNear} goes by. */
    public double distanceTo(double x, double y) {
        double min = Double.MAX_VALUE;
        for (int i = 0; i < points.size() - 1; i++) {
            min = Math.min(min, distanceToSegment(x, y, points.get(i), points.get(i + 1)));
        }
        return min;
    }

    private static double distanceToSegment(double px, double py, Point a, Point b) {
        double vx = b.x - a.x;
        double vy = b.y - a.y;
        double wx = px - a.x;
        double wy = py - a.y;
        double c1 = vx * wx + vy * wy;
        double cx;
        double cy;
        if (c1 <= 0) {
            cx = a.x;
            cy = a.y;
        } else {
            double c2 = vx * vx + vy * vy;
            if (c2 <= c1) {
                cx = b.x;
                cy = b.y;
            } else {
                double t = c1 / c2;
                cx = a.x + t * vx;
                cy = a.y + t * vy;
            }
        }
        return Math.hypot(px - cx, py - cy);
    }

    /**
     * Removes the points, as lazer's {@code removeControlPoints}. The two ends cannot be removed. Returns how many were removed.
     * (Lazer deletes the slider when too few points are left; a line always keeps its two ends and so stays valid.)
     */
    public int remove(Collection<Integer> indices) {
        int removed = 0;
        for (int index : new TreeSet<>(indices).descendingSet()) {
            if (!isEnd(index) && index < points.size()) {
                points.remove(index);
                removed++;
            }
        }
        ensureValidPathTypes();
        return removed;
    }

    /**
     * Adds (dx, dy) to the position of every point of the selection. Callers move from the positions
     * the drag started with, so they build the path again from its saved form for every step and then call
     * {@link #ensureValidPathTypes()}, which is how lazer keeps the types of the drag's start while dragging.
     */
    public void moveSelected(Collection<Integer> selected, double dx, double dy) {
        for (int index : selected) {
            if (index >= 0 && index < points.size()) {
                points.get(index).x += dx;
                points.get(index).y += dy;
            }
        }
    }
}
