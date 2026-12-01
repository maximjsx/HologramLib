package com.maximde.hologramlib.utils;

import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Runs many small repeating tasks from one scheduler task. Tasks of the same period are dealt out evenly over the
 * ticks of that period, so thousands of them started together do a little work in every tick instead of all of it in
 * one. A scheduler task for each costs more than the work most of them do.
 */
final class SpreadTimer {

    // a wheel has one slot for every tick of its period, longer periods get a scheduler task of their own
    static final long LONGEST_PERIOD = 1200L;

    // fewer due tasks are checked faster than handed to another thread
    private static final int OFF_THREAD_FROM = 256;

    private static final Map<Long, Wheel> wheels = new HashMap<>();
    private static TaskHandle ticking;
    private static long tick;

    private SpreadTimer() {

    }

    static synchronized TaskHandle add(Runnable runnable, long period) {
        Entry entry = new Entry(runnable);
        Wheel wheel = wheels.computeIfAbsent(period, Wheel::new);
        wheel.add(entry);
        if (ticking == null || ticking.isCancelled()) ticking = BukkitTasks.runTaskTimer(SpreadTimer::run, 1L, 1L);
        return entry;
    }

    private static void run() {
        List<Entry> due = due();
        if (due.isEmpty()) return;
        if (due.size() < OFF_THREAD_FROM) {
            runAll(awake(due, PlayerPositions::of));
            return;
        }

        Map<UUID, PlayerPositions.Snapshot> positions = PlayerPositions.ofLoadedWorlds();
        BukkitTasks.runTaskAsync(() -> {
            List<Entry> awake = awake(due, positions::get);
            if (awake.isEmpty()) return;
            try {
                BukkitTasks.runTask(() -> runAll(awake));
            } catch (RuntimeException disabled) {
                // the plugin was disabled meanwhile, nothing is left to run for
            }
        });
    }

    // the tasks that are not asleep or have a player close enough to wake up for
    private static List<Entry> awake(List<Entry> due, Function<UUID, PlayerPositions.Snapshot> positions) {
        List<Entry> awake = new ArrayList<>();
        for (Entry entry : due) {
            if (entry.cancelled) continue;
            Sleep sleep = entry.sleep;
            if (sleep != null) {
                if (sleep.reach() < 0) continue;
                PlayerPositions.Snapshot inWorld = positions.apply(sleep.world());
                if (inWorld == null || !inWorld.anyWithin(sleep.x(), sleep.y(), sleep.z(), sleep.reach())) continue;
            }
            awake.add(entry);
        }
        return awake;
    }

    private static void runAll(List<Entry> entries) {
        for (Entry entry : entries) {
            if (entry.cancelled) continue;
            try {
                entry.runnable.run();
            } catch (Exception exception) {
                Bukkit.getLogger().log(Level.WARNING, "A HologramLib task failed", exception);
            }
        }
    }

    // copied out, a task may cancel itself or start others while it runs
    private static synchronized List<Entry> due() {
        tick++;
        List<Entry> due = new ArrayList<>();
        wheels.values().removeIf(wheel -> wheel.collect(tick, due));
        return due;
    }

    private record Sleep(UUID world, double x, double y, double z, double reach) {}

    private static final class Entry implements SleepableTask {

        private final Runnable runnable;
        private volatile boolean cancelled;
        private Wheel wheel;
        private int slot;
        // one object, so the thread that reads it never sees half of a new place
        private volatile Sleep sleep;

        private Entry(Runnable runnable) {
            this.runnable = runnable;
        }

        @Override
        public void sleepUntilNear(UUID world, double x, double y, double z, double distanceSquared) {
            this.sleep = new Sleep(world, x, y, z, distanceSquared);
        }

        @Override
        public void wake() {
            this.sleep = null;
        }

        @Override
        public boolean isAsleep() {
            return this.sleep != null;
        }

        @Override
        public void cancel() {
            if (this.cancelled) return;
            this.cancelled = true;
            synchronized (SpreadTimer.class) {
                this.wheel.dirty[this.slot] = true;
            }
        }

        @Override
        public boolean isCancelled() {
            return this.cancelled;
        }
    }

    private static final class Wheel {

        private final List<Entry>[] slots;
        // slots holding a cancelled task, only those are cleaned, going through every task in every tick costs more
        // than running them
        private final boolean[] dirty;
        private int next;
        private int used;

        @SuppressWarnings("unchecked")
        private Wheel(long period) {
            this.slots = new List[(int) period];
            this.dirty = new boolean[(int) period];
        }

        private void add(Entry entry) {
            int slot = next++;
            if (next == slots.length) next = 0;
            if (slots[slot] == null) {
                slots[slot] = new ArrayList<>();
                used++;
            }
            entry.wheel = this;
            entry.slot = slot;
            slots[slot].add(entry);
        }

        /**
         * Adds the tasks of this tick to {@code due} and drops the cancelled ones.
         *
         * @return whether the wheel is empty and can go
         */
        private boolean collect(long tick, List<Entry> due) {
            int index = (int) (tick % slots.length);
            List<Entry> slot = slots[index];
            if (slot == null) return used == 0;
            if (dirty[index]) {
                dirty[index] = false;
                slot.removeIf(Entry::isCancelled);
                if (slot.isEmpty()) {
                    slots[index] = null;
                    used--;
                    return used == 0;
                }
            }
            due.addAll(slot);
            return false;
        }
    }
}
