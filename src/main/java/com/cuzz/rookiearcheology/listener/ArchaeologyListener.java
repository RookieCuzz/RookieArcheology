package com.cuzz.rookiearcheology.listener;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.*;
import com.cuzz.rookiearcheology.service.*;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.api.event.*;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

public final class ArchaeologyListener implements Listener {
    private final JavaPlugin plugin;
    private final ArchaeologyRegistry registry;
    private final CooldownService cooldowns;
    private final FeedbackService feedback;
    private final FurnitureOperationService operations;
    private final ItemService items;
    private final JournalService journal;
    private final DurabilityService durability = new DurabilityService();
    private final Set<UUID> pending = new HashSet<>();

    public ArchaeologyListener(JavaPlugin plugin, ArchaeologyRegistry registry, CooldownService cooldowns,
                               FeedbackService feedback, FurnitureOperationService operations, ItemService items, JournalService journal) {
        this.plugin = plugin; this.registry = registry; this.cooldowns = cooldowns; this.feedback = feedback;
        this.operations = operations; this.items = items; this.journal = journal;
    }
    public static boolean current(BukkitFurniture furniture) {
        var entity = furniture.getBukkitEntity();
        return entity != null && entity.getPersistentDataContainer().getOrDefault(RookieKeys.INSTANCE_VERSION, PersistentDataType.INTEGER, 0) >= 2;
    }
    public static int progress(BukkitFurniture furniture) {
        var entity = furniture.getBukkitEntity();
        if (entity == null) return 0;
        var data = entity.getPersistentDataContainer();
        if (!furniture.currentVariant().name().equals(data.get(RookieKeys.STAGE_VARIANT, PersistentDataType.STRING))) return 0;
        return Math.max(0, data.getOrDefault(RookieKeys.STAGE_HITS, PersistentDataType.INTEGER, 0));
    }
    private static void saveProgress(BukkitFurniture furniture, int hits) {
        var data = furniture.getBukkitEntity().getPersistentDataContainer();
        data.set(RookieKeys.STAGE_VARIANT, PersistentDataType.STRING, furniture.currentVariant().name());
        data.set(RookieKeys.STAGE_HITS, PersistentDataType.INTEGER, hits);
        furniture.saveIfDirty();
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void placed(FurniturePlaceEvent event) {
        if (registry.site(event.furniture().id()) == null) return;
        event.furniture().getBukkitEntity().getPersistentDataContainer().set(RookieKeys.INSTANCE_VERSION, PersistentDataType.INTEGER, 2);
        saveProgress(event.furniture(), 0);
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void hit(FurnitureHitEvent event) {
        BukkitFurniture furniture = event.furniture();
        SiteDefinition site = registry.site(furniture.id());
        if (site == null) return;
        event.setCancelled(true);
        Player player = event.player();
        if (!player.hasPermission("rookiearcheology.use") || !registry.ready() || !current(furniture) || !furniture.isValid()) return;
        StageDefinition stage = site.stage(furniture.currentVariant().name());
        if (stage == null) { player.sendMessage("家具阶段不在当前配置中，未执行操作。"); return; }
        int slot = player.getInventory().getHeldItemSlot();
        ItemStack tool = player.getInventory().getItem(slot);
        if (!stage.accepts(ItemService.empty(tool) ? null : CraftEngineItems.getCustomItemId(tool))) {
            if (player.isSneaking()) dismantle(player, furniture, site);
            else feedback.wrongTool(player, stage.tools());
            return;
        }
        if (pending.contains(furniture.uuid())) return;
        if (!cooldowns.acquire(furniture.uuid(), site.cooldownTicks())) { feedback.cooldown(player, cooldowns.remainingTicks(furniture.uuid())); return; }
        pending.add(furniture.uuid());
        String variant = furniture.currentVariant().name();
        int oldHits = progress(furniture);
        ItemStack expected = tool.clone();
        GameMode expectedMode = player.getGameMode();
        Location effect = event.hitPoint().clone();
        operations.runNextTick(() -> {
            try {
                ItemStack held = player.getInventory().getItem(slot);
                if (!player.isOnline() || player.isDead() || player.getGameMode() != expectedMode || player.getInventory().getHeldItemSlot() != slot
                        || !expected.equals(held) || !player.hasPermission("rookiearcheology.use") || !registry.ready()
                        || registry.site(furniture.id()) != site || !furniture.isValid()
                        || !player.getWorld().equals(furniture.location().getWorld()) || player.getLocation().distanceSquared(furniture.location()) > 64
                        || !variant.equals(furniture.currentVariant().name()) || progress(furniture) != oldHits) {
                    cooldowns.forget(furniture.uuid()); return;
                }
                int hits = oldHits + 1;
                int index = site.stageIndex(variant);
                if (hits < stage.hits()) {
                    saveProgress(furniture, hits);
                } else if (!site.isFinalStage(variant)) {
                    if (!operations.setVariant(furniture, site.stages().get(index + 1).variant())) return;
                    saveProgress(furniture, 0);
                } else {
                    List<ItemStack> outputs = new ArrayList<>();
                    for (DropDefinition drop : site.finalDrops())
                        if (ThreadLocalRandom.current().nextDouble() < drop.chance()) outputs.add(items.build(drop.itemId().toString(), drop.amount(), player));
                    Location dropAt = furniture.getDropLocation().clone();
                    // Durable intent precedes removal/drops. A crash leaves REVIEW,
                    // never a replayable second copy of the final fossil.
                    String tx = journal.prepareExcavation(player, furniture.uuid().toString(), outputs);
                    if (!operations.removeFurniture(furniture, player, false)) { journal.cancelExcavation(tx); return; }
                    durability.damageSuccessfulTool(player, held);
                    var actions = new ArrayList<com.cuzz.rookiearcheology.storage.RookieStorage.ActionRecord>();
                    for (int i = 0; i < outputs.size(); i++) {
                        ItemStack output = outputs.get(i);
                        int remaining = output.getAmount();
                        while (remaining > 0) {
                            ItemStack part = output.clone(); part.setAmount(Math.min(remaining, part.getMaxStackSize())); remaining -= part.getAmount();
                            var entity = dropAt.getWorld().dropItemNaturally(dropAt, part);
                            if (entity.isValid()) {
                                var action = journal.action(player, items.id(part), "excavate", "furniture:" + furniture.uuid() + ":" + i);
                                if (action != null) actions.add(action);
                            }
                        }
                    }
                    journal.commitExcavation(tx, actions);
                    cooldowns.forget(furniture.uuid());
                    feedback.complete(player, site, effect);
                    return;
                }
                durability.damageSuccessfulTool(player, held);
                feedback.progress(player, site, effect, index + 1, site.stages().size());
                if (stage.hits() > 1) player.sendMessage("当前工序：" + Math.min(hits, stage.hits()) + "/" + stage.hits());
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "Furniture operation failed " + furniture.uuid(), e);
                player.sendMessage("操作失败，请联系管理员；不会自动重试掉落。");
            } finally { pending.remove(furniture.uuid()); }
        });
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(FurnitureInteractEvent event) {
        if (event.hand() != InteractionHand.MAIN_HAND || !registry.ready()) return;
        var toggle = registry.toggle(event.furniture().id());
        if (toggle == null) return;
        event.setCancelled(true);
        if (!event.player().hasPermission("rookiearcheology.use")) return;
        var furniture = event.furniture();
        String current = furniture.currentVariant().name(), next = toggle.transitions().get(current);
        if (next == null || !cooldowns.acquire(furniture.uuid(), 4)) return;
        operations.runNextTick(() -> {
            if (furniture.isValid() && furniture.currentVariant().name().equals(current) && operations.setVariant(furniture, next))
                feedback.toggle(furniture.location(), toggle);
        });
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void broken(FurnitureBreakEvent event) {
        SiteDefinition site = registry.site(event.furniture().id());
        if (site == null) return;
        event.setCancelled(true); event.setDropItems(false);
        var stage = site.stage(event.furniture().currentVariant().name());
        ItemStack tool = event.player().getInventory().getItemInMainHand();
        if (stage != null && event.player().isSneaking() && !stage.accepts(ItemService.empty(tool) ? null : CraftEngineItems.getCustomItemId(tool)))
            dismantle(event.player(), event.furniture(), site);
    }
    private void dismantle(Player player, BukkitFurniture furniture, SiteDefinition site) {
        if (!current(furniture) || !player.hasPermission("rookiearcheology.use") || !pending.add(furniture.uuid())) return;
        operations.runNextTick(() -> {
            try {
                if (!player.isOnline() || !player.isSneaking() || !furniture.isValid()) return;
                StageDefinition stage = site.stage(furniture.currentVariant().name());
                ItemStack held = player.getInventory().getItemInMainHand();
                if (stage == null || stage.accepts(ItemService.empty(held) ? null : CraftEngineItems.getCustomItemId(held))) return;
                Location at = furniture.getDropLocation().clone();
                if (operations.removeFurniture(furniture, player, true)) {
                    if (player.getGameMode() != GameMode.CREATIVE) at.getWorld().dropItemNaturally(at, new ItemStack(site.breakMaterial()));
                    cooldowns.forget(furniture.uuid()); feedback.dismantled(player);
                }
            } finally { pending.remove(furniture.uuid()); }
        });
    }
}
