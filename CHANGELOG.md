# Vulkairis Changelog

## Licence

- Relicensed from MIT to **LGPL-3.0-only**. The project carries VulkanMod-derived and Iris-compatible code under LGPL-3.0; `LICENSE` now holds the LGPL-3.0 text and `GPL-3.0.txt` is included alongside it, as the LGPL incorporates the GPL by reference. `LICENSE_VulkanMod` is kept for attribution of the VulkanMod-derived portions.

## 0.8.12+v21.1.0.2 - Startup crash fix and runtime stability

Experimental preview. Not generally compatible with Iris shader packs.

- Sodium API classes are now shaded directly into the mod jar instead of being shipped as a nested `META-INF/jars/sodium-api.jar`. Fabric only puts nested jars on the classpath when they contain a `fabric.mod.json`, so the API jar was ignored and Iris' SystemReport mixin crashed at startup with `NoClassDefFoundError: .../VertexSerializer`.
- Added a `verifySodiumRuntimeClasspath` Gradle check so a build fails if the packaged jar is missing the Sodium API classes Iris needs.
- Fixed a native client crash in `igvk64.dll` (`vkCmdPipelineBarrier`). Resolving VulkanMod's live device had silently enabled Vulkairis' per-frame render-graph execution, which recorded layout barriers against `VkImage`s that had no device memory bound. That auto-execution is now disabled; pack programs are linked through Vulkairis-compiled modules instead.
- `VulkanImageResource` now allocates and binds device memory for its images, so any handle it hands out is complete if the render-graph path is re-enabled in future.
- Removed the unused `SPIRVUtils.compileShader` injection path. The working hand-off is direct `VkShaderModule` registration through `VulkanShaderRegistry`; a pack-active game run registers valid modules for the composite/final programs.
- Added `scripts/smoke-pack.ps1`: a pack-active smoke test that enables Iris, selects a pack, checks for Vulkairis SPIR-V modules in Vulkan, detects crashes, and restores the original Iris config.
- Verified: 68/68 tests, a clean `runClient`, and a passing pack-active smoke test.

### Settings UI (YACL)

- Replaced the custom settings screen with a YACL-backed screen. All six categories are now built from the existing `GuiViewModel` rows: toggles use tick boxes, selectors cycle through their offered values, actions become buttons, and diagnostic statuses render as live labels.
- YACL is a required mod (`yet_another_config_lib_v3 >= 3.6.1`) and is not jar-in-jar'd, per upstream guidance. ModMenu and `/vulkairis config` both open the new screen.

### Known limitations confirmed in a game run

- Terrain and shadow programs (`gbuffers_terrain`, `shadow`) still register a zero module handle and do not execute; packs depending on those stages are not supported yet.
- VulkanMod logs roughly 5,900 `field X not present in uniform map` errors for its own vanilla/Iris shaders even with no shader pack active. These are pre-existing upstream noise, not Vulkairis SPIR-V.
- GUI/HUD rendering is never intercepted; there is no full semantic SPIR-V validation.

## 0.8.12+v21.0.4.0 — Phases 0–13 implementation baseline

Experimental prototype. Not generally compatible with Iris shader packs.

### Tested dependencies (pinned — do not mix versions)

- Minecraft 1.21.1, Fabric Loader ≥ 0.19.5, Java 21
- Fabric API 0.116.17+1.21.1
- Iris 1.8.14-beta.1+mc1.21.1
- VulkanMod 0.6.7+1.21.1

### Supported render stages

- Vertex/fragment compilation to SPIR-V (Vulkan 1.1 target) with validation and reflection
- Program link validation (stage interfaces, descriptors, sampler budget)
- Composite/final post-chain execution when bound (experimental - game-run proof recorded in 0.8.12)
- Controlled test draws behind an explicit toggle (experimental — game-run proof pending)

### Known limitations

- No terrain/entity/shadow/water stage execution; packs needing them are refused with reasons
- No tessellation/geometry/compute execution; no full semantic SPIR-V validation
- GUI/HUD rendering is never intercepted (by design)
- Depth copy/resolve has no GPU implementation yet (loudly diagnosed, first triage step)
- Performance numbers are not published: no identical-scene benchmark has been captured

### Diagnostics

- `/vulkairis status` — bridge state, device, last compile/link errors, caches, fallback guidance
- `/vulkairis shader` — active pack and fallback reason
- `/vulkairis compatibility` — static plus observed run/fell-back/rejected per family
- `/vulkairis targets` — target dimensions, formats, layouts, backing and clear state
- `/vulkairis architecture` — subsystem report
- Opt-in dumps (`dumpTranslatedSource`, `dumpSpirv`, `dumpReflection`) write to
  `run/vulkairis-dumps/`; every failure carries a stable `VULK-N` diagnostic ID
