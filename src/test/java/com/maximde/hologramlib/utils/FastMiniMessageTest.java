package com.maximde.hologramlib.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FastMiniMessageTest {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    private record Glyph(char character, String color, Set<TextDecoration> decorations) {
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "plain text",
            "<gold>Coins",
            "<#ff8800>Coins: <white>5",
            "<red>Health <dark_red>5</dark_red>/20",
            "<gold><bold>Title</bold>\n<white>Line two\n<gray>Value: <aqua>5",
            "<b>bold <i>both</b> nothing",
            "<grey>grey <dark_grey>dark grey",
            "<u><st><obf>all three</obf></st></u>",
            "<gold>one<reset>two",
            "<green>first<br>second<newline>third",
            "<red>a<blue>b</red>c",
            "#5 > 4 / 2",
    })
    void looksLikeMiniMessage(String text) {
        final Component fast = FastMiniMessage.parse(text);
        assertNotNull(fast, text);
        assertEquals(glyphs(MINI_MESSAGE.deserialize(text)), glyphs(fast), text);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<gradient:red:blue>text",
            "<rainbow>text",
            "<hover:show_text:'x'>text",
            "<click:run_command:/spawn>text",
            "<font:uniform>text",
            "<color:red>text",
            "<!bold>text",
            "<GOLD>text",
            "\\<gold>escaped",
            "<#12345>short hex",
            "<#zzzzzz>bad hex",
            "</gold>closed but never opened",
            "<gold>unclosed <",
            "<>",
            "< gold>",
    })
    void leavesEverythingElseToMiniMessage(String text) {
        assertNull(FastMiniMessage.parse(text), text);
    }

    @Test
    void returnsTheSameColorsAsMiniMessage() {
        final Component component = FastMiniMessage.parse("<dark_aqua>x");
        assertNotNull(component);
        assertEquals(NamedTextColor.DARK_AQUA, component.color());
    }

    @Test
    void randomTextsLookLikeMiniMessage() {
        final String[] opening = {"gold", "red", "aqua", "white", "gray", "grey", "dark_grey", "black", "light_purple",
                "bold", "b", "italic", "i", "em", "underlined", "u", "strikethrough", "st", "obfuscated", "obf",
                "#ff0000", "#00FF7f"};
        final String[] words = {"a", "Bench #", "12", " ", "\n", "Value: ", ":", "#", "/", "!", ">", "&6", "ä"};
        final String[] odd = {"<reset>", "<br>", "<newline>", "<gradient:red:blue>", "<GOLD>", "<", "</nothing>", "<>"};
        final Random random = new Random(7);
        int checked = 0;
        for (int n = 0; n < 50_000; n++) {
            final StringBuilder text = new StringBuilder();
            final Deque<String> opened = new ArrayDeque<>();
            final int parts = 1 + random.nextInt(12);
            for (int part = 0; part < parts; part++) {
                final int roll = random.nextInt(100);
                if (roll < 40) {
                    text.append(words[random.nextInt(words.length)]);
                } else if (roll < 70) {
                    final String tag = opening[random.nextInt(opening.length)];
                    opened.push(tag);
                    text.append('<').append(tag).append('>');
                } else if (roll < 88 && !opened.isEmpty()) {
                    final List<String> open = new ArrayList<>(opened);
                    text.append("</").append(open.get(random.nextInt(open.size()))).append('>');
                } else {
                    text.append(odd[random.nextInt(odd.length)]);
                }
            }
            final Component fast = FastMiniMessage.parse(text.toString());
            if (fast == null) continue;
            checked++;
            assertEquals(glyphs(MINI_MESSAGE.deserialize(text.toString())), glyphs(fast), text.toString());
        }
        assertTrue(checked > 10_000, "only " + checked + " texts took the fast path");
    }

    private static List<Glyph> glyphs(Component component) {
        final List<Glyph> glyphs = new ArrayList<>();
        collect(component, Style.empty(), glyphs);
        return glyphs;
    }

    private static void collect(Component component, Style parent, List<Glyph> glyphs) {
        final Style style = component.style().merge(parent, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        final Set<TextDecoration> decorations = EnumSet.noneOf(TextDecoration.class);
        for (TextDecoration decoration : TextDecoration.values()) {
            if (style.decoration(decoration) == TextDecoration.State.TRUE) decorations.add(decoration);
        }
        final String color = style.color() == null ? "none" : style.color().asHexString();
        for (char character : ((TextComponent) component).content().toCharArray()) {
            glyphs.add(new Glyph(character, color, decorations));
        }
        for (Component child : component.children()) collect(child, style, glyphs);
    }
}
