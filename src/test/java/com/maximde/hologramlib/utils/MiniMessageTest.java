package com.maximde.hologramlib.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class MiniMessageTest {

    @Test
    void turnsLegacyCodesIntoTags() {
        assertEquals("<green>Online", MiniMessage.legacyToTags("§aOnline"));
        assertEquals("<gold>Coins: <bold>5", MiniMessage.legacyToTags("§6Coins: §l5"));
        assertEquals("<#ff8800>Hex", MiniMessage.legacyToTags("§x§f§f§8§8§0§0Hex"));
        assertEquals("<white></white> Rank", MiniMessage.legacyToTags("§f§r Rank"));
    }

    @Test
    void leavesTextWithoutLegacyCodesAlone() {
        final String text = "<gold>already MiniMessage";
        assertSame(text, MiniMessage.legacyToTags(text));
    }

    @Test
    void givesTheSameComponentForTheSameText() {
        assertSame(MiniMessage.get("<red>cached <bold>text"), MiniMessage.get("<red>cached <bold>text"));
    }

    @Test
    void parsesSimpleAndComplexTexts() {
        final Component simple = MiniMessage.get("§cHealth");
        assertEquals("Health", ((TextComponent) simple).content());
        assertEquals(NamedTextColor.RED, simple.color());

        final String gradient = "<gradient:#ff0000:#0000ff>ab</gradient>";
        assertEquals(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(gradient).toString(),
                MiniMessage.get(gradient).toString());
    }
}
