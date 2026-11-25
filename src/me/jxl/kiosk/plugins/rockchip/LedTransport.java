// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

interface LedTransport extends AutoCloseable {
    int probe() throws Exception;
    int write(int r, int g, int b) throws Exception;
    int off() throws Exception;
    String label();
    void close();

    final class Direct implements LedTransport {
        public int probe() { return NativeLed.probe(); }
        public int write(int r, int g, int b) { return NativeLed.write(r,g,b); }
        public int off() { return NativeLed.off(); }
        public String label() { return "Direct device access"; }
        public void close() {}
    }
    /**
     * The adwdev sysfs nodes on RK3566 wall panels: binary per colour, so each
     * frame is reduced to on/off and only changes are written.
     */
    final class Adwdev implements LedTransport {
        private final BinaryLevels levels=new BinaryLevels();
        public int probe() { levels.reset(); return NativeLed.adwProbe(); }
        public int write(int r, int g, int b) {
            int[] on=levels.next(r,g,b);
            return on==null?0:levels.result(NativeLed.adwWrite(on[0],on[1],on[2]));
        }
        public int off() { levels.reset(); return NativeLed.adwWrite(0,0,0); }
        public String label() { return "Direct device access (adwdev LEDs)"; }
        public void close() {}
    }
    /** Remembers the last on/off state written so steady frames cost no write. */
    final class BinaryLevels {
        private int[] last;
        void reset() { last=null; }
        int[] next(int r, int g, int b) {
            int[] on=LedMath.binary(r,g,b);
            if (java.util.Arrays.equals(on,last)) return null;
            last=on; return on;
        }
        int result(int code) { if (code!=0) last=null; return code; }
    }
    final class Simulation implements LedTransport {
        public int probe() { return 0; }
        public int write(int r, int g, int b) { return 0; }
        public int off() { return 0; }
        public String label() { return "Simulation mode. No hardware is being changed."; }
        public void close() {}
    }
    final class Root implements LedTransport {
        private final Process process;
        private final BufferedWriter input;
        private final BlockingQueue<Integer> replies = new LinkedBlockingQueue<>(8);
        private volatile boolean closed;
        private boolean first = true;
        private final boolean adwdev;
        private final BinaryLevels levels = new BinaryLevels();
        static String quote(String value) { return "'" + value.replace("'", "'\\''") + "'"; }
        Root(String jar, String library) throws IOException { this(jar, library, false); }
        Root(String jar, String library, boolean adwdev) throws IOException {
            this.adwdev = adwdev;
            String command = "CLASSPATH=" + quote(jar) + " /system/bin/app_process /system/bin me.jxl.kiosk.plugins.rockchip.RootMain " + quote(library);
            process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            input = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            Thread reader = new Thread(() -> {
                try (BufferedReader output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (!closed && (line = output.readLine()) != null) {
                        if (line.startsWith("LED ") && line.length() < 24) {
                            try { replies.offer(Integer.parseInt(line.substring(4))); }
                            catch (NumberFormatException ignored) { /* Ignore unrelated root-manager output. */ }
                        }
                    }
                } catch (IOException ignored) { /* Process shutdown closes the stream. */ }
                finally { replies.offer(-5); }
            }, "rockchip-led-root-output");
            reader.setDaemon(true); reader.start();
        }
        private int request(String value) throws Exception {
            if (closed) throw new IOException("Root helper is closed");
            input.write(value); input.newLine(); input.flush();
            Integer reply = replies.poll(first ? 20_000 : 1500, TimeUnit.MILLISECONDS);
            first = false;
            if (reply == null) { close(); throw new IOException("Root helper timed out. Check the root permission prompt and try again."); }
            return reply;
        }
        public int probe() throws Exception { levels.reset(); return request(adwdev ? "adwprobe" : "probe"); }
        public int write(int r,int g,int b) throws Exception {
            if (!adwdev) return request("rgb " + r + " " + g + " " + b);
            int[] on = levels.next(r, g, b);
            return on == null ? 0 : levels.result(request("adwrgb " + on[0] + " " + on[1] + " " + on[2]));
        }
        public int off() throws Exception { levels.reset(); return request(adwdev ? "adwoff" : "off"); }
        public String label() { return adwdev ? "Root helper access (adwdev LEDs)" : "Root helper access"; }
        public void close() {
            if (closed) return;
            closed = true;
            try { input.write("quit"); input.newLine(); input.flush(); input.close(); }
            catch (IOException ignored) { /* The helper may already have exited. */ }
            try { process.waitFor(250, TimeUnit.MILLISECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            process.destroy();
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
