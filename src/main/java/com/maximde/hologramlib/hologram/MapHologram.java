package com.maximde.hologramlib.hologram;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.nbt.NBTInt;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMapData;
import com.maximde.hologramlib.HologramLib;
import lombok.Getter;
import me.tofaa.entitylib.meta.EntityMeta;
import me.tofaa.entitylib.meta.other.ItemFrameMeta;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One map of a picture: an invisible item frame that only exists as packets, with a map whose pixels are sent
 * along. It sits on the block grid and faces one of the six directions. Used through
 * {@link com.maximde.hologramlib.hologram.custom.ImageHologram}.
 */
@ApiStatus.Internal
public class MapHologram extends Hologram<MapHologram> {

    public static final int MAP_SIZE = 128;

    // far above the ids a world hands out, so it never replaces a real map
    private static final AtomicInteger NEXT_MAP_ID = new AtomicInteger(1_500_000_000);

    // 1.21.6 put the direction into the entity data, in front of the item
    private static final byte ITEM_INDEX = 8;
    private static final byte DIRECTION_INDEX = 8;
    private static final byte ITEM_INDEX_AFTER_DIRECTION = 9;

    @Getter
    private final int mapId = NEXT_MAP_ID.getAndIncrement();
    private final ItemFrameMeta.Orientation orientation;
    private volatile byte[] colors;

    /**
     * @param colors {@link #MAP_SIZE} times {@link #MAP_SIZE} map colours, line by line
     * @param glowing whether the map keeps its colours in the dark
     */
    public MapHologram(String id, ItemFrameMeta.Orientation orientation, byte[] colors, boolean glowing) {
        super(id, glowing ? EntityTypes.GLOW_ITEM_FRAME : EntityTypes.ITEM_FRAME);
        this.orientation = orientation;
        this.colors = colors;
        // part of the spawn packet, so it has to be there before the first viewer
        ((ItemFrameMeta) this.entity.getEntityMeta()).setOrientation(orientation);
    }

    public synchronized MapHologram setColors(byte[] colors) {
        this.colors = colors;
        this.entity.sendPacketToViewers(new WrapperPlayServerMapData(this.mapId, (byte) 0, false, true,
                Collections.emptyList(), MAP_SIZE, MAP_SIZE, 0, 0, colors));
        return this;
    }

    /**
     * Changes a rectangle of the map and sends viewers only that. Safe off the main thread.
     */
    public synchronized void patch(int x, int y, int width, int height, byte[] data) {
        byte[] colors = this.colors;
        for (int line = 0; line < height; line++) {
            System.arraycopy(data, line * width, colors, (y + line) * MAP_SIZE + x, width);
        }
        this.entity.sendPacketToViewers(new WrapperPlayServerMapData(this.mapId, (byte) 0, false, true,
                Collections.emptyList(), width, height, x, y, data));
    }

    // The pixels go out before the frame, or the client draws an empty map for a moment. Not during a patch, a
    // viewer who joins between the map and the patch would keep its old pixels.
    @Override
    public synchronized MapHologram addViewer(Player player) {
        if (!hasViewer(player.getUniqueId())) sendMap(player);
        return super.addViewer(player);
    }

    private void sendMap(Player player) {
        HologramLib.getPlayerManager().sendPacket(player, new WrapperPlayServerMapData(this.mapId, (byte) 0, false, true,
                Collections.emptyList(), MAP_SIZE, MAP_SIZE, 0, 0, this.colors));
    }

    @Override
    protected EntityMeta applyMeta() {
        ItemFrameMeta meta = (ItemFrameMeta) this.entity.getEntityMeta();
        ServerVersion version = PacketEvents.getAPI().getServerManager().getVersion();
        meta.setInvisible(true);
        // by hand, the index of the item differs between versions
        if (version.isNewerThanOrEquals(ServerVersion.V_1_21_6)) {
            meta.getMetadata().setIndex(DIRECTION_INDEX, EntityDataTypes.BLOCK_FACE, face());
            meta.getMetadata().setIndex(ITEM_INDEX_AFTER_DIRECTION, EntityDataTypes.ITEMSTACK, map(version));
        } else {
            meta.getMetadata().setIndex(ITEM_INDEX, EntityDataTypes.ITEMSTACK, map(version));
        }
        return meta;
    }

    private ItemStack map(ServerVersion version) {
        ItemStack.Builder map = new ItemStack.Builder().type(ItemTypes.FILLED_MAP);
        if (version.isNewerThanOrEquals(ServerVersion.V_1_20_5)) return map.component(ComponentTypes.MAP_ID, this.mapId).build();
        return map.nbt("map", new NBTInt(this.mapId)).build();
    }

    private BlockFace face() {
        return switch (this.orientation) {
            case DOWN -> BlockFace.DOWN;
            case UP -> BlockFace.UP;
            case NORTH -> BlockFace.NORTH;
            case SOUTH -> BlockFace.SOUTH;
            case WEST -> BlockFace.WEST;
            case EAST -> BlockFace.EAST;
        };
    }

    @Override
    int getHeight() {
        return 1;
    }

    @Override
    int getWidth() {
        return 1;
    }

    @Override
    protected MapHologram copy() {
        return copy(this.id + "_copy_" + this.mapId);
    }

    @Override
    protected MapHologram copy(String id) {
        return new MapHologram(id, this.orientation, this.colors, this.entityType == EntityTypes.GLOW_ITEM_FRAME);
    }
}
