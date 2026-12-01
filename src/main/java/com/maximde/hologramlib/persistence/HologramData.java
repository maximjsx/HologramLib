package com.maximde.hologramlib.persistence;

import lombok.With;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * @param content MiniMessage text, item key like {@code diamond}, block state like {@code oak_stairs[facing=east]}
 *                or a picture as {@link ImageContent} writes it, like {@code text:64:logo.png}
 * @param scale   of a picture only x counts, it is how many blocks wide the picture is
 * @param backgroundColor ARGB, null for the client's default
 * @param viewPermission null shows it to everyone
 */
@With
public record HologramData(
        String id,
        Type type,
        String world,
        double x,
        double y,
        double z,
        float yaw,
        String content,
        Scale scale,
        Display.Billboard billboard,
        @Nullable Integer backgroundColor,
        boolean shadow,
        boolean placeholders,
        @Nullable String viewPermission,
        List<ClickAction> actions
) {

    public enum Type { TEXT, ITEM, BLOCK, IMAGE }

    public record Scale(float x, float y, float z) {

        public static final Scale ONE = uniform(1f);

        public static Scale uniform(float scale) {
            return new Scale(scale, scale, scale);
        }

        public boolean isUniform() {
            return x == y && y == z;
        }
    }

    public HologramData {
        actions = List.copyOf(actions);
    }

    public static HologramData create(String id, Type type, Location location, String content) {
        return new HologramData(id, type, location.getWorld().getName(), location.getX(), location.getY(), location.getZ(),
                location.getYaw(), content, Scale.ONE, defaultBillboard(type), null, true, false, null, List.of());
    }

    public HologramData withLocation(Location location) {
        return withWorld(location.getWorld().getName()).withX(location.getX()).withY(location.getY())
                .withZ(location.getZ()).withYaw(location.getYaw());
    }

    private static Display.Billboard defaultBillboard(Type type) {
        return type == Type.TEXT ? Display.Billboard.CENTER : Display.Billboard.FIXED;
    }
}
