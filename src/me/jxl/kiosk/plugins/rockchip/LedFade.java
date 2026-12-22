// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

/**
 * Linear 0..1 output level that ramps the LED on or off.
 *
 * A duration is the time for a full swing from 0 to 1. A ramp that starts
 * part-way, such as turning the LED back on halfway through a fade-out,
 * keeps the same rate from the current level, so it takes proportionally
 * less time. Times are milliseconds on any monotonic clock.
 */
final class LedFade {
    private double from, target;
    private long start, duration;

    /** Ramps toward on or off over durationMs for a full swing; 0 or less switches at once. */
    void toward(boolean on, long durationMs, long now) {
        double goal=on?1:0;
        if (goal==target) return;
        double level=level(now);
        from=level; target=goal; start=now;
        duration=durationMs<=0?0:Math.round(durationMs*Math.abs(goal-level));
    }
    /** Switches to on or off at once, cancelling any ramp in progress. */
    void jump(boolean on) { from=target=on?1:0; duration=0; }
    /** Whether a ramp is still short of its target. */
    boolean active(long now) { return duration>0 && now-start<duration; }
    double level(long now) {
        if (!active(now)) return target;
        return from+(target-from)*Math.max(0,now-start)/duration;
    }
}
