// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

final class LedMath {
    static int[] color(String hex) {
        if (!hex.matches("#[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Invalid RGB color");
        int rgb = Integer.parseInt(hex.substring(1),16);
        return new int[]{rgb>>16 & 255,rgb>>8 & 255,rgb & 255};
    }
    static int scale(int channel, double brightness, int limit) {
        if (channel<0 || channel>255 || !Double.isFinite(brightness) || brightness<0 || brightness>100 || limit<1 || limit>255)
            throw new IllegalArgumentException("Invalid LED channel range");
        return (int)Math.round(channel * brightness * limit / 25500.0);
    }
    /**
     * On/off levels for binary LEDs such as the adwdev nodes. A channel lights
     * when it is at least half of the brightest channel in the frame, so hue
     * survives as one of the seven mixes those LEDs can show (cyan stays
     * cyan, orange becomes yellow) and an all-zero frame turns everything off.
     */
    static int[] binary(int r, int g, int b) {
        int max=Math.max(r,Math.max(g,b));
        if (max<=0) return new int[3];
        return new int[]{r*2>=max?1:0,g*2>=max?1:0,b*2>=max?1:0};
    }
    /** The six channel orders a panel can be wired in. */
    static final String[] ORDERS={"RGB","RBG","GRB","GBR","BRG","BGR"};
    /**
     * Rearranges logical {r,g,b} for a panel wired in another order. Letter i
     * names the colour sent to output i (the driver's red, green, blue
     * channel in turn), so "GRB" sends green to the red output and red to the
     * green one. Anything that is not one of ORDERS, including a missing
     * setting from an older install, leaves the order as RGB.
     */
    static int[] reorder(int[] rgb, Object order) {
        if (!(order instanceof String) || !java.util.Arrays.asList(ORDERS).contains(order)) return rgb;
        String letters=(String)order;
        int[] out=new int[3];
        for (int i=0;i<3;i++) out[i]=rgb["RGB".indexOf(letters.charAt(i))];
        return out;
    }
    static int[] hue(double hue) {
        double h = (hue-Math.floor(hue))*6;
        double x = 1-Math.abs(h%2-1);
        double[][] segments={{1,x,0},{x,1,0},{0,1,x},{0,x,1},{x,0,1},{1,0,x}};
        double[] rgb=segments[(int)h];
        return new int[]{(int)Math.round(rgb[0]*255),(int)Math.round(rgb[1]*255),(int)Math.round(rgb[2]*255)};
    }
    static int[] frame(String effect, long elapsed, double period, int[] base) {
        double phase=(elapsed%Math.max(1,(long)period))/period;
        if ("Rainbow".equals(effect)) return hue(phase);
        if ("Random".equals(effect)) return hue((Math.floor(elapsed/period)*0.61803398875)%1);
        double factor=1;
        if ("Pulse".equals(effect)) factor=0.1+0.9*(1-Math.cos(phase*2*Math.PI))/2;
        if ("Blink".equals(effect)) factor=phase<0.5?1:0;
        if ("Candle".equals(effect)) factor=0.65+0.2*Math.sin(elapsed/73.0)+0.15*Math.sin(elapsed/139.0);
        return new int[]{(int)Math.round(base[0]*factor),(int)Math.round(base[1]*factor),(int)Math.round(base[2]*factor)};
    }
}
