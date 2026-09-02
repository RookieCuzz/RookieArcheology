package com.cuzz.rookiearcheology.model;

import net.momirealms.craftengine.core.util.Key;
import java.util.Set;

public record StageDefinition(String variant, Set<Key> tools, int hits) {
    public StageDefinition {
        tools = Set.copyOf(tools);
        if (variant == null || variant.isBlank() || tools.isEmpty() || hits < 1 || hits > 10000)
            throw new IllegalArgumentException("A stage needs a variant, tools and 1..10000 hits");
    }
    public boolean accepts(Key tool) { return tool != null && tools.contains(tool); }
}
