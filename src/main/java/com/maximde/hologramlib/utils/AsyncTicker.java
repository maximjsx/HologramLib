package com.maximde.hologramlib.utils;

import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Runs tasks that only send packets off the server thread, all of them from one async scheduler task. An async
 * scheduler task for each would hand every single run to a thread of its own.
 * <p>
 * The tasks never run at the same time as each other, and {@link TaskHandle#cancel()} only returns once a run in
 * progress is over. So whoever cancels a task can be sure it does not undo what they do next.
 */
final class AsyncTicker {

    private static final Object RUNNING = new Object();

    private static final Map<Long, List<Entry>> byTick = new HashMap<>();
    private static TaskHandle ticking;
    private static long tick;

    private AsyncTicker() {

    }

    /**
     * @param period the ticks between two runs, 0 for a task that runs once
     */
    static synchronized TaskHandle add(Runnable runnable, long delay, long period) {
        Entry entry = new Entry(runnable, period);
        byTick.computeIfAbsent(tick + Math.max(1L, delay), due -> new ArrayList<>()).add(entry);
        if (ticking == null || ticking.isCancelled()) ticking = BukkitTasks.runTaskTimerAsync(AsyncTicker::run, 1L, 1L);
        return entry;
    }

    private static void run() {
        // a run that takes longer than a tick must not be overtaken by the next one
        synchronized (RUNNING) {
            for (Entry entry : due()) {
                entry.run();
            }
        }
    }

    private static synchronized List<Entry> due() {
        tick++;
        List<Entry> due = byTick.remove(tick);
        if (due != null) {
            for (Entry entry : due) {
                if (entry.period > 0 && !entry.cancelled) {
                    byTick.computeIfAbsent(tick + entry.period, next -> new ArrayList<>()).add(entry);
                }
            }
        }
        if (byTick.isEmpty() && ticking != null) {
            ticking.cancel();
            ticking = null;
        }
        return due == null ? List.of() : due;
    }

    private static final class Entry implements TaskHandle {

        private final Runnable runnable;
        private final long period;
        private volatile boolean cancelled;

        private Entry(Runnable runnable, long period) {
            this.runnable = runnable;
            this.period = period;
        }

        private synchronized void run() {
            if (this.cancelled) return;
            try {
                this.runnable.run();
            } catch (Exception exception) {
                Bukkit.getLogger().log(Level.WARNING, "A HologramLib task failed", exception);
            }
        }

        @Override
        public synchronized void cancel() {
            this.cancelled = true;
        }

        @Override
        public boolean isCancelled() {
            return this.cancelled;
        }
    }
}
