package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.storage.RookieStorage;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import java.util.Arrays;
import java.util.logging.Level;

public final class DeliveryService {
    private final RookieStorage store;
    private final Plugin plugin;
    public DeliveryService(RookieStorage store, Plugin plugin) { this.store = store; this.plugin = plugin; }
    public boolean claim(Player player, String id) {
        if (!player.isOnline() || player.isDead()) return false;
        var delivery = store.deliveries(player.getUniqueId().toString()).stream().filter(d -> d.id().equals(id)).findFirst().orElse(null);
        if (delivery == null || !delivery.status().equals("PENDING")) return false;
        ItemStack[] items = ItemService.decode(delivery.contents());
        if (!ItemService.fits(player, Arrays.asList(items))) {
            player.sendMessage("背包空间不足，物品已保存在 /ra claim 中。"); return false;
        }
        if (!store.startDelivery(id, player.getUniqueId().toString())) return false;
        try {
            ItemStack[] nonEmpty = Arrays.stream(items).filter(s -> !ItemService.empty(s)).toArray(ItemStack[]::new);
            var leftovers = player.getInventory().addItem(nonEmpty);
            if (!leftovers.isEmpty()) throw new IllegalStateException("Inventory changed during delivery");
            store.finishDelivery(id);
            return true;
        } catch (RuntimeException e) {
            try { store.reviewDelivery(id); } catch (RuntimeException failure) { e.addSuppressed(failure); }
            plugin.getLogger().log(Level.SEVERE, "Delivery " + id + " needs review; NEVER automatically resend", e);
            player.sendMessage("交付状态需要管理员核查，事务：" + id + "；不会重复发放。");
            return false;
        }
    }
    public int claimAll(Player player) {
        int count = 0;
        for (var delivery : store.deliveries(player.getUniqueId().toString())) {
            if (delivery.status().equals("PENDING") && claim(player, delivery.id())) count++;
        }
        return count;
    }
}
