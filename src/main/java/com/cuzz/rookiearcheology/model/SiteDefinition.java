package com.cuzz.rookiearcheology.model;

import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;

import java.util.List;
import java.util.Set;

public record SiteDefinition(
        String name,
        Key furnitureId,
        Set<Key> tools,
        List<String> stages,
        List<DropDefinition> finalDrops,
        Material breakMaterial,
        String feedback,
        long cooldownTicks
) {
    public SiteDefinition {
        tools = Set.copyOf(tools);
        stages = List.copyOf(stages);
        finalDrops = List.copyOf(finalDrops);
        if (tools.isEmpty()) {
            throw new IllegalArgumentException("Site " + name + " has no tools");
        }
        if (stages.isEmpty()) {
            throw new IllegalArgumentException("Site " + name + " has no stages");
        }
        if (cooldownTicks < 0) {
            throw new IllegalArgumentException("Site " + name + " has a negative cooldown");
        }
    }

    public int stageIndex(String variant) {
        return stages.indexOf(variant);
    }

    public boolean accepts(Key itemId) {
        return itemId != null && tools.contains(itemId);
    }

    public boolean isFinalStage(String variant) {
        return stageIndex(variant) == stages.size() - 1;
    }
}
