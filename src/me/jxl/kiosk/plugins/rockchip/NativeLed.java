// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

public final class NativeLed {
    private NativeLed() {}
    public static void load(String path) { System.load(path); }
    public static native int probe();
    public static native int write(int red, int green, int blue);
    public static native int off();
    /** adwdev sysfs nodes: 0 when at least one colour node opens for writing, else -errno. */
    public static native int adwProbe();
    /** Each argument is 0 or 1. Absent colour nodes are skipped. */
    public static native int adwWrite(int red, int green, int blue);
}
