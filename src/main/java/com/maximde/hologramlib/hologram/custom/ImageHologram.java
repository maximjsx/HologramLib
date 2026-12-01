package com.maximde.hologramlib.hologram.custom;

import com.maximde.hologramlib.hologram.Hologram;
import com.maximde.hologramlib.hologram.HologramManager;
import com.maximde.hologramlib.hologram.MapHologram;
import com.maximde.hologramlib.hologram.TextHologram;
import com.maximde.hologramlib.utils.BukkitTasks;
import com.maximde.hologramlib.utils.ImageFiles;
import com.maximde.hologramlib.utils.ImageFrames;
import com.maximde.hologramlib.utils.ImageLimits;
import com.maximde.hologramlib.utils.TaskHandle;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;
import me.tofaa.entitylib.meta.other.ItemFrameMeta;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.map.MapPalette;
import org.jspecify.annotations.Nullable;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A picture without a resource pack. {@link Mode#TEXT} draws every pixel as a coloured block character of a text
 * display: any size and direction, but every visible pixel costs the clients of the viewers. {@link Mode#MAP} uses
 * maps in invisible item frames: next to no cost, but on the block grid with 128 pixels a block and map colours.
 * <p>
 * The location is the bottom middle, the picture faces its yaw. Several {@link #setFrames frames} play in a loop.
 * {@link ImageLimits} caps the size. Reading, downloading and {@link #prepare() preparing} belong off the main thread.
 */
@SuppressWarnings({"unused", "UnusedReturnValue"})
@RequiredArgsConstructor
public class ImageHologram {

    public enum Mode { TEXT, MAP }

    public static final int DEFAULT_RESOLUTION = 64;

    // one packet per text display, so a big picture is cut into strips that stay far below what a packet holds
    private static final int STRIP_BUDGET = 60_000;
    private static final int RUN_COST = 34;
    private static final int GAP_COST = 60;

    // low strips, so a small movement resends little
    private static final int ANIMATED_STRIP_LINES = 8;

    private static final String PIXEL = "█";

    // default font in font pixels: a block is 8 x 8, the next one starts 9 further and the next line 10 lower
    private static final int PIXEL_ADVANCE = 9;
    private static final int LINE_ADVANCE = 10;
    private static final int GAP_X = 1;
    private static final int GAP_Y = 2;

    // blocks a font pixel is wide at scale 1
    private static final float FONT_PIXEL = 0.025f;

    // where the layers go, by their number. Four close every gap, fewer leave dots
    private static final int[][][] LAYER_OFFSETS = {
            {{0, 0}},
            {{0, 0}, {GAP_X, GAP_Y}},
            {{0, 0}, {GAP_X, GAP_Y / 2}, {0, GAP_Y}},
            {{0, 0}, {GAP_X, GAP_Y}, {GAP_X, 0}, {0, GAP_Y}}};

    public static final int MAX_LAYERS = LAYER_OFFSETS.length;

    private static final int MAP = MapHologram.MAP_SIZE;
    private static final byte[] EMPTY_MAP = new byte[MAP * MAP];

    // map colour by colour with 6 bits a channel, 0 is not looked up yet
    private static final byte[] MAP_COLORS = new byte[1 << 18];

    /**
     * @param linesBelow the lines of the picture under this strip
     */
    private record Strip(Component text, int linesBelow) {}

    /**
     * @param colors null for a map that never has anything on it, which gets no frame
     */
    private record MapTile(int column, int row, byte @Nullable [] colors) {}

    private record MapPatch(int x, int y, int width, int height, byte[] data) {}

    // each frame holds only what differs from the one before, null where nothing does
    private record Animation(int[] ticks, @Nullable List<Component[]> texts, @Nullable List<MapPatch[]> patches) {}

    /**
     * @param width pixels of a picture of text, maps of a picture of maps
     */
    private record Prepared(Mode mode, int width, int height, List<Strip> strips, List<MapTile> tiles, boolean limited,
                            @Nullable Animation animation) {}

    @Getter
    private final String id;

    private @Nullable ImageFrames frames;
    private volatile @Nullable Prepared prepared;

    @Getter
    private Mode mode = Mode.TEXT;

    /**
     * In blocks, the height follows from the picture. A picture of maps is as many maps wide.
     */
    @Getter
    private float width = 2;

    /**
     * Only for text: how many text displays fill the gaps between the characters. 4 close them all, 3 and 2 leave
     * dots, 1 is a grid. Each one is drawn by the clients. Capped by {@link ImageLimits#maxLayers()}.
     */
    @Getter
    private int layers = MAX_LAYERS;

    public ImageHologram setLayers(int layers) {
        this.layers = Math.max(1, Math.min(MAX_LAYERS, layers));
        return this;
    }

    /**
     * Whether the gaps between the characters are filled, {@link #setLayers} with all layers or one.
     */
    public ImageHologram setSeamless(boolean seamless) {
        return setLayers(seamless ? MAX_LAYERS : 1);
    }

    public boolean isSeamless() {
        return this.layers > 1;
    }

    /**
     * Pixels more transparent than this, from 0 to 255, are left out.
     */
    @Getter
    private int alphaThreshold = 128;

    /**
     * Whether the picture keeps its colours in the dark instead of being shaded by the light around it.
     */
    @Getter @Setter @Accessors(chain = true)
    private boolean fullBright = true;

    /**
     * Only for text, maps cannot turn to the player.
     */
    @Getter @Setter @Accessors(chain = true)
    private Display.Billboard billboard = Display.Billboard.FIXED;

    private int maxSide = DEFAULT_RESOLUTION;
    private int exactWidth;
    private int exactHeight;

    private @Nullable Consumer<Hologram<?>> settings;

    // text: the layers of every strip. maps: one each. Guarded by this, frames come from another thread
    private final List<Hologram<?>> parts = new ArrayList<>();
    private int copies = 1;
    private @Nullable HologramManager manager;
    private @Nullable Location location;

    private volatile @Nullable TaskHandle playing;
    private int frame;
    private int ticksLeft;

    /**
     * Off the main thread.
     */
    public static BufferedImage read(File file) throws IOException {
        return ImageFiles.read(file.toPath());
    }

    /**
     * From a http or https link. Waits for the download, the message of the exception says what went wrong.
     */
    public static BufferedImage download(String link) throws IOException {
        return ImageFiles.decode(ImageFiles.download(link), "the picture of the link");
    }

    /**
     * Every frame of an animated GIF, or the one picture of another file.
     *
     * @param maxSide frames are scaled down to this while they are read, at full size they take too much memory
     */
    public static ImageFrames readFrames(File file, int maxSide) throws IOException {
        return ImageFiles.readFrames(file.toPath(), maxSide);
    }

    public static ImageFrames downloadFrames(String link, int maxSide) throws IOException {
        return ImageFiles.readFrames(ImageFiles.download(link), "the picture of the link", maxSide);
    }

    public ImageHologram setImage(BufferedImage image) {
        return setFrames(ImageFrames.still(image));
    }

    /**
     * Plays the frames in a loop. One frame is a picture that stands still.
     */
    public ImageHologram setFrames(ImageFrames frames) {
        this.frames = frames;
        this.prepared = null;
        return this;
    }

    public ImageHologram setMode(Mode mode) {
        this.mode = mode;
        this.prepared = null;
        return this;
    }

    public ImageHologram setWidth(float width) {
        this.width = width;
        // the number of maps follows from it
        if (this.mode == Mode.MAP) this.prepared = null;
        return this;
    }

    public ImageHologram setAlphaThreshold(int alphaThreshold) {
        this.alphaThreshold = alphaThreshold;
        this.prepared = null;
        return this;
    }

    /**
     * Only for text: the most pixels of the longer side, smaller pictures stay.
     */
    public ImageHologram setResolution(int maxSide) {
        this.maxSide = Math.max(1, maxSide);
        this.exactWidth = 0;
        this.exactHeight = 0;
        this.prepared = null;
        return this;
    }

    /**
     * Only for text: exactly this many pixels.
     */
    public ImageHologram setResolution(int width, int height) {
        this.exactWidth = Math.max(1, width);
        this.exactHeight = Math.max(1, height);
        this.prepared = null;
        return this;
    }

    /**
     * Applied to every part, for settings like the render distance or a view permission.
     */
    public ImageHologram configure(Consumer<Hologram<?>> settings) {
        this.settings = settings;
        return this;
    }

    /**
     * Scales the picture and builds its text or maps now instead of on spawn. The slow part, for another thread.
     */
    public ImageHologram prepare() {
        ImageFrames source = this.frames;
        if (source == null) throw new IllegalStateException("The image hologram " + id + " has no image");
        this.prepared = this.mode == Mode.MAP ? prepareMaps(source) : prepareText(source);
        return this;
    }

    /**
     * Whether {@link ImageLimits} made the picture smaller than asked.
     */
    public boolean wasLimited() {
        Prepared prepared = this.prepared;
        return prepared != null && prepared.limited();
    }

    /**
     * Like "123 x 125 pixels" or "4 x 3 maps", empty until prepared.
     */
    public String getShownSize() {
        Prepared prepared = this.prepared;
        if (prepared == null) return "";
        return prepared.width() + " x " + prepared.height() + (prepared.mode() == Mode.MAP ? " maps" : " pixels");
    }

    public boolean isAnimated() {
        Prepared prepared = this.prepared;
        if (prepared != null) return prepared.animation() != null;
        ImageFrames frames = this.frames;
        return frames != null && frames.isAnimated();
    }

    /**
     * Lets go of the picture it was {@link #prepare() prepared} from, which is megabytes for every picture that stays
     * on a server. For pictures that never change: a new mode, resolution or alpha threshold needs the image again.
     */
    public ImageHologram discardSource() {
        if (this.prepared == null) prepare();
        this.frames = null;
        return this;
    }

    public ImageHologram spawn(HologramManager manager, Location location) {
        if (this.frames == null && this.prepared == null) {
            throw new IllegalStateException("The image hologram " + id + " has no image");
        }
        remove(manager);
        if (this.prepared == null) prepare();
        Prepared prepared = this.prepared;
        Location facing = location.clone();
        facing.setPitch(0);
        synchronized (this) {
            this.manager = manager;
            this.location = facing;
            try {
                if (prepared.mode() == Mode.MAP) {
                    spawnMaps(manager, facing, prepared);
                } else {
                    this.copies = Math.max(1, Math.min(this.layers, ImageLimits.get().maxLayers()));
                    for (int strip = 0; strip < prepared.strips().size(); strip++) {
                        for (int copy = 0; copy < this.copies; copy++) {
                            this.parts.add(new TextHologram(partId(strip, copy)));
                        }
                    }
                    applyText(prepared);
                    this.parts.forEach(part -> spawnPart(manager, part, facing));
                }
            } catch (RuntimeException failed) {
                // half a picture must not stay behind
                this.parts.forEach(manager::remove);
                this.parts.clear();
                throw failed;
            }
            this.frame = 0;
            this.ticksLeft = prepared.animation() == null ? 0 : prepared.animation().ticks()[0];
        }
        if (prepared.animation() != null) this.playing = BukkitTasks.runTaskTimerAsyncShared(this::play, 1L, 1L);
        return this;
    }

    // colons cannot be in saved ids, so a part never takes the id of another hologram
    private String partId(int first, int second) {
        return this.id + ":image:" + first + ":" + second;
    }

    /**
     * Shows a changed image, width or setting. The number of layers only changes on spawn.
     */
    public ImageHologram update() {
        if (!isSpawned() || (this.frames == null && this.prepared == null)) return this;
        if (this.prepared == null) prepare();
        Prepared prepared = this.prepared;
        synchronized (this) {
            boolean sameParts = prepared.mode() == Mode.TEXT
                    && prepared.animation() == null
                    && this.playing == null
                    && !this.parts.isEmpty()
                    && this.parts.get(0) instanceof TextHologram
                    && prepared.strips().size() * this.copies == this.parts.size();
            if (sameParts) {
                applyText(prepared);
                this.parts.forEach(Hologram::update);
                return this;
            }
        }
        // maps, animations and a picture that needs another number of text displays spawn again
        if (this.manager != null && this.location != null) spawn(this.manager, this.location);
        return this;
    }

    public void remove(HologramManager manager) {
        // before the lock, a frame that is being shown waits for it
        TaskHandle playing = this.playing;
        this.playing = null;
        if (playing != null) playing.cancel();
        synchronized (this) {
            this.parts.forEach(manager::remove);
            this.parts.clear();
        }
    }

    public synchronized boolean isSpawned() {
        return !this.parts.isEmpty();
    }

    public synchronized List<Hologram<?>> getParts() {
        return List.copyOf(this.parts);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void spawnPart(HologramManager manager, Hologram<?> part, Location location) {
        manager.spawn((Hologram) part, location, false);
    }

    private synchronized void play() {
        Prepared prepared = this.prepared;
        Animation animation = prepared == null ? null : prepared.animation();
        if (animation == null || this.parts.isEmpty()) return;
        if (--this.ticksLeft > 0) return;
        // nobody looks, so nothing is sent
        if (!isWatched()) {
            this.ticksLeft = 1;
            return;
        }
        this.frame = (this.frame + 1) % animation.ticks().length;
        this.ticksLeft = animation.ticks()[this.frame];
        if (animation.texts() != null) {
            Component[] texts = animation.texts().get(this.frame);
            for (int strip = 0; strip < texts.length; strip++) {
                if (texts[strip] == null) continue;
                for (int copy = 0; copy < this.copies; copy++) {
                    ((TextHologram) this.parts.get(strip * this.copies + copy)).setBuiltText(texts[strip]).updateText();
                }
            }
        }
        if (animation.patches() != null) {
            MapPatch[] patches = animation.patches().get(this.frame);
            for (int part = 0; part < patches.length; part++) {
                MapPatch patch = patches[part];
                if (patch == null) continue;
                ((MapHologram) this.parts.get(part)).patch(patch.x(), patch.y(), patch.width(), patch.height(), patch.data());
            }
        }
    }

    private boolean isWatched() {
        for (Hologram<?> part : this.parts) {
            if (!part.getViewerUUIDs().isEmpty()) return true;
        }
        return false;
    }

    private Prepared prepareText(ImageFrames source) {
        BufferedImage first = source.first();
        boolean animated = source.isAnimated();
        int width = first.getWidth();
        int height = first.getHeight();
        if (this.exactWidth > 0) {
            width = this.exactWidth;
            height = this.exactHeight;
        } else if (Math.max(width, height) > this.maxSide) {
            double factor = (double) this.maxSide / Math.max(width, height);
            width = Math.max(1, (int) Math.round(width * factor));
            height = Math.max(1, (int) Math.round(height * factor));
        }
        List<BufferedImage> pixels = fitAll(source, width, height);
        // see-through pixels are spaces and cost a client nothing, only drawn ones count
        ImageLimits limits = ImageLimits.get();
        int allowed = animated ? limits.animation().textMaxVisiblePixels() : limits.maxVisiblePixels();
        int visible = mostVisible(pixels);
        boolean limited = visible > allowed;
        if (limited) {
            int askedVisible = visible;
            // a little more as long as rounding leaves it above
            double factor = Math.sqrt((double) allowed / visible);
            while (visible > allowed && (pixels.get(0).getWidth() > 1 || pixels.get(0).getHeight() > 1)) {
                pixels = fitAll(source, Math.max(1, (int) Math.floor(width * factor)), Math.max(1, (int) Math.floor(height * factor)));
                visible = mostVisible(pixels);
                factor *= 0.97;
            }
            Bukkit.getLogger().warning("[HologramLib] The picture " + id + " was asked for with " + width + " x " + height
                    + " pixels, " + askedVisible + " of them visible. image-settings.yml allows " + allowed
                    + " visible pixels (" + (animated ? "animation.text-max-visible-pixels" : "text.max-visible-pixels")
                    + "), so it is shown with " + pixels.get(0).getWidth() + " x " + pixels.get(0).getHeight() + ".");
        }
        int shownWidth = pixels.get(0).getWidth();
        int shownHeight = pixels.get(0).getHeight();
        int[] starts = stripStarts(pixels, animated ? ANIMATED_STRIP_LINES : Integer.MAX_VALUE);
        List<Strip> strips = new ArrayList<>();
        for (int strip = 0; strip < starts.length; strip++) {
            int to = stripEnd(starts, strip, shownHeight);
            strips.add(new Strip(stripText(pixels.get(0), starts[strip], to), shownHeight - to));
        }
        if (!animated) return new Prepared(Mode.TEXT, shownWidth, shownHeight, strips, List.of(), limited, null);

        List<Component[]> texts = new ArrayList<>();
        for (int frame = 0; frame < pixels.size(); frame++) {
            BufferedImage before = pixels.get(Math.floorMod(frame - 1, pixels.size()));
            BufferedImage now = pixels.get(frame);
            Component[] changed = new Component[starts.length];
            for (int strip = 0; strip < starts.length; strip++) {
                int to = stripEnd(starts, strip, shownHeight);
                if (!sameLines(before, now, starts[strip], to)) changed[strip] = stripText(now, starts[strip], to);
            }
            texts.add(changed);
        }
        return new Prepared(Mode.TEXT, shownWidth, shownHeight, strips, List.of(), limited,
                new Animation(source.ticks(), texts, null));
    }

    private static List<BufferedImage> fitAll(ImageFrames source, int width, int height) {
        List<BufferedImage> fitted = new ArrayList<>(source.frames().size());
        for (BufferedImage frame : source.frames()) {
            fitted.add(ImageFiles.resize(frame, width, height));
        }
        return fitted;
    }

    // of the frame that shows the most
    private int mostVisible(List<BufferedImage> frames) {
        int most = 0;
        for (BufferedImage pixels : frames) {
            int visible = 0;
            for (int y = 0; y < pixels.getHeight(); y++) {
                for (int x = 0; x < pixels.getWidth(); x++) {
                    if (isOpaque(pixels.getRGB(x, y))) visible++;
                }
            }
            most = Math.max(most, visible);
        }
        return most;
    }

    private void applyText(Prepared prepared) {
        // square pixels of the asked width, the font's are 9 by 10
        float pixel = this.width / prepared.width();
        float scaleX = pixel / (PIXEL_ADVANCE * FONT_PIXEL);
        float scaleY = pixel / (LINE_ADVANCE * FONT_PIXEL);
        for (int index = 0; index < this.parts.size(); index++) {
            Strip strip = prepared.strips().get(index / this.copies);
            int[] offset = LAYER_OFFSETS[this.copies - 1][index % this.copies];
            TextHologram part = (TextHologram) this.parts.get(index);
            part.setBuiltText(strip.text())
                    .setAlignment(TextDisplay.TextAlignment.LEFT)
                    .setMaxLineWidth(prepared.width() * PIXEL_ADVANCE + PIXEL_ADVANCE)
                    .setBackgroundColor(0)
                    .setShadow(false)
                    .setBillboard(this.billboard)
                    .setScale(scaleX, scaleY, 1)
                    .setTranslation(offset[0] * FONT_PIXEL * scaleX,
                            (strip.linesBelow() * LINE_ADVANCE - offset[1]) * FONT_PIXEL * scaleY, 0);
            if (this.fullBright) part.setBrightness(15, 15);
            if (this.settings != null) this.settings.accept(part);
        }
    }

    // the first line of every strip, the same for all frames
    private int[] stripStarts(List<BufferedImage> frames, int maxLines) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        int height = frames.get(0).getHeight();
        int cost = 0;
        int lines = 0;
        for (int y = 0; y < height; y++) {
            int lineCost = 0;
            for (BufferedImage frame : frames) {
                lineCost = Math.max(lineCost, appendLine(Component.text(), frame, y, true));
            }
            if (lines > 0 && (cost + lineCost > STRIP_BUDGET || lines >= maxLines)) {
                starts.add(y);
                cost = 0;
                lines = 0;
            }
            cost += lineCost;
            lines++;
        }
        return starts.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int stripEnd(int[] starts, int strip, int height) {
        return strip + 1 < starts.length ? starts[strip + 1] : height;
    }

    private Component stripText(BufferedImage pixels, int from, int to) {
        TextComponent.Builder text = Component.text();
        for (int y = from; y < to; y++) {
            if (y > from) text.append(Component.newline());
            // the first line keeps its full width, the display centres the strip on it
            appendLine(text, pixels, y, y == from);
        }
        return text.build();
    }

    private boolean sameLines(BufferedImage one, BufferedImage other, int from, int to) {
        for (int y = from; y < to; y++) {
            for (int x = 0; x < one.getWidth(); x++) {
                int first = one.getRGB(x, y);
                int second = other.getRGB(x, y);
                boolean opaque = isOpaque(first);
                if (opaque != isOpaque(second)) return false;
                if (opaque && (first & 0xFFFFFF) != (second & 0xFFFFFF)) return false;
            }
        }
        return true;
    }

    // one component per run of a colour, returns what the line costs of the strip budget
    private int appendLine(TextComponent.Builder text, BufferedImage pixels, int y, boolean fullWidth) {
        int width = pixels.getWidth();
        int cost = 0;
        int x = 0;
        while (x < width) {
            int argb = pixels.getRGB(x, y);
            boolean opaque = isOpaque(argb);
            int end = x + 1;
            while (end < width && same(argb, opaque, pixels.getRGB(end, y))) end++;
            int run = end - x;
            if (opaque) {
                text.append(Component.text(PIXEL.repeat(run), TextColor.color(argb & 0xFFFFFF)));
                cost += RUN_COST + run;
            } else if (end < width || fullWidth) {
                // nothing is drawn after the last pixel, so only gaps before one are kept
                appendGap(text, run);
                cost += GAP_COST + 2 * run;
            }
            x = end;
        }
        // a line with nothing on it would not take up its height
        if (cost == 0) {
            text.append(Component.text(" "));
            cost = RUN_COST;
        }
        return cost;
    }

    // a space is 4 wide and a bold one 5, together the 9 of a pixel
    private static void appendGap(TextComponent.Builder text, int pixels) {
        text.append(Component.text(" ".repeat(pixels)));
        text.append(Component.text(" ".repeat(pixels)).decoration(TextDecoration.BOLD, true));
    }

    private boolean isOpaque(int argb) {
        return (argb >>> 24) >= this.alphaThreshold;
    }

    private boolean same(int argb, boolean opaque, int other) {
        if (isOpaque(other) != opaque) return false;
        return !opaque || (argb & 0xFFFFFF) == (other & 0xFFFFFF);
    }

    private Prepared prepareMaps(ImageFrames source) {
        BufferedImage first = source.first();
        boolean animated = source.isAnimated();
        float shape = (float) first.getHeight() / first.getWidth();
        int columns = Math.max(1, Math.round(this.width));
        int rows = Math.max(1, Math.round(columns * shape));
        ImageLimits limits = ImageLimits.get();
        int allowed = animated ? limits.animation().mapMaxMaps() : limits.maxMaps();
        boolean limited = columns * rows > allowed;
        if (limited) {
            int askedColumns = columns;
            int askedRows = rows;
            // narrower until it fits, the height follows the shape of the picture
            while (columns > 1 && columns * rows > allowed) {
                columns--;
                rows = Math.max(1, Math.round(columns * shape));
            }
            rows = Math.min(rows, allowed);
            Bukkit.getLogger().warning("[HologramLib] The picture " + id + " was asked for with " + askedColumns + " x "
                    + askedRows + " maps. image-settings.yml allows " + allowed + " ("
                    + (animated ? "animation.map-max-maps" : "map.max-maps") + "), so it is shown with "
                    + columns + " x " + rows + ".");
        }
        // as big as fits the maps without changing its shape, in their middle
        int canvasWidth = columns * MAP;
        int canvasHeight = rows * MAP;
        double factor = Math.min((double) canvasWidth / first.getWidth(), (double) canvasHeight / first.getHeight());
        int fittedWidth = Math.max(1, Math.min(canvasWidth, (int) Math.round(first.getWidth() * factor)));
        int fittedHeight = Math.max(1, Math.min(canvasHeight, (int) Math.round(first.getHeight() * factor)));
        int left = (canvasWidth - fittedWidth) / 2;
        int top = (canvasHeight - fittedHeight) / 2;

        int maps = columns * rows;
        List<byte[][]> colors = new ArrayList<>();
        boolean[] used = new boolean[maps];
        for (BufferedImage frame : source.frames()) {
            BufferedImage fitted = ImageFiles.resize(frame, fittedWidth, fittedHeight);
            byte[][] ofFrame = new byte[maps][];
            for (int map = 0; map < maps; map++) {
                ofFrame[map] = mapColors(fitted, (map % columns) * MAP - left, (map / columns) * MAP - top);
                if (ofFrame[map] != null) used[map] = true;
            }
            colors.add(ofFrame);
        }

        // a map that shows something in any frame gets a part
        List<MapTile> tiles = new ArrayList<>();
        List<Integer> spawned = new ArrayList<>();
        for (int map = 0; map < maps; map++) {
            byte[] start = colors.get(0)[map];
            tiles.add(new MapTile(map % columns, map / columns, used[map] ? (start == null ? EMPTY_MAP : start) : null));
            if (used[map]) spawned.add(map);
        }
        if (!animated) return new Prepared(Mode.MAP, columns, rows, List.of(), tiles, limited, null);

        List<MapPatch[]> patches = new ArrayList<>();
        for (int frame = 0; frame < colors.size(); frame++) {
            byte[][] before = colors.get(Math.floorMod(frame - 1, colors.size()));
            byte[][] now = colors.get(frame);
            MapPatch[] ofFrame = new MapPatch[spawned.size()];
            for (int part = 0; part < ofFrame.length; part++) {
                int map = spawned.get(part);
                ofFrame[part] = patch(before[map] == null ? EMPTY_MAP : before[map], now[map] == null ? EMPTY_MAP : now[map]);
            }
            patches.add(ofFrame);
        }
        return new Prepared(Mode.MAP, columns, rows, List.of(), tiles, limited, new Animation(source.ticks(), null, patches));
    }

    // the smallest rectangle that changed, null when none did
    private static @Nullable MapPatch patch(byte[] before, byte[] now) {
        int minX = MAP, minY = MAP, maxX = -1, maxY = -1;
        for (int y = 0; y < MAP; y++) {
            for (int x = 0; x < MAP; x++) {
                if (before[y * MAP + x] == now[y * MAP + x]) continue;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
        }
        if (maxX < 0) return null;
        int width = maxX - minX + 1;
        int height = maxY - minY + 1;
        byte[] data = new byte[width * height];
        for (int line = 0; line < height; line++) {
            System.arraycopy(now, (minY + line) * MAP + minX, data, line * width, width);
        }
        return new MapPatch(minX, minY, width, height, data);
    }

    // null when nothing is on it
    private byte @Nullable [] mapColors(BufferedImage picture, int fromX, int fromY) {
        byte[] colors = new byte[MAP * MAP];
        boolean any = false;
        for (int y = 0; y < MAP; y++) {
            int pictureY = fromY + y;
            if (pictureY < 0 || pictureY >= picture.getHeight()) continue;
            for (int x = 0; x < MAP; x++) {
                int pictureX = fromX + x;
                if (pictureX < 0 || pictureX >= picture.getWidth()) continue;
                int argb = picture.getRGB(pictureX, pictureY);
                if (!isOpaque(argb)) continue;
                colors[y * MAP + x] = mapColor(argb);
                any = true;
            }
        }
        return any ? colors : null;
    }

    @SuppressWarnings("deprecation") // the only way to the colours the maps of this server have
    private static byte mapColor(int argb) {
        int key = ((argb >> 18) & 0x3F) << 12 | ((argb >> 10) & 0x3F) << 6 | ((argb >> 2) & 0x3F);
        byte known = MAP_COLORS[key];
        if (known != 0) return known;
        byte found = MapPalette.matchColor(new Color((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF));
        MAP_COLORS[key] = found;
        return found;
    }

    private void spawnMaps(HologramManager manager, Location facing, Prepared prepared) {
        // 0 is south, then west, north and east
        int turn = Math.floorMod(Math.round(facing.getYaw() / 90f), 4);
        ItemFrameMeta.Orientation orientation = switch (turn) {
            case 0 -> ItemFrameMeta.Orientation.SOUTH;
            case 1 -> ItemFrameMeta.Orientation.WEST;
            case 2 -> ItemFrameMeta.Orientation.NORTH;
            default -> ItemFrameMeta.Orientation.EAST;
        };
        int towardsX = turn == 1 ? -1 : turn == 3 ? 1 : 0;
        int rightX = turn == 0 ? 1 : turn == 2 ? -1 : 0;
        // to the right of somebody who looks at the picture
        int rightZ = -towardsX;
        int leftColumn = (prepared.width() - 1) / 2;
        for (MapTile tile : prepared.tiles()) {
            if (tile.colors() == null) continue;
            int along = tile.column() - leftColumn;
            Location at = new Location(facing.getWorld(),
                    facing.getBlockX() + rightX * along + 0.5,
                    facing.getBlockY() + (prepared.height() - 1 - tile.row()) + 0.5,
                    facing.getBlockZ() + rightZ * along + 0.5,
                    turn * 90f, 0);
            // its own copy, animations write into it
            MapHologram map = new MapHologram(partId(tile.column(), tile.row()), orientation, tile.colors().clone(), this.fullBright);
            if (this.settings != null) this.settings.accept(map);
            this.parts.add(map);
            manager.spawn(map, at, false);
        }
    }
}
