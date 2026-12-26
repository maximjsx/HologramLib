package com.maximde.hologramlib.hologram;

import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.util.Quaternion4f;
import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.hook.MiniPlaceholdersHook;
import com.maximde.hologramlib.hook.PlaceholderAPIHook;
import com.maximde.hologramlib.listener.PerPlayerTextListener;
import com.maximde.hologramlib.utils.MiniMessage;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import me.tofaa.entitylib.meta.EntityMeta;
import me.tofaa.entitylib.meta.display.AbstractDisplayMeta;
import me.tofaa.entitylib.meta.display.TextDisplayMeta;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.flattener.ComponentFlattener;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Vector3f;

import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

@SuppressWarnings({"unused", "UnusedReturnValue"})
public class TextHologram extends Hologram<TextHologram> {

    /**
     * @deprecated Never used by HologramLib and not the text index of the metadata packet (23 since 1.20.2).
     */
    @Deprecated
    public static final int TEXT_DISPLAY_META_INDEX = 15;

    @Getter
    protected volatile String rawText = "";
    protected volatile Component text = Component.text("");

    private enum TextSource { PLAIN, MINI_MESSAGE, PARSED }

    // how text was made from rawText, so it can be made again when the font images changed
    private volatile TextSource textSource = TextSource.PARSED;

    @Setter @Getter @Accessors(chain = true)
    private boolean shadow = true;

    @Setter @Getter @Accessors(chain = true)
    private int maxLineWidth = 200;

    /**
     * The background color is an argb integer which can be generated <a href="https://argb-int-calculator.netlify.app/">here</a>
     */
    @Setter @Getter @Accessors(chain = true)
    private int backgroundColor;

    /**
     * Controls how the text appears through blocks.
     * When true, text will be visible through solid blocks.
     * When false, blocks will occlude the text normally.
     */
    @Setter @Getter @Accessors(chain = true)
    private boolean seeThroughBlocks = false;

    @Setter @Getter @Accessors(chain = true)
    private TextDisplay.TextAlignment alignment = TextDisplay.TextAlignment.CENTER;

    @Setter @Getter @Accessors(chain = true)
    private byte textOpacity = (byte) -1;

    @Getter
    private volatile boolean placeholderApiEnabled = false;

    @Getter
    private volatile boolean miniPlaceholdersEnabled = false;

    /**
     * Whether per-player texts, from {@link #setTextProvider}, PlaceholderAPI and MiniPlaceholders, are worked out
     * again every update period. Only viewers whose text changed get a packet.
     */
    @Setter @Getter @Accessors(chain = true)
    private boolean placeholderRefresh = true;

    /**
     * Gives every viewer their own MiniMessage text instead of {@link #getRawText()}. PlaceholderAPI placeholders in
     * it are filled in too when {@link #isPlaceholderApiEnabled()}. Called for each viewer every update period and
     * when packets go out, also off the main thread, so keep it fast and thread safe.
     */
    @Getter
    private volatile @Nullable Function<Player, String> textProvider;

    private volatile @Nullable HologramManager manager;
    private @Nullable HologramManager countedIn;

    public TextHologram setPlaceholderApiEnabled(boolean placeholderApiEnabled) {
        this.placeholderApiEnabled = placeholderApiEnabled;
        countPerPlayerText();
        return this;
    }

    public TextHologram setMiniPlaceholdersEnabled(boolean miniPlaceholdersEnabled) {
        this.miniPlaceholdersEnabled = miniPlaceholdersEnabled;
        countPerPlayerText();
        return this;
    }

    /**
     * Gives every viewer their own MiniMessage text instead of {@code getRawText()}. PlaceholderAPI placeholders in
     * it are filled in too when {@code isPlaceholderApiEnabled()}. Called for each viewer every update period and
     * when packets go out, also off the main thread, so keep it fast and thread safe.
     */
    public TextHologram setTextProvider(@Nullable Function<Player, String> textProvider) {
        this.textProvider = textProvider;
        countPerPlayerText();
        return this;
    }

    void registeredIn(@Nullable HologramManager manager) {
        this.manager = manager;
        countPerPlayerText();
    }

    // The manager counts its holograms that can show viewers different texts. While there are none, the packet
    // listener lets the metadata of every entity on the server pass without reading it.
    private synchronized void countPerPlayerText() {
        HologramManager in = mayHavePerPlayerText() ? this.manager : null;
        if (in == this.countedIn) return;
        if (this.countedIn != null) this.countedIn.perPlayerTexts.decrementAndGet();
        if (in != null) in.perPlayerTexts.incrementAndGet();
        this.countedIn = in;
    }

