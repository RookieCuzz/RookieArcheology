package com.cuzz.rookiearcheology.model;

import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

public record SiteDefinition(String name, Key furnitureId, List<StageDefinition> stages,
                             List<DropDefinition> finalDrops, Material breakMaterial,
                             String feedback, long cooldownTicks) {
    public SiteDefinition {
        stages = List.copyOf(stages);
        finalDrops = List.copyOf(finalDrops);
        if (stages.isEmpty() || finalDrops.isEmpty() || cooldownTicks < 1)
            throw new IllegalArgumentException("Invalid stages/drops/cooldown for " + name);
        Set<String> variants = new HashSet<>();
        for (StageDefinition stage : stages)
            if (!variants.add(stage.variant())) throw new IllegalArgumentException("Duplicate variant in " + name);
    }
    public int stageIndex(String variant) {
        for (int i = 0; i < stages.size(); i++) if (stages.get(i).variant().equals(variant)) return i;
        return -1;
    }
    public StageDefinition stage(String variant) {
        int index = stageIndex(variant);
        return index < 0 ? null : stages.get(index);
    }
    public Set<Key> tools() { return stages.stream().flatMap(s -> s.tools().stream()).collect(Collectors.toSet()); }
    public boolean isFinalStage(String variant) { return stageIndex(variant) == stages.size() - 1; }
}
