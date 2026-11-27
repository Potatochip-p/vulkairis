package com.vulkairis.client.gui;

import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.StateManager;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import dev.isxander.yacl3.api.controller.DoubleSliderControllerBuilder;
import dev.isxander.yacl3.api.controller.StringControllerBuilder;
import dev.isxander.yacl3.api.controller.TickBoxControllerBuilder;
import dev.isxander.yacl3.gui.controllers.LabelController;
import dev.isxander.yacl3.gui.controllers.cycling.CyclingListController;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Vulkairis settings screen, built with Yet Another Config Lib.
 *
 * <p>The existing {@link GuiViewModel} rows are the single source of truth: every toggle,
 * selector, action and diagnostic status row is translated into its YACL equivalent, so the
 * screen displays the same live values and calls the same services as the former custom
 * screen. A fresh YACL instance is built each time {@link #create(Screen)} is called, as
 * required by the library.</p>
 */
public final class YaclConfigScreen {

    private YaclConfigScreen() {
    }

    /** @return a new YACL screen for ModMenu / the {@code /vulkairis config} command */
    public static Screen create(Screen parent) {
        Function<GuiCategory, GuiViewModel> models = VulkairisGuiModels::forCategory;
        YetAnotherConfigLib.Builder builder = YetAnotherConfigLib.createBuilder()
                .title(Component.literal("Vulkairis"))
                .save(() -> {
                    for (GuiCategory category : GuiCategory.values()) {
                        guard(() -> models.apply(category).saveAndApply());
                    }
                });
        for (GuiCategory category : GuiCategory.values()) {
            guard(() -> builder.category(buildCategory(category, models.apply(category), parent)));
        }
        return builder.build().generateScreen(parent);
    }

    private static ConfigCategory buildCategory(GuiCategory category, GuiViewModel model,
                                                Screen parent) {
        ConfigCategory.Builder categoryBuilder = ConfigCategory.createBuilder()
                .name(Component.literal(category.title()))
                .tooltip(Component.literal("Vulkairis " + category.title() + " settings."));

        for (SettingRow row : safe(() -> model.rowsFor(category), List.<SettingRow>of())) {
            Option<?> option = toOption(row, model, parent);
            if (option != null) {
                categoryBuilder.option(option);
            }
        }

        categoryBuilder.option(ButtonOption.createBuilder()
                .name(Component.literal("Reset this category"))
                .description(OptionDescription.of(Component.literal(
                        "Restore " + category.title()
                                + " defaults. Shader packs, worlds and other mods are untouched.")))
                .text(Component.literal("Reset"))
                .action((screen, option) -> Minecraft.getInstance().setScreen(
                        new ConfirmResetScreen(screen, category, model)))
                .build());

        return categoryBuilder.build();
    }

    private static Option<?> toOption(SettingRow row, GuiViewModel model, Screen parent) {
        String key = row.key();
        return switch (row.kind()) {
            case TOGGLE -> Option.<Boolean>createBuilder()
                    .name(Component.literal(row.title()))
                    .description(description(row))
                    .binding(safeBoolean(model, key), () -> safeBoolean(model, key),
                            value -> {
                                if (!model.setBoolean(key, value)) {
                                    notice(model, "Refused: " + row.title());
                                }
                            })
                    .controller(TickBoxControllerBuilder::create)
                    .build();

            case SLIDER -> {
                GuiViewModel.NumericRange range = safeRange(model, key);
                double step = range.step() > 0.0 ? range.step() : 1.0;
                yield Option.<Double>createBuilder()
                        .name(Component.literal(row.title()))
                        .description(description(row))
                        .binding(safeNumber(model, key), () -> safeNumber(model, key),
                                value -> model.setNumeric(key, value))
                        .controller(option -> DoubleSliderControllerBuilder.create(option)
                                .range(range.min(), range.max())
                                .step(step))
                        .build();
            }

            case SELECT -> {
                List<String> choices = safeOptions(model, key);
                yield Option.<String>createBuilder()
                        .name(Component.literal(row.title()))
                        .description(description(row))
                        .binding(safeSelect(model, key), () -> safeSelect(model, key),
                                value -> {
                                    if (!model.setSelect(key, value)) {
                                        notice(model, "Refused: " + row.title());
                                    }
                                })
                        // A single offered value is informational, not a choice: render it
                        // read-only so it cannot be cycled or edited.
                        .available(choices.size() > 1)
                        .customController(option -> choices.isEmpty()
                                ? StringControllerBuilder.create(option).build()
                                : new CyclingListController<>(option, choices))
                        .build();
            }

            case ACTION -> ButtonOption.createBuilder()
                    .name(Component.literal(row.title()))
                    .description(description(row))
                    .text(Component.literal("Run"))
                    .action((screen, option) -> {
                        try {
                            model.runAction(key);
                        } catch (Throwable t) {
                            notice(model, "Action failed: " + t.getMessage());
                        }
                        String navigation = model.consumeNavigation();
                        if ("browser".equals(navigation)
                                && model instanceof ShaderPacksCategoryModel packs) {
                            Minecraft.getInstance().setScreen(
                                    new ShaderPackBrowserScreen(screen, packs));
                        }
                    })
                    .build();

            default -> Option.<Component>createBuilder()
                    .name(Component.literal(row.title()))
                    .description(description(row))
                    .stateManager(StateManager.createInstant(Component.empty(),
                            () -> statusText(row, model), value -> { }))
                    .customController(LabelController::new)
                    .build();
        };
    }

    private static OptionDescription description(SettingRow row) {
        List<Component> lines = new ArrayList<>();
        if (row.description() != null && !row.description().isBlank()) {
            lines.add(Component.literal(row.description()));
        }
        if (row.tooltip() != null && !row.tooltip().isBlank()) {
            lines.add(Component.literal(row.tooltip()).withStyle(ChatFormatting.GRAY));
        }
        return lines.isEmpty()
                ? OptionDescription.EMPTY
                : OptionDescription.of(lines.toArray(Component[]::new));
    }

    /** Live status text so async test/scan results appear without reopening the screen. */
    private static Component statusText(SettingRow row, GuiViewModel model) {
        String text;
        StatusBadge.Status status;
        try {
            text = model.statusText(row.key());
            status = model.statusOf(row.key());
        } catch (Throwable t) {
            text = "Unavailable";
            status = StatusBadge.Status.NEUTRAL;
        }
        Style color = Style.EMPTY.withColor(status != null ? status.color() : 0xFF6E6E6E);
        return Component.literal(text == null || text.isBlank() ? "\u2014" : text)
                .withStyle(color);
    }

    private static void guard(Runnable action) {
        safe(() -> {
            action.run();
            return null;
        }, null);
    }

    private static <T> T safe(Supplier<T> supplier, T fallback) {
        try {
            T value = supplier.get();
            return value != null ? value : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static boolean safeBoolean(GuiViewModel model, String key) {
        return safe(() -> model.booleanValue(key), false);
    }

    private static double safeNumber(GuiViewModel model, String key) {
        return safe(() -> model.numericValue(key), 0.0);
    }

    private static String safeSelect(GuiViewModel model, String key) {
        return safe(() -> model.selectValue(key), "");
    }

    private static List<String> safeOptions(GuiViewModel model, String key) {
        return safe(() -> model.selectOptions(key), List.of());
    }

    private static GuiViewModel.NumericRange safeRange(GuiViewModel model, String key) {
        return safe(() -> model.numericRange(key), new GuiViewModel.NumericRange(0.0, 1.0, 0.0));
    }

    private static void notice(GuiViewModel model, String text) {
        if (model instanceof AbstractCategoryModel abstractModel) {
            abstractModel.pendingNotice(text);
        }
    }

    /** Explicit confirmation for per-category reset, matching the former custom screen. */
    private static final class ConfirmResetScreen extends Screen {
        private final Screen parent;
        private final GuiCategory category;
        private final GuiViewModel model;

        private ConfirmResetScreen(Screen parent, GuiCategory category, GuiViewModel model) {
            super(Component.literal("Reset " + category.title() + "?"));
            this.parent = parent;
            this.category = category;
            this.model = model;
        }

        @Override
        protected void init() {
            int centerX = this.width / 2;
            int buttonY = this.height / 2 + 20;
            addRenderableWidget(Button.builder(Component.literal("Confirm"), button -> {
                try {
                    model.resetCategory(category);
                } catch (Throwable ignored) {
                }
                Minecraft.getInstance().setScreen(parent);
            }).bounds(centerX - 105, buttonY, 100, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Cancel"),
                    button -> Minecraft.getInstance().setScreen(parent))
                    .bounds(centerX + 5, buttonY, 100, 20).build());
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderBackground(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, getTitle(), this.width / 2, this.height / 2 - 20,
                    0xFFFFFF);
            graphics.drawCenteredString(font,
                    Component.literal("Only Vulkairis settings are reset."),
                    this.width / 2, this.height / 2, 0xAAAAAA);
            super.render(graphics, mouseX, mouseY, partialTick);
        }

        @Override
        public void onClose() {
            Minecraft.getInstance().setScreen(parent);
        }
    }
}
