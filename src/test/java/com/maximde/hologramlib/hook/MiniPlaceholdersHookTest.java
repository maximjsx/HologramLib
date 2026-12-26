package com.maximde.hologramlib.hook;

import com.maximde.hologramlib.hologram.ViewerText;
import com.maximde.hologramlib.utils.MiniMessage;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiniPlaceholdersHookTest {

    private static final Audience FIRST = new Audience() {};
    private static final Audience SECOND = new Audience() {};
    private static final TagResolver VIEWER = TagResolver.resolver("test_viewer", (arguments, context) ->
            Tag.selfClosingInserting(Component.text(context.targetOrThrow() == FIRST ? "first" : "second")));

    @Test
    void findsPlaceholdersAnywhereInTheText() {
        assertTrue(MiniPlaceholdersHook.hasPlaceholder("<gold>Hi <test_viewer>", VIEWER));
        assertTrue(MiniPlaceholdersHook.hasPlaceholder("<test_viewer:argument>", VIEWER));
        assertTrue(MiniPlaceholdersHook.hasPlaceholder("<hover:show_text:'<test_viewer>'>text", VIEWER));
        assertFalse(MiniPlaceholdersHook.hasPlaceholder("<gold>Hi <bold>test_viewer", VIEWER));
        assertFalse(MiniPlaceholdersHook.hasPlaceholder("1 < 2", VIEWER));
    }

    @Test
    void givesEveryViewerTheirOwnText() {
        final String text = "<gold>Hi §c<test_viewer>";
        final Component first = MiniMessage.get(text, FIRST, VIEWER);
        final Component second = MiniMessage.get(text, SECOND, VIEWER);

        assertEquals("§6Hi §cfirst", LegacyComponentSerializer.legacySection().serialize(first));
        assertEquals("§6Hi §csecond", LegacyComponentSerializer.legacySection().serialize(second));
    }

    @Test
    void noticesOnlyChangedTexts() {
        final String text = "<gold>Hi <test_viewer>";
        final ViewerText sent = new ViewerText(text, MiniMessage.get(text, FIRST, VIEWER));

        assertEquals(sent, new ViewerText(text, MiniMessage.get(text, FIRST, VIEWER)));
        assertNotEquals(sent, new ViewerText(text, MiniMessage.get(text, SECOND, VIEWER)));
    }
}
