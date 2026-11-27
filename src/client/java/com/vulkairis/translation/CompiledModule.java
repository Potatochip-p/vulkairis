package com.vulkairis.translation;

import java.nio.ByteBuffer;

/**
 * The whole output of one compile funnel: validated SPIR-V plus the reflection read from it.
 *
 * <p>Kept together because both halves are pure functions of the same source and both cost native
 * work: a cache hit must skip shaderc and the reflection walk, not just the former. The bytecode
 * buffer is owned by this record; callers get an independent duplicate on read.
 */
public record CompiledModule(
        ByteBuffer spirv,
        ShaderReflection reflection,
        String sourceHash,
        String profileDigest,
        String definesDigest,
        String versionStamp) {

    public CompiledModule {
        if (spirv == null || reflection == null) {
            throw new IllegalArgumentException("a compiled module needs bytecode and reflection");
        }
    }

    /** @return an independent bytecode buffer positioned at zero */
    public ByteBuffer bytecode() {
        ByteBuffer view = spirv.duplicate();
        view.position(0);
        return view;
    }
}
