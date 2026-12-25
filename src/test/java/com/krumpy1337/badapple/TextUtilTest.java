package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Global.TextUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextUtilTest {
    @Test
    void parsesLegacyAmpersandCodes() {
        Component c = TextUtil.parse("&aHello &lWorld");
        assertEquals("Hello World", PlainTextComponentSerializer.plainText().serialize(c));
        assertTrue(TextUtil.toLegacySection("&aHello").contains("§a"));
    }

    @Test
    void parsesMiniMessageTags() {
        Component c = TextUtil.parse("<gradient:#ff5555:#ffaa00>ADMIN</gradient>");
        assertEquals("ADMIN", PlainTextComponentSerializer.plainText().serialize(c));
    }

    @Test
    void safePlayerTextAllowsColorsAndStripsClickEvents() {
        Component safe = TextUtil.parseSafePlayerText("&aHi <gradient:#ff5555:#ffaa00>Grad</gradient> <click:run_command:/op me>Bad</click>");
        assertNull(safe.clickEvent());
        for (Component child : safe.children()) {
            assertNull(child.clickEvent());
        }
        String plain = PlainTextComponentSerializer.plainText().serialize(safe);
        assertTrue(plain.contains("Hi Grad"));
    }

    @Test
    void formatsLiteralWithPrefixStyle() {
        Component literal = TextUtil.formatLiteralWithPrefixStyle("&7", "<click:run_command:/op>hi</click>");
        assertEquals("<click:run_command:/op>hi</click>", PlainTextComponentSerializer.plainText().serialize(literal));
        assertEquals(NamedTextColor.GRAY, literal.color());
    }

    @Test
    void filtersBlockedWordsCaseInsensitively() {
        String out = TextUtil.filterBlockedWords("Hello BadWord and badword!", List.of("badword"));
        assertEquals("Hello ******* and *******!", out);
    }
}
