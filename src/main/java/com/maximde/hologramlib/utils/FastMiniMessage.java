package com.maximde.hologramlib.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@ApiStatus.Internal
public final class FastMiniMessage {

    private static final Map<String, TextColor> COLORS = new HashMap<>();
    private static final Map<String, TextDecoration> DECORATIONS = new HashMap<>();

    static {
        for (NamedTextColor color : NamedTextColor.NAMES.values()) COLORS.put(NamedTextColor.NAMES.key(color), color);
        COLORS.put("dark_grey", NamedTextColor.DARK_GRAY);
        COLORS.put("grey", NamedTextColor.GRAY);
        DECORATIONS.put("bold", TextDecoration.BOLD);
        DECORATIONS.put("b", TextDecoration.BOLD);
        DECORATIONS.put("italic", TextDecoration.ITALIC);
        DECORATIONS.put("i", TextDecoration.ITALIC);
        DECORATIONS.put("em", TextDecoration.ITALIC);
        DECORATIONS.put("underlined", TextDecoration.UNDERLINED);
        DECORATIONS.put("u", TextDecoration.UNDERLINED);
        DECORATIONS.put("strikethrough", TextDecoration.STRIKETHROUGH);
        DECORATIONS.put("st", TextDecoration.STRIKETHROUGH);
        DECORATIONS.put("obfuscated", TextDecoration.OBFUSCATED);
        DECORATIONS.put("obf", TextDecoration.OBFUSCATED);
    }

    private FastMiniMessage() {
    }

    private record OpenTag(String name, @Nullable TextColor color, @Nullable TextDecoration decoration) {
    }

    public static @Nullable Component parse(String text) {
        if (text.indexOf('\\') >= 0) return null;
        final List<OpenTag> openTags = new ArrayList<>();
        final List<Component> parts = new ArrayList<>(4);
        final StringBuilder run = new StringBuilder();
        Style style = Style.empty();
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (character != '<') {
                run.append(character);
                index++;
                continue;
            }
            final int end = text.indexOf('>', index + 1);
            if (end < 0) return null;
            final String tag = text.substring(index + 1, end);
            if (tag.isEmpty() || tag.indexOf('<') >= 0) return null;
            index = end + 1;
            if (tag.equals("newline") || tag.equals("br")) {
                run.append('\n');
                continue;
            }
            if (!run.isEmpty()) {
                parts.add(Component.text(run.toString(), style));
                run.setLength(0);
            }
            if (tag.charAt(0) == '/') {
                if (!close(openTags, tag.substring(1))) return null;
            } else if (tag.equals("reset")) {
                openTags.clear();
            } else {
                final OpenTag opened = tagOf(tag);
                if (opened == null) return null;
                openTags.add(opened);
            }
            style = styleOf(openTags);
        }
        if (!run.isEmpty()) parts.add(Component.text(run.toString(), style));
        if (parts.isEmpty()) return Component.empty();
        if (parts.size() == 1) return parts.get(0);
        return Component.text().append(parts).build();
    }

    private static boolean close(List<OpenTag> openTags, String name) {
        for (int at = openTags.size() - 1; at >= 0; at--) {
            if (openTags.get(at).name.equals(name)) {
                openTags.subList(at, openTags.size()).clear();
                return true;
            }
        }
        return false;
    }

    private static @Nullable OpenTag tagOf(String tag) {
        final TextColor color = COLORS.get(tag);
        if (color != null) return new OpenTag(tag, color, null);
        final TextDecoration decoration = DECORATIONS.get(tag);
        if (decoration != null) return new OpenTag(tag, null, decoration);
        if (tag.length() != 7 || tag.charAt(0) != '#') return null;
        for (int i = 1; i < 7; i++) {
            if (Character.digit(tag.charAt(i), 16) < 0) return null;
        }
        return new OpenTag(tag, TextColor.fromHexString(tag), null);
    }

    private static Style styleOf(List<OpenTag> openTags) {
        if (openTags.isEmpty()) return Style.empty();
        final Style.Builder builder = Style.style();
        for (OpenTag tag : openTags) {
            if (tag.color != null) builder.color(tag.color);
            if (tag.decoration != null) builder.decoration(tag.decoration, true);
        }
        return builder.build();
    }
}
