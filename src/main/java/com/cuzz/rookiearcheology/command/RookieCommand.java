package com.cuzz.rookiearcheology.command;

import com.cuzz.rookiearcheology.RookieArcheologyPlugin;
import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.SiteDefinition;
import com.cuzz.rookiearcheology.model.ToggleDefinition;
import com.cuzz.rookiearcheology.model.ValidationSummary;
import com.cuzz.rookiearcheology.service.CooldownService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class RookieCommand implements CommandExecutor, TabCompleter {
    private static final List<String> SUBCOMMANDS = List.of("reload", "debug");
    private final RookieArcheologyPlugin plugin;
    private final ArchaeologyRegistry registry;
    private final CooldownService cooldowns;

    public RookieCommand(RookieArcheologyPlugin plugin, ArchaeologyRegistry registry, CooldownService cooldowns) {
        this.plugin = plugin;
        this.registry = registry;
        this.cooldowns = cooldowns;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("rookiearcheology.admin")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(Component.text("/ra <reload|debug>", NamedTextColor.YELLOW));
            return true;
        }
        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> reload(sender);
            case "debug" -> debug(sender);
            default -> {
                sender.sendMessage(Component.text("Unknown subcommand. Use /ra <reload|debug>.", NamedTextColor.RED));
                yield true;
            }
        };
    }

    private boolean reload(CommandSender sender) {
        try {
            ValidationSummary summary = plugin.reloadRookieConfig();
            NamedTextColor color = summary.valid() ? NamedTextColor.GREEN : NamedTextColor.RED;
            sender.sendMessage(Component.text(
                    "RookieArcheology reloaded: " + summary.sites() + " sites, " + summary.toggles()
                            + " toggles, " + summary.errors() + " errors.",
                    color
            ));
            sender.sendMessage(Component.text("模型或纹理变更仍需执行 /ce reload all。", NamedTextColor.GRAY));
        } catch (RuntimeException exception) {
            sender.sendMessage(Component.text("Reload failed: " + exception.getMessage(), NamedTextColor.RED));
            plugin.getLogger().severe("Failed to reload RookieArcheology: " + exception.getMessage());
        }
        return true;
    }

    private boolean debug(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("This command can only be used by a player.", NamedTextColor.RED));
            return true;
        }
        BukkitFurniture furniture = CraftEngineFurniture.rayTrace(player, registry.debugRayDistance());
        if (furniture == null) {
            player.sendMessage(Component.text("No CraftEngine furniture in sight.", NamedTextColor.YELLOW));
            return true;
        }
        String variant = furniture.currentVariant().name();
        player.sendMessage(Component.text("Furniture: " + furniture.id(), NamedTextColor.GOLD));
        player.sendMessage(Component.text("Variant: " + variant, NamedTextColor.GRAY));
        SiteDefinition site = registry.site(furniture.id());
        if (site != null) {
            int stage = site.stageIndex(variant);
            player.sendMessage(Component.text("Site: " + site.name(), NamedTextColor.AQUA));
            player.sendMessage(Component.text("Stage: " + (stage + 1) + "/" + site.stages().size(), NamedTextColor.GRAY));
            player.sendMessage(Component.text(
                    "Tools: " + site.tools().stream().map(Object::toString).sorted().collect(Collectors.joining(", ")),
                    NamedTextColor.GRAY
            ));
            player.sendMessage(Component.text("Cooldown: " + cooldowns.remainingTicks(furniture.uuid()) + " ticks", NamedTextColor.GRAY));
        }
        ToggleDefinition toggle = registry.toggle(furniture.id());
        if (toggle != null) {
            player.sendMessage(Component.text("Toggle: " + toggle.name(), NamedTextColor.LIGHT_PURPLE));
            player.sendMessage(Component.text("Next: " + toggle.transitions().getOrDefault(variant, "<none>"), NamedTextColor.GRAY));
        }
        if (site == null && toggle == null) {
            player.sendMessage(Component.text("This furniture is not managed by RookieArcheology.", NamedTextColor.DARK_GRAY));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return SUBCOMMANDS.stream().filter(value -> value.startsWith(prefix)).toList();
    }
}
