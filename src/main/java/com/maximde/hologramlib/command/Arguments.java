package com.maximde.hologramlib.command;

import com.maximde.hologramlib.persistence.ArgbColor;
import com.maximde.hologramlib.persistence.ClickAction;
import com.maximde.hologramlib.persistence.HologramData;
import com.maximde.hologramlib.utils.Enums;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

final class Arguments {

    private Arguments() {}

    static String require(String[] args, int index, Message missing) {
        if (args.length <= index) throw CommandFailure.withUsage(missing);
        return args[index];
    }

    static String rest(String[] args, int from, Message missing) {
        require(args, from, missing);
        return String.join(" ", Arrays.copyOfRange(args, from, args.length));
    }

    static String text(String[] args, int from) {
        return rest(args, from, Message.MISSING_TEXT).replace("\\n", "<newline>");
    }

    static HologramData.Scale scale(String[] args, int from) {
        int given = args.length - from;
        if (given == 1) return HologramData.Scale.uniform(positive(args[from]));
        if (given != 3) throw CommandFailure.withUsage(Message.INVALID_SCALE);
        return new HologramData.Scale(positive(args[from]), positive(args[from + 1]), positive(args[from + 2]));
    }

    static float positive(String value) {
        return parseFloat(value)
                .filter(number -> number > 0 && Float.isFinite(number))
                .orElseThrow(() -> new CommandFailure(Message.NOT_POSITIVE, unparsed("value", value)));
    }

    static boolean bool(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new CommandFailure(Message.NOT_BOOLEAN, unparsed("value", value));
        };
    }

    static <E extends Enum<E>> E option(Class<E> type, String value) {
        return Enums.parse(type, value).orElseThrow(() -> new CommandFailure(Message.UNKNOWN_OPTION,
                unparsed("value", value), unparsed("options", String.join(", ", lowerNames(type.getEnumConstants())))));
    }

    static int color(String value) {
        return ArgbColor.parse(value).orElseThrow(() -> new CommandFailure(Message.INVALID_COLOR, unparsed("value", value)));
    }

    static ClickAction action(String value) {
        return ClickAction.parse(value).orElseThrow(() -> CommandFailure.withUsage(Message.INVALID_ACTION));
    }

    static boolean isNone(String value) {
        return value.equalsIgnoreCase("none");
    }

    static List<String> lowerNames(Enum<?>[] values) {
        return Arrays.stream(values).map(Arguments::lower).toList();
    }

    static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static Optional<Float> parseFloat(String value) {
        try {
            return Optional.of(Float.parseFloat(value));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }
}
