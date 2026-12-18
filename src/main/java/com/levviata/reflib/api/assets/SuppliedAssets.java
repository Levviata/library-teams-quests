/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.api.assets;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Assets of other mods that are not shipped, but fetched at launch by AssetMover from the CurseForge file a mod
 * declares here. AssetMover owns the download and the folder; this class only knows which paths were asked for.
 * Nothing here is exposed beyond the declared paths, and never the {@code minecraft} domain.
 */
public final class SuppliedAssets {

    private static final Logger LOGGER = LogManager.getLogger("reflib/assets");

    /**
     * @param projectId     the declaring mod's own id (several requirements may share one prefix)
     * @param curseProject  CurseForge project id, e.g. {@code "289412"}
     * @param curseFile     CurseForge file id, e.g. {@code "9456215"}
     * @param paths         every path to move, as inside the jar: {@code assets/<domain>/<path>}
     */
    public record Requirement(String projectId, String displayName, String curseProject, String curseFile,
                              List<String> paths, boolean optional) {

        public boolean isPresent() {
            return SuppliedAssets.present(this);
        }
    }

    private static final Map<String, Requirement> REQUIREMENTS = new ConcurrentHashMap<>();
    private record Entry(String real, String projectId) {}

    /** lower-case {@code assets/<domain>/<path>} to the path as the jar spells it and who asked for it */
    private static final Map<String, Entry> INDEX = new ConcurrentHashMap<>();
    private static final Map<String, String> ALIASES = new ConcurrentHashMap<>();
    private static final Set<String> PRESENT = ConcurrentHashMap.newKeySet();
    private static volatile Path packRoot;

    private SuppliedAssets() {}

    public static Requirement declareCurseForge(String projectId, String displayName, String curseProject,
                                                String curseFile, List<String> paths) {
        return declare(projectId, displayName, curseProject, curseFile, paths, false);
    }

    public static Requirement declareCurseForgeOptional(String projectId, String displayName, String curseProject,
                                                        String curseFile, List<String> paths) {
        return declare(projectId, displayName, curseProject, curseFile, paths, true);
    }

    private static Requirement declare(String projectId, String displayName, String curseProject, String curseFile,
                                       List<String> paths, boolean optional) {
        if (paths.isEmpty()) {
            throw new IllegalArgumentException("declare at least one asset path");
        }
        for (String p : paths) {
            if (!p.startsWith("assets/") || p.indexOf('/', 7) < 0 || p.startsWith("assets/minecraft/")
                    || p.contains("..")) {
                throw new IllegalArgumentException("not an asset path outside the minecraft domain: " + p);
            }
        }
        Requirement r = new Requirement(projectId, displayName, curseProject, curseFile, List.copyOf(paths), optional);
        REQUIREMENTS.put(projectId, r);
        for (String p : r.paths()) {
            INDEX.put(p.toLowerCase(Locale.ROOT), new Entry(p, projectId));
        }
        return r;
    }

    /** What AssetMover has to move; read by the client bridge when AssetMover asks. */
    public static List<Requirement> requirements() {
        List<Requirement> out = new ArrayList<>(REQUIREMENTS.values());
        out.sort(java.util.Comparator.comparing(Requirement::projectId));
        return Collections.unmodifiableList(out);
    }

    /** Called by the client once AssetMover's pack exists and after every resource reload. */
    public static void refresh(@Nullable Path root) {
        packRoot = root;
        PRESENT.clear();
        for (Requirement r : REQUIREMENTS.values()) {
            boolean all = root != null;
            if (all) {
                for (String p : r.paths()) {
                    if (!Files.isRegularFile(root.resolve(p))) {
                        all = false;
                        break;
                    }
                }
            }
            if (all) {
                PRESENT.add(r.projectId());
                LOGGER.info("[{}] using assets of {} (CurseForge file {})", r.projectId(), r.displayName(), r.curseFile());
            } else {
                LOGGER.warn("[{}] assets of {} (CurseForge {}/{}) are not available; using fallback assets. "
                        + "AssetMover logs why it could not fetch them", r.projectId(), r.displayName(),
                        r.curseProject(), r.curseFile());
            }
        }
    }

    static boolean present(Requirement r) {
        return PRESENT.contains(r.projectId());
    }

    public static boolean isPresent(String projectId) {
        return PRESENT.contains(projectId);
    }

    public static List<Requirement> missing() {
        return missing(false);
    }

    public static List<Requirement> missingOptional() {
        return missing(true);
    }

    private static List<Requirement> missing(boolean optional) {
        List<Requirement> out = new ArrayList<>();
        for (Requirement r : REQUIREMENTS.values()) {
            if (!r.isPresent() && r.optional() == optional) {
                out.add(r);
            }
        }
        out.sort(java.util.Comparator.comparing(Requirement::projectId));
        return out;
    }

    /** Every asset path of every present requirement, lower-case, as {@code assets/<domain>/<path>}. */
    public static List<String> keys() {
        List<String> out = new ArrayList<>();
        for (Requirement r : REQUIREMENTS.values()) {
            if (r.isPresent()) {
                for (String p : r.paths()) {
                    out.add(p.toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    /** Domains of every declared requirement, present or not: whether a file exists is decided when it is asked for. */
    public static Set<String> domains() {
        Set<String> out = new HashSet<>();
        for (String key : INDEX.keySet()) {
            out.add(key.substring(7, key.indexOf('/', 7)));
        }
        return out;
    }

    public static void alias(String domain, String path, String originalPath) {
        ALIASES.put(domain.toLowerCase(Locale.ROOT) + ":" + path.toLowerCase(Locale.ROOT), originalPath);
    }

    public static String resolveAlias(String domain, String path) {
        String a = ALIASES.get(domain.toLowerCase(Locale.ROOT) + ":" + path.toLowerCase(Locale.ROOT));
        return a == null ? path : a;
    }

    /** The jar's own spelling of an asset of a requirement that arrived, or null. */
    @Nullable
    private static String real(String domain, String path) {
        if (domain.equalsIgnoreCase("minecraft")) {
            return null;
        }
        String key = ("assets/" + domain + "/" + resolveAlias(domain, path)).toLowerCase(Locale.ROOT);
        Entry e = INDEX.get(key);
        return e != null && PRESENT.contains(e.projectId()) ? e.real() : null;
    }

    public static boolean has(String domain, String path) {
        return real(domain, path) != null;
    }

    @Nullable
    public static byte[] read(String domain, String path) {
        String real = real(domain, path);
        Path root = packRoot;
        if (real == null || root == null) {
            return null;
        }
        try {
            return Files.readAllBytes(root.resolve(real));
        } catch (IOException ex) {
            LOGGER.warn("Cannot read {}:{}: {}", domain, path, ex.toString());
            return null;
        }
    }

    static void resetForTests() {
        REQUIREMENTS.clear();
        INDEX.clear();
        ALIASES.clear();
        PRESENT.clear();
        packRoot = null;
    }
}
