// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Fixed LED protocol for the optional root process. No shell commands from settings. */
public final class RootMain {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) return;
        NativeLed.load(args[0]);
        boolean adwdev = false;
        try {
            BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String line;
            while ((line = input.readLine()) != null) {
                if ("quit".equals(line)) break;
                int result = -22;
                if ("probe".equals(line)) result = NativeLed.probe();
                else if ("off".equals(line)) result = NativeLed.off();
                else if ("adwprobe".equals(line)) { adwdev = true; result = NativeLed.adwProbe(); }
                else if ("adwoff".equals(line)) { adwdev = true; result = NativeLed.adwWrite(0, 0, 0); }
                else if (line.startsWith("adwrgb ") && line.length() < 16) {
                    adwdev = true;
                    String[] values = line.split(" ");
                    if (values.length == 4) {
                        try { result = NativeLed.adwWrite(Integer.parseInt(values[1]), Integer.parseInt(values[2]), Integer.parseInt(values[3])); }
                        catch (NumberFormatException ignored) { result = -22; }
                    }
                }
                else if (line.startsWith("rgb ") && line.length() < 32) {
                    String[] values = line.split(" ");
                    if (values.length == 4) {
                        try { result = NativeLed.write(Integer.parseInt(values[1]), Integer.parseInt(values[2]), Integer.parseInt(values[3])); }
                        catch (NumberFormatException ignored) { result = -22; }
                    }
                }
                System.out.println("LED " + result);
                System.out.flush();
            }
        } finally { if (adwdev) NativeLed.adwWrite(0, 0, 0); else NativeLed.off(); }
    }
}
