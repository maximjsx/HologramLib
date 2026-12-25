package com.maximde.hologramlib.utils;

import net.kyori.adventure.pointer.Pointered;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        String tags = legacyToTags(message);
        Component component = FastMiniMessage.parse(tags);
        if (component == null) component = minimessage.deserialize(tags);
        if (parsed.size() >= MAX_CACHED_TEXTS) parsed.clear();
        parsed.put(message, component);
        return component;
    }

    public static Component get(String message, Pointered target, TagResolver placeholders) {
        return minimessage.deserialize(legacyToTags(message), target, placeholders);
    }

    private static final Pattern LEGACY_HEX = Pattern.compile("§[xX]((?:§[0-9a-fA-F]){6})");
    private static final Pattern LEGACY_COLORED = Pattern.compile("§([0-9a-fA-F])([^§]*)§[rR]");
    private static final Pattern LEGACY_CODE = Pattern.compile("§([0-9a-fk-orA-FK-OR])");

    // MiniMessage refuses a text with § codes in it. ItemsAdder puts them around its font images (§f, image, §r) and
    // PlaceholderAPI placeholders return them too.
    static String legacyToTags(String message) {
        if (message.indexOf('\u00A7') < 0) return message;
        String tags = LEGACY_HEX.matcher(message).replaceAll(hex -> "<#" + hex.group(1).replace("§", "") + ">");
        // closed like this the color ends alone, a reset would end the colors of the text around it too
        tags = LEGACY_COLORED.matcher(tags).replaceAll(colored -> {
            String tag = legacyTag(colored.group(1).charAt(0));
            return Matcher.quoteReplacement("<" + tag + ">" + colored.group(2) + "</" + tag + ">");
        });
        return LEGACY_CODE.matcher(tags).replaceAll(code -> "<" + legacyTag(code.group(1).charAt(0)) + ">");
    }

    private static String legacyTag(char code) {
        return switch (Character.toLowerCase(code)) {
            case '0' -> "black";
            case '1' -> "dark_blue";
            case '2' -> "dark_green";
            case '3' -> "dark_aqua";
            case '4' -> "dark_red";
            case '5' -> "dark_purple";
            case '6' -> "gold";
            case '7' -> "gray";
            case '8' -> "dark_gray";
            case '9' -> "blue";
            case 'a' -> "green";
            case 'b' -> "aqua";
            case 'c' -> "red";
            case 'd' -> "light_purple";
            case 'e' -> "yellow";
            case 'k' -> "obfuscated";
            case 'l' -> "bold";
            case 'm' -> "strikethrough";
            case 'n' -> "underlined";
            case 'o' -> "italic";
            case 'r' -> "reset";
            default -> "white";
        };
    }

    public static String stripTags(String message) {
        return minimessage.stripTags(message);
    }

    public static String toLegacy(String message, TagResolver... placeholders) {
        return legacy.serialize(minimessage.deserialize(message, placeholders));
    }
}
