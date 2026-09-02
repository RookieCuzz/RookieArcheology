package com.cuzz.rookiearcheology.command;

import com.cuzz.rookiearcheology.RookieArcheologyPlugin;
import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.listener.ArchaeologyListener;
import com.cuzz.rookiearcheology.model.WorldRecords.*;
import com.cuzz.rookiearcheology.service.NativeArchaeologyService;
import com.cuzz.rookiearcheology.service.RookieKeys;
import com.cuzz.rookiearcheology.storage.RookieStorage;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BrushableBlock;
import org.bukkit.block.data.Brushable;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import java.util.logging.Level;

public final class RookieCommand implements CommandExecutor, TabCompleter {
    private final RookieArcheologyPlugin plugin;
    public RookieCommand(RookieArcheologyPlugin plugin) { this.plugin = plugin; }
    @Override public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        try {
            if (args.length == 0) { help(sender); return true; }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "journal" -> { use(sender); plugin.menus().journal(player(sender)); }
                case "rewards" -> { use(sender); plugin.menus().rewards(player(sender)); }
                case "claim" -> {
                    use(sender);
                    if (args.length > 1 && args[1].equalsIgnoreCase("all")) sender.sendMessage("已领取 " + plugin.deliveries().claimAll(player(sender)) + " 份物品。");
                    else plugin.menus().claim(player(sender));
                }
                case "museum" -> museum(sender, args);
                case "site" -> { admin(sender); site(sender, args); }
                case "station" -> { admin(sender); station(sender, args); }
                case "legacy" -> {
                    admin(sender);
                    if (args.length > 1 && args[1].equalsIgnoreCase("purge")) { need(args, 3, "/ra legacy purge <world|all>"); plugin.legacy().purge(sender, args[2]); }
                    else sender.sendMessage(plugin.legacy().status());
                }
                case "reload" -> {
                    admin(sender);
                    var result = plugin.reloadRookieConfig();
                    sender.sendMessage("RookieArcheology reloaded: " + result.sites() + " large sites, " + plugin.registry().artifacts().size() + " artifacts.");
                    sender.sendMessage("已埋入古物和奖励记录未重置。模型变更还需 /ce reload all。");
                }
                case "debug" -> {
                    admin(sender);
                    if (args.length > 1 && args[1].equalsIgnoreCase("reviews")) {
                        var reviews = plugin.store().reviews();
                        sender.sendMessage("REVIEW records: " + reviews.size());
                        reviews.forEach(sender::sendMessage);
                    } else debug(player(sender));
                }
                default -> help(sender);
            }
        } catch (RuntimeException e) {
            if (e instanceof RookieStorage.StorageException || !(e instanceof IllegalArgumentException || e instanceof IllegalStateException))
                plugin.getLogger().log(Level.SEVERE, "Command failed", e);
            sender.sendMessage(e.getMessage() == null ? "操作失败，请查看服务器日志。" : e.getMessage());
        }
        return true;
    }
    private void site(CommandSender sender, String[] args) {
        need(args, 3, "/ra site <create|reset|remove> <id> [pool]");
        Player player = player(sender);
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "create" -> {
                need(args, 4, "/ra site create <id> <pool>");
                plugin.nativeSites().create(player, args[2], args[3], target(player));
                sender.sendMessage("已创建原版考古点：" + args[2]);
            }
            case "reset" -> {
                plugin.nativeSites().requestReset(player, args[2]);
            }
            case "remove" -> plugin.nativeSites().requestRemove(player, args[2]);
            default -> throw new IllegalArgumentException("/ra site <create|reset|remove> <id> [pool]");
        }
    }
    private void station(CommandSender sender, String[] args) {
        need(args, 3, "/ra station <add|remove> <id>");
        ArchaeologyRegistry.validId(args[2]);
        if (args[1].equalsIgnoreCase("remove")) {
            if (!plugin.index().stations().containsKey(args[2])) throw new IllegalArgumentException("未知修复台。");
            plugin.menus().closeAll(false);
            plugin.index().removeStation(args[2]); sender.sendMessage("已解除修复台：" + args[2]); return;
        }
        if (!args[1].equalsIgnoreCase("add")) throw new IllegalArgumentException("/ra station <add|remove> <id>");
        Block block = target(player(sender));
        if (block.getType() != Material.CRAFTING_TABLE) throw new IllegalArgumentException("请对准原版工作台。");
        Position pos = Position.of(block);
        if (plugin.index().stations().containsKey(args[2]) || plugin.index().reserved(pos) || NativeArchaeologyService.furnitureAt(block))
            throw new IllegalArgumentException("修复台 ID 或位置已被占用。");
        plugin.index().put(new Station(args[2], pos)); sender.sendMessage("已登记修复台：" + args[2]);
    }
    private void museum(CommandSender sender, String[] args) {
        if (args.length < 2) { use(sender); plugin.menus().museum(player(sender), null, false); return; }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "create" -> {
                admin(sender); need(args, 4, "/ra museum create <id> <name>");
                plugin.museums().create(args[2], String.join(" ", Arrays.copyOfRange(args, 3, args.length)), target(player(sender)));
                sender.sendMessage("已创建公共博物馆：" + args[2]);
            }
            case "enable", "disable" -> {
                admin(sender); need(args, 3, "/ra museum <enable|disable> <id>");
                plugin.museums().enabled(args[2], args[1].equalsIgnoreCase("enable"));
                sender.sendMessage("博物馆状态已更新；捐赠和奖励历史保留。");
            }
            case "exhibit" -> {
                admin(sender); need(args, 5, "/ra museum exhibit <set|unset> <museum> <artifact>");
                if (args[2].equalsIgnoreCase("set")) plugin.museums().setExhibit(args[3], args[4], target(player(sender)), player(sender).getLocation().getYaw());
                else if (args[2].equalsIgnoreCase("unset")) plugin.museums().unsetExhibit(args[3], args[4]);
                else throw new IllegalArgumentException("展位操作必须是 set 或 unset。");
                sender.sendMessage("展位已更新：" + args[3] + ":" + args[4]);
            }
            default -> { use(sender); plugin.menus().museum(player(sender), args[1], false); }
        }
    }
    private void debug(Player player) {
        var furniture = CraftEngineFurniture.rayTrace(player, plugin.registry().debugRayDistance());
        if (furniture != null) {
            player.sendMessage("Furniture: " + furniture.id());
            player.sendMessage("Variant: " + furniture.currentVariant().name());
            player.sendMessage("Instance-v2: " + ArchaeologyListener.current(furniture));
            var site = plugin.registry().site(furniture.id());
            if (site != null) {
                var stage = site.stage(furniture.currentVariant().name());
                player.sendMessage("Stage: " + (site.stageIndex(furniture.currentVariant().name()) + 1) + "/" + site.stages().size());
                player.sendMessage("Hits: " + ArchaeologyListener.progress(furniture) + "/" + (stage == null ? "?" : stage.hits()));
                player.sendMessage("Tools: " + (stage == null ? "invalid-stage" : stage.tools()));
                player.sendMessage("Cooldown: " + plugin.cooldowns().remainingTicks(furniture.uuid()) + " ticks");
            }
            String exhibit = furniture.getBukkitEntity().getPersistentDataContainer().get(RookieKeys.MUSEUM_EXHIBIT, PersistentDataType.STRING);
            if (exhibit != null) player.sendMessage("Exhibit: " + exhibit);
            return;
        }
        Block block = target(player);
        Position pos = Position.of(block);
        NativeSite site = plugin.index().siteAt(pos);
        if (site != null) {
            player.sendMessage("Native: " + site.id());
            player.sendMessage("Pool: " + site.pool() + " Generation: " + site.generation() + " Exhausted: " + site.exhausted());
            if (block.getState() instanceof BrushableBlock state) {
                player.sendMessage("Item: " + state.getPersistentDataContainer().get(RookieKeys.NATIVE_ITEM, PersistentDataType.STRING));
                Brushable brushable = (Brushable)block.getBlockData();
                player.sendMessage("Dusted: " + brushable.getDusted() + "/" + brushable.getMaximumDusted());
                player.sendMessage("Tool: minecraft:brush / CE brush; vanilla brushing cooldown");
            }
            return;
        }
        Station station = plugin.index().stationAt(pos);
        if (station != null) { player.sendMessage("Station: " + station.id()); return; }
        Museum museum = plugin.index().museumAt(pos);
        if (museum != null) { player.sendMessage("Museum: " + museum.id() + " Enabled: " + museum.enabled()); return; }
        var exhibits = plugin.index().exhibits().values().stream().filter(e -> e.position().equals(pos)).toList();
        if (!exhibits.isEmpty()) { exhibits.forEach(e -> player.sendMessage("Exhibit: " + e.id())); return; }
        player.sendMessage("No RookieArcheology target. Block: " + block.getType());
    }
    private Block target(Player player) {
        Block block = player.getTargetBlockExact((int)Math.ceil(plugin.registry().debugRayDistance()), FluidCollisionMode.NEVER);
        if (block == null) throw new IllegalArgumentException("视线范围内没有方块。");
        return block;
    }
    private static Player player(CommandSender sender) { if (sender instanceof Player player) return player; throw new IllegalArgumentException("此命令需要玩家执行。"); }
    private static void admin(CommandSender sender) { if (!sender.hasPermission("rookiearcheology.admin")) throw new IllegalStateException("没有管理权限。"); }
    private static void use(CommandSender sender) { if (!sender.hasPermission("rookiearcheology.use")) throw new IllegalStateException("没有使用权限。"); }
    private static void need(String[] args, int length, String usage) { if (args.length < length) throw new IllegalArgumentException(usage); }
    private static void help(CommandSender sender) {
        sender.sendMessage("/ra journal | rewards | claim [all] | museum [id]");
        if (sender.hasPermission("rookiearcheology.admin")) sender.sendMessage("/ra site | station | museum create/exhibit/enable/disable | legacy purge/status | reload | debug [reviews]");
    }
    @Override public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        List<String> values = new ArrayList<>();
        boolean admin = sender.hasPermission("rookiearcheology.admin");
        if (args.length == 1) {
            values.addAll(List.of("journal", "rewards", "claim", "museum"));
            if (admin) values.addAll(List.of("site", "station", "legacy", "reload", "debug"));
        } else if (args.length == 2) {
            switch (args[0]) {
                case "site" -> { if (admin) values.addAll(List.of("create", "reset", "remove")); }
                case "station" -> { if (admin) values.addAll(List.of("add", "remove")); }
                case "museum" -> { values.addAll(plugin.index().museums().keySet()); if (admin) values.addAll(List.of("create", "exhibit", "enable", "disable")); }
                case "legacy" -> { if (admin) values.addAll(List.of("purge", "status")); }
                case "debug" -> { if (admin) values.add("reviews"); }
                case "claim" -> values.add("all");
                default -> { }
            }
        } else if (admin) {
            if (args[0].equals("site") && args.length == 3) { values.addAll(plugin.index().sites().keySet()); if (args[1].equals("reset")) values.add("all"); }
            if (args[0].equals("site") && args[1].equals("create") && args.length == 4) values.addAll(plugin.registry().pools().keySet());
            if (args[0].equals("station") && args.length == 3) values.addAll(plugin.index().stations().keySet());
            if (args[0].equals("legacy") && args.length == 3) { values.add("all"); Bukkit.getWorlds().forEach(w -> values.add(w.getName())); }
            if (args[0].equals("museum")) {
                if (args[1].equals("exhibit")) {
                    if (args.length == 3) values.addAll(List.of("set", "unset"));
                    if (args.length == 4) values.addAll(plugin.index().museums().keySet());
                    if (args.length == 5) values.addAll(plugin.registry().artifacts().keySet());
                } else if (args.length == 3) values.addAll(plugin.index().museums().keySet());
            }
        }
        String prefix = args[args.length-1].toLowerCase(Locale.ROOT);
        return values.stream().filter(s -> s.startsWith(prefix)).distinct().sorted().toList();
    }
}
