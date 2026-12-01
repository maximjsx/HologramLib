package com.maximde.hologramlib.utils;

import com.tcoded.folialib.FoliaLib;
import com.tcoded.folialib.wrapper.task.WrappedTask;
import lombok.Setter;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

public final class BukkitTasks {

    @Setter
    private static Plugin plugin;

    @Setter
    private static FoliaLib foliaLib;

    private static final AtomicLong SPREAD = new AtomicLong();

    private BukkitTasks() {

    }

    public static void runTask(Runnable runnable) {
        if (foliaLib.isFolia()) {
            foliaLib.getScheduler().runNextTick(task -> runnable.run());
        } else {
            new BukkitRunnable() {
                @Override
                public void run() {
                    runnable.run();
                }
            }.runTask(plugin);
        }
    }

    public static void runTask(Runnable runnable, Location location) {
        if (foliaLib.isFolia()) {
            foliaLib.getScheduler().runAtLocation(location, task -> runnable.run());
        } else {
            new BukkitRunnable() {
                @Override
                public void run() {
                    runnable.run();
                }
            }.runTask(plugin);
        }
    }

    public static void runTask(Runnable runnable, Entity entity) {
        if (foliaLib.isFolia()) {
            foliaLib.getScheduler().runAtEntity(entity, task -> runnable.run());
            return;
        }
        runTask(runnable);
    }

    /**
     * Runs {@code runnable} where it may touch {@code entity}. Paper has one thread for everything, so that is right
     * away on the calling thread. Folia gives every region its own, there the entity's scheduler runs it, in the
     * order of the calls, or {@code gone} when the entity left before its turn.
     */
    public static void runForEntity(Entity entity, Runnable runnable, Runnable gone) {
        if (foliaLib.isFolia()) {
            foliaLib.getScheduler().runAtEntityWithFallback(entity, task -> runnable.run(), gone);
            return;
        }
        runnable.run();
    }

    public static CompletableFuture<Boolean> teleport(Entity entity, Location location) {
        return foliaLib.getScheduler().teleportAsync(entity, location);
    }

    public static void runTaskAsync(Runnable runnable) {
        if (foliaLib.isFolia()) {
            foliaLib.getScheduler().runAsync(task -> runnable.run());
        } else {
            new BukkitRunnable() {
                @Override
                public void run() {
                    runnable.run();
                }
            }.runTaskAsynchronously(plugin);
        }
    }

    public static void runTaskLater(Runnable runnable, long delay) {
        if (foliaLib.isFolia()) {
            foliaLib.getScheduler().runLater(runnable, delay);
        } else {
            new BukkitRunnable() {
                @Override
                public void run() {
                    runnable.run();
                }
            }.runTaskLater(plugin, delay);
        }
    }

    public static void runTaskLaterAsync(Runnable runnable, long delay) {
        if (foliaLib.isFolia()) {
            foliaLib.getScheduler().runLaterAsync(runnable, delay);
        } else {
            new BukkitRunnable() {
                @Override
                public void run() {
                    runnable.run();
                }
            }.runTaskLaterAsynchronously(plugin, delay);
        }
    }

    public static TaskHandle runTaskTimer(Runnable runnable, long delay, long period) {
        if (foliaLib.isFolia()) {
            return createTaskHandle(foliaLib.getScheduler().runTimer(runnable, delay, period));
        }
        BukkitRunnable bukkitRunnable = new BukkitRunnable() {
            @Override
            public void run() {
                runnable.run();
            }
        };
        bukkitRunnable.runTaskTimer(plugin, delay, period);
        return createTaskHandle(bukkitRunnable);
    }

    /**
     * A timer whose first run is spread over the period, so tasks started in the same tick with the same period do
     * not all run in the same tick from then on. For the many small tasks of the same kind, like the viewer checks.
     * They share one scheduler task, see {@link SpreadTimer}.
     */
    public static TaskHandle runTaskTimerSpread(Runnable runnable, long period) {
        long safePeriod = Math.max(1L, period);
        if (safePeriod <= SpreadTimer.LONGEST_PERIOD) return SpreadTimer.add(runnable, safePeriod);
        long delay = 1L + Math.floorMod(SPREAD.getAndIncrement(), safePeriod);
        return runTaskTimer(runnable, delay, safePeriod);
    }

    /**
     * A repeating task off the server thread for work that only sends packets, like the frames of an animation. All
     * of these share one thread at a time, and {@link TaskHandle#cancel()} waits for a run in progress, see
     * {@link AsyncTicker}.
     */
    public static TaskHandle runTaskTimerAsyncShared(Runnable runnable, long delay, long period) {
        return AsyncTicker.add(runnable, delay, Math.max(1L, period));
    }

    /**
     * Like {@link #runTaskTimerAsyncShared} for a task that runs once.
     */
    public static TaskHandle runTaskLaterAsyncShared(Runnable runnable, long delay) {
        return AsyncTicker.add(runnable, delay, 0L);
    }

    public static TaskHandle runTaskTimerAsync(Runnable runnable, long delay, long period) {
        if (foliaLib.isFolia()) {
            WrappedTask wrappedTask = foliaLib.getScheduler().runTimerAsync(runnable, delay, period);
            return createTaskHandle(wrappedTask);
        } else {
            BukkitRunnable bukkitRunnable = new BukkitRunnable() {
                @Override
                public void run() {
                    runnable.run();
                }
            };
            bukkitRunnable.runTaskTimerAsynchronously(plugin, delay, period);
            return createTaskHandle(bukkitRunnable);
        }
    }

    private static TaskHandle createTaskHandle(WrappedTask wrappedTask) {
        return new TaskHandle() {
            @Override
            public void cancel() {
                wrappedTask.cancel();
            }

            @Override
            public boolean isCancelled() {
                return wrappedTask.isCancelled();
            }
        };
    }

    private static TaskHandle createTaskHandle(BukkitRunnable bukkitRunnable) {
        return new TaskHandle() {
            @Override
            public void cancel() {
                bukkitRunnable.cancel();
            }

            @Override
            public boolean isCancelled() {
                return bukkitRunnable.isCancelled();
            }

        };
    }
}
