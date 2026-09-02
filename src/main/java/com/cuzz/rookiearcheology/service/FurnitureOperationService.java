package com.cuzz.rookiearcheology.service;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import net.momirealms.craftengine.core.entity.furniture.Collider;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

public final class FurnitureOperationService {
    private final JavaPlugin plugin;
    public FurnitureOperationService(JavaPlugin plugin) { this.plugin = plugin; }
    public void runNextTick(Runnable operation) { plugin.getServer().getScheduler().runTask(plugin, operation); }
    public boolean setVariant(BukkitFurniture furniture, String variant) {
        List<Collider> old = List.copyOf(furniture.colliders());
        if (!furniture.setVariant(variant, true)) return false;
        furniture.saveIfDirty();
        // Only retained references known to belong to this furniture may be destroyed.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Set<Integer> current = new HashSet<>();
            furniture.colliders().forEach(c -> current.add(c.entityId()));
            for (Collider collider : old) if (!current.contains(collider.entityId())) collider.destroy();
        }, 1);
        return true;
    }
    public boolean removeFurniture(BukkitFurniture furniture, Player player, boolean sound) {
        if (!furniture.isValid()) return false;
        List<Collider> owned = List.copyOf(furniture.colliders());
        Entity anchor = furniture.getBukkitEntity();
        hide(furniture);
        boolean removed = CraftEngineFurniture.remove(furniture,
                player == null ? null : BukkitAdaptor.adapt(player), false, sound);
        if (!removed) return false;
        for (long delay : new long[]{1, 5}) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                hide(furniture);
                if (furniture.isValid()) CraftEngineFurniture.remove(furniture, false, false);
                if (anchor != null && anchor.isValid()) anchor.remove();
                owned.forEach(Collider::destroy);
            }, delay);
        }
        return true;
    }
    private void hide(BukkitFurniture furniture) {
        for (var player : furniture.trackedBy()) furniture.hide(player);
    }
}
