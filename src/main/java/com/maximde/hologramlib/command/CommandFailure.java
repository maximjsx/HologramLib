package com.maximde.hologramlib.command;

import lombok.Getter;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

@Getter
final class CommandFailure extends RuntimeException {

    private final Message reply;
    private final TagResolver[] placeholders;

    CommandFailure(Message reply, TagResolver... placeholders) {
        super(reply.key(), null, false, false);
        this.reply = reply;
        this.placeholders = placeholders;
    }
}
