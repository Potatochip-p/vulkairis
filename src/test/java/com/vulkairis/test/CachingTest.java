package com.vulkairis.test;

import com.vulkairis.translation.ShaderCompileCache;
import com.vulkairis.translation.ShaderCompileResult;
import com.vulkairis.translation.SpirvCompiler;
import com.vulkairis.translation.ShaderTranslator;
import com.vulkairis.translation.TranslationCache;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.lwjgl.util.shaderc.Shaderc;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import com.vulkairis.translation.CompiledModule;
import com.vulkairis.translation.ShaderTranslationPipeline;
import com.vulkairis.translation.ShaderWarmup;
import com.vulkairis.iris.SourceProvenance;
import java.util.List;

/**
 * Phase 12: translation and compile caches hit on identical inputs, miss on any
 * compile-affecting change, stay bounded, and never store failures.
 */
public class CachingTest {

    private static final String SRC = """
            #version 150 core
            in vec3 iris_Position;
            uniform mat4 projection;
            void main() {
                gl_Position = projection * vec4(iris_Position, 1.0);
            }
            """;

    @Test
    public void testTranslationKeyAndHit() {
        TranslationCache.clearForTests();
        String first = ShaderTranslator.preprocessGlsl(SRC, true);
        Assertions.assertEquals(0, TranslationCache.hits());
        Assertions.assertTrue(TranslationCache.misses() >= 1);
        String second = ShaderTranslator.preprocessGlsl(SRC, true);
        Assertions.assertEquals(first, second, "cache hits must not change output");
        Assertions.assertEquals(1, TranslationCache.hits());

        String key = TranslationCache.key(
                com.vulkairis.diagnostics.DiagnosticManager.hashSource(
                        SRC.replace("\r\n", "\n").replace('\r', '\n')), true);
        Assertions.assertTrue(key.contains(TranslationCache.TRANSLATOR_VERSION));
        Assertions.assertNotEquals(key, TranslationCache.key(
                com.vulkairis.diagnostics.DiagnosticManager.hashSource(
                        SRC.replace("\r\n", "\n").replace('\r', '\n')), false),
                "stage is part of the key");
        Assertions.assertNotEquals(key,
                TranslationCache.key("different-hash", true), "source hash is part of the key");
    }

    @Test
    public void testTranslationCacheBoundedAndBlankSafe() {
        TranslationCache.clearForTests();
        TranslationCache.store("k", "   ");
        Assertions.assertEquals(0, TranslationCache.size(), "blank outputs are never stored");
        for (int i = 0; i < 300; i++) {
            TranslationCache.store("k" + i, "output" + i);
        }
        Assertions.assertTrue(TranslationCache.size() <= 256,
                "cache must stay bounded, size=" + TranslationCache.size());
    }

    @Test
    public void testCompileKeyChangesWithInputs() {
        String base = ShaderCompileCache.key("hash", Shaderc.shaderc_glsl_vertex_shader, "prof");
        Assertions.assertNotEquals(base,
                ShaderCompileCache.key("hash", Shaderc.shaderc_glsl_fragment_shader, "prof"),
                "stage kind is part of the key");
        Assertions.assertNotEquals(base,
                ShaderCompileCache.key("hash", Shaderc.shaderc_glsl_vertex_shader, "other"),
                "profile digest is part of the key");
        Assertions.assertNotEquals(base,
                ShaderCompileCache.key("other", Shaderc.shaderc_glsl_vertex_shader, "prof"),
                "source hash is part of the key");
    }

    @Test
    public void testFailuresNeverCached() {
        ShaderCompileResult failure = ShaderCompileResult.failure(
                ShaderCompileResult.Status.COMPILE_ERROR, "x", 0, 0, "h", "log", "p", 1L, false);
        Assertions.assertFalse(ShaderCompileCache.shouldCache(failure));
        ShaderCompileCache.store("k", null);
        ShaderCompileCache.store("k", ByteBuffer.allocate(0));
    }

    @Test
    public void testCompileHitReturnsIdenticalBytes() {
        ShaderCompileCache.clearForTests();
        String translated = ShaderTranslator.preprocessGlsl(SRC, true);
        ShaderCompileResult first = SpirvCompiler.compileGlslToSpirvDetailed(
                "cache_probe", translated, Shaderc.shaderc_glsl_vertex_shader);
        Assertions.assertEquals(ShaderCompileResult.Status.SUCCESS, first.status());
        Assertions.assertEquals(0, ShaderCompileCache.hits());

        ShaderCompileResult second = SpirvCompiler.compileGlslToSpirvDetailed(
                "cache_probe", translated, Shaderc.shaderc_glsl_vertex_shader);
        Assertions.assertEquals(ShaderCompileResult.Status.SUCCESS, second.status());
        Assertions.assertEquals(1, ShaderCompileCache.hits(), "identical recompiles must hit");
        Assertions.assertEquals(first.spirv().remaining(), second.spirv().remaining());
        Assertions.assertEquals(first.spirv().duplicate().getInt(0),
                second.spirv().duplicate().getInt(0));
    }

