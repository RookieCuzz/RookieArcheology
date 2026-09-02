package com.cuzz.rookiearcheology.service;

import com.cuzz.rookiearcheology.model.ContentDefinitions.Ingredient;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.*;

public final class ItemService {
    public String id(ItemStack stack) {
        if (empty(stack)) return "";
        Key custom = CraftEngineItems.getCustomItemId(stack);
        return custom == null ? stack.getType().getKey().toString() : custom.toString();
    }
    public ItemStack build(String id, int amount, Player player) {
        ItemStack stack;
        if (id.startsWith("minecraft:")) {
            Material material = Material.matchMaterial(id);
            if (material == null || !material.isItem() || material.isAir()) throw new IllegalArgumentException("Unknown item " + id);
            stack = new ItemStack(material);
        } else {
            var definition = CraftEngineItems.byId(Key.of(id));
            if (definition == null) throw new IllegalStateException("缺少 CE 物品：" + id);
            stack = definition.buildBukkitItem(player);
        }
        if (empty(stack)) throw new IllegalStateException("Cannot build item " + id);
        stack.setAmount(amount);
        return stack;
    }
    public List<ItemStack> build(List<Ingredient> entries, Player player) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Ingredient entry : entries) {
            ItemStack base = build(entry.item(), 1, player);
            int remaining = entry.amount();
            while (remaining > 0) {
                ItemStack stack = base.clone();
                stack.setAmount(Math.min(remaining, base.getMaxStackSize()));
                remaining -= stack.getAmount(); stacks.add(stack);
            }
        }
        return stacks;
    }
    public static boolean empty(ItemStack stack) { return stack == null || stack.getType().isAir() || stack.getAmount() < 1; }
    public static ItemStack copy(ItemStack stack) { return empty(stack) ? null : stack.clone(); }
    public static ItemStack[] copies(ItemStack[] contents) { return Arrays.stream(contents).map(ItemService::copy).toArray(ItemStack[]::new); }
    public static byte[] encode(Collection<ItemStack> stacks) { return ItemStack.serializeItemsAsBytes(stacks); }
    public static byte[] encode(ItemStack[] stacks) { return ItemStack.serializeItemsAsBytes(Arrays.asList(stacks)); }
    public static ItemStack[] decode(byte[] contents) { return ItemStack.deserializeItemsFromBytes(contents); }
    public static boolean fits(Player player, Collection<ItemStack> incoming) {
        ItemStack[] space = copies(player.getInventory().getStorageContents());
        for (ItemStack original : incoming) {
            if (empty(original)) continue;
            int left = original.getAmount();
            for (ItemStack slot : space) {
                if (!empty(slot) && slot.isSimilar(original)) {
                    int moved = Math.min(left, Math.max(0, slot.getMaxStackSize() - slot.getAmount()));
                    slot.setAmount(slot.getAmount() + moved); left -= moved;
                }
                if (left == 0) break;
            }
            for (int i = 0; i < space.length && left > 0; i++) {
                if (empty(space[i])) {
                    ItemStack stack = original.clone(); stack.setAmount(Math.min(left, stack.getMaxStackSize()));
                    left -= stack.getAmount(); space[i] = stack;
                }
            }
            if (left > 0) return false;
        }
        return true;
    }
}
