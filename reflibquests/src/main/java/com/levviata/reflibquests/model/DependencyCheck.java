/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.levviata.reflibquests.model.Definitions.Quest;

/**
 * Finds dependency loops and very long dependency chains in a loaded book. The editor refuses to make a loop, but a
 * book edited by hand or imported can hold one. Nothing is changed.
 */
public final class DependencyCheck {

    public static final int MAX_CHAIN = 1000;

    private DependencyCheck() {}

    /** One line per loop, and one for the chains that are too long. Empty when the book is fine. */
    public static List<String> problems(QuestBook book) {
        // Tarjan's strongly connected components, with our own stack so a long chain cannot overflow Java's.
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Map<String, Integer> depth = new HashMap<>();
        ArrayDeque<String> open = new ArrayDeque<>();
        Set<String> isOpen = new HashSet<>();
        ArrayDeque<Quest> path = new ArrayDeque<>();
        ArrayDeque<Integer> at = new ArrayDeque<>();
        List<String> out = new ArrayList<>();
        int tooLong = 0;
        String firstTooLong = null;
        for (Quest root : book.allQuests()) {
            if (index.containsKey(root.id)) {
                continue;
            }
            path.push(root);
            at.push(0);
            while (!path.isEmpty()) {
                Quest q = path.peek();
                int i = at.pop();
                if (i == 0) {
                    low.put(q.id, index.size());
                    index.put(q.id, index.size());
                    open.push(q.id);
                    isOpen.add(q.id);
                }
                if (i < q.dependencies.size()) {
                    at.push(i + 1);
                    Quest next = book.quest(q.dependencies.get(i));
                    if (next == null) {
                        continue;
                    }
                    if (!index.containsKey(next.id)) {
                        path.push(next);
                        at.push(0);
                    } else if (isOpen.contains(next.id)) {
                        low.merge(q.id, index.get(next.id), Math::min);
                    }
                    continue;
                }
                path.pop();
                if (!path.isEmpty()) {
                    low.merge(path.peek().id, low.get(q.id), Math::min);
                }
                if (!low.get(q.id).equals(index.get(q.id))) {
                    continue;
                }
                List<String> group = new ArrayList<>();
                String member;
                do {
                    member = open.pop();
                    isOpen.remove(member);
                    group.add(member);
                } while (!member.equals(q.id));
                // Everything a group needs outside itself was finished before it, so its depth is known.
                int below = 0;
                for (String id : group) {
                    for (String dep : book.quest(id).dependencies) {
                        below = Math.max(below, depth.getOrDefault(dep, 0));
                    }
                }
                for (String id : group) {
                    depth.put(id, below + group.size());
                    if (below + group.size() > MAX_CHAIN) {
                        tooLong++;
                        firstTooLong = firstTooLong == null ? id : firstTooLong;
                    }
                }
                if (group.size() > 1 || book.quest(q.id).dependencies.contains(q.id)) {
                    Collections.reverse(group);
                    String names = String.join(", ", group.subList(0, Math.min(8, group.size())));
                    out.add("dependency loop between " + group.size() + " quest(s): " + names + (group.size() > 8 ? ", ..." : ""));
                }
            }
        }
        if (tooLong > 0) {
            out.add(tooLong + " quest(s) sit on a dependency chain over " + MAX_CHAIN + " long, such as " + firstTooLong);
        }
        return out;
    }
}
