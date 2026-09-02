package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.config.ArchaeologyRegistry;
import com.cuzz.rookiearcheology.model.FeedbackDefinition;
import com.cuzz.rookiearcheology.model.SiteDefinition;
import com.cuzz.rookiearcheology.model.ToggleDefinition;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

public final class FeedbackService {
    private final Plugin plugin;
    private final ArchaeologyRegistry registry;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    public FeedbackService(Plugin plugin, ArchaeologyRegistry registry) {
        this.plugin = plugin;
        this.registry = registry;
    }

    public void progress(Player player, SiteDefinition site, Location location, int current, int total) {
        playProfile(site, location);
        actionBar(player, registry.progressMessage()
                .replace("{current}", Integer.toString(current))
                .replace("{total}", Integer.toString(total)));
    }

    public void complete(Player player, SiteDefinition site, Location location) {
        playProfile(site, location);
        actionBar(player, registry.completeMessage());
    }

    public void wrongTool(Player player, Set<net.momirealms.craftengine.core.util.Key> tools) {
        String names = tools.stream().map(Object::toString).sorted().collect(Collectors.joining(", "));
        actionBar(player, registry.wrongToolMessage().replace("{tools}", names));
    }

    public void cooldown(Player player, long ticks) {
        actionBar(player, registry.cooldownMessage().replace("{ticks}", Long.toString(ticks)));
    }

    public void dismantled(Player player) {
        actionBar(player, registry.dismantleMessage());
    }

    public void toggle(Location location, ToggleDefinition toggle) {
        World world = location.getWorld();
        if (world != null) {
            world.playSound(location, toggle.sound(), SoundCategory.BLOCKS, toggle.volume(), toggle.pitch());
        }
    }

    private void playProfile(SiteDefinition site, Location location) {
        FeedbackDefinition profile = registry.feedback(site.feedback());
        if (profile == null) {
            return;
        }
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        world.playSound(location, profile.sound(), SoundCategory.BLOCKS, profile.volume(), profile.pitch());
        try {
            Particle particle = Particle.valueOf(profile.particle().toUpperCase(Locale.ROOT));
            BlockData blockData = profile.particleMaterial().createBlockData();
            world.spawnParticle(
                    particle,
                    location.clone().add(0.0D, 0.45D, 0.0D),
                    profile.particleCount(),
                    profile.offset(),
                    profile.offset(),
                    profile.offset(),
                    profile.extra(),
                    particle.getDataType() == BlockData.class ? blockData : null,
                    true
            );
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning("Unable to play particle profile " + profile.name() + ": " + exception.getMessage());
        }
    }

    private void actionBar(Player player, String message) {
        Component component = miniMessage.deserialize(message);
        player.sendActionBar(component);
    }
}
