package com.cuzz.rookiearcheology.model;

import org.bukkit.Material;

public record FeedbackDefinition(
        String name,
        String sound,
        float volume,
        float pitch,
        String particle,
        Material particleMaterial,
        int particleCount,
        double offset,
        double extra
) {
}