    // Never false while hasPerPlayerText() is true. A subclass may override that, so it always counts.
    private boolean mayHavePerPlayerText() {
        return this.textProvider != null || this.placeholderApiEnabled || this.miniPlaceholdersEnabled
                || getClass() != TextHologram.class;
    }

    private final Map<UUID, ViewerText> sentTexts = new ConcurrentHashMap<>();

    private static final long PENDING_TEXT_NANOS = 1_000_000_000L;

    private record PendingText(ViewerText text, long offeredAt) {}

    private final Map<UUID, PendingText> pendingTexts = new ConcurrentHashMap<>();

    /**
     * Hands the text a refresh has worked out for {@code viewer} to the packet listener, so it is not worked out a
     * second time when its packet goes out.
     */
    @ApiStatus.Internal
    public void offerPendingText(UUID viewer, ViewerText text) {
        this.pendingTexts.put(viewer, new PendingText(text, System.nanoTime()));
    }

    /**
     * The text offered for {@code viewer}, null when there is none. One whose packet never came by is too old to
     * trust and counts as none.
     */
    @ApiStatus.Internal
    public @Nullable ViewerText takePendingText(UUID viewer) {
        PendingText pending = this.pendingTexts.remove(viewer);
        if (pending == null || System.nanoTime() - pending.offeredAt() > PENDING_TEXT_NANOS) return null;
        return pending.text();
    }

    /**
     * Creates a new text hologram with the specified ID and render mode.
     *
     * @param id Unique identifier for this hologram. Cannot contain spaces.
     * @param renderMode Determines how and to whom the hologram is rendered
     * @throws IllegalArgumentException if id contains spaces
     */
    public TextHologram(String id, RenderMode renderMode) {
        super(id, renderMode, EntityTypes.TEXT_DISPLAY);
    }

    /**
     * Creates a new text hologram with the specified ID and nearby render mode.
     *
     * @param id Unique identifier for this hologram. Cannot contain spaces.
     * @throws IllegalArgumentException if id contains spaces
     */
    public TextHologram(String id) {
        this(id, RenderMode.ALL);
    }

    /**
     * Creates a copy of this hologram with a new ID.
     * The new ID will be the original ID with '_copy_' followed by a random number appended.
     * @return A new TextHologram instance with copied properties
     */
    @Override
    protected TextHologram copy() {
        int randomNumber = ThreadLocalRandom.current().nextInt(100000);
        return this.copy(this.id + "_copy_" + randomNumber);
    }

    /**
     * Creates a copy of this hologram with a new ID.
     *
     * @return A new TextHologram instance with copied properties
     */
    @Override
    public TextHologram copy(String id) {
        TextHologram copy = new TextHologram(id, this.renderMode);
        copy.text = this.text;
        copy.rawText = this.rawText;
        copy.textSource = this.textSource;
        copy.scale = new Vector3f(this.scale);
        copy.translation = new Vector3f(this.translation);
        copy.rightRotation = new Quaternion4f(this.rightRotation.getX(), this.rightRotation.getY(),
                this.rightRotation.getZ(), this.rightRotation.getW());
        copy.leftRotation = new Quaternion4f(this.leftRotation.getX(), this.leftRotation.getY(),
                this.leftRotation.getZ(), this.leftRotation.getW());
        copy.billboard = this.billboard;
        copy.teleportDuration = this.teleportDuration;
        copy.interpolationDurationTransformation = this.interpolationDurationTransformation;
        copy.viewRange = this.viewRange;
        copy.shadow = this.shadow;
        copy.maxLineWidth = this.maxLineWidth;
        copy.backgroundColor = this.backgroundColor;
        copy.seeThroughBlocks = this.seeThroughBlocks;
        copy.alignment = this.alignment;
        copy.glowing = this.glowing;
        copy.glowColor = this.glowColor;
        copy.textOpacity = this.textOpacity;
        copy.setUpdateTaskPeriod(this.updateTaskPeriod);
        copy.maxPlayerRenderDistanceSquared = this.maxPlayerRenderDistanceSquared;
        copy.setViewCondition(this.viewCondition);
        copy.placeholderApiEnabled = this.placeholderApiEnabled;
        copy.miniPlaceholdersEnabled = this.miniPlaceholdersEnabled;
        copy.placeholderRefresh = this.placeholderRefresh;
        copy.textProvider = this.textProvider;
        return copy;
    }

