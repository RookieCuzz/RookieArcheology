package com.cuzz.rookiearcheology.service;

import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public final class FurnitureOperationService {
    private static final double CLEANUP_RADIUS_XZ = 1.25D;
    private static final double CLEANUP_RADIUS_Y = 1.5D;

    private final JavaPlugin plugin;

    public FurnitureOperationService(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void runNextTick(Runnable operation) {
        plugin.getServer().getScheduler().runTask(plugin, operation);
    }

    public void cleanupOrphanColliders(Location anchor) {
        Location snapshot = anchor.clone();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> cleanup(snapshot, null), 1L);
    }

    public void removeFurniture(BukkitFurniture furniture, Player player, boolean playSound) {
        Location anchor = furniture.location().clone();
        UUID furnitureId = furniture.uuid();

        hideFromTrackedPlayers(furniture);
        CraftEngineFurniture.remove(furniture, player, false, playSound);

        scheduleRemovalVerification(furniture, anchor, furnitureId, 1L);
        scheduleRemovalVerification(furniture, anchor, furnitureId, 5L);
    }

    private void scheduleRemovalVerification(
            BukkitFurniture furniture,
            Location anchor,
            UUID furnitureId,
            long delay
    ) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            hideFromTrackedPlayers(furniture);
            if (furniture.isValid()) {
                CraftEngineFurniture.remove(furniture, false, false);
            }

            Entity baseEntity = furniture.getBukkitEntity();
            if (baseEntity != null && baseEntity.isValid()) {
                baseEntity.remove();
            }
            cleanup(anchor, furnitureId);
        }, delay);
    }

    private void hideFromTrackedPlayers(BukkitFurniture furniture) {
        for (net.momirealms.craftengine.core.entity.player.Player trackedPlayer : furniture.trackedBy()) {
            furniture.hide(trackedPlayer);
        }
    }

    private void cleanup(Location anchor, UUID removedFurnitureId) {
        World world = anchor.getWorld();
        if (world == null || !world.isChunkLoaded(anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4)) {
            return;
        }

        int removed = 0;
        for (Entity entity : world.getNearbyEntities(
                anchor,
                CLEANUP_RADIUS_XZ,
                CLEANUP_RADIUS_Y,
                CLEANUP_RADIUS_XZ
        )) {
            if (!CraftEngineFurniture.isCollisionEntity(entity)) {
                continue;
            }
            BukkitFurniture owner = CraftEngineFurniture.getLoadedFurnitureByCollider(entity);
            if (owner != null && (removedFurnitureId == null || !removedFurnitureId.equals(owner.uuid()))) {
                continue;
            }
            entity.remove();
            removed++;
        }

        if (removed > 0) {
            plugin.getLogger().warning("Removed " + removed + " orphan CraftEngine furniture collider(s) near "
                    + world.getName() + " " + anchor.getBlockX() + "," + anchor.getBlockY() + "," + anchor.getBlockZ());
        }
    }
}
