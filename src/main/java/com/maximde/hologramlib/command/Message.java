package com.maximde.hologramlib.command;

import java.util.Locale;

public enum Message {
    PREFIX,
    HELP,
    USAGE,
    PLAYERS_ONLY,
    UNKNOWN_SUBCOMMAND,

    UNKNOWN_HOLOGRAM,
    ID_TAKEN,
    INVALID_ID,
    UNKNOWN_CONTENT,
    MISSING_TEXT,
    MISSING_ITEM,
    MISSING_BLOCK,
    NOT_POSITIVE,
    INVALID_SCALE,
    NOT_BOOLEAN,
    UNKNOWN_OPTION,
    INVALID_COLOR,
    INVALID_ACTION,
    WORLD_NOT_LOADED,

    CREATED,
    DELETED,
    UPDATED,
    MOVED,
    TELEPORTED,
    COPIED,
    ACTION_ADDED,
    ACTIONS_CLEARED,

    NEXT_STEPS,
    BUTTON,
    BUTTON_HOVER,

    IMPORT_STARTED,
    IMPORTED,
    IMPORT_NOTHING_FOUND,
    IMPORT_FAILED,

    MISSING_IMAGE,
    IMAGE_LOADING,
    IMAGE_FAILED,

    DEMO_STARTED,
    DEMO_CLEARED,

    LIST_HEADER,
    LIST_ENTRY,
    NEAR_HEADER,
    INFO,
    STATS;

    private final String key = name().toLowerCase(Locale.ROOT).replace('_', '-');

    public String key() {
        return key;
    }
}
