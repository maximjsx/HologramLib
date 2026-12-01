package com.maximde.hologramlib.command;

import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.hologram.HologramManager;
import com.maximde.hologramlib.hologram.custom.ImageHologram;
import com.maximde.hologramlib.persistence.ClickAction;
import com.maximde.hologramlib.persistence.HologramData;
import com.maximde.hologramlib.persistence.ImageContent;
import com.maximde.hologramlib.persistence.ImageStore;
import com.maximde.hologramlib.persistence.PersistentHolograms;
import com.maximde.hologramlib.persistence.importer.HologramImporter;
import com.maximde.hologramlib.utils.BukkitTasks;
import com.maximde.hologramlib.utils.Enums;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.maximde.hologramlib.command.Arguments.isNone;
import static com.maximde.hologramlib.command.Arguments.lower;
import static com.maximde.hologramlib.command.Arguments.lowerNames;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

@RequiredArgsConstructor
public final class HologramCommand implements TabExecutor {

    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9_-]+");
    private static final List<String> BOOLEANS = List.of("true", "false");
    private static final List<String> SCALES = List.of("0.5", "1", "1.5", "2", "3");
    private static final List<String> RADII = List.of("10", "20", "50", "100");
    private static final List<String> ACTION_EXAMPLES = List.of(
            "message:<green>Hello {player}!",
            "command:spawn",
            "console:give {player} diamond",
            "sound:entity.experience_orb.pickup",
            "teleport:world:0:64:0",
            "connect:lobby",
            "permission:some.permission");
    private static final Map<HologramData.Type, String> CREATE_USAGES = Map.of(
            HologramData.Type.TEXT, "create <id> text <text>",
            HologramData.Type.ITEM, "create <id> item [item]",
            HologramData.Type.BLOCK, "create <id> block <block>",
            HologramData.Type.IMAGE, "create <id> image <text|map> <file|link> [pixels]");
    // Accepted but not suggested, text is the old name of content.
    private static final Map<String, String> ALIASES = Map.of("text", "content");
    private static final String NEW_ID = "hologram";
    private static final String COPY_SUFFIX = "_copy";
    private static final double DEFAULT_NEAR_RADIUS = 20;
    private static final float DEFAULT_IMAGE_WIDTH = 3;
    private static final int LIST_PAGE_SIZE = 50;
    private static final int MAX_SUGGESTIONS = 100;

    private record Subcommand(String usage, int minArgs, boolean playersOnly,
                              BiConsumer<CommandSender, Call> handler, Completer completer) {}

    private record Call(String label, String[] args) {
        String arg(int index) {
            return args[index];
        }

        int length() {
            return args.length;
        }
    }

    @FunctionalInterface
    private interface Completer {
        Completer NONE = (position, args) -> List.of();

        // position 1 is the argument right after the subcommand
        List<String> complete(int position, String[] args);
    }

    private final PersistentHolograms holograms;
    private final Messages messages;
    private final List<HologramImporter> importers;
    private final HologramDemo demo;
    private final Map<String, Subcommand> subcommands = buildSubcommands();

    private Map<String, Subcommand> buildSubcommands() {
        Map<String, Subcommand> subcommands = new LinkedHashMap<>();
        subcommands.put("help", new Subcommand("help", 0, false, this::help, Completer.NONE));
        subcommands.put("create", new Subcommand("create <id> <text|item|block> [content]", 2, true,
                this::create, this::completeCreate));
        subcommands.put("content", new Subcommand("content <id> <content>", 2, false, this::content,
                idThen(this::contentSuggestions)));
        subcommands.put("info", new Subcommand("info <id>", 1, false, this::info, idThen(none())));
        subcommands.put("list", new Subcommand("list [page]", 0, false, this::list, Completer.NONE));
        subcommands.put("near", new Subcommand("near [radius]", 0, true, this::near, firstArg(() -> RADII)));
        subcommands.put("stats", new Subcommand("stats", 0, false, this::stats, Completer.NONE));
        subcommands.put("tp", new Subcommand("tp <id>", 1, true, this::teleport, idThen(none())));
        subcommands.put("movehere", new Subcommand("movehere <id>", 1, true, this::moveHere, idThen(none())));
        subcommands.put("copy", new Subcommand("copy <id> <new id>", 2, true, this::copy,
                idThen(data -> List.of("<new_id>", freeId(data.id() + COPY_SUFFIX)))));
        subcommands.put("delete", new Subcommand("delete <id>", 1, false, this::delete, idThen(none())));
        subcommands.put("scale", new Subcommand("scale <id> <scale|x y z>", 2, false, (sender, call) -> {
            HologramData.Scale scale = Arguments.scale(call.args(), 2);
            edit(sender, call, "scale", format(scale), data -> data.withScale(scale));
        }, idThen(data -> withCurrent(format(data.scale()), SCALES))));
        subcommands.put("billboard", new Subcommand("billboard <id> <fixed|vertical|horizontal|center>", 2, false, (sender, call) -> {
            Display.Billboard billboard = Arguments.option(Display.Billboard.class, call.arg(2));
            edit(sender, call, "billboard", lower(billboard), data -> data.withBillboard(billboard));
        }, idThen(data -> lowerNames(Display.Billboard.values()))));
        subcommands.put("background", new Subcommand("background <id> <#AARRGGBB|none>", 2, false, (sender, call) -> {
            Integer color = isNone(call.arg(2)) ? null : Arguments.color(call.arg(2));
            edit(sender, call, "background", formatColor(color), data -> data.withBackgroundColor(color));
        }, idThen(data -> withCurrent(formatColor(data.backgroundColor()), List.of("none", "#40000000", "#80000000")))));
        subcommands.put("shadow", new Subcommand("shadow <id> <true|false>", 2, false, (sender, call) -> {
            boolean shadow = Arguments.bool(call.arg(2));
            edit(sender, call, "shadow", String.valueOf(shadow), data -> data.withShadow(shadow));
        }, idThen(data -> BOOLEANS)));
        subcommands.put("placeholders", new Subcommand("placeholders <id> <true|false>", 2, false, (sender, call) -> {
            boolean placeholders = Arguments.bool(call.arg(2));
            edit(sender, call, "placeholders", String.valueOf(placeholders), data -> data.withPlaceholders(placeholders));
        }, idThen(data -> BOOLEANS)));
        subcommands.put("permission", new Subcommand("permission <id> <permission|none>", 2, false, (sender, call) -> {
            String permission = isNone(call.arg(2)) ? null : call.arg(2);
            edit(sender, call, "permission", permission == null ? "none" : permission, data -> data.withViewPermission(permission));
        }, idThen(data -> withCurrent(Optional.ofNullable(data.viewPermission()).orElse("none"),
                List.of("none", "hologramlib.view." + data.id())))));
        subcommands.put("action", new Subcommand("action <id> <add <type:data>|clear>", 2, false,
                this::action, this::completeAction));
        subcommands.put("import", new Subcommand("import <plugin>", 1, false,
                this::importHolograms, firstArg(() -> importers.stream().map(HologramImporter::key).toList())));
        subcommands.put("demo", new Subcommand("demo [clear]", 0, false, this::demo, firstArg(() -> List.of("clear"))));
        return subcommands;
    }

    @Override
    public boolean onCommand(@NonNull CommandSender sender, @NonNull Command command, @NonNull String label, String @NonNull [] args) {
        if (args.length == 0) {
            messages.send(sender, Message.HELP, unparsed("label", label));
            return true;
        }
        Call call = new Call(label, args);
        Subcommand subcommand = subcommand(args[0]);
        if (subcommand == null) {
            messages.send(sender, Message.UNKNOWN_SUBCOMMAND, unparsed("value", args[0]));
            messages.send(sender, Message.HELP, unparsed("label", label));
            return true;
        }
        if (args.length - 1 < subcommand.minArgs()) {
            sendUsage(sender, call, subcommand);
            return true;
        }
        if (subcommand.playersOnly() && !(sender instanceof Player)) {
            messages.send(sender, Message.PLAYERS_ONLY);
            return true;
        }
        try {
            subcommand.handler().accept(sender, call);
        } catch (CommandFailure failure) {
            messages.send(sender, failure.getReply(), failure.getPlaceholders());
            if (failure.isShowUsage()) sendUsage(sender, call, subcommand);
        }
        return true;
    }

    private Subcommand subcommand(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return subcommands.get(ALIASES.getOrDefault(lower, lower));
    }

    private void sendUsage(CommandSender sender, Call call, Subcommand subcommand) {
        messages.send(sender, Message.USAGE, unparsed("label", call.label()), unparsed("usage", usage(call, subcommand)));
    }

    private String usage(Call call, Subcommand subcommand) {
        if (subcommand == subcommands.get("create") && call.length() > 2) {
            Optional<HologramData.Type> type = Enums.parse(HologramData.Type.class, call.arg(2));
            if (type.isPresent()) return CREATE_USAGES.get(type.get());
        }
        return subcommand.usage();
    }

    private void help(CommandSender sender, Call call) {
        messages.send(sender, Message.HELP, unparsed("label", call.label()));
    }

    private void create(CommandSender sender, Call call) {
        Player player = (Player) sender;
        String id = requireFreeId(call.arg(1));
        HologramData.Type type = Arguments.option(HologramData.Type.class, call.arg(2));
        if (type == HologramData.Type.IMAGE) {
            createImage(player, call, id);
            return;
        }
        String content = switch (type) {
            case TEXT -> Arguments.text(call.args(), 3);
            case ITEM -> call.length() > 3 ? call.arg(3) : heldItem(player);
            case BLOCK -> Arguments.require(call.args(), 3, Message.MISSING_BLOCK);
            case IMAGE -> throw new IllegalStateException();
        };
        save(HologramData.create(id, type, player.getLocation(), content));
        messages.send(sender, Message.CREATED, unparsed("id", id));
        sendEditButtons(sender, call.label(), id);
    }

    private void content(CommandSender sender, Call call) {
        HologramData data = require(call.arg(1));
        String content = data.type() == HologramData.Type.TEXT ? Arguments.text(call.args(), 2) : call.arg(2);
        edit(sender, call, "content", displayContent(content), current -> current.withContent(content));
    }

    private void info(CommandSender sender, Call call) {
        HologramData data = require(call.arg(1));
        messages.send(sender, Message.INFO, unparsed("id", data.id()), unparsed("type", lower(data.type())), location(data),
                unparsed("content", displayContent(data.content())),
                unparsed("scale", format(data.scale())),
                unparsed("billboard", lower(data.billboard())),
                unparsed("background", formatColor(data.backgroundColor())),
                unparsed("shadow", String.valueOf(data.shadow())),
                unparsed("permission", data.viewPermission() == null ? "none" : data.viewPermission()),
                unparsed("placeholders", String.valueOf(data.placeholders())),
                unparsed("actions", data.actions().isEmpty() ? "none" : data.actions().stream().map(HologramCommand::format).collect(Collectors.joining(", "))));
        sendEditButtons(sender, call.label(), data.id());
    }

    private void list(CommandSender sender, Call call) {
        messages.send(sender, Message.LIST_HEADER, unparsed("count", String.valueOf(holograms.all().size())));
        // a page at a time, every hologram of a big server at once floods the chat and can kick the client
        int page = call.length() > 1 ? Math.max(1, (int) Arguments.positive(call.arg(1))) : 1;
        holograms.all().stream().skip((page - 1L) * LIST_PAGE_SIZE).limit(LIST_PAGE_SIZE).forEach(data -> sendEntry(sender, data));
    }

    private void near(CommandSender sender, Call call) {
        Location location = ((Player) sender).getLocation();
        double radius = call.length() > 1 ? Arguments.positive(call.arg(1)) : DEFAULT_NEAR_RADIUS;
        List<HologramData> near = holograms.all().stream()
                .filter(data -> data.world().equals(location.getWorld().getName()))
                .filter(data -> location.distanceSquared(new Location(location.getWorld(), data.x(), data.y(), data.z())) <= radius * radius)
                .toList();
        messages.send(sender, Message.NEAR_HEADER, unparsed("count", String.valueOf(near.size())), unparsed("radius", format(radius)));
        near.stream().limit(LIST_PAGE_SIZE).forEach(data -> sendEntry(sender, data));
    }

    // counted off the main thread, tens of thousands of holograms are a lot to walk through in a tick
    private void stats(CommandSender sender, Call call) {
        HologramManager manager = HologramLib.getManager().orElse(null);
        if (manager == null) return;
        int saved = holograms.all().size();
        BukkitTasks.runTaskAsync(() -> {
            HologramManager.Stats stats = manager.stats();
            BukkitTasks.runTask(() -> messages.send(sender, Message.STATS,
                    count("saved", saved),
                    count("holograms", stats.holograms()),
                    count("text", stats.text()),
                    count("item", stats.item()),
                    count("block", stats.block()),
                    count("sleeping", stats.sleeping()),
                    count("awake", stats.holograms() - stats.sleeping()),
                    count("watched", stats.watched()),
                    count("viewers", stats.viewers()),
                    count("boxes", stats.interactionBoxes()),
                    count("sleeping_boxes", stats.sleepingInteractionBoxes()),
                    count("animations", stats.textAnimations()),
                    count("motions", stats.motions()),
                    count("per_player", stats.perPlayerTexts())));
        });
    }

    private static TagResolver count(String name, int value) {
        return unparsed(name, String.valueOf(value));
    }

    private void teleport(CommandSender sender, Call call) {
        HologramData data = require(call.arg(1));
        World world = Bukkit.getWorld(data.world());
        if (world == null) throw new CommandFailure(Message.WORLD_NOT_LOADED, unparsed("world", data.world()));
        BukkitTasks.teleport((Player) sender, new Location(world, data.x(), data.y(), data.z(), data.yaw(), 0));
        messages.send(sender, Message.TELEPORTED, unparsed("id", data.id()));
    }

    private void moveHere(CommandSender sender, Call call) {
        HologramData data = require(call.arg(1));
        save(data.withLocation(((Player) sender).getLocation()));
        messages.send(sender, Message.MOVED, unparsed("id", data.id()));
    }

    private void copy(CommandSender sender, Call call) {
        HologramData data = require(call.arg(1));
        String copyId = requireFreeId(call.arg(2));
        save(data.withId(copyId).withLocation(((Player) sender).getLocation()));
        messages.send(sender, Message.COPIED, unparsed("id", data.id()), unparsed("copy", copyId));
        sendEditButtons(sender, call.label(), copyId);
    }

    private void delete(CommandSender sender, Call call) {
        if (!holograms.delete(call.arg(1))) throw new CommandFailure(Message.UNKNOWN_HOLOGRAM, unparsed("id", call.arg(1)));
        messages.send(sender, Message.DELETED, unparsed("id", call.arg(1)));
    }

    private void action(CommandSender sender, Call call) {
        HologramData data = require(call.arg(1));
        switch (call.arg(2).toLowerCase(Locale.ROOT)) {
            case "clear" -> {
                save(data.withActions(List.of()));
                messages.send(sender, Message.ACTIONS_CLEARED, unparsed("id", data.id()));
            }
            case "add" -> {
                ClickAction action = Arguments.action(Arguments.rest(call.args(), 3, Message.INVALID_ACTION));
                HologramData changed = data.withActions(Stream.concat(data.actions().stream(), Stream.of(action)).toList());
                save(changed);
                messages.send(sender, Message.ACTION_ADDED, unparsed("id", data.id()), unparsed("action", format(action)),
                        unparsed("count", String.valueOf(changed.actions().size())));
            }
            default -> throw CommandFailure.withUsage(Message.UNKNOWN_OPTION, unparsed("value", call.arg(2)),
                    unparsed("options", "add, clear"));
        }
    }

    private void importHolograms(CommandSender sender, Call call) {
        HologramImporter importer = importers.stream()
                .filter(candidate -> candidate.key().equalsIgnoreCase(call.arg(1)))
                .findFirst()
                .orElseThrow(() -> new CommandFailure(Message.UNKNOWN_OPTION, unparsed("value", call.arg(1)),
                        unparsed("options", importers.stream().map(HologramImporter::key).collect(Collectors.joining(", ")))));
        messages.send(sender, Message.IMPORT_STARTED, unparsed("source", importer.getName()));
        importer.read()
                .thenAccept(result -> BukkitTasks.runTask(() -> result.ifPresentOrElse(
                        found -> saveImported(sender, importer, found),
                        () -> messages.send(sender, Message.IMPORT_NOTHING_FOUND, unparsed("source", importer.getSource().toString())))))
                .exceptionally(error -> {
                    BukkitTasks.runTask(() -> messages.send(sender, Message.IMPORT_FAILED));
                    return null;
                });
    }

    private void createImage(Player player, Call call, String id) {
        ImageHologram.Mode mode = Arguments.option(ImageHologram.Mode.class, Arguments.require(call.args(), 3, Message.MISSING_IMAGE));
        String source = Arguments.require(call.args(), 4, Message.MISSING_IMAGE);
        int pixels = call.length() > 5 ? Math.max(1, Math.round(Arguments.positive(call.arg(5)))) : ImageHologram.DEFAULT_RESOLUTION;
        String content = new ImageContent(mode, pixels, source).format();
        Location location = inFrontOf(player);
        ImageStore images = holograms.images();

        messages.send(player, Message.IMAGE_LOADING, unparsed("source", source));
        images.submit(() -> {
            try {
                images.load(source, true);
            } catch (Throwable failed) {
                // also an Error like running out of memory, the picture is refused and the server goes on
                String reason = ImageStore.reason(failed);
                BukkitTasks.runTask(() -> messages.send(player, Message.IMAGE_FAILED, unparsed("reason", reason)));
                return;
            }
            BukkitTasks.runTask(() -> {
                try {
                    requireFreeId(id);
                    save(HologramData.create(id, HologramData.Type.IMAGE, location, content)
                            .withScale(HologramData.Scale.uniform(DEFAULT_IMAGE_WIDTH)));
                } catch (CommandFailure failure) {
                    messages.send(player, failure.getReply(), failure.getPlaceholders());
                    return;
                }
                messages.send(player, Message.CREATED, unparsed("id", id));
                sendEditButtons(player, call.label(), id);
            });
        });
    }

    private static Location inFrontOf(Player player) {
        Location eyes = player.getEyeLocation();
        Location location = eyes.clone().add(eyes.getDirection().setY(0).normalize().multiply(3));
        location.setY(eyes.getY() - 1);
        location.setYaw(eyes.getYaw() + 180);
        location.setPitch(0);
        return location;
    }

    private void demo(CommandSender sender, Call call) {
        if (call.length() > 1 && call.arg(1).equalsIgnoreCase("clear")) {
            demo.clear();
            messages.send(sender, Message.DEMO_CLEARED);
            return;
        }
        if (!(sender instanceof Player player)) throw new CommandFailure(Message.PLAYERS_ONLY);
        messages.send(sender, Message.DEMO_STARTED, unparsed("count", String.valueOf(demo.start(player))));
    }

    private void saveImported(CommandSender sender, HologramImporter importer, HologramImporter.Result result) {
        List<HologramData> fresh = result.holograms().stream().filter(data -> !holograms.exists(data.id())).toList();
        int imported = holograms.putAll(fresh);
        int skipped = result.skipped() + result.holograms().size() - imported;
        messages.send(sender, Message.IMPORTED, unparsed("count", String.valueOf(imported)),
                unparsed("source", importer.getName()), unparsed("skipped", String.valueOf(skipped)));
    }

    private void edit(CommandSender sender, Call call, String property, String shownValue, UnaryOperator<HologramData> change) {
        HologramData data = require(call.arg(1));
        save(change.apply(data));
        messages.send(sender, Message.UPDATED, unparsed("id", data.id()), unparsed("property", property), unparsed("value", shownValue));
    }

    private void sendEditButtons(CommandSender sender, String label, String id) {
        String prefix = "/" + label + " ";
        messages.sendButtons(sender, Message.NEXT_STEPS, List.of(
                new Messages.Button("content", prefix + "content " + id + " "),
                new Messages.Button("scale", prefix + "scale " + id + " "),
                new Messages.Button("billboard", prefix + "billboard " + id + " "),
                new Messages.Button("action", prefix + "action " + id + " add "),
                new Messages.Button("move here", prefix + "movehere " + id),
                new Messages.Button("info", prefix + "info " + id),
                new Messages.Button("delete", prefix + "delete " + id)));
    }

    private void save(HologramData data) {
        if (!holograms.put(data)) throw new CommandFailure(Message.UNKNOWN_CONTENT, unparsed("content", data.content()));
    }

    private HologramData require(String id) {
        return holograms.get(id).orElseThrow(() -> new CommandFailure(Message.UNKNOWN_HOLOGRAM, unparsed("id", id)));
    }

    private String requireFreeId(String id) {
        if (!VALID_ID.matcher(id).matches()) throw new CommandFailure(Message.INVALID_ID);
        if (holograms.exists(id)) throw new CommandFailure(Message.ID_TAKEN, unparsed("id", id));
        return id;
    }

    private String freeId(String base) {
        if (!holograms.exists(base)) return base;
        int number = 2;
        while (holograms.exists(base + number)) number++;
        return base + number;
    }

    private void sendEntry(CommandSender sender, HologramData data) {
        messages.send(sender, Message.LIST_ENTRY, unparsed("id", data.id()), unparsed("type", lower(data.type())), location(data));
    }

    @Override
    public List<String> onTabComplete(@NonNull CommandSender sender, @NonNull Command command, @NonNull String alias, String @NonNull [] args) {
        List<String> matches = StringUtil.copyPartialMatches(args[args.length - 1], options(args), new ArrayList<>());
        // the client gets them all in one packet, with thousands of holograms that is too much for every key press
        return matches.size() > MAX_SUGGESTIONS ? matches.subList(0, MAX_SUGGESTIONS) : matches;
    }

    private List<String> options(String[] args) {
        if (args.length == 1) return List.copyOf(subcommands.keySet());
        Subcommand subcommand = subcommand(args[0]);
        if (subcommand == null) return List.of();
        return subcommand.completer().complete(args.length - 1, args);
    }

    private List<String> completeCreate(int position, String[] args) {
        return switch (position) {
            case 1 -> List.of("<id>", freeId(NEW_ID));
            case 2 -> lowerNames(HologramData.Type.values());
            case 3 -> switch (args[2].toLowerCase(Locale.ROOT)) {
                case "text" -> List.of("<text>");
                case "item" -> materials(Material::isItem, args[3]);
                case "block" -> materials(Material::isBlock, args[3]);
                case "image" -> lowerNames(ImageHologram.Mode.values());
                default -> List.of();
            };
            case 4 -> args[2].equalsIgnoreCase("image") ? imageSources() : List.of();
            case 5 -> args[2].equalsIgnoreCase("image") ? List.of("<pixels>", "32", "64", "128", "256") : List.of();
            default -> List.of();
        };
    }

    private List<String> imageSources() {
        List<String> sources = new ArrayList<>(List.of("https://"));
        sources.addAll(holograms.images().fileNames());
        return sources;
    }

    private List<String> completeAction(int position, String[] args) {
        return switch (position) {
            case 1 -> hologramIds();
            case 2 -> List.of("add", "clear");
            case 3 -> args[2].equalsIgnoreCase("add") ? ACTION_EXAMPLES : List.of();
            default -> List.of();
        };
    }

    private List<String> contentSuggestions(HologramData data, String[] args) {
        return switch (data.type()) {
            case TEXT -> List.of(displayContent(data.content()));
            case ITEM -> withCurrent(data.content(), materials(Material::isItem, args[2]));
            case BLOCK -> withCurrent(data.content(), materials(Material::isBlock, args[2]));
            case IMAGE -> List.of(data.content());
        };
    }

    private Completer idThen(Function<HologramData, List<String>> values) {
        return idThen((data, args) -> values.apply(data));
    }

    private Completer idThen(ValueCompleter values) {
        return (position, args) -> switch (position) {
            case 1 -> hologramIds();
            case 2 -> holograms.get(args[1]).map(data -> values.complete(data, args)).orElse(List.of());
            default -> List.of();
        };
    }

    @FunctionalInterface
    private interface ValueCompleter {
        List<String> complete(HologramData data, String[] args);
    }

    private static Function<HologramData, List<String>> none() {
        return data -> List.of();
    }

    private static Completer firstArg(Supplier<List<String>> values) {
        return (position, args) -> position == 1 ? values.get() : List.of();
    }

    private static List<String> withCurrent(String current, List<String> values) {
        LinkedHashSet<String> all = new LinkedHashSet<>();
        all.add(current);
        all.addAll(values);
        return List.copyOf(all);
    }

    private List<String> hologramIds() {
        return holograms.all().stream().map(HologramData::id).toList();
    }

    private static List<String> materials(Predicate<Material> filter, String typed) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        return Arrays.stream(Material.values())
                .filter(material -> !material.isLegacy() && filter.test(material))
                .map(material -> material.getKey().getKey())
                .filter(name -> name.startsWith(prefix))
                .toList();
    }

    private static String heldItem(Player player) {
        Material held = player.getInventory().getItemInMainHand().getType();
        if (held.isAir()) throw CommandFailure.withUsage(Message.MISSING_ITEM);
        return held.getKey().toString();
    }

    private static String displayContent(String content) {
        return content.replace("<newline>", "\\n");
    }

    private static TagResolver location(HologramData data) {
        return TagResolver.resolver(unparsed("world", data.world()),
                unparsed("x", format(data.x())), unparsed("y", format(data.y())), unparsed("z", format(data.z())));
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value).replaceAll("\\.?0+$", "");
    }

    private static String format(HologramData.Scale scale) {
        if (scale.isUniform()) return format(scale.x());
        return format(scale.x()) + " " + format(scale.y()) + " " + format(scale.z());
    }

    private static String format(ClickAction action) {
        return lower(action.type()) + ":" + action.data();
    }

    private static String formatColor(Integer color) {
        return color == null ? "none" : String.format(Locale.ROOT, "#%08X", color);
    }
}
