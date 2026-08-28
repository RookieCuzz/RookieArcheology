package com.cuzz.rookiearcheology.model;

import net.momirealms.craftengine.core.util.Key;

import java.util.Map;

public record ToggleDefinition(
        String name,
        Key furnitureId,
        Map<String, String> transitions,
        String sound,
        float volume,
        float pitch
) {
    public ToggleDefinition {
        transitions = Map.copyOf(transitions);
        if (transitions.isEmpty()) {
            throw new IllegalArgumentException("Toggle " + name + " has no transitions");
        }
    }
}
