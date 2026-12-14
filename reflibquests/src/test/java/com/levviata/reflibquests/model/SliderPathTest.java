/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.DepPath.Pt;

import org.junit.jupiter.api.Test;

class SliderPathTest {

    private static final double PX = 1.0 / SliderPath.PIXELS_PER_UNIT;

    private static SliderPath path(CurveType head, double hx, double hy, double tx, double ty, Pt... inner) {
        return new SliderPath(new DepPath(head, List.of(inner)), hx, hy, tx, ty);
    }

    @Test
    void aLineWithoutControlPointsIsStraight() {
        double[][] v = path(CurveType.LINEAR, 0, 0, 4, 2).vertices();
        assertArrayEquals(new double[] {0, 4}, v[0], 1e-9);
        assertArrayEquals(new double[] {0, 2}, v[1], 1e-9);
        assertTrue(DepPath.straight().isStraight());
    }

    @Test
    void linearSegmentsGoStraightThroughEveryPoint() {
        double[][] v = path(CurveType.LINEAR, 0, 0, 4, 0, new Pt(1, 1, null), new Pt(2, -1, null)).vertices();
        assertArrayEquals(new double[] {0, 1, 2, 4}, v[0], 1e-9);
        assertArrayEquals(new double[] {0, 1, -1, 0}, v[1], 1e-9);
    }

    @Test
    void anOlderCurveBecomesOneCubicBezierThatKeepsItsShape() {
        DepPath old = DepPath.fromLegacy(List.of(1.0, 3.0, 3.0, 3.0));
        assertEquals(CurveType.BEZIER, old.head());
        assertEquals(2, old.inner().size());

        double[][] v = old.vertices(0, 0, 4, 0);
        assertEquals(0, v[0][0], 1e-9);
        assertEquals(4, v[0][v[0].length - 1], 1e-9);
        // Every vertex lies on the cubic with the two control points, to better than half a pixel.
        for (int i = 0; i < v[0].length; i++) {
            double best = Double.MAX_VALUE;
            for (int s = 0; s <= 20000; s++) {
                double t = s / 20000.0;
                double u = 1 - t;
                double x = 3 * u * u * t * 1 + 3 * u * t * t * 3 + t * t * t * 4;
                double y = 3 * u * u * t * 3 + 3 * u * t * t * 3;
                best = Math.min(best, Math.hypot(x - v[0][i], y - v[1][i]));
            }
            assertTrue(best < 0.5 * PX, "vertex " + i + " is " + best + " away from the curve");
        }
    }

    @Test
    void aPerfectCurveOfThreePointsIsAnArcThroughThem() {
        SliderPath p = path(CurveType.PERFECT, 0, 0, 4, 0, new Pt(2, 2, null));
        double[][] v = p.vertices();
        // The circle through (0,0), (2,2) and (4,0) is centred on (2,0) with radius 2.
        for (int i = 0; i < v[0].length; i++) {
            assertEquals(2.0, Math.hypot(v[0][i] - 2, v[1][i]), 1e-6);
        }
        assertEquals(0, v[0][0], 1e-6);
        assertEquals(4, v[0][v[0].length - 1], 1e-6);
        assertTrue(v[0].length > 3);
    }

    @Test
    void threePointsOnALineFallBackToABezierCurve() {
        double[][] v = path(CurveType.PERFECT, 0, 0, 4, 0, new Pt(2, 0, null)).vertices();
        for (double y : v[1]) {
            assertEquals(0, y, 1e-9);
        }
    }

    @Test
    void aPointWithATypeStartsANewSegment() {
        // Linear to (2, 0), then a linear segment of its own to (2, 2) and (4, 2): a staircase.
        double[][] v = path(CurveType.LINEAR, 0, 0, 4, 2, new Pt(2, 0, CurveType.LINEAR), new Pt(2, 2, null)).vertices();
        assertArrayEquals(new double[] {0, 2, 2, 4}, v[0], 1e-9);
        assertArrayEquals(new double[] {0, 0, 2, 2}, v[1], 1e-9);
    }

    @Test
    void aSharpCornerIsATypedPointInsideABezierCurve() {
        SliderPath smooth = path(CurveType.BEZIER, 0, 0, 4, 0, new Pt(2, 3, null));
        SliderPath sharp = path(CurveType.BEZIER, 0, 0, 4, 0, new Pt(2, 3, CurveType.BEZIER));
        double[][] s = smooth.vertices();
        double[][] c = sharp.vertices();
        double smoothTop = 0;
        for (double y : s[1]) {
            smoothTop = Math.max(smoothTop, y);
        }
        double sharpTop = 0;
        for (double y : c[1]) {
            sharpTop = Math.max(sharpTop, y);
        }
        assertTrue(smoothTop < 2.0, "the smooth curve is pulled toward the point but does not reach it");
        assertEquals(3.0, sharpTop, 1e-9);
    }