    @Override
    protected EntityMeta applyMeta() {
        TextDisplayMeta meta = (TextDisplayMeta) super.entity.getEntityMeta();

        // Viewers have an unchanged text already and sending it again serializes it for each of them. Per-player
        // texts always go out, the packet is what makes the listener work them out again.
        if (hasPerPlayerText() || meta.getText() != this.text) meta.setText(this.text);

        com.github.retrooper.packetevents.util.Vector3f translation = super.toVector3f(this.translation);
        com.github.retrooper.packetevents.util.Vector3f scale = super.toVector3f(this.scale);
        boolean moved = !translation.equals(meta.getTranslation())
                || !scale.equals(meta.getScale())
                || !sameRotation(this.leftRotation, meta.getLeftRotation())
                || !sameRotation(this.rightRotation, meta.getRightRotation());
        if (moved) {
            meta.setInterpolationDelay(-1);
            meta.setTransformationInterpolationDuration(this.interpolationDurationTransformation);
            meta.setTranslation(translation);
            meta.setLeftRotation(this.leftRotation);
            meta.setRightRotation(this.rightRotation);
            meta.setScale(scale);
        } else {
            if (meta.getInterpolationDelay() != -1) meta.setInterpolationDelay(-1);
            if (meta.getTransformationInterpolationDuration() != this.interpolationDurationTransformation) {
                meta.setTransformationInterpolationDuration(this.interpolationDurationTransformation);
            }
        }
        if (meta.getPositionRotationInterpolationDuration() != this.teleportDuration) {
            meta.setPositionRotationInterpolationDuration(this.teleportDuration);
        }
        AbstractDisplayMeta.BillboardConstraints billboard = AbstractDisplayMeta.BillboardConstraints.valueOf(this.billboard.name());
        if (meta.getBillboardConstraints() != billboard) meta.setBillboardConstraints(billboard);
        if (meta.getLineWidth() != this.maxLineWidth) meta.setLineWidth(this.maxLineWidth);
        if (meta.getViewRange() != (float) this.viewRange) meta.setViewRange((float) this.viewRange);
        if (meta.isGlowing() != this.glowing) meta.setGlowing(this.glowing);
        if (meta.getBackgroundColor() != this.backgroundColor) meta.setBackgroundColor(this.backgroundColor);
        if (meta.getTextOpacity() != this.textOpacity) meta.setTextOpacity(this.textOpacity);
        if (meta.getGlowColorOverride() != this.glowColor) meta.setGlowColorOverride(this.glowColor);
        if (meta.isShadow() != this.shadow) meta.setShadow(this.shadow);
        if (meta.isInvisible() != this.isInvisible) meta.setInvisible(this.isInvisible);
        if (super.brightness > -1 && meta.getBrightnessOverride() != super.brightness) meta.setBrightnessOverride(super.brightness);
        if (meta.isSeeThrough() != this.seeThroughBlocks) meta.setSeeThrough(this.seeThroughBlocks);
        setInternalAlignment(meta);
        return meta;
    }

    @Override
    public int getHeight() {
        String plainText = getTextWithoutColor();
        int lineCount = plainText.isEmpty() ? 1 : plainText.split("\n").length;
        float charHeight = 0.1f;
        float totalHeight = lineCount * charHeight;
        return Math.max(1, (int) Math.ceil(totalHeight * this.scale.y));
    }

    @Override
    public int getWidth() {
        String plainText = getTextWithoutColor();
        String[] lines = plainText.isEmpty() ? new String[]{""} : plainText.split("\n");
        int maxLength = 0;
        for (String line : lines) {
            maxLength = Math.max(maxLength, line.length());
        }
        float charWidth = 0.06f;
        float totalWidth = maxLength * charWidth;
        return Math.max(1, (int) Math.ceil(totalWidth * Math.max(this.scale.x, this.scale.z)));
    }

    private static boolean sameRotation(Quaternion4f wanted, Quaternion4f sent) {
        if (wanted == sent) return true;
        return sent != null
                && wanted.getX() == sent.getX()
                && wanted.getY() == sent.getY()
                && wanted.getZ() == sent.getZ()
                && wanted.getW() == sent.getW();
    }

    private void setInternalAlignment(TextDisplayMeta meta) {
        switch (this.alignment) {
            case LEFT -> {
                if (!meta.isAlignLeft()) meta.setAlignLeft(true);
            }
            case RIGHT -> {
                if (!meta.isAlignRight()) meta.setAlignRight(true);
            }
        }
    }

    public Component getTextAsComponent() {
        return this.text;
    }


    public String getText() {
        StringBuilder plain = new StringBuilder();
        ComponentFlattener.basic().flatten(this.text, plain::append);
        return plain.toString();
    }

    public String getTextWithoutColor() {
        return ChatColor.stripColor(getText());
    }

    public TextHologram setText(String text) {
        this.rawText = text;
        this.text = Component.text(replaceFontImages(text));
        this.textSource = TextSource.PLAIN;
        return this;
    }

    public TextHologram setText(Component component) {
        this.rawText = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(component);
        this.text = component;
        this.textSource = TextSource.PARSED;
        return this;
    }

