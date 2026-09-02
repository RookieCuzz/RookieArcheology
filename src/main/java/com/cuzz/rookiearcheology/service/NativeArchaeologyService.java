package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.WorldRecords.*;
import com.cuzz.rookiearcheology.model.NativeCompletionGate;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BrushableBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

public final class NativeArchaeologyService implements Listener {
    private final JavaPlugin plugin;
    private final ArchaeologyRegistry registry;
    private final WorldIndex index;
    private final ItemService items;
    private final JournalService journal;
    private final Set<String> editing = new HashSet<>();
    public NativeArchaeologyService(JavaPlugin plugin, ArchaeologyRegistry registry, WorldIndex index, ItemService items, JournalService journal) {
        this.plugin = plugin; this.registry = registry; this.index = index; this.items = items; this.journal = journal;
    }
    public void create(Player player, String id, String pool, Block block) {
        registry.requireReady(); ArchaeologyRegistry.validId(id);
        if (index.sites().containsKey(id)) throw new IllegalArgumentException("考古点 ID 已存在。");
        if (!brushable(block.getType())) throw new IllegalArgumentException("请对准可疑沙子或可疑沙砾。");
        Position pos = Position.of(block);
        if (index.reserved(pos) || furnitureAt(block)) throw new IllegalStateException("此位置已有登记或家具。");
        if (!registry.pools().containsKey(pool)) throw new IllegalArgumentException("未知掉落池：" + pool);
        initialize(player, new NativeSite(id, pos, pool, block.getType().name(), "", false));
    }
    public void reset(Player player, String id) {
        NativeSite site = index.sites().get(id);
        if (site == null) throw new IllegalArgumentException("未知考古点：" + id);
        if (!site.position().loaded()) throw new IllegalStateException("考古点区块未加载，请靠近后重置：" + id);
        Block block = site.position().block();
        Material target = Material.valueOf(site.material());
        boolean ownSuspicious = block.getState() instanceof BrushableBlock b &&
                site.id().equals(b.getPersistentDataContainer().get(RookieKeys.NATIVE_SITE, PersistentDataType.STRING));
        if (!(block.getType().isAir() || block.getType() == ordinary(target) || (block.getType() == target && ownSuspicious))
                || index.infrastructureAt(site.position()) || furnitureAt(block))
            throw new IllegalStateException("原位置被其他方块或家具占用，拒绝覆盖：" + id);
        initialize(player, site);
    }
    public void requestReset(Player player, String id) {
        List<String> ids = id.equalsIgnoreCase("all") ? List.copyOf(index.sites().keySet()) : List.of(id);
        requestEdits(player, new ArrayDeque<>(ids), false, new int[2]);
    }
    public void requestRemove(Player player, String id) { requestEdits(player, new ArrayDeque<>(List.of(id)), true, new int[2]); }
    private void requestEdits(Player player, Deque<String> ids, boolean remove, int[] counts) {
        if (!plugin.isEnabled() || !player.isOnline() || !player.hasPermission("rookiearcheology.admin")) return;
        String id = ids.pollFirst();
        if (id == null) { player.sendMessage((remove ? "解除" : "重置") + "完成：" + counts[0] + "，跳过：" + counts[1]); return; }
        NativeSite site = index.sites().get(id);
        if (site == null || site.position().loadedWorld() == null || !editing.add(id)) {
            counts[1]++; player.sendMessage("无法处理考古点（不存在、世界未加载或正在处理）：" + id);
            plugin.getServer().getScheduler().runTask(plugin, () -> requestEdits(player, ids, remove, counts));
            return;
        }
        // Load only an already existing chunk; never generate terrain for reset/remove.
        var position = site.position();
        position.loadedWorld().getChunkAtAsync(position.x() >> 4, position.z() >> 4, false).whenComplete((chunk, error) -> {
            if (!plugin.isEnabled()) return;
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                boolean ticket = false;
                try {
                    if (!player.isOnline() || !player.hasPermission("rookiearcheology.admin")) return;
                    if (error != null || chunk == null) throw new IllegalStateException("原区块不存在或载入失败：" + id);
                    chunk.addPluginChunkTicket(plugin); ticket = true;
                    registry.requireReady();
                    if (remove) remove(id); else reset(player, id);
                    counts[0]++;
                } catch (RuntimeException e) {
                    counts[1]++; player.sendMessage(id + "：" + e.getMessage());
                    if (e instanceof com.cuzz.rookiearcheology.storage.RookieStorage.StorageException)
                        plugin.getLogger().log(Level.SEVERE, "Native site edit failed before completion: " + id, e);
                } finally {
                    if (ticket) chunk.removePluginChunkTicket(plugin);
                    editing.remove(id);
                    plugin.getServer().getScheduler().runTask(plugin, () -> requestEdits(player, ids, remove, counts));
                }
            });
        });
    }
    private void initialize(Player player, NativeSite original) {
        registry.requireReady();
        var pool = registry.pools().get(original.pool());
        if (pool == null) throw new IllegalArgumentException("掉落池已不存在：" + original.pool());
        String itemId = pool.choose(ThreadLocalRandom.current());
        var item = items.build(itemId, 1, player);
        NativeSite next = new NativeSite(original.id(), original.position(), original.pool(), original.material(), UUID.randomUUID().toString(), false);
        Block block = original.position().block();
        var previous = block.getState();
        NativeSite previousRecord = index.sites().get(original.id());
        index.put(next);
        try {
            // Replacing an existing suspicious block must also clear its transient
            // vanilla brush counter, not merely reset the visible dusted property.
            block.setType(Material.AIR, false);
            block.setType(Material.valueOf(original.material()), true);
            BrushableBlock state = (BrushableBlock)block.getState();
            state.setLootTable(null);
            state.setItem(item);
            state.getPersistentDataContainer().set(RookieKeys.NATIVE_SITE, PersistentDataType.STRING, next.id());
            state.getPersistentDataContainer().set(RookieKeys.NATIVE_GENERATION, PersistentDataType.STRING, next.generation());
            state.getPersistentDataContainer().set(RookieKeys.NATIVE_ITEM, PersistentDataType.STRING, itemId);
            if (!state.update(true, false)) throw new IllegalStateException("无法保存原版考古方块。");
        } catch (RuntimeException e) {
            previous.update(true, false);
            if (previousRecord == null) index.removeSite(original.id()); else index.put(previousRecord);
            throw e;
        }
    }
    public void remove(String id) {
        NativeSite site = index.sites().get(id);
        if (site == null) throw new IllegalArgumentException("未知考古点。");
        if (!site.position().loaded()) throw new IllegalStateException("请加载考古点所在区块后解除登记。");
        index.removeSite(id);
        Block block = site.position().block();
        if (block.getState() instanceof BrushableBlock b && id.equals(b.getPersistentDataContainer().get(RookieKeys.NATIVE_SITE, PersistentDataType.STRING)))
            block.setType(ordinary(Material.valueOf(site.material())), true);
    }
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (event.getClickedBlock() != null && index.siteAt(Position.of(event.getClickedBlock())) != null
                && (!event.getPlayer().hasPermission("rookiearcheology.use") || !registry.ready())) event.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void guardDrop(BlockDropItemEvent event) {
        if (event.getBlockState() instanceof BrushableBlock && index.siteAt(Position.of(event.getBlock())) != null
                && !event.getPlayer().hasPermission("rookiearcheology.use")) event.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void completed(BlockDropItemEvent event) {
        if (!(event.getBlockState() instanceof BrushableBlock state)) return;
        NativeSite site = index.siteAt(Position.of(event.getBlock()));
        if (site == null || site.exhausted()) return;
        var data = state.getPersistentDataContainer();
        String expected = data.get(RookieKeys.NATIVE_ITEM, PersistentDataType.STRING);
        if (expected == null || !site.id().equals(data.get(RookieKeys.NATIVE_SITE, PersistentDataType.STRING))
                || !site.generation().equals(data.get(RookieKeys.NATIVE_GENERATION, PersistentDataType.STRING))) return;
        if (event.getItems().stream().noneMatch(item -> expected.equals(items.id(item.getItemStack())))) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            NativeSite current = index.sites().get(site.id());
            if (!NativeCompletionGate.accepts(event.isCancelled(), site.generation(), current == null ? null : current.generation(),
                    current == null || current.exhausted(), ordinary(Material.valueOf(site.material())).name(), event.getBlock().getType().name(),
                    event.getItems().stream().anyMatch(item -> item.isValid() && expected.equals(items.id(item.getItemStack()))))) return;
            try {
                journal.record(event.getPlayer(), expected, "excavate", "native:" + site.generation());
                index.put(new NativeSite(site.id(), site.position(), site.pool(), site.material(), site.generation(), true));
            } catch (RuntimeException e) { plugin.getLogger().log(Level.SEVERE, "Cannot record native completion " + site.id(), e); }
        });
    }
    public static boolean furnitureAt(Block block) {
        return block.getWorld().getNearbyEntities(block.getLocation().add(.5, .5, .5), .49, .49, .49).stream()
                .anyMatch(e -> CraftEngineFurniture.isFurniture(e) || CraftEngineFurniture.isCollisionEntity(e));
    }
    public static boolean brushable(Material material) { return material == Material.SUSPICIOUS_SAND || material == Material.SUSPICIOUS_GRAVEL; }
    private static Material ordinary(Material material) { return material == Material.SUSPICIOUS_SAND ? Material.SAND : Material.GRAVEL; }
}
