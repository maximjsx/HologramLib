package com.maximde.hologramlib.hook;

import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.utils.MiniMessage;
import net.kyori.adventure.pointer.Pointered;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MiniPlaceholdersHook {

    private static final String API_CLASS = "io.github.miniplaceholders.api.MiniPlaceholders";
    private static final Pattern TAG_NAME = Pattern.compile("<([a-zA-Z0-9_-]+)");

    private static volatile @Nullable MethodHandle placeholders;

    private MiniPlaceholdersHook() {
    }

    public static void init() {
        try {
            placeholders = MethodHandles.publicLookup().findStatic(Class.forName(API_CLASS),
                    "audienceGlobalPlaceholders", MethodType.methodType(TagResolver.class));
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            HologramLib.getPlugin().getLogger().log(Level.WARNING,
                    "Failed to hook into MiniPlaceholders, version 3.0.0 or newer is needed", incompatible);
        }
    }

    public static boolean isEnabled() {
        return placeholders != null;
    }

    public static @Nullable Component parse(Player player, String text, UnaryOperator<String> fontImages) {
        if (!isEnabled() || text.indexOf('<') < 0) return null;
        TagResolver resolver = resolver();
        if (!hasPlaceholder(text, resolver)) return null;
        return MiniMessage.get(fontImages.apply(text), (Pointered) player, resolver);
    }

    static boolean hasPlaceholder(String text, TagResolver resolver) {
        Matcher tag = TAG_NAME.matcher(text);
        while (tag.find()) {
            if (resolver.has(tag.group(1))) return true;
        }
        return false;
    }

    private static TagResolver resolver() {
        try {
            return (TagResolver) placeholders.invokeExact();
        } catch (Throwable failure) {
            throw new IllegalStateException("MiniPlaceholders did not return its placeholders", failure);
        }
    }
}