    @Test
    public void testModuleCacheSkipsReflection() {
        ShaderCompileCache.clearForTests();
        ShaderCompileCache.setPersistenceEnabled(false);
        try {
            String translated = ShaderTranslator.preprocessGlsl(SRC, true);
            CompiledModule first = SpirvCompiler.compileModule(
                    "module_probe", translated, Shaderc.shaderc_glsl_vertex_shader, null);
            Assertions.assertNotNull(first, "a valid source must produce a module");
            Assertions.assertTrue(first.reflection().isComplete());
            Assertions.assertTrue(first.spirv().hasRemaining());

            long hitsBefore = ShaderCompileCache.hits();
            CompiledModule second = SpirvCompiler.compileModule(
                    "module_probe", translated, Shaderc.shaderc_glsl_vertex_shader, null);
            Assertions.assertNotNull(second);
            Assertions.assertEquals(hitsBefore + 1, ShaderCompileCache.hits(),
                    "the whole-module cache must hit");
            Assertions.assertSame(first.reflection(), second.reflection(),
                    "reflection is reused on a hit, not walked again");
            Assertions.assertEquals(first.spirv().remaining(), second.spirv().remaining());
        } finally {
            ShaderCompileCache.setPersistenceEnabled(true);
        }
    }

    @Test
    public void testTranslationPipelineUsesModuleCache() {
        ShaderCompileCache.clearForTests();
        ShaderCompileCache.setPersistenceEnabled(false);
        try {
            int kind = Shaderc.shaderc_glsl_vertex_shader;
            var first = ShaderTranslationPipeline.translate("pipeline_probe", SRC, true, kind);
            Assertions.assertTrue(first.success(), first.failure());
            long hitsBefore = ShaderCompileCache.hits();
            var second = ShaderTranslationPipeline.translate("pipeline_probe", SRC, true, kind);
            Assertions.assertTrue(second.success(), second.failure());
            Assertions.assertTrue(ShaderCompileCache.hits() > hitsBefore,
                    "the translation pipeline must reuse the compiled module");
            Assertions.assertSame(first.reflection(), second.reflection());
            Assertions.assertEquals(first.spirv().remaining(), second.spirv().remaining());
        } finally {
            ShaderCompileCache.setPersistenceEnabled(true);
        }
    }

    @Test
    public void testWarmupPopulatesWholeModuleCache() {
        ShaderCompileCache.clearForTests();
        ShaderWarmup.resetForTests();
        ShaderCompileCache.setPersistenceEnabled(false);
        try {
            long generation = SourceProvenance.currentGeneration();
            int kind = Shaderc.shaderc_glsl_vertex_shader;
            Assertions.assertTrue(ShaderWarmup.requestWarmup(List.of(
                    new ShaderWarmup.WarmupEntry("warm_module", SRC, kind)), generation));
            Assertions.assertTrue(ShaderWarmup.awaitIdle(120_000), "the worker must drain");

            ShaderWarmup.Progress progress = ShaderWarmup.progress();
            Assertions.assertEquals(1, progress.succeeded());
            Assertions.assertEquals(0, progress.failed());
            Assertions.assertTrue(progress.ready(), "progress must report warmup completion");
            Assertions.assertTrue(ShaderWarmup.isReady(generation));
            Assertions.assertFalse(ShaderWarmup.isReady(generation + 1),
                    "a newer generation must invalidate readiness");

            String translated = ShaderTranslator.preprocessGlsl(SRC, true);
            Assertions.assertTrue(SpirvCompiler.isModuleWarm(translated, kind),
                    "first draw must find a whole module, not just SPIR-V bytes");
            CompiledModule module = SpirvCompiler.compileModule("warm_module", translated, kind, null);
            Assertions.assertNotNull(module, "the warmed module must be available");
            Assertions.assertTrue(module.reflection().isComplete());
        } finally {
            ShaderWarmup.resetForTests();
            ShaderCompileCache.setPersistenceEnabled(true);
        }
    }

    @Test
    public void testModuleCacheDiskRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("vulkairis-module-cache");
        try {
            ShaderCompileCache.clearForTests();
            ShaderCompileCache.setPersistenceDirForTests(dir);
            ShaderCompileCache.setPersistenceEnabled(true);
            String translated = ShaderTranslator.preprocessGlsl(SRC, true);
            CompiledModule first = SpirvCompiler.compileModule(
                    "disk_probe", translated, Shaderc.shaderc_glsl_vertex_shader, null);
            Assertions.assertNotNull(first);
            Assertions.assertTrue(ShaderCompileCache.diskWrites() >= 1,
                    "the module must be persisted");

            ShaderCompileCache.evictMemoryForTests();
            CompiledModule second = SpirvCompiler.compileModule(
                    "disk_probe", translated, Shaderc.shaderc_glsl_vertex_shader, null);
            Assertions.assertNotNull(second, "a warm disk module must be read back");
            Assertions.assertEquals(first.spirv().remaining(), second.spirv().remaining());
            Assertions.assertEquals(first.spirv().duplicate().getInt(0),
                    second.spirv().duplicate().getInt(0));
            Assertions.assertEquals(first.reflection().getUniforms().size(),
                    second.reflection().getUniforms().size());
            Assertions.assertEquals(first.reflection().getVertexAttributes().size(),
                    second.reflection().getVertexAttributes().size());
            Assertions.assertTrue(ShaderCompileCache.diskHits() >= 1);
        } finally {
            ShaderCompileCache.setPersistenceDirForTests(null);
            ShaderCompileCache.clearForTests();
        }
    }
}
