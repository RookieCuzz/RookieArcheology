package com.cuzz.rookiearcheology;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.cuzz.rookiearcheology.model.ContentDefinitions;
import com.cuzz.rookiearcheology.model.ContentDefinitions.Ingredient;
import com.cuzz.rookiearcheology.model.ContentDefinitions.LootPool;
import com.cuzz.rookiearcheology.model.ContentDefinitions.RestorationRecipe;
import com.cuzz.rookiearcheology.model.ContentDefinitions.WeightedItem;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PackConsistencyTest {
    private static final Path ROOT = Path.of(System.getProperty("user.dir"));
    private static final Path PACK = ROOT.resolve("craftengine-pack");

    @Test
    void toolsUseDurableVanillaCarriersAndExpectedDurability() throws IOException {
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");
        Map<String, ToolExpectation> expected = Map.of(
                "elitefantasy:archeology_pickaxe", new ToolExpectation("iron_pickaxe", 512),
                "elitefantasy:copper_shovel", new ToolExpectation("iron_shovel", 256),
                "elitefantasy:big_brush", new ToolExpectation("brush", 256),
                "elitefantasy:brush_bone", new ToolExpectation("brush", 128)
        );

        expected.forEach((id, tool) -> {
            Map<String, Object> item = section(items, id);
            assertEquals(tool.material(), item.get("material"), id + " carrier material");
            assertEquals(tool.maxDamage(), number(section(item, "data").get("max_damage")).intValue(), id + " durability");
        });
    }

    @Test
    void gameplayReferencesOnlyExistingCraftEngineContent() throws IOException {
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");
        Map<String, Object> furniture = section(loadYaml("craftengine-pack/configuration/furniture/content.yml"), "furniture");
        Map<String, Object> config = loadYaml("src/main/resources/config.yml");
        Map<String, Object> sites = section(config, "large-sites");
        Map<String, Object> toggles = section(config, "toggles");

        assertEquals(70, items.size(), "migrated item count");
        assertEquals(35, furniture.size(), "placeable furniture count");
        assertEquals(3, sites.size(), "large archaeology site count");
        assertEquals(2, toggles.size(), "toggle count");
        assertEquals(10, number(section(config, "settings").get("default-cooldown-ticks")).intValue());

        for (Map.Entry<String, Object> siteEntry : sites.entrySet()) {
            Map<String, Object> site = map(siteEntry.getValue(), "site " + siteEntry.getKey());
            String furnitureId = string(site.get("furniture"));
            assertTrue(furniture.containsKey(furnitureId), "Missing furniture " + furnitureId);

            Map<String, Object> variants = section(section(furniture, furnitureId), "variants");
            for (Object stage : list(site.get("stages"), "stages")) {
                Map<String, Object> phase = map(stage, "phase");
                assertTrue(variants.containsKey(string(phase.get("variant"))), furnitureId + " is missing stage " + stage);
                assertTrue(number(phase.get("hits")).intValue() >= 1);
                for (Object tool : list(phase.get("tools"), "tools"))
                    assertTrue(items.containsKey(string(tool)), "Missing tool " + tool);
            }
            for (Object rawDrop : list(site.get("final-drops"), "final-drops")) {
                Map<String, Object> drop = map(rawDrop, "drop");
                assertTrue(items.containsKey(string(drop.get("item"))), "Missing final drop " + drop.get("item"));
                assertTrue(number(drop.get("amount")).intValue() >= 1);
                double chance = number(drop.get("chance")).doubleValue();
                assertTrue(chance >= 0.0D && chance <= 1.0D);
            }
        }

        for (Map.Entry<String, Object> toggleEntry : toggles.entrySet()) {
            Map<String, Object> toggle = map(toggleEntry.getValue(), "toggle " + toggleEntry.getKey());
            String furnitureId = string(toggle.get("furniture"));
            Map<String, Object> variants = section(section(furniture, furnitureId), "variants");
            section(toggle, "transitions").forEach((from, to) -> {
                assertTrue(variants.containsKey(from), furnitureId + " is missing toggle source " + from);
                assertTrue(variants.containsKey(string(to)), furnitureId + " is missing toggle target " + to);
            });
        }
    }

    @Test
    void stoneShellUsesAllSixteenStagesInOrder() throws IOException {
        Map<String, Object> config = loadYaml("src/main/resources/config.yml");
        Map<String, Object> site = section(section(config, "large-sites"), "shell-fossil-stone");
        List<String> expectedStages = new ArrayList<>();
        expectedStages.add("ground");
        for (int stage = 1; stage <= 15; stage++) {
            expectedStages.add("stage_" + stage);
        }
        assertEquals(expectedStages, list(site.get("stages"), "stages").stream().map(s -> string(map(s, "phase").get("variant"))).toList());
        for (int i = 0; i < 16; i++) {
            Map<String, Object> phase = map(list(site.get("stages"), "stages").get(i), "phase");
            String tool = i < 12 ? "archeology_pickaxe" : i < 15 ? "big_brush" : "brush_bone";
            assertEquals(List.of("elitefantasy:" + tool), list(phase.get("tools"), "tools"));
        }

        Map<String, Object> furniture = section(loadYaml("craftengine-pack/configuration/furniture/content.yml"), "furniture");
        Map<String, Object> variants = section(section(furniture, "elitefantasy:fossil_shell_stone_0"), "variants");
        for (int index = 0; index < expectedStages.size(); index++) {
            Map<String, Object> variant = section(variants, expectedStages.get(index));
            Map<String, Object> element = map(list(variant.get("elements"), "elements").getFirst(), "element");
            assertEquals("elitefantasy:fossil_shell_stone_" + index, element.get("item"));
        }
    }

    @Test
    void everyFurnitureElementAndPlacementBehaviorReferencesAnItem() throws IOException {
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");
        Map<String, Object> furniture = section(loadYaml("craftengine-pack/configuration/furniture/content.yml"), "furniture");
        int placeableItems = 0;

        for (Map.Entry<String, Object> itemEntry : items.entrySet()) {
            Map<String, Object> item = map(itemEntry.getValue(), "item " + itemEntry.getKey());
            Object rawBehavior = item.get("behavior");
            if (rawBehavior == null) {
                continue;
            }
            placeableItems++;
            Map<String, Object> behavior = map(rawBehavior, "behavior");
            assertEquals("furniture_item", behavior.get("type"));
            assertTrue(furniture.containsKey(string(behavior.get("furniture"))), "Unknown placement furniture");
        }
        assertEquals(30, placeableItems);

        for (Map.Entry<String, Object> furnitureEntry : furniture.entrySet()) {
            Map<String, Object> definition = map(furnitureEntry.getValue(), "furniture " + furnitureEntry.getKey());
            assertTrue(items.containsKey(string(section(definition, "settings").get("item"))));
            for (Object rawVariant : section(definition, "variants").values()) {
                Map<String, Object> variant = map(rawVariant, "variant");
                for (Object rawElement : list(variant.get("elements"), "elements")) {
                    String itemId = string(map(rawElement, "element").get("item"));
                    assertTrue(items.containsKey(itemId), furnitureEntry.getKey() + " references missing element item " + itemId);
                }
                assertFalse(list(variant.get("hitboxes"), "hitboxes").isEmpty(), furnitureEntry.getKey() + " needs a hitbox");
            }
        }
    }

    @Test
    void archaeologySandAndStoneSnapToVanillaBlockRotations() throws IOException {
        Set<String> blockAlignedFurniture = Set.of(
                "elitefantasy:dinosaur_fosil_sand_0",
                "elitefantasy:mob_fosil_sand_1",
                "elitefantasy:fossil_shell_stone_0"
        );
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");

        for (String itemId : blockAlignedFurniture) {
            Map<String, Object> behavior = section(section(items, itemId), "behavior");
            Map<String, Object> groundRule = section(section(behavior, "rules"), "ground");
            assertEquals("four", groundRule.get("rotation"),
                    itemId + " must snap to 90-degree vanilla block axes");
            assertEquals("center", groundRule.get("alignment"));
        }
    }

    @Test
    void furnitureDisplaysAndHitboxesShareTheSameUntransformedAnchor() throws IOException {
        Map<String, Object> furniture = section(loadYaml("craftengine-pack/configuration/furniture/content.yml"), "furniture");

        for (Map.Entry<String, Object> furnitureEntry : furniture.entrySet()) {
            for (Object rawVariant : section(map(furnitureEntry.getValue(), "furniture"), "variants").values()) {
                Map<String, Object> variant = map(rawVariant, "variant");
                Map<String, Object> element = map(list(variant.get("elements"), "elements").getFirst(), "element");
                assertEquals("item_display", element.get("type"));
                assertEquals("0,0.5,0", element.get("position"));
                assertFalse(element.containsKey("display_transform"),
                        furnitureEntry.getKey() + " must not apply legacy Oraxen fixed transforms");

                Map<String, Object> hitbox = map(list(variant.get("hitboxes"), "hitboxes").getFirst(), "hitbox");
                assertEquals("0,0,0", hitbox.get("position"));
                if ("shulker".equals(hitbox.get("type"))) {
                    assertEquals(1, number(hitbox.get("scale")).intValue());
                    assertEquals(0, number(hitbox.get("peek")).intValue());
                } else {
                    assertEquals("interaction", hitbox.get("type"));
                    assertEquals(1, number(hitbox.get("width")).intValue());
                    assertEquals(1, number(hitbox.get("height")).intValue());
                }
            }
        }
    }

    @Test
    void everyConfiguredModelAndEliteFantasyTextureExists() throws IOException {
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");
        Path assets = PACK.resolve("resourcepack/assets");

        for (Map.Entry<String, Object> itemEntry : items.entrySet()) {
            Map<String, Object> item = map(itemEntry.getValue(), "item " + itemEntry.getKey());
            Map<String, Object> model = map(item.get("model"), "model");
            assertEquals("minecraft:model", model.get("type"));
            Path modelFile = resourceFile(assets, string(model.get("path")), "models", ".json");
            assertTrue(Files.isRegularFile(modelFile), itemEntry.getKey() + " model missing: " + modelFile);
        }

        Path modelRoot = assets.resolve("elitefantasy/models");
        try (Stream<Path> paths = Files.walk(modelRoot)) {
            List<Path> models = paths.filter(path -> path.toString().endsWith(".json")).toList();
            assertEquals(65, models.size());
            for (Path modelFile : models) {
                JsonObject model = JsonParser.parseString(Files.readString(modelFile, StandardCharsets.UTF_8)).getAsJsonObject();
                if (model.has("parent")) {
                    assertResourceExistsWhenCustom(assets, model.get("parent").getAsString(), "models", ".json", modelFile);
                }
                if (!model.has("textures")) {
                    continue;
                }
                for (JsonElement texture : model.getAsJsonObject("textures").asMap().values()) {
                    String reference = texture.getAsString();
                    if (!reference.startsWith("#")) {
                        assertResourceExistsWhenCustom(assets, reference, "textures", ".png", modelFile);
                    }
                }
            }
        }
    }

    @Test
    void packIsCraftEngineOnlyAndPluginDeclaresHardDependency() throws IOException {
        String itemYaml = Files.readString(ROOT.resolve("craftengine-pack/configuration/items/content.yml"), StandardCharsets.UTF_8);
        String furnitureYaml = Files.readString(ROOT.resolve("craftengine-pack/configuration/furniture/content.yml"), StandardCharsets.UTF_8);
        for (String legacyField : List.of("model_id", "generate_model", "Pack:", "Mechanics:")) {
            assertFalse(itemYaml.contains(legacyField), "Legacy field leaked into items: " + legacyField);
            assertFalse(furnitureYaml.contains(legacyField), "Legacy field leaked into furniture: " + legacyField);
        }
        assertFalse(furnitureYaml.contains("template:"), "The standalone pack must not depend on external CE templates");

        Map<String, Object> plugin = loadYaml("src/main/resources/plugin.yml");
        assertEquals("com.cuzz.rookiearcheology.RookieArcheologyPlugin", plugin.get("main"));
        assertEquals(List.of("CraftEngine"), list(plugin.get("depend"), "depend"));
        assertFalse(plugin.containsKey("softdepend"));

        Map<String, Object> pack = loadYaml("craftengine-pack/pack.yml");
        assertEquals("elitefantasy", pack.get("namespace"));
        assertEquals(Boolean.TRUE, pack.get("enable"));
    }

    @Test
    void freshInstallHasNoMigrationOrCleanupSurface() throws IOException {
        String pluginYml = Files.readString(ROOT.resolve("src/main/resources/plugin.yml"), StandardCharsets.UTF_8);
        String pluginMain = Files.readString(ROOT.resolve("src/main/java/com/cuzz/rookiearcheology/RookieArcheologyPlugin.java"), StandardCharsets.UTF_8);
        String command = Files.readString(ROOT.resolve("src/main/java/com/cuzz/rookiearcheology/command/RookieCommand.java"), StandardCharsets.UTF_8);

        assertFalse(pluginYml.contains("legacy"));
        assertFalse(pluginMain.contains("config-v0.1"));
        assertFalse(pluginMain.contains("LegacyCleanupService"));
        assertFalse(command.contains("\"legacy\""));
        assertFalse(Files.exists(ROOT.resolve("src/main/java/com/cuzz/rookiearcheology/service/LegacyCleanupService.java")));
        assertFalse(Files.exists(ROOT.resolve("src/main/java/com/cuzz/rookiearcheology/storage/EntityRegionIndex.java")));
        assertFalse(Files.exists(ROOT.resolve("UPGRADING.md")));
    }

    @Test
    void retiredSitesCannotBePlacedButTheirModelItemsRemain() throws IOException {
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");
        Map<String, Object> furniture = section(loadYaml("craftengine-pack/configuration/furniture/content.yml"), "furniture");
        for (String suffix : List.of("fish_destroyed_sand_1", "fish_destroyed_sand_6", "fossil_shell_sand_0", "fish_destroyed_2", "fish_destroyed_3")) {
            String id = "elitefantasy:" + suffix;
            assertTrue(items.containsKey(id));
            assertFalse(section(items, id).containsKey("behavior"));
            assertFalse(furniture.containsKey(id));
        }
    }

    @Test
    void museumFurnitureHasNoLootOrPlaceableItem() throws IOException {
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");
        Map<String, Object> furniture = section(loadYaml("craftengine-pack/configuration/furniture/content.yml"), "furniture");
        Map<String, Object> config = loadYaml("src/main/resources/config.yml");
        Map<String, Object> artifacts = section(config, "artifacts");
        assertEquals(5, artifacts.size());
        for (Object raw : artifacts.values()) {
            Map<String, Object> artifact = map(raw, "artifact");
            String id = string(artifact.get("exhibit-furniture"));
            assertTrue(items.containsKey(string(artifact.get("item"))));
            assertFalse(items.containsKey(id));
            assertEquals(List.of(), list(section(section(furniture, id), "loot").get("pools"), "pools"));
        }
        assertEquals(3, section(config, "restoration-recipes").size());
        assertEquals(6, section(config, "rewards").size());
        assertEquals(5, section(config, "native-pools").size());
        assertEquals(2, number(config.get("config-version")).intValue());
    }

    @Test
    void defaultNativePoolsMatchDocumentedWeightsAndExistingUncleanItems() throws IOException {
        Map<String, Object> pools = section(loadYaml("src/main/resources/config.yml"), "native-pools");
        Map<String, Object> items = section(loadYaml("craftengine-pack/configuration/items/content.yml"), "items");
        String first = "elitefantasy:fish_destroyed_2", second = "elitefantasy:fish_destroyed_3";
        String shell = "elitefantasy:fossil_shell_1";
        Map<String, Map<String, Integer>> expected = Map.of(
                "fish", Map.of(first, 1, second, 1),
                "shell", Map.of(shell, 1),
                "riverbank", Map.of(first, 4, second, 4, shell, 2),
                "beach", Map.of(first, 1, second, 1, shell, 8),
                "mixed", Map.of(first, 1, second, 1, shell, 1));
        assertEquals(expected.keySet(), pools.keySet());
        for (String poolId : expected.keySet()) {
            Map<String, Integer> actual = new LinkedHashMap<>();
            for (Object raw : list(section(pools, poolId).get("entries"), "entries")) {
                Map<String, Object> entry = map(raw, "weighted entry");
                assertEquals(Set.of("item", "weight"), entry.keySet(), "Native loot must not add amount/chance fields");
                String item = string(entry.get("item"));
                assertTrue(items.containsKey(item), "Unknown CE item " + item);
                double weight = number(entry.get("weight")).doubleValue();
                assertTrue(Double.isFinite(weight) && weight > 0);
                assertFalse(actual.containsKey(item), "Repeated weighted item in " + poolId);
                actual.put(item, number(entry.get("weight")).intValue());
            }
            assertEquals(expected.get(poolId), actual, poolId);
        }
    }

    @Test
    void defaultWeightedPoolsSelectExactlyOneItemAtEveryIntervalBoundary() throws IOException {
        Map<String, Object> pools = section(loadYaml("src/main/resources/config.yml"), "native-pools");
        for (String poolId : pools.keySet()) {
            List<WeightedItem> entries = list(section(pools, poolId).get("entries"), "entries").stream()
                    .map(raw -> map(raw, "weighted entry"))
                    .map(entry -> new WeightedItem(string(entry.get("item")), number(entry.get("weight")).doubleValue())).toList();
            LootPool pool = new LootPool(poolId, entries);
            double total = entries.stream().mapToDouble(WeightedItem::weight).sum();
            double from = 0;
            for (WeightedItem entry : entries) {
                for (double target : new double[]{from, from + entry.weight() / 2, Math.nextDown(from + entry.weight())}) {
                    assertEquals(entry.item(), pool.choose(new Random(0) {
                        @Override public double nextDouble(double bound) {
                            assertEquals(total, bound);
                            return target;
                        }
                    }), poolId + " weighted boundary " + target);
                }
                from += entry.weight();
            }
        }
    }

    @Test
    void defaultRestorationKeepsTheCompleteFishCraftingChainUnambiguous() throws IOException {
        Map<String, Object> definitions = section(loadYaml("src/main/resources/config.yml"), "restoration-recipes");
        Map<String, RestorationRecipe> recipes = new LinkedHashMap<>();
        for (String id : definitions.keySet()) {
            Map<String, Object> definition = section(definitions, id);
            List<Ingredient> inputs = list(definition.get("inputs"), "inputs").stream().map(raw -> map(raw, "input"))
                    .map(input -> new Ingredient(string(input.get("item")), number(input.get("amount")).intValue())).toList();
            Map<String, Object> output = section(definition, "output");
            recipes.put(id, new RestorationRecipe(id, string(definition.get("name")), string(definition.get("action")),
                    inputs, Set.copyOf(list(definition.get("tools"), "tools").stream().map(PackConsistencyTest::string).toList()),
                    number(definition.get("tool-damage")).intValue(), new Ingredient(string(output.get("item")), number(output.get("amount")).intValue())));
        }
        assertEquals(Set.of("clean-fish-one", "clean-fish-two", "assemble-fish"), recipes.keySet());
        for (String id : List.of("clean-fish-one", "clean-fish-two")) {
            RestorationRecipe recipe = recipes.get(id);
            String suffix = id.equals("clean-fish-one") ? "2" : "3";
            assertEquals("clean", recipe.action());
            assertEquals(List.of(new Ingredient("elitefantasy:fish_destroyed_" + suffix, 1)), recipe.inputs());
            assertEquals(Set.of("elitefantasy:brush_bone"), recipe.tools());
            assertEquals(1, recipe.toolDamage());
            assertEquals(new Ingredient("elitefantasy:fish_clean_" + suffix, 1), recipe.output());
        }
        RestorationRecipe assembly = recipes.get("assemble-fish");
        assertEquals("assemble", assembly.action());
        assertEquals(Set.of(recipes.get("clean-fish-one").output(), recipes.get("clean-fish-two").output()), Set.copyOf(assembly.inputs()));
        assertTrue(assembly.tools().isEmpty());
        assertEquals(0, assembly.toolDamage());
        assertEquals(new Ingredient("elitefantasy:fish_clean_1", 1), assembly.output());
        List<RestorationRecipe> all = List.copyOf(recipes.values());
        for (int i = 0; i < all.size(); i++) for (int j = i + 1; j < all.size(); j++)
            assertFalse(ContentDefinitions.ambiguous(all.get(i), all.get(j)));
    }

    @Test
    void defaultRewardsPreserveStableIdsAndOriginalPayouts() throws IOException {
        Map<String, Object> rewards = section(loadYaml("src/main/resources/config.yml"), "rewards");
        Set<String> artifactIds = Set.of("fish", "dinosaur", "mob", "shell_sand", "shell_stone");
        assertEquals(Set.of("first_fish", "first_dinosaur", "first_mob", "first_shell_sand", "first_shell_stone", "series_vol1"), rewards.keySet());
        for (String artifact : artifactIds) {
            Map<String, Object> reward = section(rewards, "first_" + artifact);
            assertEquals(List.of(artifact), list(reward.get("requires"), "requires"));
            assertEquals(List.of(Map.of("item", "minecraft:emerald", "amount", 4)), list(reward.get("items"), "items"));
        }
        Map<String, Object> series = section(rewards, "series_vol1");
        assertEquals(artifactIds, Set.copyOf(list(series.get("requires"), "requires")));
        assertEquals(List.of(Map.of("item", "minecraft:emerald", "amount", 8),
                Map.of("item", "elitefantasy:archeology_pickaxe", "amount", 1)), list(series.get("items"), "items"));
    }

    @Test
    void addedPresetsDoNotChangeDefaultLargeFossilHitsToolsOrCooldownInheritance() throws IOException {
        Map<String, Object> config = loadYaml("src/main/resources/config.yml");
        Map<String, Object> sites = section(config, "large-sites");
        assertEquals(10, number(section(config, "settings").get("default-cooldown-ticks")).intValue());
        for (String siteId : sites.keySet()) {
            Map<String, Object> site = section(sites, siteId);
            assertFalse(site.containsKey("cooldown-ticks"), "Default sites should inherit the global cooldown");
            for (Object raw : list(site.get("stages"), "stages"))
                assertEquals(1, number(map(raw, "stage").get("hits")).intValue());
        }
        for (String siteId : List.of("dinosaur-fossil", "mob-fossil")) {
            List<Object> stages = list(section(sites, siteId).get("stages"), "stages");
            assertEquals(3, stages.size());
            for (int index = 0; index < stages.size(); index++)
                assertEquals(List.of("elitefantasy:" + List.of("copper_shovel", "big_brush", "brush_bone").get(index)),
                        list(map(stages.get(index), "stage").get("tools"), "tools"));
        }
    }

    private static void assertResourceExistsWhenCustom(
            Path assets,
            String reference,
            String kind,
            String extension,
            Path source
    ) {
        if (!reference.startsWith("elitefantasy:")) {
            return;
        }
        Path target = resourceFile(assets, reference, kind, extension);
        assertTrue(Files.isRegularFile(target), source + " references missing resource " + reference);
    }

    private static Path resourceFile(Path assets, String id, String kind, String extension) {
        int separator = id.indexOf(':');
        assertTrue(separator > 0, "Resource must be namespaced: " + id);
        String namespace = id.substring(0, separator);
        String path = id.substring(separator + 1);
        return assets.resolve(namespace).resolve(kind).resolve(path.replace('/', java.io.File.separatorChar) + extension);
    }

    private static Map<String, Object> loadYaml(String relativePath) throws IOException {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Yaml yaml = new Yaml(new SafeConstructor(options));
        try (Reader reader = Files.newBufferedReader(ROOT.resolve(relativePath), StandardCharsets.UTF_8)) {
            Object value = yaml.load(reader);
            assertNotNull(value, relativePath + " is empty");
            return map(value, relativePath);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value, String description) {
        assertTrue(value instanceof Map<?, ?>, description + " must be a map");
        Map<String, Object> result = new LinkedHashMap<>();
        ((Map<?, ?>) value).forEach((key, entryValue) -> result.put(String.valueOf(key), entryValue));
        return result;
    }

    private static Map<String, Object> section(Map<String, Object> parent, String key) {
        assertTrue(parent.containsKey(key), "Missing section " + key);
        return map(parent.get(key), key);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value, String description) {
        assertTrue(value instanceof List<?>, description + " must be a list");
        return (List<Object>) value;
    }

    private static String string(Object value) {
        assertNotNull(value);
        return String.valueOf(value);
    }

    private static Number number(Object value) {
        assertTrue(value instanceof Number, value + " must be numeric");
        return (Number) value;
    }

    private record ToolExpectation(String material, int maxDamage) {
    }
}
