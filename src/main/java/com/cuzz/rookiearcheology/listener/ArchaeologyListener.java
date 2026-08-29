package com.cuzz.rookiearcheology.listener;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.SiteDefinition;
import com.cuzz.rookiearcheology.model.ToggleDefinition;
import com.cuzz.rookiearcheology.service.CooldownService;
import com.cuzz.rookiearcheology.service.DropService;
import com.cuzz.rookiearcheology.service.DurabilityService;
import com.cuzz.rookiearcheology.service.FeedbackService;
import com.cuzz.rookiearcheology.service.FurnitureOperationService;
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
    private final FurnitureOperationService operations;

    public ArchaeologyListener(
            ArchaeologyRegistry registry,
            CooldownService cooldowns,
            FeedbackService feedback,
            DropService drops,
            DurabilityService durability,
            FurnitureOperationService operations
    ) {
        this.registry = registry;
        this.cooldowns = cooldowns;
        this.feedback = feedback;
        this.drops = drops;
        this.durability = durability;
        this.operations = operations;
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
                scheduleDismantle(player, furniture, site, event.location());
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
        int toolSlot = player.getInventory().getHeldItemSlot();
        if (site.isFinalStage(currentVariant)) {
            scheduleCompletion(player, furniture, site, currentVariant, toolSlot, effectLocation);
            return;
        }

        String nextVariant = site.stages().get(currentIndex + 1);
        scheduleProgression(player, furniture, site, currentVariant, nextVariant, toolSlot,
                effectLocation, currentIndex + 2);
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
        Location soundLocation = event.location().clone();
        Location anchor = furniture.location().clone();
        operations.runNextTick(() -> {
            if (!isExpectedVariant(furniture, current)) {
                return;
            }
            if (furniture.setVariant(next, true)) {
                furniture.saveIfDirty();
                feedback.toggle(soundLocation, toggle);
                operations.cleanupOrphanColliders(anchor);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFurnitureBreak(FurnitureBreakEvent event) {
        SiteDefinition site = registry.site(event.furniture().id());
        if (site == null) {
            return;
        }
        event.setCancelled(true);
        event.setDropItems(false);
        if (!event.player().isSneaking()) {
            feedback.wrongTool(event.player(), site.tools());
            return;
        }
        scheduleDismantle(event.player(), event.furniture(), site, event.location());
    }

    private void scheduleProgression(
            Player player,
            BukkitFurniture furniture,
            SiteDefinition site,
            String expectedVariant,
            String nextVariant,
            int toolSlot,
            Location effectLocation,
            int progress
    ) {
        Location anchor = furniture.location().clone();
        operations.runNextTick(() -> {
            if (!isExpectedVariant(furniture, expectedVariant)) {
                cooldowns.forget(furniture.uuid());
                return;
            }
            if (!furniture.setVariant(nextVariant, true)) {
                cooldowns.forget(furniture.uuid());
                return;
            }
            furniture.saveIfDirty();
            damageToolInSlot(player, site, toolSlot);
            feedback.progress(player, site, effectLocation, progress, site.stages().size());
            operations.cleanupOrphanColliders(anchor);
        });
    }

    private void scheduleCompletion(
            Player player,
            BukkitFurniture furniture,
            SiteDefinition site,
            String expectedVariant,
            int toolSlot,
            Location effectLocation
    ) {
        Location dropLocation = furniture.getDropLocation().clone();
        operations.runNextTick(() -> {
            if (!isExpectedVariant(furniture, expectedVariant)) {
                cooldowns.forget(furniture.uuid());
                return;
            }
            operations.removeFurniture(furniture, player, false);
            cooldowns.forget(furniture.uuid());
            drops.drop(dropLocation, player, site.finalDrops());
            damageToolInSlot(player, site, toolSlot);
            feedback.complete(player, site, effectLocation);
        });
    }

    private void scheduleDismantle(Player player, BukkitFurniture furniture, SiteDefinition site, Location location) {
        Location dropLocation = location.clone();
        operations.runNextTick(() -> {
            if (!furniture.isValid()) {
                cooldowns.forget(furniture.uuid());
                return;
            }
            operations.removeFurniture(furniture, player, true);
            cooldowns.forget(furniture.uuid());
            if (player.getGameMode() != GameMode.CREATIVE && dropLocation.getWorld() != null) {
                dropLocation.getWorld().dropItemNaturally(dropLocation, new ItemStack(site.breakMaterial()));
            }
            feedback.dismantled(player);
        });
    }

    private void damageToolInSlot(Player player, SiteDefinition site, int slot) {
        ItemStack tool = player.getInventory().getItem(slot);
        if (tool == null || !site.accepts(CraftEngineItems.getCustomItemId(tool))) {
            return;
        }
        durability.damageSuccessfulTool(player, tool);
    }

    private boolean isExpectedVariant(BukkitFurniture furniture, String expectedVariant) {
        return furniture.isValid() && expectedVariant.equals(furniture.currentVariant().name());
    }
}
