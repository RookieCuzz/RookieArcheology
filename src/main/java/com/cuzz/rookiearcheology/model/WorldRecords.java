package com.cuzz.rookiearcheology.model;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import java.util.UUID;

public final class WorldRecords {
    private WorldRecords() { }
    public record Position(UUID world, int x, int y, int z) {
        public static Position of(Block block) { return new Position(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()); }
        public static Position of(Location loc) { return new Position(loc.getWorld().getUID(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()); }
        public World loadedWorld() { return Bukkit.getWorld(world); }
        public boolean loaded() { World w = loadedWorld(); return w != null && w.isChunkLoaded(x >> 4, z >> 4); }
        public Block block() { World w = loadedWorld(); if (w == null) throw new IllegalStateException("World unavailable: " + world); return w.getBlockAt(x, y, z); }
        public Location location() { return new Location(loadedWorld(), x, y, z); }
        public Location aboveCenter() { return location().add(0.5, 1, 0.5); }
        @Override public String toString() { return world + ":" + x + "," + y + "," + z; }
    }
    public record NativeSite(String id, Position position, String pool, String material, String generation, boolean exhausted) { }
    public record Station(String id, Position position) { }
    public record Museum(String id, String name, Position position, boolean enabled) { }
    public record Exhibit(String id, String museum, String artifact, Position position, float yaw) { }
}
