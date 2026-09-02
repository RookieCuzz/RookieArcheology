package com.cuzz.rookiearcheology;

import com.cuzz.rookiearcheology.command.RookieCommand;
import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.listener.ArchaeologyListener;
import com.cuzz.rookiearcheology.menu.MenuService;
import com.cuzz.rookiearcheology.model.ValidationSummary;
import com.cuzz.rookiearcheology.service.*;
import com.cuzz.rookiearcheology.storage.RookieStorage;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.*;
import java.util.logging.Level;

public final class RookieArcheologyPlugin extends JavaPlugin implements Listener {
    private ArchaeologyRegistry registry;
    private RookieStorage store;
    private WorldIndex index;
    private NativeArchaeologyService nativeSites;
    private MuseumService museums;
    private LegacyCleanupService legacy;
    private MenuService menus;
    private DeliveryService deliveries;
    private CooldownService cooldowns;
    @Override public void onEnable() {
        try {
            Files.createDirectories(getDataFolder().toPath());
            saveDefaultConfig();
            YamlConfiguration config = readConfiguration();
            if (config.getInt("config-version", 1) == 1 && config.isConfigurationSection("sites")) {
                Path source = getDataFolder().toPath().resolve("config.yml");
                Path backup = getDataFolder().toPath().resolve("config-v0.1-backup-" + System.currentTimeMillis() + ".yml");
                Files.copy(source, backup);
                saveResource("config.yml", true);
                getLogger().warning("旧配置已备份为 " + backup.getFileName() + "；启用 v2 默认配置，不迁移旧家具阶段。");
                config = readConfiguration();
            }
            registry = new ArchaeologyRegistry(this);
            registry.load(config);
            store = new RookieStorage(getDataFolder().toPath().resolve("rookie-archeology.db"));
            int uncertain = store.recoverUncertain();
            if (uncertain > 0) {
                getLogger().severe("有 " + uncertain + " 条中断记录冻结为 REVIEW，不自动退款或重发。使用 /ra debug reviews 查看。");
                store.reviews().forEach(getLogger()::severe);
            }
            index = new WorldIndex(store);
            cooldowns = new CooldownService();
            ItemService items = new ItemService();
            FurnitureOperationService operations = new FurnitureOperationService(this);
            deliveries = new DeliveryService(store, this);
            JournalService journal = new JournalService(registry, store, items, deliveries);
            museums = new MuseumService(this, registry, index, store, items, operations);
            nativeSites = new NativeArchaeologyService(this, registry, index, items, journal);
            legacy = new LegacyCleanupService(this, registry, operations);
            menus = new MenuService(this, registry, index, store, items, deliveries, journal, museums);
            for (Listener listener : new Listener[]{this, museums, nativeSites, legacy, menus,
                    new ArchaeologyListener(this, registry, cooldowns, new FeedbackService(this, registry), operations, items, journal)})
                getServer().getPluginManager().registerEvents(listener, this);
            var command = getCommand("ra");
            if (command == null) throw new IllegalStateException("Missing ra command");
            RookieCommand executor = new RookieCommand(this);
            command.setExecutor(executor); command.setTabCompleter(executor);
            readyContent();
            Bukkit.getScheduler().runTaskLater(this, this::readyContent, 40);
            Bukkit.getScheduler().runTaskTimer(this, () -> {
                try { museums.reconcileAll(); } catch (RuntimeException e) { getLogger().log(Level.WARNING, "Museum reconciliation failed", e); }
            }, 100, 100);
            getLogger().info("RookieArcheology 0.2.0 enabled: native archaeology, 3 large fossil families, restoration, journal and public museums.");
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Cannot enable RookieArcheology; no gameplay mutations will run", e);
            getServer().getPluginManager().disablePlugin(this);
        }
    }
    @Override public void onDisable() {
        if (menus != null) menus.closeAll(true);
        if (cooldowns != null) cooldowns.clear();
        if (store != null) { try { store.close(); } catch (RuntimeException e) { getLogger().log(Level.SEVERE, "Cannot close database", e); } }
    }
    private YamlConfiguration readConfiguration() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.load(getDataFolder().toPath().resolve("config.yml").toFile());
        return config;
    }
    private void readyContent() {
        if (registry == null || legacy == null) return;
        ValidationSummary summary = registry.validateAgainstCraftEngine();
        if (registry.ready()) {
            legacy.loadedCleanup();
            museums.reconcileAll();
            getLogger().info("Validated CE content: " + summary.sites() + " large sites, " + registry.artifacts().size() + " artifacts.");
        }
    }
    @EventHandler public void reloaded(CraftEngineReloadEvent event) {
        Bukkit.getScheduler().runTask(this, this::readyContent);
    }
    public ValidationSummary reloadRookieConfig() {
        try {
            ArchaeologyRegistry candidate = new ArchaeologyRegistry(this);
            candidate.load(readConfiguration());
            ValidationSummary summary = candidate.validateAgainstCraftEngine();
            if (!summary.valid() || !candidate.ready()) throw new IllegalArgumentException("配置或 CE 引用校验失败；仍使用上一套配置。");
            for (var site : index.sites().values())
                if (!candidate.pools().containsKey(site.pool())) throw new IllegalArgumentException("已登记考古点仍引用掉落池：" + site.pool());
            for (var exhibit : index.exhibits().values())
                if (!candidate.artifacts().containsKey(exhibit.artifact())) throw new IllegalArgumentException("已登记展位仍引用藏品：" + exhibit.artifact());
            menus.closeAll(false);
            registry.adopt(candidate);
            cooldowns.clear();
            museums.reconcileAll();
            return summary;
        } catch (RuntimeException e) { throw e; }
        catch (Exception e) { throw new IllegalArgumentException("配置读取失败，仍使用上一套配置：" + e.getMessage(), e); }
    }
    public ArchaeologyRegistry registry() { return registry; }
    public RookieStorage store() { return store; }
    public WorldIndex index() { return index; }
    public NativeArchaeologyService nativeSites() { return nativeSites; }
    public MuseumService museums() { return museums; }
    public LegacyCleanupService legacy() { return legacy; }
    public MenuService menus() { return menus; }
    public DeliveryService deliveries() { return deliveries; }
    public CooldownService cooldowns() { return cooldowns; }
}
