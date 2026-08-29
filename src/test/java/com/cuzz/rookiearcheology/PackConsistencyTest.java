package com.cuzz.rookiearcheology;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
        Map<String, Object> sites = section(config, "sites");
        Map<String, Object> toggles = section(config, "toggles");

        assertEquals(70, items.size(), "migrated item count");
        assertEquals(35, furniture.size(), "placeable furniture count");
        assertEquals(8, sites.size(), "archaeology site count");
        assertEquals(2, toggles.size(), "toggle count");
        assertEquals(10, number(section(config, "settings").get("default-cooldown-ticks")).intValue());

        for (Map.Entry<String, Object> siteEntry : sites.entrySet()) {
            Map<String, Object> site = map(siteEntry.getValue(), "site " + siteEntry.getKey());
            String furnitureId = string(site.get("furniture"));
            assertTrue(furniture.containsKey(furnitureId), "Missing furniture " + furnitureId);

            Map<String, Object> variants = section(section(furniture, furnitureId), "variants");
            for (Object stage : list(site.get("stages"), "stages")) {
                assertTrue(variants.containsKey(string(stage)), furnitureId + " is missing stage " + stage);
            }
            for (Object tool : list(site.get("tools"), "tools")) {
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
        Map<String, Object> site = section(section(config, "sites"), "shell-fossil-stone");
        List<String> expectedStages = new ArrayList<>();
        expectedStages.add("ground");
        for (int stage = 1; stage <= 15; stage++) {
            expectedStages.add("stage_" + stage);
        }
        assertEquals(expectedStages, list(site.get("stages"), "stages").stream().map(PackConsistencyTest::string).toList());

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
        assertEquals(35, placeableItems);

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
