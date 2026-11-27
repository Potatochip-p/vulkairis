package com.vulkairis.test;

import com.vulkairis.diagnostics.CompileMeter;
import com.vulkairis.translation.ShaderWarmup;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Device-free checks for the compile meter's visibility and bar math. */
public class CompileMeterTest {

    @Test
    public void testMeterTracksWarmupProgress() {
        ShaderWarmup.Progress running = new ShaderWarmup.Progress(
                "pack", 7L, 10, 4, 4, 0, 0, true, false, 1L);
        Assertions.assertTrue(CompileMeter.visible(running, System.currentTimeMillis()));
        Assertions.assertEquals("Shader warmup 4/10", CompileMeter.label(running));
        Assertions.assertEquals("4 done, 0 failed", CompileMeter.detail(running));
        Assertions.assertEquals(53, CompileMeter.barWidth(running));
        Assertions.assertEquals(0, CompileMeter.failedWidth(running));

        ShaderWarmup.Progress done = new ShaderWarmup.Progress(
                "pack", 7L, 10, 10, 9, 1, 0, false, true, 2L);
        Assertions.assertEquals("Ready: 9 compiled, 1 failed", CompileMeter.detail(done));
        Assertions.assertEquals(119, CompileMeter.barWidth(done),
                "the bar must reflect successes, not processed entries");
        Assertions.assertEquals(13, CompileMeter.failedWidth(done));
        Assertions.assertEquals(132, CompileMeter.barWidth(done) + CompileMeter.failedWidth(done));
        long now = System.currentTimeMillis();
        Assertions.assertTrue(CompileMeter.visible(done, now),
                "the meter lingers briefly after warmup completes");
        Assertions.assertFalse(CompileMeter.visible(done, now + 4_000L),
                "the meter must hide after the fade");

        ShaderWarmup.Progress empty = new ShaderWarmup.Progress(
                "none", 0L, 0, 0, 0, 0, 0, false, false, 0L);
        Assertions.assertFalse(CompileMeter.visible(empty, System.currentTimeMillis()));
        Assertions.assertEquals(0, CompileMeter.barWidth(empty));
    }
}
