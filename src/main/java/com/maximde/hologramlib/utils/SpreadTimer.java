package com.maximde.hologramlib.utils;

import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Runs many small repeating tasks from one scheduler task. Tasks of the same period are dealt out evenly over the
 * ticks of that period, so thousands of them started together do a little work in every tick instead of all of it in
 * one. A scheduler task for each costs more than the work most of them do.
 */
final class SpreadTimer {

    // a wheel has one slot for every tick of its period, longer periods get a scheduler task of their own
    static final long LONGEST_PERIOD = 1200L;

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
        UUID world = null;
        PlayerPositions.Snapshot positions = null;
        for (Entry entry : due()) {
            if (entry.cancelled) continue;
            if (entry.asleep) {
                if (entry.reach < 0) continue;
                if (entry.world != world) {
                    world = entry.world;
                    positions = PlayerPositions.of(world);
                }
                if (!positions.anyWithin(entry.x, entry.y, entry.z, entry.reach)) continue;
            }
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

    private static final class Entry implements SleepableTask {

        private final Runnable runnable;
        private volatile boolean cancelled;
        private Wheel wheel;
        private int slot;
        private UUID world;
        private double x, y, z, reach;
        private volatile boolean asleep;

        private Entry(Runnable runnable) {
            this.runnable = runnable;
        }

        @Override
        public void sleepUntilNear(UUID world, double x, double y, double z, double distanceSquared) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.reach = distanceSquared;
            this.asleep = true;
        }

        @Override
        public void wake() {
            this.asleep = false;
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
