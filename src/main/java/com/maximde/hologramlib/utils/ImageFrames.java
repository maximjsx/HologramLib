package com.maximde.hologramlib.utils;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * The pictures of an animation and how many ticks each is shown. A picture that does not move is one frame.
 *
 * @param frames all of the same size, at least one
 * @param ticks  one for every frame, each at least 1
 */
public record ImageFrames(List<BufferedImage> frames, int[] ticks) {

    public ImageFrames {
        if (frames.isEmpty() || frames.size() != ticks.length) {
            throw new IllegalArgumentException("An animation needs frames and a time for each");
        }
        frames = List.copyOf(frames);
    }

    public static ImageFrames still(BufferedImage image) {
        return new ImageFrames(List.of(image), new int[]{1});
    }

    public boolean isAnimated() {
        return frames.size() > 1;
    }

    public BufferedImage first() {
        return frames.get(0);
    }
}
