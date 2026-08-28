package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.model.DropDefinition;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.item.BukkitItemDefinition;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public final class DropService {
    private final Plugin plugin;

    public DropService(Plugin plugin) {
        this.plugin = plugin;
    }

    public void drop(Location location, Player player, List<DropDefinition> drops) {
        if (location.getWorld() == null) {
            return;
        }
        for (DropDefinition drop : drops) {
            if (ThreadLocalRandom.current().nextDouble() > drop.chance()) {
                continue;
            }
            BukkitItemDefinition definition = CraftEngineItems.byId(drop.itemId());
            if (definition == null) {
                plugin.getLogger().severe("Cannot drop missing CraftEngine item " + drop.itemId());
                continue;
            }
            ItemStack prototype = definition.buildBukkitItem(player);
            int remaining = drop.amount();
            while (remaining > 0) {
                ItemStack stack = prototype.clone();
                int amount = Math.min(remaining, stack.getMaxStackSize());
                stack.setAmount(amount);
                location.getWorld().dropItemNaturally(location, stack);
                remaining -= amount;
            }
        }
    }
}
