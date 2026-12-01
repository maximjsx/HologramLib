package com.maximde.hologramlib.persistence;

import com.maximde.hologramlib.hologram.custom.ImageHologram;
import com.maximde.hologramlib.utils.Enums;

import java.util.Locale;
import java.util.Optional;

/**
 * The content of a saved picture, written as {@code <mode>:<pixels>:<source>} like {@code text:64:logo.png}.
 *
 * @param pixels the longer side of a picture of text, a picture of maps ignores it
 * @param source a file of the images folder or a http or https link
 */
public record ImageContent(ImageHologram.Mode mode, int pixels, String source) {

    public static Optional<ImageContent> parse(String content) {
        String[] parts = content.split(":", 3);
        if (parts.length != 3 || parts[2].isBlank()) return Optional.empty();
        int pixels;
        try {
            pixels = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
        if (pixels < 1) return Optional.empty();
        return Enums.parse(ImageHologram.Mode.class, parts[0].trim())
                .map(mode -> new ImageContent(mode, pixels, parts[2].trim()));
    }

    public String format() {
        return mode.name().toLowerCase(Locale.ROOT) + ":" + pixels + ":" + source;
    }
}
