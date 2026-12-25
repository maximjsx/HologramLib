package com.maximde.hologramlib.hologram;

import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

@ApiStatus.Internal
public record ViewerText(String raw, @Nullable Component parsed) {
}