    public TextHologram setMiniMessageText(String text) {
        this.rawText = text;
        this.text = MiniMessage.get(replaceFontImages(text));
        this.textSource = TextSource.MINI_MESSAGE;
        return this;
    }

    /**
     * Sets a text that was built as a component, without writing it back as MiniMessage like
     * {@link #setText(Component)} does. For texts of many thousand parts like a picture, where that takes
     * milliseconds on the thread that calls it. {@code getRawText()} is empty afterwards.
     */
    @ApiStatus.Internal
    public TextHologram setBuiltText(Component text) {
        setParsedText("", text);
        return this;
    }

    // for texts that were parsed ahead, like the frames of an animation
    void setParsedText(String rawText, Component text) {
        this.rawText = rawText;
        this.text = text;
        this.textSource = TextSource.PARSED;
    }

    // ItemsAdder had no font images yet when a text was parsed before it loaded its data, so their names are still
    // in it. Viewers with their own text have the names too, though the text they were sent has not changed.
    void fontImagesChanged() {
        if (dead) return;
        String raw = this.rawText;
        switch (this.textSource) {
            case PLAIN -> this.text = Component.text(replaceFontImages(raw));
            case MINI_MESSAGE -> this.text = MiniMessage.get(replaceFontImages(raw));
            case PARSED -> {}
        }
        if (hasPerPlayerText()) {
            sentTexts.clear();
            refreshTexts();
        } else {
            updateText();
        }
    }

    /**
     * Sends viewers only the current text instead of every property like {@link #update()} does
     */
    public TextHologram updateText() {
        TextDisplayMeta meta = (TextDisplayMeta) super.entity.getEntityMeta();
        if (!hasPerPlayerText() && meta.getText() == this.text) return this;
        sendChanges(() -> meta.setText(this.text));
        return this;
    }

    public TextHologram setRawText(String rawText) {
        this.rawText = rawText;

        if (!placeholderApiEnabled) {
            this.text = MiniMessage.get(replaceFontImages(rawText));
            this.textSource = TextSource.MINI_MESSAGE;
        }
        return this;
    }

    /**
     * The text {@code player} sees, with their {@link #setTextProvider text provider} and placeholders applied.
     */
    public Component getTextForPlayer(Player player) {
        if (!hasPerPlayerText()) return this.text;
        ViewerText text = getViewerText(player);
        return text.parsed() != null ? text.parsed() : MiniMessage.get(replaceFontImages(text.raw()));
    }

    @ApiStatus.Internal
    public ViewerText getViewerText(Player player) {
        String raw = getRawTextFor(player);
        if (!miniPlaceholdersEnabled) return new ViewerText(raw, null);
        return new ViewerText(raw, MiniPlaceholdersHook.parse(player, raw, this::replaceFontImages));
    }

    /**
     * Like {@link #getTextForPlayer} but the MiniMessage text before it is parsed.
     */
    public String getRawTextFor(Player player) {
        Function<Player, String> provider = this.textProvider;
        String forPlayer = provider == null ? rawText : provider.apply(player);
        if (forPlayer == null) return "";
        if (placeholderApiEnabled && PlaceholderAPIHook.isEnabled()) return PlaceholderAPIHook.setPlaceholders(player, forPlayer);
        return forPlayer;
    }

    /**
     * Whether viewers can see different texts, because of a text provider, PlaceholderAPI or MiniPlaceholders.
     */
    public boolean hasPerPlayerText() {
        return textProvider != null
                || (placeholderApiEnabled && PlaceholderAPIHook.isEnabled())
                || (miniPlaceholdersEnabled && MiniPlaceholdersHook.isEnabled());
    }

    /**
     * Works out every viewer's text again right away instead of at the next update period, for when something the
     * {@link #setTextProvider text provider} reads has changed. Only viewers whose text changed get a packet.
     */
    public TextHologram refreshTexts() {
        if (!dead && hasPerPlayerText()) {
            PerPlayerTextListener.refresh(this, sentTexts);
            // sentTexts holds only the current viewers now
            pendingTexts.keySet().retainAll(sentTexts.keySet());
        }
        return this;
    }

    /**
     * Like {@link #refreshTexts()} for one viewer, when only what they see can have changed.
     */
    public TextHologram refreshTexts(Player viewer) {
        if (!dead && hasPerPlayerText()) PerPlayerTextListener.refresh(this, sentTexts, viewer);
        return this;
    }

    @Override
    protected void onUpdateTick() {
        super.onUpdateTick();
        if (placeholderRefresh) refreshTexts();
    }

    public String replaceFontImages(String string) {
        return HologramLib.getReplaceText().replace(string);
    }
}