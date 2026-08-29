package com.cuzz.rookiearcheology;

import com.cuzz.rookiearcheology.command.RookieCommand;
import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.listener.ArchaeologyListener;
import com.cuzz.rookiearcheology.model.ValidationSummary;
import com.cuzz.rookiearcheology.service.CooldownService;
import com.cuzz.rookiearcheology.service.DropService;
import com.cuzz.rookiearcheology.service.DurabilityService;
import com.cuzz.rookiearcheology.service.FeedbackService;
import com.cuzz.rookiearcheology.service.FurnitureOperationService;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

public final class RookieArcheologyPlugin extends JavaPlugin implements Listener {
    private ArchaeologyRegistry registry;
    private CooldownService cooldowns;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.registry = new ArchaeologyRegistry(this);
        this.cooldowns = new CooldownService();

        registry.load(getConfig());

        FeedbackService feedback = new FeedbackService(this, registry);
        ArchaeologyListener archaeologyListener = new ArchaeologyListener(
                registry,
                cooldowns,
                feedback,
                new DropService(this),
                new DurabilityService(),
                new FurnitureOperationService(this)
        );
        getServer().getPluginManager().registerEvents(archaeologyListener, this);
        getServer().getPluginManager().registerEvents(this, this);

        PluginCommand command = getCommand("ra");
        if (command == null) {
            throw new IllegalStateException("Command 'ra' is missing from plugin.yml");
        }
        RookieCommand rookieCommand = new RookieCommand(this, registry, cooldowns);
        command.setExecutor(rookieCommand);
        command.setTabCompleter(rookieCommand);

        ValidationSummary summary = registry.validateAgainstCraftEngine();
        getLogger().info("RookieArcheology enabled with " + summary.sites() + " sites and " + summary.toggles() + " toggles.");
    }

    @Override
    public void onDisable() {
        if (cooldowns != null) {
            cooldowns.clear();
        }
    }

    @EventHandler
    public void onCraftEngineReload(CraftEngineReloadEvent event) {
        ValidationSummary summary = registry.validateAgainstCraftEngine();
        if (!summary.valid()) {
            getLogger().severe("CraftEngine reload validation failed with " + summary.errors() + " error(s).");
        }
    }

    public ValidationSummary reloadRookieConfig() {
        reloadConfig();
        registry.load(getConfig());
        cooldowns.clear();
        return registry.validateAgainstCraftEngine();
    }
}
