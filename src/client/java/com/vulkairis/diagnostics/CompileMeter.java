package com.vulkairis.diagnostics;

import com.vulkairis.config.ConfigManager;
import com.vulkairis.translation.ShaderWarmup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Small bottom-left compile meter for shader warmup.
 *
 * <p>Reads the immutable {@link ShaderWarmup.Progress} snapshot; it never queues work or touches
 * native code. The meter appears while a warmup request is in flight, stays briefly after it
 * finishes so the result can be read, and then hides itself.
 */
public final class CompileMeter {

    private static final int WIDTH = 132;
    private static final long LINGER_MS = 2000L;
    private static final long FADE_MS = 1000L;
    private static volatile long lastActiveMs = 0L;
    private static volatile long readySinceMs = 0L;

    private CompileMeter() {
    }

    /** Pure visibility decision, kept separate so it can be tested headlessly. */
    public static boolean visible(ShaderWarmup.Progress progress, long nowMs) {
        if (progress == null || progress.total() <= 0) {
            return false;
        }
        if (progress.running() || !progress.ready()) {
            readySinceMs = 0L;
            return true;
        }
        if (readySinceMs == 0L) {
            readySinceMs = nowMs;
        }
        return (nowMs - readySinceMs) < LINGER_MS + FADE_MS;
    }

    /** @return 1 while warming, then a linear fade to 0 after the linger window */
    public static float opacity(long nowMs) {
        if (readySinceMs == 0L) {
            return 1f;
        }
        long elapsed = nowMs - readySinceMs - LINGER_MS;
        if (elapsed <= 0) {
            return 1f;
        }
        return Math.max(0f, 1f - (float) elapsed / FADE_MS);
    }

    /** Only show the meter when shaders are actually enabled in Iris. */
    private static boolean shadersEnabled() {
        try {
            net.irisshaders.iris.config.IrisConfig config =
                    net.irisshaders.iris.Iris.getIrisConfig();
            return config != null && config.areShadersEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** The bar and label report actual compile successes, not merely processed entries. */
    public static String label(ShaderWarmup.Progress progress) {
        if (progress == null) {
            return "";
        }
        return "Shader warmup " + progress.succeeded() + "/" + progress.total();
    }

    public static String detail(ShaderWarmup.Progress progress) {
        if (progress == null) {
            return "";
        }
        if (!progress.ready()) {
            return progress.succeeded() + " done, " + progress.failed() + " failed";
        }
        return "Ready: " + progress.succeeded() + " compiled, " + progress.failed() + " failed";
    }

    /** @return the green (compiled) portion of the bar */
    public static int barWidth(ShaderWarmup.Progress progress) {
        if (progress == null || progress.total() <= 0) {
            return 0;
        }
        int fraction = (int) Math.round(
                (double) progress.succeeded() / progress.total() * WIDTH);
        return Math.max(0, Math.min(WIDTH, fraction));
    }

    /** @return the red (failed) portion of the bar, after the compiled portion */
    public static int failedWidth(ShaderWarmup.Progress progress) {
        if (progress == null || progress.total() <= 0) {
            return 0;
        }
        int fraction = (int) Math.round(
                (double) progress.failed() / progress.total() * WIDTH);
        return Math.max(0, Math.min(WIDTH - barWidth(progress), fraction));
    }

    /** A warm cache is not a working shader: report the link/pipeline gate separately. */
    public static String pipelineLine() {
        com.vulkairis.core.VulkairisController controller =
                com.vulkairis.core.VulkairisController.getInstance();
        long shaders = controller.getCompiledShadersCount();
        long pipelines = controller.getCreatedPipelinesCount();
        return pipelines > 0
                ? "Shaders " + shaders + " | Pipelines " + pipelines
                : "Pipelines 0 — link gate not passed";
    }

    public static void render(GuiGraphics graphics) {
        if (graphics == null) {
            return;
        }
        try {
            if (!ConfigManager.getConfig().isShowStartupStatus() || !shadersEnabled()) {
                return;
            }
            ShaderWarmup.Progress progress = ShaderWarmup.progress();
            long now = System.currentTimeMillis();
            if (!visible(progress, now)) {
                return;
            }
            if (progress.running() || !progress.ready()) {
                lastActiveMs = now;
            }

            int alpha = (int) (opacity(now) * 255f) << 24;
            int height = Minecraft.getInstance().getWindow().getGuiScaledHeight();
            int x = 8;
            int y = Math.max(4, height - 50);
            graphics.fill(x - 3, y - 3, x + WIDTH + 3, y + 42, alpha | 0x90000000);
            graphics.drawString(Minecraft.getInstance().font, label(progress), x, y,
                    alpha | 0xFFFFFF);
            graphics.fill(x, y + 12, x + WIDTH, y + 18, alpha | 0xFF3A3A3A);
            int compiled = barWidth(progress);
            int failed = failedWidth(progress);
            if (compiled > 0) {
                graphics.fill(x, y + 12, x + compiled, y + 18, alpha | 0xFF4CAF50);
            }
            if (failed > 0) {
                graphics.fill(x + compiled, y + 12, x + compiled + failed, y + 18, alpha | 0xFFC62828);
            }
            graphics.drawString(Minecraft.getInstance().font, detail(progress), x, y + 20,
                    alpha | (progress.failed() > 0 ? 0xFFFFAA55 : 0xFFBBBBBB));
            graphics.drawString(Minecraft.getInstance().font, pipelineLine(), x, y + 30, alpha | 0xFF888888);
        } catch (Throwable ignored) {
            // A HUD decoration must never break a frame.
        }
    }
}
