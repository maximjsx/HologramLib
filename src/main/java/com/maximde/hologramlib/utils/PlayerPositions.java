package com.maximde.hologramlib.utils;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where the players of a world are, looked up once per tick and shared by every hologram that works out its viewers
 * in that tick. Without it each hologram copies the world's player list and asks every player for new locations.
 */
public final class PlayerPositions {

    public record Snapshot(Player[] players, double[] x, double[] y, double[] z) {

        public int size() {
            return players.length;
        }

        public double distanceSquared(int index, Location to) {
            double dx = x[index] - to.getX();
            double dy = y[index] - to.getY();
            double dz = z[index] - to.getZ();
            return dx * dx + dy * dy + dz * dz;
        }

        public boolean anyWithin(double px, double py, double pz, double distanceSquared) {
            for (int index = 0; index < players.length; index++) {
                double dx = x[index] - px;
                double dy = y[index] - py;
                double dz = z[index] - pz;
                if (dx * dx + dy * dy + dz * dz <= distanceSquared) return true;
            }
            return false;
        }
    }

    private static final Snapshot NOBODY = new Snapshot(new Player[0], new double[0], new double[0], new double[0]);

    // by world id, a world as key would keep an unloaded one alive
    private static final Map<UUID, Snapshot> snapshots = new ConcurrentHashMap<>();
    private static volatile TaskHandle clearing;

    private PlayerPositions() {

    }

    /**
     * The positions of this tick, up to one tick old. For the viewer tasks, which run again anyway.
     */
    public static Snapshot of(World world) {
        startClearing();
        return snapshots.computeIfAbsent(world.getUID(), id -> take(world));
    }

    /**
     * Like {@link #of(World)} by the world's id, with nobody in a world that is not loaded.
     */
    public static Snapshot of(UUID worldId) {
        Snapshot snapshot = snapshots.get(worldId);
        if (snapshot != null) return snapshot;
        World world = Bukkit.getWorld(worldId);
        return world == null ? NOBODY : of(world);
    }

    /**
     * The positions of this tick in every loaded world, to hand to another thread. Only the coordinates are safe to
     * read there.
     */
    public static Map<UUID, Snapshot> ofLoadedWorlds() {
        Map<UUID, Snapshot> byWorld = new HashMap<>();
        for (World world : Bukkit.getWorlds()) {
            byWorld.put(world.getUID(), of(world));
        }
        return byWorld;
    }

    /**
     * The positions right now, for changes that have to show at once.
     */
    public static Snapshot take(World world) {
        List<Player> inWorld = world.getPlayers();
        Player[] players = new Player[inWorld.size()];
        double[] x = new double[players.length];
        double[] y = new double[players.length];
        double[] z = new double[players.length];
        Location reused = new Location(world, 0, 0, 0);
        int count = 0;
        for (Player player : inWorld) {
            if (player == null) continue;
            player.getLocation(reused);
            players[count] = player;
            x[count] = reused.getX();
            y[count] = reused.getY();
            z[count] = reused.getZ();
            count++;
        }
        if (count == players.length) return new Snapshot(players, x, y, z);
        return new Snapshot(Arrays.copyOf(players, count), x, y, z);
    }

    private static void startClearing() {
        TaskHandle running = clearing;
        if (running != null && !running.isCancelled()) return;
        synchronized (PlayerPositions.class) {
            if (clearing != null && !clearing.isCancelled()) return;
            clearing = BukkitTasks.runTaskTimer(snapshots::clear, 1L, 1L);
        }
    }
}
