package com.cuzz.rookiearcheology.menu;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.ContentDefinitions.*;
import com.cuzz.rookiearcheology.model.WorldRecords.*;
import com.cuzz.rookiearcheology.service.*;
import com.cuzz.rookiearcheology.storage.RookieStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;
import java.util.logging.Level;

public final class MenuService implements Listener {
    public static final int[] INPUT_SLOTS = {10, 12, 14};
    public static final int PREVIEW_SLOT = 16, CONFIRM_SLOT = 22;
    private enum Kind { RESTORE, JOURNAL, REWARDS, MUSEUM_LIST, MUSEUM, CLAIM }
    private static final class Menu implements InventoryHolder {
        final Kind kind;
        final UUID owner;
        final String reference, session = UUID.randomUUID().toString();
        final boolean donation;
        final Inventory inventory;
        final Map<Integer, String> buttons = new HashMap<>();
        ItemStack[] inputs = new ItemStack[3];
        int page;
        boolean closed, busy, pendingOnly;
        Menu(Kind kind, Player player, String reference, boolean donation, String title) {
            this.kind = kind; this.owner = player.getUniqueId(); this.reference = reference; this.donation = donation;
            this.inventory = Bukkit.createInventory(this, kind == Kind.RESTORE ? 27 : 54, Component.text(title));
        }
        @Override public Inventory getInventory() { return inventory; }
    }
    private final JavaPlugin plugin;
    private final ArchaeologyRegistry registry;
    private final WorldIndex index;
    private final RookieStorage store;
    private final ItemService items;
    private final DeliveryService deliveries;
    private final JournalService journal;
    private final MuseumService museums;
    private final Map<UUID, Menu> sessions = new HashMap<>();
    private boolean shuttingDown;
    public MenuService(JavaPlugin plugin, ArchaeologyRegistry registry, WorldIndex index, RookieStorage store,
                       ItemService items, DeliveryService deliveries, JournalService journal, MuseumService museums) {
        this.plugin = plugin; this.registry = registry; this.index = index; this.store = store;
        this.items = items; this.deliveries = deliveries; this.journal = journal; this.museums = museums;
    }
    private void open(Player player, Menu menu) {
        if (!player.hasPermission("rookiearcheology.use")) throw new IllegalStateException("没有使用权限。");
        if (!ItemService.empty(player.getItemOnCursor())) throw new IllegalStateException("请先把光标上的物品放回背包。");
        player.closeInventory();
        if (menu.kind == Kind.RESTORE) store.openEscrow(menu.session, menu.owner.toString(), ItemService.encode(menu.inputs));
        draw(player, menu);
        sessions.put(player.getUniqueId(), menu);
        player.openInventory(menu.inventory);
    }
    public void journal(Player player) { registry.requireReady(); open(player, new Menu(Kind.JOURNAL, player, "", false, "考古图鉴")); }
    public void rewards(Player player) { registry.requireReady(); open(player, new Menu(Kind.REWARDS, player, "", false, "收藏奖励")); }
    public void claim(Player player) { open(player, new Menu(Kind.CLAIM, player, "", false, "待领取物品")); }
    public void museum(Player player, String id, boolean donation) {
        registry.requireReady();
        if (id == null) { open(player, new Menu(Kind.MUSEUM_LIST, player, "", false, "公共博物馆")); return; }
        Museum museum = index.museums().get(id);
        if (museum == null) throw new IllegalArgumentException("未知博物馆。");
        open(player, new Menu(Kind.MUSEUM, player, id, donation, museum.name()));
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) return;
        Position pos = Position.of(event.getClickedBlock());
        Station station = index.stationAt(pos);
        Museum museum = index.museumAt(pos);
        if (station == null && museum == null) return;
        event.setCancelled(true);
        try {
            registry.requireReady();
            if (station != null) {
                if (event.getClickedBlock().getType() != Material.CRAFTING_TABLE) throw new IllegalStateException("修复台方块已不存在。");
                open(event.getPlayer(), new Menu(Kind.RESTORE, event.getPlayer(), station.id(), false, "化石修复与拼合"));
            } else {
                if (!museums.mayDonate(event.getPlayer(), museum)) throw new IllegalStateException("博物馆入口未开放。");
                museum(event.getPlayer(), museum.id(), true);
            }
        } catch (RuntimeException e) { report(event.getPlayer(), e); }
    }
    private static ItemStack icon(Material type, String name, List<String> lore) {
        ItemStack stack = new ItemStack(type);
        return describe(stack, name, lore);
    }
    private static ItemStack describe(ItemStack stack, String name, List<String> lore) {
        var meta = stack.getItemMeta();
        meta.displayName(Component.text(name).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore.stream().map(s -> Component.text(s).decoration(TextDecoration.ITALIC, false)).toList());
        stack.setItemMeta(meta); return stack;
    }
    private void draw(Player player, Menu menu) {
        menu.inventory.clear(); menu.buttons.clear();
        if (menu.kind == Kind.RESTORE) {
            ItemStack filler = icon(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
            for (int i = 0; i < 27; i++) menu.inventory.setItem(i, filler);
            for (int i = 0; i < INPUT_SLOTS.length; i++) menu.inventory.setItem(INPUT_SLOTS[i], ItemService.copy(menu.inputs[i]));
            RestorationRecipe recipe = match(menu.inputs);
            menu.inventory.setItem(PREVIEW_SLOT, recipe == null ? icon(Material.BARRIER, "暂无匹配配方", List.of("两个材料槽：10、12；工具槽：14", "清理需要骨刷；完整鱼需要两个干净部件"))
                    : describe(items.build(recipe.output().item(), recipe.output().amount(), player), "产物预览：" + recipe.name(), List.of("预览不可取走", "点击下方绿色按钮确认")));
            menu.inventory.setItem(CONFIRM_SLOT, icon(Material.LIME_DYE, "确认清理 / 拼合", List.of("点击背包物品放入，点击材料槽取回", "右键每次一个，左键移动一组", "快捷键、拖拽、双击不会转移物品")));
            return;
        }
        List<ItemStack> icons = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        String playerId = player.getUniqueId().toString();
        switch (menu.kind) {
            case JOURNAL -> {
                var unlocked = store.unlocks(playerId);
                var progress = store.progress(playerId);
                for (Artifact artifact : registry.artifacts().values()) {
                    List<String> lore = new ArrayList<>();
                    lore.add(unlocked.contains(artifact.id()) ? "完整藏品：已解锁" : "完整藏品：尚未解锁");
                    for (var row : progress) if (artifact.trackedItems().contains(row.item()))
                        lore.add(row.action() + " " + row.item() + " ×" + row.count());
                    lore.add("仅亲手出土、清理或拼合计入记录");
                    icons.add(describe(items.build(artifact.item(), 1, player), artifact.name(), lore)); actions.add("");
                }
            }
            case REWARDS -> {
                var unlocked = store.unlocks(playerId); var claimed = store.claimedRewards(playerId);
                for (Reward reward : registry.rewards().values()) {
                    String status = claimed.contains(reward.id()) ? "已领取或已存入待领取列表" : unlocked.containsAll(reward.requires()) ? "点击领取（仅一次）" : "尚未满足条件";
                    icons.add(icon(Material.EMERALD, reward.name(), List.of(status, "需要：" + String.join(", ", reward.requires()), "奖励 ID：" + reward.id())));
                    actions.add(reward.id());
                }
            }
            case MUSEUM_LIST -> {
                for (Museum museum : index.museums().values()) {
                    icons.add(icon(Material.LECTERN, museum.name(), List.of("ID：" + museum.id(), museum.enabled() ? "开放中" : "已停用", "点击查看；捐赠请到入口")));
                    actions.add(museum.id());
                }
            }
            case MUSEUM -> {
                for (Artifact artifact : registry.artifacts().values()) {
                    var donation = store.donation(menu.reference, artifact.id());
                    List<String> lore = new ArrayList<>();
                    if (donation == null) {
                        lore.add("尚未收录");
                        lore.add(menu.donation ? "点击捐赠一件成品，永久展出，不可取回" : "远程只读，请到入口捐赠");
                    } else {
                        lore.add("捐赠者：" + donation.name()); lore.add("状态：" + donation.status());
                        lore.add("同一种藏品不会重复扣物品");
                    }
                    icons.add(describe(items.build(artifact.item(), 1, player), artifact.name(), lore)); actions.add(artifact.id());
                }
            }
            case CLAIM -> {
                for (var delivery : store.deliveries(playerId)) {
                    icons.add(icon(delivery.status().equals("PENDING") ? Material.CHEST : Material.BARRIER, delivery.label(),
                            List.of(delivery.status().equals("PENDING") ? "点击领取，背包不足时保留" : "交付状态待管理员核查，不自动重发", "事务：" + delivery.id())));
                    actions.add(delivery.id());
                }
            }
            default -> { }
        }
        int maxPage = Math.max(0, (icons.size()-1)/45); menu.page = Math.max(0, Math.min(menu.page, maxPage));
        for (int slot = 0; slot < 45; slot++) {
            int i = menu.page * 45 + slot;
            if (i >= icons.size()) break;
            menu.inventory.setItem(slot, icons.get(i)); menu.buttons.put(slot, actions.get(i));
        }
        menu.inventory.setItem(45, icon(Material.ARROW, "上一页", List.of()));
        menu.inventory.setItem(49, icon(Material.BOOK, "第 " + (menu.page+1) + "/" + (maxPage+1) + " 页", List.of("背包物品不能拖入此菜单")));
        menu.inventory.setItem(53, icon(Material.ARROW, "下一页", List.of()));
    }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !menu.owner.equals(player.getUniqueId()) || menu.closed || menu.busy) return;
        if (!player.hasPermission("rookiearcheology.use")) { closeSoon(player, menu); return; }
        // Never delegate transfer semantics to vanilla: number keys, shift, drag, double-click and creative cloning cannot take previews.
        if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) return;
        if (!ItemService.empty(event.getCursor())) return;
        try {
            if (menu.kind == Kind.RESTORE) {
                registry.requireReady();
                Station station = index.stations().get(menu.reference);
                if (station == null || !station.position().loaded() || station.position().block().getType() != Material.CRAFTING_TABLE
                        || !station.position().world().equals(player.getWorld().getUID())
                        || player.getLocation().distanceSquared(station.position().location().add(.5,.5,.5)) > 36) {
                    closeSoon(player, menu); throw new IllegalStateException("已离开修复台或登记已移除。");
                }
                if (event.getRawSlot() == CONFIRM_SLOT) { craft(player, menu); return; }
                int input = -1;
                for (int i = 0; i < INPUT_SLOTS.length; i++) if (event.getRawSlot() == INPUT_SLOTS[i]) input = i;
                if (input >= 0) take(player, menu, input, event.getClick() == ClickType.RIGHT);
                else if (event.getClickedInventory() == player.getInventory()) deposit(player, menu, event.getSlot(), event.getClick() == ClickType.RIGHT);
                draw(player, menu);
                return;
            }
            if (event.getRawSlot() >= menu.inventory.getSize() || event.getRawSlot() < 0) return;
            if (event.getRawSlot() == 45) { menu.page--; draw(player, menu); return; }
            if (event.getRawSlot() == 53) { menu.page++; draw(player, menu); return; }
            String action = menu.buttons.get(event.getRawSlot());
            if (action == null || action.isBlank()) return;
            menu.busy = true;
            try {
                switch (menu.kind) {
                    case REWARDS -> journal.claimReward(player, action);
                    case MUSEUM_LIST -> { Bukkit.getScheduler().runTask(plugin, () -> { try { museum(player, action, false); } catch (RuntimeException e) { report(player, e); } }); return; }
                    case MUSEUM -> { if (!menu.donation) throw new IllegalStateException("远程只读，请到博物馆入口捐赠。"); museums.donate(player, menu.reference, action); }
                    case CLAIM -> deliveries.claim(player, action);
                    default -> { }
                }
                draw(player, menu);
            } finally { Bukkit.getScheduler().runTask(plugin, () -> menu.busy = false); }
        } catch (RuntimeException e) { report(player, e); }
    }
    private void deposit(Player player, Menu menu, int playerSlot, boolean one) {
        if (playerSlot < 0 || playerSlot >= 36) return;
        ItemStack original = player.getInventory().getItem(playerSlot);
        if (ItemService.empty(original)) return;
        String id = items.id(original);
        boolean tool = registry.recipes().values().stream().anyMatch(r -> r.tools().contains(id));
        boolean material = registry.recipes().values().stream().flatMap(r -> r.inputs().stream()).anyMatch(i -> i.item().equals(id));
        if (!tool && !material) throw new IllegalStateException("此物品不是修复材料或工具。");
        int target = tool ? 2 : -1;
        if (!tool) {
            for (int i = 0; i < 2; i++) if (!ItemService.empty(menu.inputs[i]) && menu.inputs[i].isSimilar(original) && menu.inputs[i].getAmount() < menu.inputs[i].getMaxStackSize()) { target = i; break; }
            if (target < 0) for (int i = 0; i < 2; i++) if (ItemService.empty(menu.inputs[i])) { target = i; break; }
        }
        if (target < 0) throw new IllegalStateException("材料槽已满。");
        ItemStack existing = menu.inputs[target];
        if (!ItemService.empty(existing) && !existing.isSimilar(original)) throw new IllegalStateException("请先取回原工具或材料。");
        int available = original.getMaxStackSize() - (ItemService.empty(existing) ? 0 : existing.getAmount());
        int moved = Math.min(one ? 1 : original.getAmount(), available);
        if (moved < 1) return;
        ItemStack[] next = ItemService.copies(menu.inputs);
        next[target] = original.clone(); next[target].setAmount((ItemService.empty(existing) ? 0 : existing.getAmount()) + moved);
        store.saveEscrow(menu.session, ItemService.encode(next));
        ItemStack rest = original.clone(); rest.setAmount(original.getAmount() - moved);
        player.getInventory().setItem(playerSlot, ItemService.empty(rest) ? null : rest);
        menu.inputs = next;
    }
    private void take(Player player, Menu menu, int input, boolean one) {
        ItemStack original = menu.inputs[input];
        if (ItemService.empty(original)) return;
        ItemStack move = original.clone(); move.setAmount(one ? 1 : original.getAmount());
        if (!ItemService.fits(player, List.of(move))) throw new IllegalStateException("背包空间不足。");
        ItemStack[] next = ItemService.copies(menu.inputs);
        next[input].setAmount(original.getAmount() - move.getAmount());
        if (ItemService.empty(next[input])) next[input] = null;
        store.saveEscrow(menu.session, ItemService.encode(next));
        player.getInventory().addItem(move);
        menu.inputs = next;
    }
    private RestorationRecipe match(ItemStack[] inputs) {
        Map<String,Integer> held = new HashMap<>();
        for (int i = 0; i < 2; i++) if (!ItemService.empty(inputs[i])) held.merge(items.id(inputs[i]), inputs[i].getAmount(), Integer::sum);
        for (RestorationRecipe recipe : registry.recipes().values()) {
            Map<String,Integer> needed = new HashMap<>();
            recipe.inputs().forEach(i -> needed.merge(i.item(), i.amount(), Integer::sum));
            if (!needed.keySet().equals(held.keySet())) continue;
            if (needed.entrySet().stream().anyMatch(e -> held.get(e.getKey()) < e.getValue())) continue;
            if (!recipe.tools().isEmpty() && !recipe.tools().contains(items.id(inputs[2]))) continue;
            return recipe;
        }
        return null;
    }
    private void craft(Player player, Menu menu) {
        RestorationRecipe recipe = match(menu.inputs);
        if (recipe == null) throw new IllegalStateException("材料或工具不匹配。");
        ItemStack output = items.build(recipe.output().item(), recipe.output().amount(), player);
        if (!ItemService.fits(player, List.of(output))) throw new IllegalStateException("背包空间不足，未消耗材料。");
        ItemStack[] next = ItemService.copies(menu.inputs);
        for (Ingredient ingredient : recipe.inputs()) {
            int left = ingredient.amount();
            for (int i = 0; i < 2 && left > 0; i++) {
                if (ingredient.item().equals(items.id(next[i]))) {
                    int used = Math.min(left, next[i].getAmount()); left -= used;
                    next[i].setAmount(next[i].getAmount() - used);
                    if (ItemService.empty(next[i])) next[i] = null;
                }
            }
            if (left > 0) throw new IllegalStateException("材料已变化。");
        }
        if (recipe.toolDamage() > 0 && player.getGameMode() != GameMode.CREATIVE) {
            if (ItemService.empty(next[2]) || !(next[2].getItemMeta() instanceof org.bukkit.inventory.meta.Damageable damageable))
                throw new IllegalStateException("工具不可损耗。");
            // The durable escrow is authoritative; mutate only a clone until the SQLite transaction commits.
            int max = damageable.hasMaxDamage() ? damageable.getMaxDamage() : next[2].getType().getMaxDurability();
            if (max < 1) throw new IllegalStateException("工具没有耐久。");
            int damage = damageable.getDamage() + recipe.toolDamage();
            if (damage >= max) next[2] = null;
            else { damageable.setDamage(damage); next[2].setItemMeta(damageable); }
        }
        menu.busy = true;
        try {
            String event = "restore:" + UUID.randomUUID();
            var action = journal.action(player, recipe.output().item(), recipe.action(), event);
            String delivery = store.craft(menu.session, player.getUniqueId().toString(), recipe.id(), ItemService.encode(next),
                    ItemService.encode(List.of(output)), action);
            menu.inputs = next;
            draw(player, menu);
            deliveries.claim(player, delivery);
            player.sendMessage("完成：" + recipe.name() + (action == null ? "" : "；图鉴进度已记录。"));
        } finally { Bukkit.getScheduler().runTask(plugin, () -> menu.busy = false); }
    }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void drag(InventoryDragEvent event) { if (event.getView().getTopInventory().getHolder() instanceof Menu) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.MONITOR)
    public void close(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof Menu menu && event.getPlayer() instanceof Player player) closeSession(player, menu);
    }
    private void closeSession(Player player, Menu menu) {
        if (menu.closed) return;
        menu.closed = true;
        sessions.remove(menu.owner, menu);
        if (menu.kind != Kind.RESTORE) return;
        try {
            boolean empty = Arrays.stream(menu.inputs).allMatch(ItemService::empty);
            String delivery = store.closeEscrow(menu.session, menu.owner.toString(), "修复台退还材料", empty);
            menu.inventory.clear(); menu.inputs = new ItemStack[3];
            if (delivery != null && !shuttingDown && !menu.pendingOnly && player != null && player.isOnline() && !player.isDead())
                deliveries.claim(player, delivery);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Escrow needs review: " + menu.session + " player=" + menu.owner, e);
            if (player != null) player.sendMessage("材料已保存在修复会话中，需管理员核查：" + menu.session);
        }
    }
    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent event) {
        Menu menu = sessions.get(event.getPlayer().getUniqueId());
        if (menu != null) { menu.pendingOnly = true; closeSession(event.getPlayer(), menu); }
    }
    @EventHandler(priority = EventPriority.LOWEST)
    public void death(PlayerDeathEvent event) {
        Menu menu = sessions.get(event.getEntity().getUniqueId());
        if (menu != null) { menu.pendingOnly = true; closeSession(event.getEntity(), menu); }
    }
    public void closeAll(boolean shutdown) {
        shuttingDown = shutdown;
        for (Menu menu : List.copyOf(sessions.values())) {
            Player player = Bukkit.getPlayer(menu.owner);
            closeSession(player, menu);
            if (player != null && player.isOnline()) player.closeInventory();
        }
    }
    private void closeSoon(Player player, Menu menu) {
        Bukkit.getScheduler().runTask(plugin, () -> { if (player.getOpenInventory().getTopInventory().getHolder() == menu) player.closeInventory(); });
    }
    private void report(Player player, RuntimeException exception) {
        if (exception instanceof RookieStorage.StorageException) plugin.getLogger().log(Level.SEVERE, "Menu database operation failed", exception);
        player.sendMessage(exception.getMessage() == null ? "操作失败，请联系管理员。" : exception.getMessage());
    }
}
