package com.cuzz.rookiearcheology.model;

import net.momirealms.craftengine.core.util.Key;

public record DropDefinition(Key itemId, int amount, double chance) {
    public DropDefinition {
        if (amount < 1) {
            throw new IllegalArgumentException("Drop amount must be positive");
        }
        if (!Double.isFinite(chance) || chance < 0.0 || chance > 1.0) {
            throw new IllegalArgumentException("Drop chance must be between 0 and 1");
        }
    }
}
