package com.cuzz.rookiearcheology.config;

import com.cuzz.rookiearcheology.model.*;
import com.cuzz.rookiearcheology.model.ContentDefinitions.*;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import java.util.*;

/** Parse a candidate, validate it, then publish the whole snapshot through adopt(). */
public final class ArchaeologyRegistry {
    private final Plugin plugin;
    private Map<Key, SiteDefinition> sites = Map.of();
    private Map<Key, ToggleDefinition> toggles = Map.of();
    private Map<String, FeedbackDefinition> feedback = Map.of();
    private Map<String, LootPool> pools = Map.of();
    private Map<String, RestorationRecipe> recipes = Map.of();
    private Map<String, Artifact> artifacts = Map.of();
    private Map<String, Reward> rewards = Map.of();
    private ConfigurationSection settings;
    private boolean ready;

    public ArchaeologyRegistry(Plugin plugin) { this.plugin = plugin; }
    public void load(FileConfiguration config) {
        if (config.getInt("config-version") != 2) throw new IllegalArgumentException("config-version must be 2");
        settings = section(config, "settings");
        numbers(settings, "default-cooldown-ticks", "debug-ray-distance");
        if (settings.getLong("default-cooldown-ticks", 10) < 1 || !Double.isFinite(debugRayDistance()) || debugRayDistance() <= 0 || debugRayDistance() > 32)
            throw new IllegalArgumentException("Invalid settings cooldown or ray distance");
        Map<String, FeedbackDefinition> f = new LinkedHashMap<>();
        ConfigurationSection fs = section(config, "feedback");
        for (String id : fs.getKeys(false)) {
            ConfigurationSection s = section(fs, id);
            numbers(s, "volume", "pitch", "particle-count", "offset", "extra");
            Material material = material(s.getString("particle-material", "SAND"));
            if (!material.isBlock()) throw new IllegalArgumentException("Particle material must be a block");
            Particle particle = Particle.valueOf(s.getString("particle", "BLOCK").toUpperCase(Locale.ROOT));
            if (particle.getDataType() != Void.class && particle.getDataType() != BlockData.class)
                throw new IllegalArgumentException("Particle profile must use a block-data or data-free particle: " + id);
            for (String field : List.of("volume", "pitch", "offset", "extra")) {
                double value = s.getDouble(field, field.equals("volume") || field.equals("pitch") ? 1 : .01);
                if (!Double.isFinite(value) || value < 0 || value > 64) throw new IllegalArgumentException("Invalid particle/sound field " + id + "." + field);
            }
            if (s.getInt("particle-count", 8) < 0 || s.getInt("particle-count", 8) > 1000)
                throw new IllegalArgumentException("Particle count must be 0..1000: " + id);
            f.put(id, new FeedbackDefinition(id, s.getString("sound", "minecraft:block.sand.hit"),
                    (float)s.getDouble("volume", 1), (float)s.getDouble("pitch", 1), s.getString("particle", "BLOCK"),
                    material, s.getInt("particle-count", 8), s.getDouble("offset", .25), s.getDouble("extra", .01)));
        }
        Map<Key, SiteDefinition> large = new LinkedHashMap<>();
        ConfigurationSection ss = section(config, "large-sites");
        for (String id : ss.getKeys(false)) {
            ConfigurationSection s = section(ss, id);
            numbers(s, "cooldown-ticks");
            List<StageDefinition> stages = new ArrayList<>();
            for (Map<?, ?> raw : s.getMapList("stages")) {
                ConfigurationSection stage = map(raw);
                numbers(stage, "hits");
                stages.add(new StageDefinition(required(stage, "variant"), keys(stage.getStringList("tools")), stage.getInt("hits", 1)));
            }
            List<DropDefinition> drops = new ArrayList<>();
            for (Map<?, ?> raw : s.getMapList("final-drops")) {
                ConfigurationSection d = map(raw);
                numbers(d, "amount", "chance");
                drops.add(new DropDefinition(key(required(d, "item")), d.getInt("amount", 1), d.getDouble("chance", 1)));
            }
            String profile = s.getString("feedback", "sand");
            if (!f.containsKey(profile)) throw new IllegalArgumentException("Unknown feedback " + profile);
            SiteDefinition definition = new SiteDefinition(id, key(required(s, "furniture")), stages, drops,
                    material(required(s, "break-material")), profile, s.getLong("cooldown-ticks", settings.getLong("default-cooldown-ticks", 10)));
            if (large.put(definition.furnitureId(), definition) != null) throw new IllegalArgumentException("Duplicate furniture site");
        }
        Map<Key, ToggleDefinition> t = new LinkedHashMap<>();
        ConfigurationSection ts = section(config, "toggles");
        for (String id : ts.getKeys(false)) {
            ConfigurationSection s = section(ts, id), transitions = section(s, "transitions");
            numbers(s, "volume", "pitch");
            if (s.getDouble("volume", .8) < 0 || s.getDouble("pitch", 1) < 0) throw new IllegalArgumentException("Negative toggle sound parameter " + id);
            Map<String, String> pairs = new LinkedHashMap<>();
            for (String from : transitions.getKeys(false)) pairs.put(from, required(transitions, from));
            Key furniture = key(required(s, "furniture"));
            if (large.containsKey(furniture) || t.put(furniture, new ToggleDefinition(id, furniture, pairs,
                    s.getString("sound", "minecraft:block.lever.click"), (float)s.getDouble("volume", .8), (float)s.getDouble("pitch", 1))) != null)
                throw new IllegalArgumentException("Duplicate toggle " + furniture);
        }
        Map<String, LootPool> p = new LinkedHashMap<>();
        ConfigurationSection ps = section(config, "native-pools");
        for (String id : ps.getKeys(false)) {
            validId(id);
            List<WeightedItem> entries = new ArrayList<>();
            for (Map<?, ?> raw : section(ps, id).getMapList("entries")) {
                ConfigurationSection e = map(raw);
                numbers(e, "weight");
                entries.add(new WeightedItem(itemId(required(e, "item")), e.getDouble("weight", 1)));
            }
            p.put(id, new LootPool(id, entries));
        }
        Map<String, RestorationRecipe> r = new LinkedHashMap<>();
        ConfigurationSection rs = section(config, "restoration-recipes");
        Set<String> signatures = new HashSet<>();
        for (String id : rs.getKeys(false)) {
            validId(id);
            ConfigurationSection s = section(rs, id);
            numbers(s, "tool-damage");
            List<Ingredient> inputs = ingredients(s, "inputs");
            Set<String> tools = new HashSet<>();
            for (String tool : s.getStringList("tools")) tools.add(itemId(tool));
            RestorationRecipe recipe = new RestorationRecipe(id, s.getString("name", id), required(s, "action"), inputs,
                    tools, s.getInt("tool-damage", 0), ingredient(section(s, "output")));
            String signature = inputs.stream().map(i -> i.item() + "=" + i.amount()).sorted().toList() + ":" + new TreeSet<>(tools);
            if (!signatures.add(signature)) throw new IllegalArgumentException("Ambiguous recipe " + id);
            if (r.values().stream().anyMatch(existing -> ContentDefinitions.ambiguous(existing, recipe)))
                throw new IllegalArgumentException("Overlapping recipe ingredient/tool conditions: " + id);
            r.put(id, recipe);
        }
        Map<String, Artifact> a = new LinkedHashMap<>();
        Set<String> completeItems = new HashSet<>();
        ConfigurationSection as = section(config, "artifacts");
        for (String id : as.getKeys(false)) {
            validId(id);
            ConfigurationSection s = section(as, id);
            String item = itemId(required(s, "item"));
            if (!completeItems.add(item)) throw new IllegalArgumentException("Duplicate complete artifact item " + item);
            Set<String> tracked = new LinkedHashSet<>();
            for (String entry : s.getStringList("tracked-items")) tracked.add(itemId(entry));
            tracked.add(item);
            a.put(id, new Artifact(id, s.getString("name", id), item, itemId(required(s, "exhibit-furniture")), tracked));
        }
        Map<String, Reward> w = new LinkedHashMap<>();
        ConfigurationSection ws = section(config, "rewards");
        for (String id : ws.getKeys(false)) {
            validId(id);
            ConfigurationSection s = section(ws, id);
            Reward reward = new Reward(id, s.getString("name", id), new HashSet<>(s.getStringList("requires")), ingredients(s, "items"));
            if (!a.keySet().containsAll(reward.requires())) throw new IllegalArgumentException("Unknown artifact required by " + id);
            w.put(id, reward);
        }
        feedback = Collections.unmodifiableMap(f); sites = Collections.unmodifiableMap(large); toggles = Collections.unmodifiableMap(t);
        pools = Collections.unmodifiableMap(p); recipes = Collections.unmodifiableMap(r); artifacts = Collections.unmodifiableMap(a); rewards = Collections.unmodifiableMap(w);
    }
    public void adopt(ArchaeologyRegistry other) {
        sites = other.sites; toggles = other.toggles; feedback = other.feedback; pools = other.pools;
        recipes = other.recipes; artifacts = other.artifacts; rewards = other.rewards; settings = other.settings; ready = other.ready;
    }
    public ValidationSummary validateAgainstCraftEngine() {
        if (CraftEngineFurniture.loadedFurniture().isEmpty() || CraftEngineItems.loadedItems().isEmpty()) {
            ready = false;
            return new ValidationSummary(sites.size(), toggles.size(), 0, 1);
        }
        List<String> errors = new ArrayList<>();
        Set<String> items = new HashSet<>();
        for (SiteDefinition site : sites.values()) {
            var definition = CraftEngineFurniture.byId(site.furnitureId());
            if (definition == null) errors.add("Missing furniture " + site.furnitureId());
            for (StageDefinition stage : site.stages()) {
                if (definition != null && definition.getVariant(stage.variant()) == null) errors.add("Missing variant " + site.furnitureId() + "/" + stage.variant());
                stage.tools().forEach(tool -> items.add(tool.toString()));
            }
            site.finalDrops().forEach(drop -> items.add(drop.itemId().toString()));
        }
        for (ToggleDefinition toggle : toggles.values()) {
            var definition = CraftEngineFurniture.byId(toggle.furnitureId());
            if (definition == null) errors.add("Missing toggle " + toggle.furnitureId());
            else toggle.transitions().forEach((from, to) -> {
                if (definition.getVariant(from) == null || definition.getVariant(to) == null) errors.add("Invalid toggle variants " + toggle.name());
            });
        }
        pools.values().forEach(pool -> pool.entries().forEach(entry -> items.add(entry.item())));
        recipes.values().forEach(recipe -> {
            recipe.inputs().forEach(input -> items.add(input.item())); items.addAll(recipe.tools()); items.add(recipe.output().item());
        });
        artifacts.values().forEach(artifact -> {
            items.addAll(artifact.trackedItems());
            if (CraftEngineFurniture.byId(key(artifact.exhibitFurniture())) == null) errors.add("Missing museum furniture " + artifact.exhibitFurniture());
        });
        rewards.values().forEach(reward -> reward.items().forEach(item -> items.add(item.item())));
        for (String id : items) {
            if (id.startsWith("minecraft:")) { try { material(id); } catch (IllegalArgumentException e) { errors.add(e.getMessage()); } }
            else if (CraftEngineItems.byId(key(id)) == null) errors.add("Missing CE item " + id);
        }
        errors.forEach(plugin.getLogger()::severe);
        ready = errors.isEmpty();
        return new ValidationSummary(sites.size(), toggles.size(), errors.size(), 0);
    }
    public void requireReady() { if (!ready) throw new IllegalStateException("CE 内容未就绪或配置校验失败，请联系管理员。"); }
    public boolean ready() { return ready; }
    public SiteDefinition site(Key id) { return sites.get(id); }
    public Map<Key, SiteDefinition> sites() { return sites; }
    public ToggleDefinition toggle(Key id) { return toggles.get(id); }
    public FeedbackDefinition feedback(String name) { return feedback.get(name); }
    public Map<String, LootPool> pools() { return pools; }
    public Map<String, RestorationRecipe> recipes() { return recipes; }
    public Map<String, Artifact> artifacts() { return artifacts; }
    public Map<String, Reward> rewards() { return rewards; }
    public int siteCount() { return sites.size(); }
    public int toggleCount() { return toggles.size(); }
    public double debugRayDistance() { return settings == null ? 6 : settings.getDouble("debug-ray-distance", 6); }
    public String wrongToolMessage() { return settings.getString("wrong-tool-message", "<!i><red>需要工具：{tools}"); }
    public String cooldownMessage() { return settings.getString("cooldown-message", "<!i><gray>请稍候 {ticks} tick"); }
    public String progressMessage() { return settings.getString("progress-message", "<!i><gold>考古进度 {current}/{total}"); }
    public String completeMessage() { return settings.getString("complete-message", "<!i><green>考古完成！"); }
    public String dismantleMessage() { return settings.getString("dismantle-message", "<!i><yellow>已拆除考古点"); }
    public static void validId(String id) {
        if (id == null || !id.matches("[a-z0-9][a-z0-9_-]{0,63}"))
            throw new IllegalArgumentException("ID 只能包含小写字母、数字、横线、下划线，最长 64 字符。");
    }
    private static List<Ingredient> ingredients(ConfigurationSection s, String path) {
        return s.getMapList(path).stream().map(raw -> ingredient(map(raw))).toList();
    }
    private static Ingredient ingredient(ConfigurationSection s) { numbers(s, "amount"); return new Ingredient(itemId(required(s, "item")), s.getInt("amount", 1)); }
    private static void numbers(ConfigurationSection s, String... fields) {
        Set<String> integral = Set.of("default-cooldown-ticks", "cooldown-ticks", "hits", "amount", "particle-count", "tool-damage");
        for (String field : fields) {
            Object raw = s.get(field);
            if (raw == null) continue;
            if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) throw new IllegalArgumentException("Expected finite number: " + s.getCurrentPath() + "." + field);
            double value = number.doubleValue();
            if (integral.contains(field) && (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE))
                throw new IllegalArgumentException("Expected 32-bit integer: " + s.getCurrentPath() + "." + field);
        }
    }
    private static Set<Key> keys(List<String> strings) { Set<Key> keys = new HashSet<>(); strings.forEach(s -> keys.add(key(s))); return keys; }
    private static Key key(String s) { return Key.of(itemId(s)); }
    private static String itemId(String s) {
        if (!s.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) throw new IllegalArgumentException("Invalid namespaced ID " + s);
        return s;
    }
    private static Material material(String s) {
        Material m = Material.matchMaterial(s);
        if (m == null || !m.isItem() || m.isAir()) throw new IllegalArgumentException("Invalid material " + s);
        return m;
    }
    private static ConfigurationSection section(ConfigurationSection s, String path) {
        ConfigurationSection value = s.getConfigurationSection(path);
        if (value == null) throw new IllegalArgumentException("Missing configuration section " + path);
        return value;
    }
    private static String required(ConfigurationSection s, String path) {
        String value = s.getString(path);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing configuration value " + path);
        return value;
    }
    private static ConfigurationSection map(Map<?, ?> raw) {
        YamlConfiguration s = new YamlConfiguration();
        raw.forEach((k, v) -> { if (v instanceof Map<?, ?> nested) s.createSection(String.valueOf(k), nested); else s.set(String.valueOf(k), v); });
        return s;
    }
}
