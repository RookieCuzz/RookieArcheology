package com.cuzz.rookiearcheology.listener;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.SiteDefinition;
import com.cuzz.rookiearcheology.model.ToggleDefinition;
import com.cuzz.rookiearcheology.service.CooldownService;
import com.cuzz.rookiearcheology.service.DropService;
import com.cuzz.rookiearcheology.service.DurabilityService;
import com.cuzz.rookiearcheology.service.FeedbackService;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.api.event.FurnitureBreakEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureHitEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureInteractEvent;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

public final class ArchaeologyListener implements Listener {
    private final ArchaeologyRegistry registry;
    private final CooldownService cooldowns;
    private final FeedbackService feedback;
    private final DropService drops;
    private final DurabilityService durability;

    public ArchaeologyListener(
            ArchaeologyRegistry registry,
            CooldownService cooldowns,
            FeedbackService feedback,
            DropService drops,
            DurabilityService durability
    ) {
        this.registry = registry;
        this.cooldowns = cooldowns;
        this.feedback = feedback;
        this.drops = drops;
        this.durability = durability;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFurnitureHit(FurnitureHitEvent event) {
        BukkitFurniture furniture = event.furniture();
        SiteDefinition site = registry.site(furniture.id());
        if (site == null) {
            return;
        }

        event.setCancelled(true);
        if (!furniture.isValid()) {
            return;
        }
        Player player = event.player();
        ItemStack held = player.getInventory().getItemInMainHand();
        Key heldId = CraftEngineItems.getCustomItemId(held);

        if (!site.accepts(heldId)) {
            if (player.isSneaking()) {
                dismantle(player, furniture, site, event.location());
            } else {
                feedback.wrongTool(player, site.tools());
            }
            return;
        }

        long remaining = cooldowns.remainingTicks(furniture.uuid());
        if (remaining > 0L) {
            feedback.cooldown(player, remaining);
            return;
        }

        String currentVariant = furniture.currentVariant().name();
        int currentIndex = site.stageIndex(currentVariant);
        if (currentIndex < 0) {
            return;
        }

        if (!cooldowns.acquire(furniture.uuid(), site.cooldownTicks())) {
            return;
        }

        Location effectLocation = event.hitPoint().clone();
        if (site.isFinalStage(currentVariant)) {
            Location dropLocation = event.location().clone().add(0.0D, 0.35D, 0.0D);
            CraftEngineFurniture.remove(furniture, player, false, false);
            cooldowns.forget(furniture.uuid());
            drops.drop(dropLocation, player, site.finalDrops());
            durability.damageSuccessfulTool(player, held);
            feedback.complete(player, site, effectLocation);
            return;
        }

        String nextVariant = site.stages().get(currentIndex + 1);
        if (furniture.setVariant(nextVariant, true)) {
            furniture.saveIfDirty();
            durability.damageSuccessfulTool(player, held);
            feedback.progress(player, site, effectLocation, currentIndex + 2, site.stages().size());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFurnitureInteract(FurnitureInteractEvent event) {
        if (event.hand() != InteractionHand.MAIN_HAND) {
            return;
        }
        BukkitFurniture furniture = event.furniture();
        ToggleDefinition toggle = registry.toggle(furniture.id());
        if (toggle == null) {
            return;
        }
        String current = furniture.currentVariant().name();
        String next = toggle.transitions().get(current);
        if (next == null) {
            return;
        }
        event.setCancelled(true);
        if (furniture.setVariant(next, true)) {
            furniture.saveIfDirty();
            feedback.toggle(event.location(), toggle);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFurnitureBreak(FurnitureBreakEvent event) {
        SiteDefinition site = registry.site(event.furniture().id());
        if (site == null) {
            return;
        }
        event.setDropItems(false);
        if (!event.player().isSneaking()) {
            event.setCancelled(true);
            feedback.wrongTool(event.player(), site.tools());
            return;
        }
        if (event.player().getGameMode() != GameMode.CREATIVE && event.location().getWorld() != null) {
            event.location().getWorld().dropItemNaturally(event.location(), new ItemStack(site.breakMaterial()));
        }
        cooldowns.forget(event.furniture().uuid());
    }

    private void dismantle(Player player, BukkitFurniture furniture, SiteDefinition site, Location location) {
        if (!furniture.isValid()) {
            return;
        }
        CraftEngineFurniture.remove(furniture, player, false, true);
        cooldowns.forget(furniture.uuid());
        if (player.getGameMode() != GameMode.CREATIVE && location.getWorld() != null) {
            location.getWorld().dropItemNaturally(location, new ItemStack(site.breakMaterial()));
        }
        feedback.dismantled(player);
    }
}
