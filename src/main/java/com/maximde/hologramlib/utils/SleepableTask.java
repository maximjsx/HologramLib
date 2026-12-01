package com.maximde.hologramlib.utils;

import java.util.UUID;

/**
 * A task of {@link BukkitTasks#runTaskTimerSpread} that can skip its runs while there is nothing for it to do.
 */
public interface SleepableTask extends TaskHandle {

    /**
     * Skips the runs until a player of the world is within {@code distanceSquared} of the point or {@link #wake()} is
     * called. The task then runs as before and has to ask for sleep again. A negative distance sleeps until woken.
     * Call it from the task itself.
     */
    void sleepUntilNear(UUID world, double x, double y, double z, double distanceSquared);

    /**
     * Ends {@link #sleepUntilNear}. Safe from any thread.
     */
    void wake();

    boolean isAsleep();
}
