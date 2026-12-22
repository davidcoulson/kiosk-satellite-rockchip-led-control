// SPDX-License-Identifier: Apache-2.0
package me.jxl.kiosk.plugins.rockchip;

import java.util.Arrays;

/**
 * Shows output between two drive levels by alternating between them.
 *
 * The LED takes whole levels only, 16 per channel at the default maximum
 * drive, so a fade that rounds to the nearest one moves in visible steps and
 * each color channel steps at a different moment. This carries the fraction
 * left over on each frame into the next, so the average follows the exact
 * value. It needs frames a few milliseconds apart: at the 60 ms effect loop
 * the alternation itself is visible.
 *
 * Below CUTOFF it rounds. There the alternation is between off and barely
 * lit, or one level and twice that, which reads as separate flashes.
 */
final class LedDither {
    private static final double CUTOFF=2;
    // Half a level, so the first frame matches plain rounding instead of dipping below it.
    private static final double START=0.5;
    private final double[] carry={START,START,START};

    /** Forgets the carried fractions, ready for a new fade. */
    void reset() { Arrays.fill(carry,START); }
    /** Whole drive levels for this frame, never above the next level up from the exact value. */
    int[] levels(double[] exact) {
        int[] out=new int[3];
        for(int i=0;i<3;i++) {
            if(exact[i]<CUTOFF) {carry[i]=START;out[i]=(int)Math.round(exact[i]);continue;}
            int base=(int)Math.floor(exact[i]);
            carry[i]+=exact[i]-base;
            if(carry[i]>=1) {carry[i]-=1;base++;}
            out[i]=base;
        }
        return out;
    }
}
