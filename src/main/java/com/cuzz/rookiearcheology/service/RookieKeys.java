package com.cuzz.rookiearcheology.service;
import org.bukkit.NamespacedKey;
public final class RookieKeys {
    private RookieKeys() { }
    private static NamespacedKey key(String value) { return new NamespacedKey("rookiearcheology", value); }
    public static final NamespacedKey INSTANCE_VERSION = key("instance_version");
    public static final NamespacedKey STAGE_VARIANT = key("stage_variant");
    public static final NamespacedKey STAGE_HITS = key("stage_hits");
    public static final NamespacedKey NATIVE_SITE = key("native_site");
    public static final NamespacedKey NATIVE_GENERATION = key("native_generation");
    public static final NamespacedKey NATIVE_ITEM = key("native_item");
    public static final NamespacedKey MUSEUM_EXHIBIT = key("museum_exhibit");
    public static final NamespacedKey MUSEUM_LABEL = key("museum_label");
}
