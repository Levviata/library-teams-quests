/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

/**
 * The kinds of path segment the editor of a dependency line offers. They are the ones osu!lazer's slider editor offers when
 * editing: Linear, B\u00e9zier, Perfect curve and B-spline of degree 4. (Catmull is left out: lazer only shows it for a point
 * that already has it, and no path here can have one.)
 */
public enum CurveType {
    LINEAR("linear", "Linear"),
    BEZIER("bezier", "B\u00e9zier"),
    PERFECT("perfect", "Perfect curve"),
    BSPLINE("bspline", "B-spline");

    /** The degree lazer's editor gives every B-spline it makes. */
    public static final int BSPLINE_DEGREE = 4;

    private final String id;
    private final String label;

    CurveType(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** The type with that id, or null when there is none. */
    public static CurveType parse(String id) {
        for (CurveType t : values()) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }
}
