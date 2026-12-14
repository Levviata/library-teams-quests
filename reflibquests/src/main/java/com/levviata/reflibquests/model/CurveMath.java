/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 *
 * The approximation of B\u00e9zier curves, B-splines and circular arcs is a port of osu-framework's PathApproximator and
 * CircularArcProperties (https://github.com/ppy/osu-framework, Copyright (c) ppy Pty Ltd, MIT Licence). The tolerances are
 * lazer's own and are in the units of a screen pixel, so callers scale their points to pixels first (see SliderPath).
 */

package com.levviata.reflibquests.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Turns the control points of one path segment into a polyline. A point is a {@code double[] {x, y}} that is never changed once made. */
final class CurveMath {

    /** The most a B\u00e9zier piece may bend away from flat, in pixels, before it is subdivided further. */
    static final double BEZIER_TOLERANCE = 0.25;

    private static final double ARC_TOLERANCE = 0.1;

    /** Osu-framework's {@code Precision.FLOAT_EPSILON}. */
    private static final double EPSILON = 1e-3;

    private CurveMath() {}

    /** The circle through three points, as lazer's {@code CircularArcProperties} computes it. */
    record Arc(boolean valid, double thetaStart, double thetaRange, double direction, double radius, double cx, double cy) {

        static final Arc INVALID = new Arc(false, 0, 0, 0, 0, 0, 0);

        static Arc of(double[] a, double[] b, double[] c) {
            // A degenerate triangle: give up, the caller falls back to a more stable curve.
            if (Math.abs((b[1] - a[1]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[1] - a[1])) <= EPSILON) {
                return INVALID;
            }
            double d = 2 * (a[0] * (b[1] - c[1]) + b[0] * (c[1] - a[1]) + c[0] * (a[1] - b[1]));
            double aSq = a[0] * a[0] + a[1] * a[1];
            double bSq = b[0] * b[0] + b[1] * b[1];
            double cSq = c[0] * c[0] + c[1] * c[1];
            double cx = (aSq * (b[1] - c[1]) + bSq * (c[1] - a[1]) + cSq * (a[1] - b[1])) / d;
            double cy = (aSq * (c[0] - b[0]) + bSq * (a[0] - c[0]) + cSq * (b[0] - a[0])) / d;
            double dax = a[0] - cx;
            double day = a[1] - cy;
            double dcx = c[0] - cx;
            double dcy = c[1] - cy;
            double radius = Math.hypot(dax, day);
            double thetaStart = Math.atan2(day, dax);
            double thetaEnd = Math.atan2(dcy, dcx);
            while (thetaEnd < thetaStart) {
                thetaEnd += 2 * Math.PI;
            }
            double direction = 1;
            double thetaRange = thetaEnd - thetaStart;
            // Which way round the circle to draw depends on which side of AC the point B lies.
            double orthoX = c[1] - a[1];
            double orthoY = -(c[0] - a[0]);
            if (orthoX * (b[0] - a[0]) + orthoY * (b[1] - a[1]) < 0) {
                direction = -direction;
                thetaRange = 2 * Math.PI - thetaRange;
            }
            return new Arc(true, thetaStart, thetaRange, direction, radius, cx, cy);
        }

        /** How many points the approximation of the arc takes. */
        int pointCount() {
            return 2 * radius <= ARC_TOLERANCE ? 2
                    : Math.max(2, (int) Math.ceil(thetaRange / (2 * Math.acos(1 - ARC_TOLERANCE / radius))));
        }
    }

    static List<double[]> linear(double[][] controlPoints) {
        return new ArrayList<>(Arrays.asList(controlPoints));
    }

    static List<double[]> bezier(double[][] controlPoints) {
        return bspline(controlPoints, Math.max(1, controlPoints.length - 1));
    }

    /** The circular arc through exactly three points; a B\u00e9zier curve when they are on a line. */
    static List<double[]> arc(double[][] controlPoints) {
        Arc pr = Arc.of(controlPoints[0], controlPoints[1], controlPoints[2]);
        if (!pr.valid()) {
            return bezier(controlPoints);
        }
        int amount = pr.pointCount();
        List<double[]> out = new ArrayList<>(amount);
        for (int i = 0; i < amount; i++) {
            double fract = (double) i / (amount - 1);
            double theta = pr.thetaStart() + pr.direction() * fract * pr.thetaRange();
            out.add(new double[] {pr.cx() + Math.cos(theta) * pr.radius(), pr.cy() + Math.sin(theta) * pr.radius()});
        }
        return out;
    }

    /**
     * A clamped uniform B-spline of the given degree, split into B\u00e9zier pieces at its knots and then subdivided until each
     * piece is flat enough. With a degree of at least the number of points it is one B\u00e9zier curve.
     */
    static List<double[]> bspline(double[][] controlPoints, int degree) {
        if (degree < 1) {
            throw new IllegalArgumentException("degree");
        }
        if (controlPoints.length < 2) {
            List<double[]> one = new ArrayList<>();
            if (controlPoints.length == 1) {
                one.add(controlPoints[0]);
            }
            return one;
        }
        degree = Math.min(degree, controlPoints.length - 1);
        int pointCount = controlPoints.length - 1;

        List<double[]> output = new ArrayList<>();
        List<double[][]> pieces = toBezier(controlPoints, degree);
        // A stack that stands in for recursion; the first piece is on top.
        ArrayDeque<double[][]> toFlatten = new ArrayDeque<>();
        for (int i = pieces.size() - 1; i >= 0; i--) {
            toFlatten.push(pieces.get(i));
        }
        ArrayDeque<double[][]> freeBuffers = new ArrayDeque<>();
        double[][] buffer1 = new double[degree + 1][];
        double[][] buffer2 = new double[degree * 2 + 1][];
        double[][] leftChild = buffer2;

        while (!toFlatten.isEmpty()) {
            double[][] parent = toFlatten.pop();
            if (isFlatEnough(parent)) {
                approximate(parent, output, buffer1, buffer2, degree + 1);
                freeBuffers.push(parent);
                continue;
            }
            double[][] rightChild = freeBuffers.isEmpty() ? new double[degree + 1][] : freeBuffers.pop();
            subdivide(parent, leftChild, rightChild, buffer1, degree + 1);
            // The parent's array is reused for the left child.
            for (int i = 0; i < degree + 1; i++) {
                parent[i] = leftChild[i];
            }
            toFlatten.push(rightChild);
            toFlatten.push(parent);
        }
        output.add(controlPoints[pointCount]);
        return output;
    }

    /** Boehm's algorithm: the B\u00e9zier pieces, in order, a B-spline of this degree is made of. */
    private static List<double[][]> toBezier(double[][] controlPoints, int degree) {
        int pointCount = controlPoints.length - 1;
        double[][] points = controlPoints.clone();
        List<double[][]> result = new ArrayList<>();
        if (degree == pointCount) {
            // No knots to insert: one B\u00e9zier curve.
            result.add(points);
            return result;
        }
        for (int i = 0; i < pointCount - degree; i++) {
            double[][] piece = new double[degree + 1][];
            piece[0] = points[i];
            // Insert the knot degree - 1 times.
            for (int j = 0; j < degree - 1; j++) {
                piece[j + 1] = points[i + 1];
                for (int k = 1; k < degree - j; k++) {
                    int l = Math.min(k, pointCount - degree - i);
                    points[i + k] = new double[] {(l * points[i + k][0] + points[i + k + 1][0]) / (l + 1),
                            (l * points[i + k][1] + points[i + k + 1][1]) / (l + 1)};
                }
            }
            piece[degree] = points[i + 1];
            result.add(piece);
        }
        result.add(Arrays.copyOfRange(points, pointCount - degree, points.length));
        return result;
    }

    /** Whether the second differences of the points are small enough for the piece to count as flat. */
    private static boolean isFlatEnough(double[][] controlPoints) {
        for (int i = 1; i < controlPoints.length - 1; i++) {
            double x = controlPoints[i - 1][0] - 2 * controlPoints[i][0] + controlPoints[i + 1][0];
            double y = controlPoints[i - 1][1] - 2 * controlPoints[i][1] + controlPoints[i + 1][1];
            if (x * x + y * y > BEZIER_TOLERANCE * BEZIER_TOLERANCE * 4) {
                return false;
            }
        }
        return true;
    }

    /** Splits a B\u00e9zier curve of {@code count} points in two halves; {@code mid} is scratch space. */
    private static void subdivide(double[][] controlPoints, double[][] l, double[][] r, double[][] mid, int count) {
        for (int i = 0; i < count; i++) {
            mid[i] = controlPoints[i];
        }
        for (int i = 0; i < count; i++) {
            l[i] = mid[0];
            r[count - i - 1] = mid[count - i - 1];
            for (int j = 0; j < count - i - 1; j++) {
                mid[j] = new double[] {(mid[j][0] + mid[j + 1][0]) / 2, (mid[j][1] + mid[j + 1][1]) / 2};
            }
        }
    }

    /** De Casteljau: a piecewise linear approximation of a flat B\u00e9zier piece with as many points as it has control points. */
    private static void approximate(double[][] controlPoints, List<double[]> output, double[][] buffer1, double[][] buffer2, int count) {
        double[][] l = buffer2;
        double[][] r = buffer1;
        subdivide(controlPoints, l, r, buffer1, count);
        for (int i = 0; i < count - 1; i++) {
            l[count + i] = r[i + 1];
        }
        output.add(controlPoints[0]);
        for (int i = 1; i < count - 1; i++) {
            int index = 2 * i;
            output.add(new double[] {0.25 * (l[index - 1][0] + 2 * l[index][0] + l[index + 1][0]),
                    0.25 * (l[index - 1][1] + 2 * l[index][1] + l[index + 1][1])});
        }
    }
}