    @Test
    void aBSplineStartsAndEndsOnTheQuests() {
        double[][] v = path(CurveType.BSPLINE, 0, 0, 5, 0, new Pt(1, 2, null), new Pt(2, -2, null), new Pt(3, 2, null), new Pt(4, -2, null))
                .vertices();
        assertEquals(0, v[0][0], 1e-9);
        assertEquals(0, v[1][0], 1e-9);
        assertEquals(5, v[0][v[0].length - 1], 1e-9);
        assertEquals(0, v[1][v[1].length - 1], 1e-9);
        assertTrue(v[0].length > 6);
    }

    @Test
    void controlPointsOfAPerfectCurveBeyondThreeMakeItABezierCurve() {
        SliderPath p = path(CurveType.PERFECT, 0, 0, 4, 0, new Pt(1, 1, null), new Pt(2, 2, null));
        p.ensureValidPathTypes();
        assertEquals(CurveType.BEZIER, p.type(0));
    }

    @Test
    void makingAPointPerfectInALongSegmentSplitsOffAThreePointArc() {
        // Five points of one B\u00e9zier segment; the second is made perfect.
        SliderPath p = path(CurveType.BEZIER, 0, 0, 5, 0, new Pt(1, 1, null), new Pt(2, 2, null), new Pt(3, 1, null), new Pt(4, 0, null));
        // points: 0 head, 1..4 inner, 5 tail
        assertTrue(p.setType(Set.of(1), CurveType.PERFECT));
        assertEquals(CurveType.BEZIER, p.type(0));
        assertEquals(CurveType.PERFECT, p.type(1));
        // The third point of the arc (index 3) took the type of the segment before, so the arc has exactly three points.
        assertEquals(CurveType.BEZIER, p.type(3));
        assertNull(p.type(2));
        assertEquals(List.of(1, 2, 3), p.pointsInSegment(1));
    }

