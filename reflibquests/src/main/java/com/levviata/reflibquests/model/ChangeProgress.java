/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What {@code /rquests change_progress} can do, with the names FTB Quests 1.12 gives them. */
public enum ChangeProgress {
    RESET, RESET_DEPS, COMPLETE, COMPLETE_DEPS;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean resets() {
        return this == RESET || this == RESET_DEPS;
    }

    public boolean withDependencies() {
        return this == RESET_DEPS || this == COMPLETE_DEPS;
    }

    public static ChangeProgress byId(String id) {
        for (ChangeProgress c : values()) {
            if (c.id().equalsIgnoreCase(id)) {
                return c;
            }
        }
        return null;
    }

    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (ChangeProgress c : values()) {
            out.add(c.id());
        }
        return out;
    }
}
