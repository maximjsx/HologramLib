package com.maximde.hologramlib.command;

import lombok.Getter;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

@Getter
final class CommandFailure extends RuntimeException {

    private final Message reply;
    private final TagResolver[] placeholders;
    /**
     * True when an argument is missing or malformed, the command then also shows its usage
     */
    private final boolean showUsage;

    CommandFailure(Message reply, TagResolver... placeholders) {
        this(reply, false, placeholders);
    }

    private CommandFailure(Message reply, boolean showUsage, TagResolver... placeholders) {
        super(reply.key(), null, false, false);
        this.reply = reply;
        this.placeholders = placeholders;
        this.showUsage = showUsage;
    }

    static CommandFailure withUsage(Message reply, TagResolver... placeholders) {
        return new CommandFailure(reply, true, placeholders);
    }
}
