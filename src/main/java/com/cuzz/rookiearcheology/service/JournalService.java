package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.storage.RookieStorage;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.*;

public final class JournalService {
    private final ArchaeologyRegistry registry;
    private final RookieStorage store;
    private final ItemService items;
    private final DeliveryService delivery;
    public JournalService(ArchaeologyRegistry registry, RookieStorage store, ItemService items, DeliveryService delivery) {
        this.registry = registry; this.store = store; this.items = items; this.delivery = delivery;
    }
    public RookieStorage.ActionRecord action(Player player, String item, String action, String event) {
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return null;
        boolean tracked = registry.artifacts().values().stream().anyMatch(a -> a.trackedItems().contains(item));
        if (!tracked) return null;
        String artifact = registry.artifacts().values().stream().filter(a -> a.item().equals(item)).map(a -> a.id()).findFirst().orElse(null);
        return new RookieStorage.ActionRecord(event, player.getUniqueId().toString(), item, action, artifact);
    }
    public void record(Player player, String item, String action, String event) {
        var record = action(player, item, action, event);
        if (record != null && store.recordAction(record)) {
            player.sendMessage(record.artifact() == null ? "已记录化石部件进度，使用 /ra journal 查看。" : "已解锁藏品：" + registry.artifacts().get(record.artifact()).name() + "，使用 /ra rewards 查看奖励。");
        }
    }
    public String prepareExcavation(Player player, String reference, List<ItemStack> output) {
        return store.prepareExcavation(reference, player.getUniqueId().toString(), ItemService.encode(output));
    }
    public void cancelExcavation(String tx) { store.cancelExcavation(tx); }
    public void commitExcavation(String tx, List<RookieStorage.ActionRecord> actions) { store.commitExcavation(tx, actions); }
    public void claimReward(Player player, String rewardId) {
        registry.requireReady();
        var reward = registry.rewards().get(rewardId);
        if (reward == null) throw new IllegalArgumentException("未知奖励。");
        var stacks = items.build(reward.items(), player);
        if (!ItemService.fits(player, stacks)) throw new IllegalStateException("背包空间不足，未领取奖励。");
        String id = store.reserveReward(player.getUniqueId().toString(), reward.id(), reward.requires(), reward.name(), ItemService.encode(stacks));
        if (delivery.claim(player, id)) player.sendMessage("已领取：" + reward.name());
    }
}
