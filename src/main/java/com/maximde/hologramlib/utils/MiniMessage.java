package com.maximde.hologramlib.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MiniMessage {
    private static final net.kyori.adventure.text.minimessage.MiniMessage minimessage = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage();
    private static final LegacyComponentSerializer legacy = LegacyComponentSerializer.builder()
            .hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private static final int MAX_CACHED_TEXTS = 4096;

    // Plugins set the same texts again and again, on a timer or for many holograms, and parsing is what that costs.
    // The same text also gives the same component, which is how a hologram sees that its text did not change.
    private static final Map<String, Component> parsed = new ConcurrentHashMap<>();

    public static Component get(String message) {
        Component cached = parsed.get(message);
        if (cached != null) return cached;
        Component component = minimessage.deserialize(message);
        if (parsed.size() >= MAX_CACHED_TEXTS) parsed.clear();
        parsed.put(message, component);
        return component;
    }

    public static String stripTags(String message) {
        return minimessage.stripTags(message);
    }

    public static String toLegacy(String message, TagResolver... placeholders) {
        return legacy.serialize(minimessage.deserialize(message, placeholders));
    }
}
