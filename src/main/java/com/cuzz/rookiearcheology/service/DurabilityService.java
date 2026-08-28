package com.cuzz.rookiearcheology.service;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class DurabilityService {
    public void damageSuccessfulTool(Player player, ItemStack itemStack) {
        if (player.getGameMode() == GameMode.CREATIVE || itemStack.getType().isAir() || itemStack.getAmount() <= 0) {
            return;
        }
        itemStack.damage(1, player);
    }
}
