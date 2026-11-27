package com.vulkairis.client.iris;

import com.vulkairis.client.gui.services.CompatibilityTestService;
import com.vulkairis.client.gui.services.CompatibilityTestService.ProgramPair;
import com.vulkairis.translation.ShaderWarmup;
import com.vulkairis.translation.ZipPackFiles;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.util.shaderc.Shaderc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Starts shader warmup the moment the user applies a pack in Iris's screen.
 *
 * <p>The pack is read from the selected archive rather than Iris's currently mounted one, so this
 * works before the world reloads. The meter picks the request up through the normal warmup
 * progress snapshot; no separate UI state is involved.
 */
public final class ShaderPackApplyWarmup {

    private static final Logger LOGGER = LoggerFactory.getLogger("Vulkairis/ApplyWarmup");
    private static volatile String lastPack = "";
    private static volatile long lastRequestMs = 0L;

    private ShaderPackApplyWarmup() {
    }

    /** @return {@code true} when at least one stage was queued */
    public static boolean start() {
        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            String selected = selectedPack(gameDir.resolve("config").resolve("iris.properties"));
            if (selected == null || selected.isBlank() || selected.equals("(internal)")) {
                return false;
            }
            Path archive = gameDir.resolve("shaderpacks").resolve(selected);
            if (!Files.isRegularFile(archive)) {
                return false;
            }
            List<ProgramPair> pairs = CompatibilityTestService.discoverPairs(archive);
            List<ShaderWarmup.WarmupEntry> entries = new ArrayList<>();
            for (ProgramPair pair : pairs) {
                entries.add(new ShaderWarmup.WarmupEntry(pair.name() + ".vsh", pair.vertSource(),
                        Shaderc.shaderc_glsl_vertex_shader));
                entries.add(new ShaderWarmup.WarmupEntry(pair.name() + ".fsh", pair.fragSource(),
                        Shaderc.shaderc_glsl_fragment_shader));
            }
            if (entries.isEmpty()) {
                return false;
            }
            long now = System.currentTimeMillis();
            if (selected.equals(lastPack) && now - lastRequestMs < 10_000L) {
                return false; // Iris can call applyChanges twice for one user action
            }
            lastPack = selected;
            lastRequestMs = now;
            boolean queued = ShaderWarmup.requestWarmup(entries,
                    com.vulkairis.iris.SourceProvenance.currentGeneration(),
                    () -> ZipPackFiles.from(archive));
            LOGGER.info("[Vulkairis] Iris Apply: {} stage(s) queued from {}",
                    entries.size(), selected);
            return queued;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String selectedPack(Path properties) {
        if (!Files.isRegularFile(properties)) {
            return null;
        }
        for (String line : readLines(properties)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("shaderPack=")) {
                return trimmed.substring("shaderPack=".length()).trim();
            }
        }
        return null;
    }

    private static List<String> readLines(Path path) {
        try {
            return new String(Files.readAllBytes(path), StandardCharsets.UTF_8).lines().toList();
        } catch (Throwable t) {
            return List.of();
        }
    }
}
