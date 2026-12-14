/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.levviata.reflib.api.data.DataNode;

/**
 * The saved shape of the line from a dependency to the quest that needs it. The line starts on the dependency and ends on the
 * quest; those two points always follow the quests and are not stored. What is stored is the type of the first segment
 * ({@code head}) and the control points in between ({@code inner}), in the units of the quests' positions. A point whose type is
 * null belongs to the segment before it; a point with a type starts a new segment of that type (this is lazer's model of a
 * slider path, see {@link SliderPath}).
 */
public record DepPath(CurveType head, List<Pt> inner) {

    /** A control point between the two quests; {@code type} is null when the point continues the segment before it. */
    public record Pt(double x, double y, CurveType type) {}

    public DepPath {
        head = head == null ? CurveType.LINEAR : head;
        inner = List.copyOf(inner);
    }

    /** The line with no control points, which is a straight line. */
    public static DepPath straight() {
        return new DepPath(CurveType.LINEAR, List.of());
    }

    /** Whether the line is straight, which is when it has no control points. */
    public boolean isStraight() {
        return inner.isEmpty();
    }

    /** The line a curve of the older editor had: one B\u00e9zier curve with two control points, as {@code x1, y1, x2, y2}. */
    public static DepPath fromLegacy(List<Double> four) {
        return new DepPath(CurveType.BEZIER,
                List.of(new Pt(four.get(0), four.get(1), null), new Pt(four.get(2), four.get(3), null)));
    }

    /** The polyline of the line from (hx, hy) to (tx, ty) as {@code {xs, ys}}. */
    public double[][] vertices(double hx, double hy, double tx, double ty) {
        return new SliderPath(this, hx, hy, tx, ty).vertices();
    }

    private static double round(double d) {
        return Math.round(d * 1000.0) / 1000.0;
    }

    public DataNode.Compound toNode() {
        List<DataNode> points = new ArrayList<>();
        for (Pt p : inner) {
            DataNode.Compound c = DataNode.Compound.empty().with("x", round(p.x())).with("y", round(p.y()));
            if (p.type() != null) {
                c = c.with("type", p.type().id());
            }
            points.add(c);
        }
        return DataNode.Compound.empty().with("head", head.id()).with("points", new DataNode.Lst(points));
    }

    /**
     * Reads a path: either the compound {@link #toNode()} writes, or the four numbers of the older editor's curve. Returns null
     * when the data is not one of them, has an unknown type, or has a number that is not finite or is out of range.
     */
    public static DepPath fromNode(DataNode node) {
        if (node instanceof DataNode.Lst) {
            List<Double> four = ControlPoints.parse(node);
            return four == null ? null : fromLegacy(four);
        }
        if (!(node instanceof DataNode.Compound c)) {
            return null;
        }
        CurveType head = CurveType.parse(c.getString("head", ""));
        if (head == null) {
            return null;
        }
        List<Pt> inner = new ArrayList<>();
        for (DataNode item : c.getList("points")) {
            if (!(item instanceof DataNode.Compound p) || !p.has("x") || !p.has("y")) {
                return null;
            }
            double x = p.getDouble("x", Double.NaN);
            double y = p.getDouble("y", Double.NaN);
            if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > ControlPoints.LIMIT || Math.abs(y) > ControlPoints.LIMIT) {
                return null;
            }
            CurveType type = null;
            if (p.has("type")) {
                type = CurveType.parse(p.getString("type", ""));
                if (type == null) {
                    return null;
                }
            }
            inner.add(new Pt(x, y, type));
        }
        return new DepPath(head, inner);
    }

    /**
     * The path of the line from the quest to one of its dependencies: the one made with the line editor, otherwise the curve of
     * the older editor read as one B\u00e9zier curve, otherwise null (a straight line).
     */
    public static DepPath of(Definitions.Quest quest, String depId) {
        DepPath path = quest.depPaths.get(depId);
        if (path != null) {
            return path;
        }
        List<Double> legacy = quest.depControlPts.get(depId);
        return legacy != null && legacy.size() == 4 ? fromLegacy(legacy) : null;
    }

    /** Reads the paths of a quest by dependency id; entries that are not a path are left out. */
    public static Map<String, DepPath> readAll(DataNode.Compound c) {
        Map<String, DepPath> out = new LinkedHashMap<>();
        for (Map.Entry<String, DataNode> e : c.entries().entrySet()) {
            DepPath path = fromNode(e.getValue());
            if (path != null) {
                out.put(e.getKey(), path);
            }
        }
        return out;
    }

    public static DataNode.Compound writeAll(Map<String, DepPath> paths) {
        DataNode.Compound o = DataNode.Compound.empty();
        for (Map.Entry<String, DepPath> e : paths.entrySet()) {
            o = o.with(e.getKey(), e.getValue().toNode());
        }
        return o;
    }
}
