package com.maximde.hologramlib.utils;

/**
 * How big picture holograms may get, so nobody puts one on the server by accident that makes players lag. The
 * plugin reads them from its image-settings.yml, a plugin that shades HologramLib uses {@link #set}.
 *
 * @param maxVisiblePixels of a picture of text, see-through pixels do not count
 * @param maxLayers        of a picture of text, from 1 to 4
 * @param maxMaps          of a picture of maps
 * @param maxSourcePixels  bigger picture files are not read
 */
public record ImageLimits(int maxVisiblePixels, int maxLayers, int maxMaps, long maxSourcePixels, int maxDownloadBytes, boolean allowLinks,
                          Animation animation) {

    /**
     * For animated pictures, tighter because every frame is sent to every viewer again.
     *
     * @param maxFrames          longer animations keep every second, third... frame
     * @param maxFramesPerSecond faster animations are slowed down to this
     */
    public record Animation(int maxFrames, int maxFramesPerSecond, int textMaxVisiblePixels, int mapMaxMaps) {

        public static final Animation DEFAULTS = new Animation(60, 10, 32 * 32, 16);

        public Animation {
            maxFrames = Math.max(1, maxFrames);
            maxFramesPerSecond = Math.max(1, Math.min(20, maxFramesPerSecond));
            textMaxVisiblePixels = Math.max(1, textMaxVisiblePixels);
            mapMaxMaps = Math.max(1, mapMaxMaps);
        }

        public int minFrameTicks() {
            return (int) Math.ceil(20.0 / maxFramesPerSecond);
        }
    }

    public static final ImageLimits DEFAULTS = new ImageLimits(64 * 64, 4, 64, 4096L * 4096L, 16 * 1024 * 1024, true,
            Animation.DEFAULTS);

    private static volatile ImageLimits current = DEFAULTS;

    public ImageLimits {
        maxVisiblePixels = Math.max(1, maxVisiblePixels);
        maxLayers = Math.max(1, Math.min(4, maxLayers));
        maxMaps = Math.max(1, maxMaps);
        maxSourcePixels = Math.max(1, maxSourcePixels);
        maxDownloadBytes = Math.max(1, maxDownloadBytes);
    }

    public static ImageLimits get() {
        return current;
    }

    public static void set(ImageLimits limits) {
        current = limits;
    }
}
