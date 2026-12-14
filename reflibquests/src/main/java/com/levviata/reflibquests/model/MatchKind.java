/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

/**
 * What the Match value of an Observation or Interaction task names. The order is the order of the selector's List Modes.
 * An entity ID is stored as {@code entity_type} by Interaction and as {@code entity} by Observation; the others use one
 * name in both. {@link #FLUID} exists for Observation only.
 */
public enum MatchKind {
    BLOCK("block", "block", "Block ID", "Block", false),
    BLOCK_ENTITY("block_entity", "block_entity", "Block Entity ID", "Block Entity", false),
    BLOCK_ENTITY_CLASS("block_entity_class", "block_entity_class", "Block Entity Class", "Block Entity Class", false),
    ENTITY("entity_type", "entity", "Entity ID", "Entity", true),
    ENTITY_CLASS("entity_class", "entity_class", "Entity Class", "Entity Class", true),
    /** A liquid, by its registry name in the fluid registry. Observation only: there is nothing to right-click. Kept last. */
    FLUID("fluid", "fluid", "All Fluids", "Fluid", false);

    private final String interaction;
    private final String observation;
    private final String listName;
    private final String label;
    private final boolean entity;

    MatchKind(String interaction, String observation, String listName, String label, boolean entity) {
        this.interaction = interaction;
        this.observation = observation;
        this.listName = listName;
        this.label = label;
        this.entity = entity;
    }

    /** The value stored as {@code interaction_type}. */
    public String interaction() {
        return interaction;
    }

    /** The value stored as {@code observation_type}. */
    public String observation() {
        return observation;
    }

    /** The name of the selector's List Mode. */
    public String listName() {
        return listName;
    }

    /** The short name shown before the Match value. */
    public String label() {
        return label;
    }

    /** Whether the thing is an entity (looked at or right-clicked) rather than a block. */
    public boolean entity() {
        return entity;
    }

    /** Whether only Observation tasks can use this kind. */
    public boolean observationOnly() {
        return this == FLUID;
    }

    /** The kind the Match selector reported or starts on: every kind by its {@link #interaction()} name. */
    @Nullable
    public static MatchKind fromSelector(@Nullable String name) {
        for (MatchKind k : values()) {
            if (k.interaction.equals(name)) {
                return k;
            }
        }
        return null;
    }

    /** Whether the Match value is a Java class name instead of a registry name. */
    public boolean byClass() {
        return this == BLOCK_ENTITY_CLASS || this == ENTITY_CLASS;
    }

    @Nullable
    public static MatchKind fromInteraction(@Nullable String stored) {
        for (MatchKind k : values()) {
            if (!k.observationOnly() && k.interaction.equals(stored)) {
                return k;
            }
        }
        return null;
    }

    @Nullable
    public static MatchKind fromObservation(@Nullable String stored) {
        for (MatchKind k : values()) {
            if (k.observation.equals(stored)) {
                return k;
            }
        }
        return null;
    }

    public static List<String> interactionTypes() {
        return Arrays.stream(values()).filter(k -> !k.observationOnly()).map(MatchKind::interaction).toList();
    }

    public static List<String> observationTypes() {
        return Arrays.stream(values()).map(MatchKind::observation).toList();
    }
}
