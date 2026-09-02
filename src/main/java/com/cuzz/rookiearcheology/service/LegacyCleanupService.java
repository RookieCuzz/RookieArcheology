package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.storage.EntityRegionIndex;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurnitureManager;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.event.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Level;

public final class LegacyCleanupService implements Listener {
    public static final Set<String> LEGACY_IDS = Set.of(
            "elitefantasy:fish_destroyed_sand_1", "elitefantasy:fish_destroyed_sand_6", "elitefantasy:fossil_shell_sand_0",
            "elitefantasy:dinosaur_fosil_sand_0", "elitefantasy:mob_fosil_sand_1", "elitefantasy:fossil_shell_stone_0",
            "elitefantasy:fish_destroyed_2", "elitefantasy:fish_destroyed_3");
    private final JavaPlugin plugin;
    private final ArchaeologyRegistry registry;
    private final FurnitureOperationService operations;
    private final Deque<Target> queue = new ArrayDeque<>();
    private record Target(UUID world, int x, int z) { }
    private record WorldPath(UUID world, Path folder) { }
    private boolean running;
    private int total, processed, removed, failures;
    public LegacyCleanupService(JavaPlugin plugin, ArchaeologyRegistry registry, FurnitureOperationService operations) {
        this.plugin = plugin; this.registry = registry; this.operations = operations;
    }
    public void loadedCleanup() {
        if (!registry.ready()) return;
        for (World world : Bukkit.getWorlds()) for (Chunk chunk : world.getLoadedChunks()) cleanup(Arrays.asList(chunk.getEntities()));
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void loaded(EntitiesLoadEvent event) {
        List<Entity> entities = List.copyOf(event.getEntities());
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> { if (registry.ready()) cleanup(entities); }, 2);
    }
    private void cleanup(Collection<Entity> entities) {
        for (Entity entity : entities) {
            if (!(entity instanceof ItemDisplay) || !entity.isValid()) continue;
            var pdc = entity.getPersistentDataContainer();
            String id = pdc.get(BukkitFurnitureManager.FURNITURE_KEY, PersistentDataType.STRING);
            if (id == null || !LEGACY_IDS.contains(id) || pdc.getOrDefault(RookieKeys.INSTANCE_VERSION, PersistentDataType.INTEGER, 0) >= 2) continue;
            try {
                String evidence = "id=" + id + " uuid=" + entity.getUniqueId() + " world=" + entity.getWorld().getName()
                        + " xyz=" + entity.getLocation().getX() + "," + entity.getLocation().getY() + "," + entity.getLocation().getZ();
                var furniture = CraftEngineFurniture.getLoadedFurnitureByMetaEntity(entity);
                if (furniture != null) {
                    if (!operations.removeFurniture(furniture, null, false)) throw new IllegalStateException("CE removal refused");
                } else {
                    // The removed CE definition has no live collider registration. Delete only the identified anchor.
                    entity.remove();
                }
                removed++;
                plugin.getLogger().info("LEGACY_PURGE removed " + evidence);
            } catch (RuntimeException e) { failures++; plugin.getLogger().log(Level.SEVERE, "LEGACY_PURGE failed " + entity.getUniqueId(), e); }
        }
    }
    public void purge(CommandSender sender, String worldName) {
        registry.requireReady();
        if (running) throw new IllegalStateException("已有清理任务运行中：" + status());
        List<World> worlds;
        if (worldName.equalsIgnoreCase("all")) worlds = Bukkit.getWorlds();
        else {
            World world = Bukkit.getWorld(worldName);
            if (world == null) throw new IllegalArgumentException("未知世界：" + worldName);
            worlds = List.of(world);
        }
        List<WorldPath> paths = worlds.stream().map(w -> new WorldPath(w.getUID(), w.getWorldFolder().toPath())).toList();
        Set<Target> existing = new LinkedHashSet<>();
        for (World world : worlds) for (Chunk chunk : world.getLoadedChunks()) existing.add(new Target(world.getUID(), chunk.getX(), chunk.getZ()));
        running = true; total = processed = failures = removed = 0; queue.clear();
        sender.sendMessage("开始白名单旧实例清理：仅读取已有实体区块，不生成新区块。请确保已有世界备份。");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                for (WorldPath world : paths)
                    for (var chunk : EntityRegionIndex.scan(world.folder())) existing.add(new Target(world.world(), chunk.x(), chunk.z()));
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> { queue.addAll(existing); total = queue.size(); next(sender); });
            } catch (Exception e) {
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    running = false; failures++;
                    plugin.getLogger().log(Level.SEVERE, "Legacy region index failed", e);
                    sender.sendMessage("清理索引失败，未生成任何新区块；请查看日志。");
                });
            }
        });
    }
    private void next(CommandSender sender) {
        Target target = queue.pollFirst();
        if (target == null) { running = false; sender.sendMessage("旧实例清理完成：" + status()); return; }
        World world = Bukkit.getWorld(target.world());
        if (world == null) { failures++; processed++; next(sender); return; }
        world.getChunkAtAsync(target.x(), target.z(), false).whenComplete((chunk, error) -> {
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (error != null || chunk == null) {
                    failures++; processed++; Bukkit.getScheduler().runTaskLater(plugin, () -> next(sender), 1); return;
                }
                chunk.addPluginChunkTicket(plugin);
                List<Entity> entities = Arrays.asList(chunk.getEntities());
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    try { cleanup(entities); } finally { chunk.removePluginChunkTicket(plugin); processed++; }
                    next(sender);
                }, 2);
            });
        });
    }
    public String status() { return "running=" + running + " chunks=" + processed + "/" + total + " removed=" + removed + " failures=" + failures; }
}