    @Test
    void theFirstPointCanNotInheritButCanChangeType() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 4, 0, new Pt(2, 1, null));
        assertFalse(p.setType(Set.of(0), null));
        assertEquals(CurveType.LINEAR, p.type(0));
        assertTrue(p.setType(Set.of(0), CurveType.BEZIER));
        assertEquals(CurveType.BEZIER, p.type(0));
    }

    @Test
    void theLastPointIsSelectableButNothingChangesItsType() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 4, 0, new Pt(2, 1, null));
        assertTrue(p.isSelectable(0));
        assertTrue(p.isSelectable(1));
        assertTrue(p.isSelectable(2));
        assertFalse(p.isTypable(2));
        assertFalse(p.setType(Set.of(2), CurveType.BEZIER));
        assertNull(p.type(2));
    }

    @Test
    void tabWalksThroughTheTypesInOrderAndWraps() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 6, 0, new Pt(1, 1, null), new Pt(2, 1, null), new Pt(3, 1, null), new Pt(4, 1, null));
        // An inner point of a longer segment: linear -> b\u00e9zier -> perfect (splits) -> b-spline -> inherit -> linear.
        assertTrue(p.cycleType(1, false));
        assertEquals(CurveType.LINEAR, p.type(1));
        assertTrue(p.cycleType(1, false));
        assertEquals(CurveType.BEZIER, p.type(1));
        assertTrue(p.cycleType(1, false));
        assertEquals(CurveType.PERFECT, p.type(1));
        assertTrue(p.cycleType(1, false));
        assertEquals(CurveType.BSPLINE, p.type(1));
        assertTrue(p.cycleType(1, false));
        assertNull(p.type(1));
        assertTrue(p.cycleType(1, false));
        assertEquals(CurveType.LINEAR, p.type(1));
        // Shift+Tab goes back.
        assertTrue(p.cycleType(1, true));
        assertNull(p.type(1));
    }

    @Test
    void tabOnTheFirstPointSkipsInherit() {
        SliderPath p = path(CurveType.BSPLINE, 0, 0, 4, 0, new Pt(2, 1, null));
        assertTrue(p.cycleType(0, false));
        assertEquals(CurveType.LINEAR, p.type(0));
        assertTrue(p.cycleType(0, true));
        assertEquals(CurveType.BSPLINE, p.type(0));
    }

    @Test
    void aNewPointGoesIntoTheClosestSegmentOfTheControlPolyline() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 4, 4, new Pt(4, 0, null));
        // Near the second segment, from (4, 0) up to (4, 4).
        assertEquals(2, p.insertNear(3.9, 2.1));
        assertEquals(4, p.size());
        assertEquals(3.9, p.x(2), 1e-9);
        assertEquals(2.1, p.y(2), 1e-9);
        assertNull(p.type(2));
        // Near the first segment, from (0, 0) to (4, 0).
        assertEquals(1, p.insertNear(1, 0.2));
    }

    @Test
    void theEndsCanNotBeRemovedAndAPointThatGoesMergesItsSegments() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 4, 0, new Pt(1, 1, null), new Pt(2, 1, CurveType.BEZIER), new Pt(3, 1, null));
        assertEquals(0, p.remove(Set.of(0, 4)));
        assertEquals(5, p.size());
        assertEquals(1, p.remove(Set.of(2)));
        assertEquals(4, p.size());
        // With the typed point gone the later points continue the first segment.
        assertEquals(List.of(0, 1, 2, 3), p.pointsInSegment(0));
    }

    @Test
    void removingSeveralPointsAtOnceUsesTheirOwnIndices() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 5, 0, new Pt(1, 1, null), new Pt(2, 2, null), new Pt(3, 3, null), new Pt(4, 4, null));
        assertEquals(2, p.remove(Set.of(1, 3)));
        assertEquals(4, p.size());
        assertEquals(2.0, p.x(1), 1e-9);
        assertEquals(4.0, p.x(2), 1e-9);
    }

    @Test
    void movingASelectionMovesEverySelectedPointEndsIncluded() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 4, 0, new Pt(1, 1, null), new Pt(2, 1, null));
        p.moveSelected(Set.of(0, 1, 3), 0.5, -1);
        assertEquals(0.5, p.x(0), 1e-9);
        assertEquals(1.5, p.x(1), 1e-9);
        assertEquals(0.0, p.y(1), 1e-9);
        assertEquals(2.0, p.x(2), 1e-9);
        assertEquals(4.5, p.x(3), 1e-9);
    }

    @Test
    void theEndsFollowTheQuestsWhenTheyMove() {
        SliderPath p = path(CurveType.LINEAR, 0, 0, 4, 0, new Pt(1, 1, null));
        p.setEnds(10, 10, 20, 30);
        assertEquals(10, p.x(0), 1e-9);
        assertEquals(30, p.y(2), 1e-9);
        // The saved form holds the ends as offsets, not as control points.
        assertEquals(1, p.toSpec().inner().size());
    }

    @Test
    void aSavedPathReadsBackTheSame() {
        DepPath spec = new DepPath(CurveType.PERFECT,
                List.of(new Pt(1.5, -2.25, null), new Pt(3, 4, CurveType.BEZIER), new Pt(5.125, 0, CurveType.BSPLINE)));
        assertEquals(spec, DepPath.fromNode(spec.toNode()));
    }

    @Test
    void theNumbersOfTheOlderEditorAreReadAsOneBezierCurve() {
        DataNode old = new DataNode.Lst(List.of(new DataNode.Dbl(1), new DataNode.Dbl(2), new DataNode.Dbl(3), new DataNode.Int(4)));
        DepPath read = DepPath.fromNode(old);
        assertNotNull(read);
        assertEquals(new DepPath(CurveType.BEZIER, List.of(new Pt(1, 2, null), new Pt(3, 4, null))), read);
    }

    @Test
    void badDataIsRejectedInsteadOfGuessed() {
        assertNull(DepPath.fromNode(new DataNode.Str("x")));
        assertNull(DepPath.fromNode(new DataNode.Lst(List.of(new DataNode.Dbl(1)))));
        assertNull(DepPath.fromNode(DataNode.Compound.empty().with("head", "wavy")));
        assertNull(DepPath.fromNode(DataNode.Compound.empty().with("head", "linear")
                .with("points", new DataNode.Lst(List.of(DataNode.Compound.empty().with("x", 1.0))))));
        assertNull(DepPath.fromNode(DataNode.Compound.empty().with("head", "linear")
                .with("points", new DataNode.Lst(List.of(DataNode.Compound.empty().with("x", Double.NaN).with("y", 1.0))))));
        assertNull(DepPath.fromNode(DataNode.Compound.empty().with("head", "linear")
                .with("points", new DataNode.Lst(List.of(DataNode.Compound.empty().with("x", 1.0).with("y", 1.0).with("type", "wavy"))))));
        assertNull(DepPath.fromNode(DataNode.Compound.empty().with("head", "linear")
                .with("points", new DataNode.Lst(List.of(DataNode.Compound.empty().with("x", 1e9).with("y", 1.0))))));
    }

    @Test
    void movedEndsFollowTheirQuestsAndAreSaved() {
        SliderPath p = new SliderPath(DepPath.straight(), 0, 0, 10, 0);
        p.moveSelected(List.of(0, 1), 1, 2);
        DepPath spec = p.toSpec();
        assertFalse(spec.isDefault());
        assertEquals(spec, DepPath.fromNode(spec.toNode()));
        SliderPath moved = new SliderPath(spec, 5, 5, 20, 0);
        assertEquals(6, moved.x(0), 1e-9);
        assertEquals(7, moved.y(0), 1e-9);
        assertEquals(21, moved.x(1), 1e-9);
        assertEquals(2, moved.y(1), 1e-9);
    }
}
