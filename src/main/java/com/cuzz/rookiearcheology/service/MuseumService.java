package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.WorldRecords.*;
import com.cuzz.rookiearcheology.storage.RookieStorage;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.api.event.*;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurnitureManager;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;
import java.util.logging.Level;

public final class MuseumService implements Listener {
    private final JavaPlugin plugin;
    private final ArchaeologyRegistry registry;
    private final WorldIndex index;
    private final RookieStorage store;
    private final ItemService items;
    private final FurnitureOperationService operations;
    public MuseumService(JavaPlugin plugin, ArchaeologyRegistry registry, WorldIndex index, RookieStorage store,
                         ItemService items, FurnitureOperationService operations) {
        this.plugin = plugin; this.registry = registry; this.index = index; this.store = store; this.items = items; this.operations = operations;
    }
    public void create(String id, String name, Block entrance) {
        ArchaeologyRegistry.validId(id);
        if (name.isBlank() || name.length() > 64) throw new IllegalArgumentException("馆名长度应为 1..64。");
        if (index.museums().containsKey(id)) throw new IllegalArgumentException("博物馆 ID 已存在。");
        if (entrance.getType() != Material.LECTERN) throw new IllegalArgumentException("请对准作为入口的讲台。");
        Position pos = Position.of(entrance);
        if (index.reserved(pos) || NativeArchaeologyService.furnitureAt(entrance)) throw new IllegalStateException("位置已被占用。");
        index.put(new Museum(id, name, pos, true));
    }
    public void setExhibit(String museum, String artifact, Block pedestal, float yaw) {
        registry.requireReady();
        if (!index.museums().containsKey(museum)) throw new IllegalArgumentException("未知博物馆。");
        if (!registry.artifacts().containsKey(artifact)) throw new IllegalArgumentException("未知藏品。");
        if (!pedestal.getType().isSolid()) throw new IllegalArgumentException("展位必须选在实体方块顶部。");
        String id = museum + ":" + artifact;
        Exhibit old = index.exhibits().get(id);
        Position pos = Position.of(pedestal);
        if (index.reserved(pos) && (old == null || !old.position().equals(pos))) throw new IllegalStateException("此位置已有登记。");
        if (!spaceAvailable(pos, id)) throw new IllegalStateException("展位上方必须为空且没有其他家具。");
        Exhibit next = new Exhibit(id, museum, artifact, pos, Math.round(yaw / 90f) * 90f);
        index.put(next);
        if (old != null && !old.position().equals(pos)) removeAt(old);
        reconcile(next);
    }
    public void unsetExhibit(String museum, String artifact) {
        Exhibit exhibit = index.exhibits().get(museum + ":" + artifact);
        if (exhibit == null) throw new IllegalArgumentException("尚未登记该展位。");
        index.removeExhibit(exhibit.id());
        removeAt(exhibit);
    }
    public void enabled(String id, boolean enabled) {
        Museum museum = index.museums().get(id);
        if (museum == null) throw new IllegalArgumentException("未知博物馆。");
        index.put(new Museum(museum.id(), museum.name(), museum.position(), enabled));
        reconcileAll();
    }
    public boolean mayDonate(Player player, Museum museum) {
        return museum != null && museum.enabled() && museum.position().loaded()
                && museum.position().block().getType() == Material.LECTERN
                && player.getWorld().getUID().equals(museum.position().world())
                && player.getLocation().distanceSquared(museum.position().location().add(.5, .5, .5)) <= 36;
    }
    public void donate(Player player, String museumId, String artifactId) {
        registry.requireReady();
        Museum museum = index.museums().get(museumId);
        if (!player.hasPermission("rookiearcheology.use") || !mayDonate(player, museum)) throw new IllegalStateException("请到博物馆入口附近捐赠。");
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) throw new IllegalStateException("请在生存或冒险模式捐赠。");
        var artifact = registry.artifacts().get(artifactId);
        Exhibit exhibit = index.exhibits().get(museumId + ":" + artifactId);
        if (artifact == null || exhibit == null) throw new IllegalStateException("管理员尚未设置该藏品的展位。");
        if (!exhibit.position().loaded() || !spaceAvailable(exhibit.position(), exhibit.id())) throw new IllegalStateException("展位未加载或被阻挡，未扣物品。");
        int slot = -1;
        ItemStack selected = null;
        for (int i = 0; i < player.getInventory().getStorageContents().length; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (artifact.item().equals(items.id(stack))) { slot = i; selected = stack; break; }
        }
        if (selected == null) throw new IllegalStateException("背包中没有：" + artifact.name());
        ItemStack unit = selected.clone(); unit.setAmount(1);
        String tx = store.prepareDonation(museumId, artifactId, player.getUniqueId().toString(), player.getName(), ItemService.encode(List.of(unit)));
        ItemStack remainder = selected.clone(); remainder.setAmount(selected.getAmount() - 1);
        player.getInventory().setItem(slot, ItemService.empty(remainder) ? null : remainder);
        try {
            store.commitDonation(tx);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Donation requires review; do NOT refund or replay automatically: " + tx, e);
            player.sendMessage("捐赠保存状态待核查，事务：" + tx);
            return;
        }
        reconcile(exhibit);
        player.sendMessage("捐赠成功：" + artifact.name() + "。已永久收录，不可取回。");
    }
    private boolean spaceAvailable(Position position, String ownId) {
        if (!position.loaded() || !position.block().getType().isSolid()) return false;
        Block upper = position.block().getRelative(0, 1, 0);
        if (!upper.getType().isAir()) return false;
        for (Entity entity : upper.getWorld().getNearbyEntities(upper.getLocation().add(.5,.5,.5), .49,.49,.49)) {
            if (CraftEngineFurniture.isFurniture(entity)) {
                if (!ownId.equals(entity.getPersistentDataContainer().get(RookieKeys.MUSEUM_EXHIBIT, PersistentDataType.STRING))) return false;
            } else if (CraftEngineFurniture.isCollisionEntity(entity)) {
                var furniture = CraftEngineFurniture.getLoadedFurnitureByCollider(entity);
                if (furniture == null || !ownId.equals(furniture.getBukkitEntity().getPersistentDataContainer().get(RookieKeys.MUSEUM_EXHIBIT, PersistentDataType.STRING))) return false;
            }
        }
        return true;
    }
    public void reconcileAll() {
        if (!registry.ready()) return;
        for (Exhibit exhibit : List.copyOf(index.exhibits().values())) {
            try { reconcile(exhibit); } catch (RuntimeException e) { plugin.getLogger().log(Level.WARNING, "Cannot restore exhibit " + exhibit.id(), e); }
        }
    }
    private void reconcile(Exhibit exhibit) {
        if (!registry.ready() || !exhibit.position().loaded()) return;
        Museum museum = index.museums().get(exhibit.museum());
        var artifact = registry.artifacts().get(exhibit.artifact());
        var donation = store.donation(exhibit.museum(), exhibit.artifact());
        if (museum == null || !museum.enabled() || artifact == null || donation == null || !donation.status().equals("COMMITTED")) {
            removeAt(exhibit); return;
        }
        List<Entity> anchors = ownedAt(exhibit, false), labels = ownedAt(exhibit, true);
        Entity keep = null;
        Location at = exhibit.position().aboveCenter();
        at.setYaw(exhibit.yaw());
        for (Entity anchor : anchors) {
            String furnitureId = anchor.getPersistentDataContainer().get(BukkitFurnitureManager.FURNITURE_KEY, PersistentDataType.STRING);
            if (keep == null && artifact.exhibitFurniture().equals(furnitureId) && anchor.getLocation().distanceSquared(at) < .01) keep = anchor;
            else removeOwned(anchor);
        }
        if (keep == null) {
            if (!spaceAvailable(exhibit.position(), exhibit.id())) return;
            var furniture = CraftEngineFurniture.place(at, Key.of(artifact.exhibitFurniture()), "ground", false);
            if (furniture == null) return;
            keep = furniture.getBukkitEntity();
            keep.getPersistentDataContainer().set(RookieKeys.MUSEUM_EXHIBIT, PersistentDataType.STRING, exhibit.id());
            keep.getPersistentDataContainer().set(RookieKeys.INSTANCE_VERSION, PersistentDataType.INTEGER, 2);
            keep.setInvulnerable(true);
            furniture.saveIfDirty();
        }
        TextDisplay label = null;
        for (Entity entity : labels) {
            if (label == null && entity instanceof TextDisplay text) label = text;
            else entity.remove();
        }
        Location labelAt = at.clone().add(0, 1.25, 0);
        if (label == null) {
            label = at.getWorld().spawn(labelAt, TextDisplay.class);
            label.getPersistentDataContainer().set(RookieKeys.MUSEUM_LABEL, PersistentDataType.STRING, exhibit.id());
            label.setPersistent(true); label.setInvulnerable(true);
            label.setBillboard(Display.Billboard.CENTER);
            label.setSeeThrough(false); label.setShadowed(true);
        } else if (label.getLocation().distanceSquared(labelAt) > .01) label.teleport(labelAt);
        label.text(Component.text(artifact.name() + "\n捐赠者：" + donation.name()));
    }
    private List<Entity> ownedAt(Exhibit exhibit, boolean labels) {
        if (!exhibit.position().loaded()) return List.of();
        return Arrays.stream(exhibit.position().block().getChunk().getEntities())
                .filter(e -> exhibit.id().equals(e.getPersistentDataContainer().get(labels ? RookieKeys.MUSEUM_LABEL : RookieKeys.MUSEUM_EXHIBIT, PersistentDataType.STRING))).toList();
    }
    private void removeAt(Exhibit exhibit) {
        ownedAt(exhibit, false).forEach(this::removeOwned);
        ownedAt(exhibit, true).forEach(Entity::remove);
    }
    private void removeOwned(Entity entity) {
        var furniture = CraftEngineFurniture.getLoadedFurnitureByMetaEntity(entity);
        if (furniture != null) operations.removeFurniture(furniture, null, false);
        else entity.remove();
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void loaded(EntitiesLoadEvent event) {
        List<Entity> entities = List.copyOf(event.getEntities());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Entity entity : entities) {
                String id = entity.getPersistentDataContainer().get(RookieKeys.MUSEUM_EXHIBIT, PersistentDataType.STRING);
                boolean label = false;
                if (id == null) { id = entity.getPersistentDataContainer().get(RookieKeys.MUSEUM_LABEL, PersistentDataType.STRING); label = true; }
                if (id == null) continue;
                Exhibit exhibit = index.exhibits().get(id);
                if (exhibit == null || !entity.getWorld().getUID().equals(exhibit.position().world())
                        || entity.getLocation().distanceSquared(exhibit.position().aboveCenter()) > 16) {
                    if (label) entity.remove(); else removeOwned(entity);
                }
            }
            reconcileAll();
        }, 3);
    }
    private boolean protectedFurniture(net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture furniture) {
        return furniture.getBukkitEntity() != null && furniture.getBukkitEntity().getPersistentDataContainer().has(RookieKeys.MUSEUM_EXHIBIT, PersistentDataType.STRING);
    }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void hit(FurnitureHitEvent event) { if (protectedFurniture(event.furniture())) { event.setCancelled(true); event.player().sendMessage("公共馆展品不可取回。"); } }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void broken(FurnitureBreakEvent event) { if (protectedFurniture(event.furniture())) { event.setCancelled(true); event.setDropItems(false); } }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void interact(FurnitureInteractEvent event) { if (protectedFurniture(event.furniture())) { event.setCancelled(true); event.player().sendMessage("在博物馆入口查看馆藏和贡献者。"); } }
    private boolean protectedBlock(Block block) { return index.infrastructureAt(Position.of(block)); }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void breakBlock(BlockBreakEvent event) { if (protectedBlock(event.getBlock())) { event.setCancelled(true); event.getPlayer().sendMessage("登记设施受保护，请先通过管理命令解除登记。"); } }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void placeBlock(BlockPlaceEvent event) { if (protectedBlock(event.getBlock())) event.setCancelled(true); }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void blockExplode(BlockExplodeEvent event) { event.blockList().removeIf(this::protectedBlock); }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void entityExplode(EntityExplodeEvent event) { event.blockList().removeIf(this::protectedBlock); }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void entityChange(EntityChangeBlockEvent event) { if (protectedBlock(event.getBlock())) event.setCancelled(true); }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void extend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(b -> protectedBlock(b) || protectedBlock(b.getRelative(event.getDirection())))) event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void retract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(b -> protectedBlock(b) || protectedBlock(b.getRelative(event.getDirection())) || protectedBlock(b.getRelative(event.getDirection().getOppositeFace())))) event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void damage(EntityDamageEvent event) {
        var pdc = event.getEntity().getPersistentDataContainer();
        if (pdc.has(RookieKeys.MUSEUM_EXHIBIT) || pdc.has(RookieKeys.MUSEUM_LABEL)) event.setCancelled(true);
    }
}
