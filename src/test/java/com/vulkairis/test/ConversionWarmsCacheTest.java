package com.vulkairis.test;

import com.vulkairis.client.gui.services.CompatibilityTestService;
import com.vulkairis.client.gui.services.CompatibilityTestService.CompatibilityTestReport;
import com.vulkairis.client.gui.services.CompatibilityTestService.StageStatus;
import com.vulkairis.translation.ShaderCompileCache;
import com.vulkairis.translation.ShaderTranslator;
import com.vulkairis.translation.SpirvCompiler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.lwjgl.util.shaderc.Shaderc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Converting a selected pack must leave the whole-module cache warm for the next load. */
public class ConversionWarmsCacheTest {

    private static final String VERT = """
            #version 150 core
            uniform mat4 projection;
            in vec3 Position;
            void main() { gl_Position = projection * vec4(Position, 1.0); }
            """;
    private static final String FRAG = """
            #version 150 core
            out vec4 fragColor;
            void main() { fragColor = vec4(1.0); }
            """;

    @Test
    public void testConversionLeavesModuleCacheHot() throws Exception {
        ShaderCompileCache.clearForTests();
        Path dir = Files.createTempDirectory("vulkairis-convert-cache");
        Path archive = dir.resolve("pack.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
            out.putNextEntry(new ZipEntry("shaders/test.vsh"));
            out.write(VERT.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("shaders/test.fsh"));
            out.write(FRAG.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        CompatibilityTestReport report =
                CompatibilityTestService.runPackValidation(archive, null, null);
        Assertions.assertTrue(report.stages().stream()
                .anyMatch(stage -> stage.stage().equals("Shader compilation")
                        && stage.status() == StageStatus.PASSED),
                "the conversion must compile both stages: " + report.stages());

        int kind = Shaderc.shaderc_glsl_vertex_shader;
        String translated = ShaderTranslator.preprocessGlsl(VERT, true);
        Assertions.assertTrue(SpirvCompiler.isModuleWarm(translated, kind),
                "the converted stage must be in the whole-module cache");
        long hitsBefore = ShaderCompileCache.hits();
        Assertions.assertNotNull(SpirvCompiler.compileModule("test.vsh", translated, kind, null));
        Assertions.assertTrue(ShaderCompileCache.hits() > hitsBefore,
                "a later load must hit the converted module");
    }
}
