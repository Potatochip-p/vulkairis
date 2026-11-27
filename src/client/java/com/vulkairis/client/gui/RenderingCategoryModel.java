package com.vulkairis.client.gui;

import com.vulkairis.client.gui.services.RendererCapabilityProvider;
import com.vulkairis.client.gui.services.RendererSettingsService;
import com.vulkairis.config.VulkairisConfigManager;
import com.vulkairis.vulkan.pipeline.PipelineManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Rendering category: backend choice, fallback, compatibility testing, compile diagnostics,
 * pipeline cache, and backend status. Every row is wired to services or live state.
 */
public class RenderingCategoryModel extends AbstractCategoryModel {

    private static final String BACKEND = "backend";
    private static final String VULKAN = "Vulkan";

    @Override
    public List<SettingRow> rowsFor(GuiCategory category) {
        if (category != GuiCategory.RENDERING) {
            return List.of();
        }
        List<SettingRow> rows = new ArrayList<>();
        rows.add(new SettingRow("Render backend",
                "Fixed to Vulkan. Vulkairis renders through VulkanMod; this build offers no "
                        + "other backend.",
                "This setting cannot be changed.", SettingRow.Kind.SELECT, BACKEND));
        rows.add(new SettingRow("OpenGL fallback",
                "Permit falling back to OpenGL where a valid fallback path exists.",
                "The reason is always recorded.", SettingRow.Kind.TOGGLE, "allowOpenGlFallback"));
        rows.add(new SettingRow("Shader compile diagnostics",
                "Record compilation failures with stage, pack and shader identifier.",
                "Status stays truthful either way.", SettingRow.Kind.TOGGLE, "logShaderCompileErrors"));
        rows.add(new SettingRow("Translated source dumps",
                "Write translated GLSL on demand for debugging.",
                "Only writes when enabled.", SettingRow.Kind.TOGGLE, "dumpTranslatedSource"));
        rows.add(new SettingRow("Pipeline cache",
                "Reuse driver pipeline data across launches. Bypass when corrupt.",
                "Validated implementation with corruption recovery.",
                SettingRow.Kind.TOGGLE, "pipelineCacheEnabled"));
        rows.add(new SettingRow("Clear pipeline cache",
                "Destroy cached pipelines and delete the disk blob.",
                "Use after driver or shader changes.", SettingRow.Kind.ACTION, "clearPipelineCache"));
        rows.add(new SettingRow("Backend status",
                "Detected capabilities, requested vs effective backend, restart need.",
                "Effective values, never guesses.", SettingRow.Kind.STATUS, "backendStatus"));
        return rows;
    }

    @Override
    public boolean booleanValue(String key) {
        return switch (key) {
            case "allowOpenGlFallback" ->
                    VulkairisConfigManager.getConfig().isAllowOpenGlFallback();
            case "logShaderCompileErrors" ->
                    VulkairisConfigManager.getConfig().isLogShaderCompileErrors();
            case "dumpTranslatedSource" ->
                    VulkairisConfigManager.getConfig().isDumpTranslatedSource();
            case "pipelineCacheEnabled" ->
                    VulkairisConfigManager.getConfig().isPipelineCacheEnabled();
            default -> false;
        };
    }

    @Override
    public boolean setBoolean(String key, boolean requested) {
        RendererSettingsService.ApplyStatus status = switch (key) {
            case "allowOpenGlFallback" -> RendererSettingsService.setAllowOpenGlFallback(requested);
            case "logShaderCompileErrors" -> {
                VulkairisConfigManager.getConfig().setLogShaderCompileErrors(requested);
                VulkairisConfigManager.saveConfig();
                yield RendererSettingsService.ApplyStatus.applied(false, "applies immediately");
            }
            case "dumpTranslatedSource" -> {
                VulkairisConfigManager.getConfig().setDumpTranslatedSource(requested);
                VulkairisConfigManager.saveConfig();
                yield RendererSettingsService.ApplyStatus.applied(false, "applies immediately");
            }
            case "pipelineCacheEnabled" ->
                    RendererSettingsService.setPipelineCacheEnabled(requested);
            default -> RendererSettingsService.ApplyStatus.refused("unknown setting '" + key + "'");
        };
        if (!status.applied()) {
            return false;
        }
        if (status.restartRequired()) {
            pendingNotice("Restart required: " + status.reason());
        }
        touch();
        return true;
    }

    /** Vulkan is the only backend this build supports; Auto and OpenGL are not offered. */
    @Override
    public List<String> selectOptions(String key) {
        return BACKEND.equals(key) ? List.of(VULKAN) : List.of();
    }

    @Override
    public String selectValue(String key) {
        return BACKEND.equals(key) ? VULKAN : "";
    }

    @Override
    public boolean setSelect(String key, String value) {
        if (!BACKEND.equals(key) || !VULKAN.equals(value)) {
            return false;
        }
        // The only accepted value is the one already shown; keep config consistent with the UI.
        boolean applied = RendererSettingsService.setBackend(VULKAN).applied();
        touch();
        return applied;
    }

    @Override
    public void runAction(String key) {
        if ("clearPipelineCache".equals(key)) {
            PipelineManager.invalidateCache();
            pendingNotice("Pipeline cache cleared.");
        }
    }

    @Override
    public StatusBadge.Status statusOf(String key) {
        if ("backendStatus".equals(key)) {
            var capabilities = RendererCapabilityProvider.snapshot();
            if (!capabilities.vulkanModPresent() && !capabilities.irisPresent()) {
                return StatusBadge.Status.WARN;
            }
            return capabilities.deviceLive() ? StatusBadge.Status.PASS : StatusBadge.Status.NEUTRAL;
        }
        return StatusBadge.Status.NEUTRAL;
    }

    @Override
    public String statusText(String key) {
        if ("backendStatus".equals(key)) {
            var capabilities = RendererCapabilityProvider.snapshot();
            String effective = capabilities.describeEffective();
            String requested = RendererSettingsService.requestedBackend();
            String fallback = com.vulkairis.diagnostics.DiagnosticManager.getLastFallbackReason();
            String text = requested + " requested, " + effective + " active";
            if (!"None (Backend healthy)".equals(fallback)) {
                text += " — " + fallback;
            }
            return text;
        }
        return "Not tested";
    }

    @Override
    public void resetCategory(GuiCategory category) {
        if (category != GuiCategory.RENDERING) {
            return;
        }
        var defaults = new com.vulkairis.config.VulkairisConfig();
        var config = com.vulkairis.config.VulkairisConfigManager.getConfig();
        config.setAutoBackend(defaults.isAutoBackend());
        config.setUseVulkanRenderer(defaults.isUseVulkanRenderer());
        config.setAllowOpenGlFallback(defaults.isAllowOpenGlFallback());
        config.setLogShaderCompileErrors(defaults.isLogShaderCompileErrors());
        config.setDumpTranslatedSource(defaults.isDumpTranslatedSource());
        config.setPipelineCacheEnabled(defaults.isPipelineCacheEnabled());
        com.vulkairis.config.VulkairisConfigManager.saveConfig();
        touch();
    }
}
