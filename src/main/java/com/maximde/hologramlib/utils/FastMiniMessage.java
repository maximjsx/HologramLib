package com.maximde.hologramlib.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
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

/**
 * Parses the MiniMessage most hologram texts are made of (colors, hex colors, bold and the other decorations,
 * closing tags, reset and new lines) several times faster than MiniMessage, to a component that looks the same.
 * Anything else, a gradient, a hover, a click, a font, an escape or a tag it does not know, gives {@code null}
 * and the text goes to MiniMessage as before.
 */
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

    // one open tag: its name as written, and the color or decoration it adds
    private record Open(String name, @Nullable TextColor color, @Nullable TextDecoration decoration) {
    }

    public static @Nullable Component parse(String text) {
        if (text.indexOf('\\') >= 0) return null;
        List<Open> open = new ArrayList<>();
        TextComponent.Builder root = null;
        Component single = null;
        StringBuilder run = new StringBuilder();
        Style style = Style.empty();
        int i = 0;
        int length = text.length();
        while (i < length) {
            char c = text.charAt(i);
            if (c != '<') {
                run.append(c);
                i++;
                continue;
            }
            int end = text.indexOf('>', i + 1);
            if (end < 0) return null;
            String tag = text.substring(i + 1, end);
            if (tag.isEmpty() || tag.indexOf('<') >= 0) return null;
            i = end + 1;
            if (tag.equals("newline") || tag.equals("br")) {
                run.append('\n');
                continue;
            }
            // the tags change the style of what follows, so the text so far ends here
            if (run.length() > 0) {
                Component part = Component.text(run.toString(), style);
                run.setLength(0);
                if (single == null && root == null) single = part;
                else {
                    if (root == null) { root = Component.text(); root.append(single); }
                    root.append(part);
                }
            }
            if (tag.charAt(0) == '/') {
                String name = tag.substring(1);
                int at = open.size() - 1;
                while (at >= 0 && !open.get(at).name.equals(name)) at--;
                if (at < 0) return null;
                open.subList(at, open.size()).clear();
            } else if (tag.equals("reset")) {
                open.clear();
            } else {
                Open added = open(tag);
                if (added == null) return null;
                open.add(added);
            }
            style = styleOf(open);
        }
        if (run.length() > 0) {
            Component part = Component.text(run.toString(), style);
            if (single == null && root == null) return part;
            if (root == null) { root = Component.text(); root.append(single); }
            root.append(part);
        }
        if (root != null) return root.build();
        return single != null ? single : Component.empty();
    }

    private static @Nullable Open open(String tag) {
        TextColor color = COLORS.get(tag);
        if (color != null) return new Open(tag, color, null);
        TextDecoration decoration = DECORATIONS.get(tag);
        if (decoration != null) return new Open(tag, null, decoration);
        if (tag.length() == 7 && tag.charAt(0) == '#') {
            for (int i = 1; i < 7; i++) if (Character.digit(tag.charAt(i), 16) < 0) return null;
            return new Open(tag, TextColor.fromHexString(tag), null);
        }
        return null;
    }

    private static Style styleOf(List<Open> open) {
        if (open.isEmpty()) return Style.empty();
        Style.Builder builder = Style.style();
        for (Open tag : open) {
            if (tag.color != null) builder.color(tag.color);
            if (tag.decoration != null) builder.decoration(tag.decoration, true);
        }
        return builder.build();
    }
}
