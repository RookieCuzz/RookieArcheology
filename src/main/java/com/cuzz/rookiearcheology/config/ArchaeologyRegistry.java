package com.cuzz.rookiearcheology.config;

import com.cuzz.rookiearcheology.model.DropDefinition;
import com.cuzz.rookiearcheology.model.FeedbackDefinition;
import com.cuzz.rookiearcheology.model.SiteDefinition;
import com.cuzz.rookiearcheology.model.ToggleDefinition;
import com.cuzz.rookiearcheology.model.ValidationSummary;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.core.entity.furniture.FurnitureDefinition;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

public final class ArchaeologyRegistry {
    private final Plugin plugin;
    private final Logger logger;
    private Map<Key, SiteDefinition> sites = Map.of();
    private Map<Key, ToggleDefinition> toggles = Map.of();
    private Map<String, FeedbackDefinition> feedback = Map.of();
    private Set<Key> invalidSites = Set.of();
    private Set<Key> invalidToggles = Set.of();
    private long defaultCooldownTicks;
    private double debugRayDistance;
    private String wrongToolMessage;
    private String cooldownMessage;
    private String progressMessage;
    private String completeMessage;
    private String dismantleMessage;

    public ArchaeologyRegistry(Plugin plugin) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
    }

    public void load(FileConfiguration config) {
        ConfigurationSection settings = requireSection(config, "settings");
        this.defaultCooldownTicks = settings.getLong("default-cooldown-ticks", 10L);
        this.debugRayDistance = settings.getDouble("debug-ray-distance", 6.0D);
        this.wrongToolMessage = settings.getString("wrong-tool-message", "<!i><red>需要工具：<white>{tools}");
        this.cooldownMessage = settings.getString("cooldown-message", "<!i><gray>请稍候 <white>{ticks}</white> tick");
        this.progressMessage = settings.getString("progress-message", "<!i><gold>考古进度 <white>{current}/{total}");
        this.completeMessage = settings.getString("complete-message", "<!i><green>考古完成！");
        this.dismantleMessage = settings.getString("dismantle-message", "<!i><yellow>已拆除考古点");

        Map<String, FeedbackDefinition> loadedFeedback = new LinkedHashMap<>();
        ConfigurationSection feedbackSection = requireSection(config, "feedback");
        for (String name : feedbackSection.getKeys(false)) {
            ConfigurationSection section = requireSection(feedbackSection, name);
            Material particleMaterial = parseMaterial(section.getString("particle-material", "SAND"), "feedback." + name + ".particle-material");
            loadedFeedback.put(name, new FeedbackDefinition(
                    name,
                    section.getString("sound", "minecraft:block.sand.hit"),
                    (float) section.getDouble("volume", 1.0D),
                    (float) section.getDouble("pitch", 1.0D),
                    section.getString("particle", "BLOCK"),
                    particleMaterial,
                    section.getInt("particle-count", 8),
                    section.getDouble("offset", 0.25D),
                    section.getDouble("extra", 0.01D)
            ));
        }

        Map<Key, SiteDefinition> loadedSites = new LinkedHashMap<>();
        ConfigurationSection sitesSection = requireSection(config, "sites");
        for (String name : sitesSection.getKeys(false)) {
            ConfigurationSection section = requireSection(sitesSection, name);
            Key furnitureId = parseKey(requireString(section, "furniture"));
            Set<Key> tools = new HashSet<>();
            for (String tool : section.getStringList("tools")) {
                tools.add(parseKey(tool));
            }
            List<String> stages = section.getStringList("stages");
            List<DropDefinition> drops = parseDrops(section, name);
            Material breakMaterial = parseMaterial(requireString(section, "break-material"), "sites." + name + ".break-material");
            String feedbackName = section.getString("feedback", "sand");
            if (!loadedFeedback.containsKey(feedbackName)) {
                throw new IllegalArgumentException("Unknown feedback profile '" + feedbackName + "' for site " + name);
            }
            SiteDefinition definition = new SiteDefinition(
                    name,
                    furnitureId,
                    tools,
                    stages,
                    drops,
                    breakMaterial,
                    feedbackName,
                    section.getLong("cooldown-ticks", defaultCooldownTicks)
            );
            if (loadedSites.put(furnitureId, definition) != null) {
                throw new IllegalArgumentException("Duplicate site furniture id " + furnitureId);
            }
        }

        Map<Key, ToggleDefinition> loadedToggles = new LinkedHashMap<>();
        ConfigurationSection togglesSection = requireSection(config, "toggles");
        for (String name : togglesSection.getKeys(false)) {
            ConfigurationSection section = requireSection(togglesSection, name);
            Key furnitureId = parseKey(requireString(section, "furniture"));
            ConfigurationSection transitionsSection = requireSection(section, "transitions");
            Map<String, String> transitions = new LinkedHashMap<>();
            for (String source : transitionsSection.getKeys(false)) {
                transitions.put(source, requireString(transitionsSection, source));
            }
            ToggleDefinition definition = new ToggleDefinition(
                    name,
                    furnitureId,
                    transitions,
                    section.getString("sound", "minecraft:block.lever.click"),
                    (float) section.getDouble("volume", 0.8D),
                    (float) section.getDouble("pitch", 1.0D)
            );
            if (loadedToggles.put(furnitureId, definition) != null) {
                throw new IllegalArgumentException("Duplicate toggle furniture id " + furnitureId);
            }
        }

        this.feedback = Collections.unmodifiableMap(loadedFeedback);
        this.sites = Collections.unmodifiableMap(loadedSites);
        this.toggles = Collections.unmodifiableMap(loadedToggles);
        this.invalidSites = Set.of();
        this.invalidToggles = Set.of();
    }

    public ValidationSummary validateAgainstCraftEngine() {
        int errors = 0;
        int warnings = 0;
        Set<Key> badSites = new HashSet<>();
        Set<Key> badToggles = new HashSet<>();

        if (CraftEngineFurniture.loadedFurniture().isEmpty() || CraftEngineItems.loadedItems().isEmpty()) {
            logger.info("CraftEngine content is not loaded yet; validation will run after CraftEngineReloadEvent.");
            return new ValidationSummary(sites.size(), toggles.size(), 0, 1);
        }

        for (SiteDefinition site : sites.values()) {
            FurnitureDefinition furniture = CraftEngineFurniture.byId(site.furnitureId());
            if (furniture == null) {
                logger.severe("Missing CraftEngine furniture: " + site.furnitureId());
                badSites.add(site.furnitureId());
                errors++;
                continue;
            }
            for (String variant : site.stages()) {
                if (furniture.getVariant(variant) == null) {
                    logger.severe("Furniture " + site.furnitureId() + " is missing variant " + variant);
                    badSites.add(site.furnitureId());
                    errors++;
                }
            }
            for (Key tool : site.tools()) {
                if (CraftEngineItems.byId(tool) == null) {
                    logger.severe("Site " + site.name() + " references missing tool " + tool);
                    badSites.add(site.furnitureId());
                    errors++;
                }
            }
            for (DropDefinition drop : site.finalDrops()) {
                if (CraftEngineItems.byId(drop.itemId()) == null) {
                    logger.severe("Site " + site.name() + " references missing drop " + drop.itemId());
                    badSites.add(site.furnitureId());
                    errors++;
                }
            }
        }

        for (ToggleDefinition toggle : toggles.values()) {
            FurnitureDefinition furniture = CraftEngineFurniture.byId(toggle.furnitureId());
            if (furniture == null) {
                logger.severe("Missing CraftEngine toggle furniture: " + toggle.furnitureId());
                badToggles.add(toggle.furnitureId());
                errors++;
                continue;
            }
            for (Map.Entry<String, String> transition : toggle.transitions().entrySet()) {
                if (furniture.getVariant(transition.getKey()) == null || furniture.getVariant(transition.getValue()) == null) {
                    logger.severe("Toggle " + toggle.name() + " has an invalid transition " + transition.getKey() + " -> " + transition.getValue());
                    badToggles.add(toggle.furnitureId());
                    errors++;
                }
            }
        }

        this.invalidSites = Set.copyOf(badSites);
        this.invalidToggles = Set.copyOf(badToggles);
        if (errors == 0) {
            logger.info("Validated " + sites.size() + " archaeology sites and " + toggles.size() + " toggles against CraftEngine.");
        }
        return new ValidationSummary(sites.size(), toggles.size(), errors, warnings);
    }

    public SiteDefinition site(Key furnitureId) {
        return invalidSites.contains(furnitureId) ? null : sites.get(furnitureId);
    }

    public ToggleDefinition toggle(Key furnitureId) {
        return invalidToggles.contains(furnitureId) ? null : toggles.get(furnitureId);
    }

    public FeedbackDefinition feedback(String name) {
        return feedback.get(name);
    }

    public int siteCount() {
        return sites.size();
    }

    public int toggleCount() {
        return toggles.size();
    }

    public double debugRayDistance() {
        return debugRayDistance;
    }

    public String wrongToolMessage() {
        return wrongToolMessage;
    }

    public String cooldownMessage() {
        return cooldownMessage;
    }

    public String progressMessage() {
        return progressMessage;
    }

    public String completeMessage() {
        return completeMessage;
    }

    public String dismantleMessage() {
        return dismantleMessage;
    }

    private List<DropDefinition> parseDrops(ConfigurationSection section, String siteName) {
        List<DropDefinition> drops = new ArrayList<>();
        for (Map<?, ?> raw : section.getMapList("final-drops")) {
            Object item = raw.get("item");
            if (item == null) {
                throw new IllegalArgumentException("Site " + siteName + " has a drop without an item id");
            }
            Object amountValue = raw.containsKey("amount") ? raw.get("amount") : 1;
            Object chanceValue = raw.containsKey("chance") ? raw.get("chance") : 1.0D;
            int amount = asInt(amountValue, "amount", siteName);
            double chance = asDouble(chanceValue, "chance", siteName);
            drops.add(new DropDefinition(parseKey(String.valueOf(item)), amount, chance));
        }
        return drops;
    }

    private static int asInt(Object value, String field, String siteName) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid " + field + " for site " + siteName, exception);
        }
    }

    private static double asDouble(Object value, String field, String siteName) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid " + field + " for site " + siteName, exception);
        }
    }

    private static ConfigurationSection requireSection(ConfigurationSection parent, String path) {
        ConfigurationSection section = parent.getConfigurationSection(path);
        if (section == null) {
            throw new IllegalArgumentException("Missing configuration section " + parent.getCurrentPath() + "." + path);
        }
        return section;
    }

    private static String requireString(ConfigurationSection section, String path) {
        String value = section.getString(path);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing configuration value " + section.getCurrentPath() + "." + path);
        }
        return value;
    }

    private static Key parseKey(String value) {
        return Key.of(value.toLowerCase(Locale.ROOT));
    }

    private static Material parseMaterial(String value, String path) {
        Material material = Material.matchMaterial(value);
        if (material == null || !material.isItem()) {
            throw new IllegalArgumentException("Invalid item material '" + value + "' at " + path);
        }
        return material;
    }
}
