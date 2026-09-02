package com.cuzz.rookiearcheology.model;

import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;

public final class ContentDefinitions {
    private ContentDefinitions() { }
    public static boolean ambiguous(RestorationRecipe first, RestorationRecipe second) {
        Set<String> a = new java.util.HashSet<>(), b = new java.util.HashSet<>();
        first.inputs().forEach(i -> a.add(i.item())); second.inputs().forEach(i -> b.add(i.item()));
        return a.equals(b) && (first.tools().isEmpty() || second.tools().isEmpty()
                || first.tools().stream().anyMatch(second.tools()::contains));
    }
    public record WeightedItem(String item, double weight) {
        public WeightedItem {
            if (item == null || item.isBlank() || !Double.isFinite(weight) || weight <= 0)
                throw new IllegalArgumentException("Invalid weighted item");
        }
    }
    public record LootPool(String id, List<WeightedItem> entries) {
        public LootPool {
            entries = List.copyOf(entries);
            double sum = entries.stream().mapToDouble(WeightedItem::weight).sum();
            if (entries.isEmpty() || !Double.isFinite(sum)) throw new IllegalArgumentException("Invalid pool " + id);
        }
        public String choose(RandomGenerator random) {
            double target = random.nextDouble(entries.stream().mapToDouble(WeightedItem::weight).sum());
            for (WeightedItem entry : entries) { target -= entry.weight(); if (target < 0) return entry.item(); }
            return entries.getLast().item();
        }
    }
    public record Ingredient(String item, int amount) {
        public Ingredient {
            if (item == null || item.isBlank() || amount < 1 || amount > 64)
                throw new IllegalArgumentException("Invalid ingredient/reward");
        }
    }
    public record RestorationRecipe(String id, String name, String action, List<Ingredient> inputs,
                                    Set<String> tools, int toolDamage, Ingredient output) {
        public RestorationRecipe {
            inputs = List.copyOf(inputs);
            tools = Set.copyOf(tools);
            if (inputs.isEmpty() || inputs.size() > 2 || toolDamage < 0 || !Set.of("clean", "assemble").contains(action))
                throw new IllegalArgumentException("Invalid recipe " + id);
            if (toolDamage > 0 && tools.isEmpty()) throw new IllegalArgumentException("Recipe damage requires a tool");
        }
    }
    public record Artifact(String id, String name, String item, String exhibitFurniture, Set<String> trackedItems) {
        public Artifact { trackedItems = Set.copyOf(trackedItems); }
    }
    public record Reward(String id, String name, Set<String> requires, List<Ingredient> items) {
        public Reward {
            requires = Set.copyOf(requires);
            items = List.copyOf(items);
            if (requires.isEmpty() || items.isEmpty()) throw new IllegalArgumentException("Empty reward " + id);
        }
    }
}
