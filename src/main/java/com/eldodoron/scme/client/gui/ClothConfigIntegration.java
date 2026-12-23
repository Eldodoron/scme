package com.eldodoron.scme.client.gui;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.config.ConfigPersistenceManager;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.DismissedArenaEntry;
import com.eldodoron.scme.core.StructureArenaProfiles;
import com.eldodoron.scme.network.C2SDismissedArenaActionPayload;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import me.shedaniel.clothconfig2.impl.builders.DropdownMenuBuilder;
import me.shedaniel.clothconfig2.impl.builders.SubCategoryBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Cloth Config API integration for Spatial Chunk Management Engine (SCME).
 * Provides the in-game tabbed configuration screen.
 */
public final class ClothConfigIntegration {

    private static final int BLOCKS_PER_CHUNK = 16;

    /**
     * Global Activation Mode selector for the General Tab.
     */
    public enum GuiActivationMode {
        ONLY_DURING_BOSS_FIGHT("Only During Boss Fight", ArenaActivationMode.Mode.BOSS_ONLY),
        ALWAYS_ON_ENTER("Always On Enter", ArenaActivationMode.Mode.ALWAYS_ON_ENTER),
        DISABLED("Disabled", ArenaActivationMode.Mode.DISABLED);

        private final String label;
        private final ArenaActivationMode.Mode coreMode;

        GuiActivationMode(String label, ArenaActivationMode.Mode coreMode) {
            this.label = label;
            this.coreMode = coreMode;
        }

        public String label() {
            return label;
        }

        public ArenaActivationMode.Mode toCoreMode() {
            return coreMode;
        }

        public static GuiActivationMode fromCoreMode(ArenaActivationMode.Mode mode) {
            if (mode == null) return ONLY_DURING_BOSS_FIGHT;
            return switch (mode) {
                case ALWAYS_ON_ENTER -> ALWAYS_ON_ENTER;
                case DISABLED -> DISABLED;
                case BOSS_ONLY -> ONLY_DURING_BOSS_FIGHT;
            };
        }
    }

    /**
     * Per-structure activation mode selector (includes Follow Global Mode option).
     */
    public enum StructureModeChoice {
        FOLLOW_GLOBAL("Follow Global Mode (Default)", null),
        ALWAYS_ON_ENTER("Always On Enter", ArenaActivationMode.Mode.ALWAYS_ON_ENTER),
        BOSS_ONLY("Boss Only (Active Boss Fight)", ArenaActivationMode.Mode.BOSS_ONLY),
        DISABLED("Disabled", ArenaActivationMode.Mode.DISABLED);

        private final String label;
        private final ArenaActivationMode.Mode coreMode;

        StructureModeChoice(String label, ArenaActivationMode.Mode coreMode) {
            this.label = label;
            this.coreMode = coreMode;
        }

        public String label() {
            return label;
        }

        public ArenaActivationMode.Mode toCoreMode() {
            return coreMode;
        }

        public static StructureModeChoice fromExplicitOrDefault(String structureId) {
            ArenaActivationMode.Mode explicit = ArenaActivationMode.getAreaModes().get(structureId.toLowerCase(Locale.ROOT));
            if (explicit == null) {
                return FOLLOW_GLOBAL;
            }
            return switch (explicit) {
                case ALWAYS_ON_ENTER -> ALWAYS_ON_ENTER;
                case BOSS_ONLY -> BOSS_ONLY;
                case DISABLED -> DISABLED;
            };
        }
    }

    public static final class MutableStructureTuning {
        public final String structureId;
        public final String friendlyName;
        public final String modNamespace;
        public final ArenaShape defaultShape;
        public final int defaultSizeX;
        public final int defaultSizeZ;
        public final int defaultLeaveChunks;
        public final int defaultSkyHeadroom;
        public final int defaultVerticalExitBuffer;
        public final ArenaBorderStyle defaultBorderStyle;
        public final int defaultBorderColor;
        public final float defaultBorderAlpha;
        public final StructureArenaProfiles.Profile baseProfile;
        public final StructureModeChoice defaultModeChoice;
        public final StructureModeChoice initialModeChoice;

        public StructureModeChoice modeChoice;
        public ArenaShape shape;
        public int sizeXChunks;
        public int sizeZChunks;
        public int leaveDistanceChunks;
        public int skyHeadroomBlocks;
        public int verticalExitBufferBlocks;
        public ArenaBorderStyle borderStyle;
        public int borderColor;
        public float borderAlpha;
        public boolean dirty = false;

        public MutableStructureTuning(String structureId, String friendlyName, ArenaShape defaultShape) {
            this.structureId = structureId;
            this.friendlyName = friendlyName;
            this.modNamespace = structureId.contains(":") ? structureId.substring(0, structureId.indexOf(':')) : "minecraft";
            StructureArenaProfiles.Profile existing = StructureArenaProfiles.getProfile(structureId);
            StructureArenaProfiles.Profile defaultProf = StructureArenaProfiles.getDefaultProfile(structureId);
            this.baseProfile = existing != null ? existing : (defaultProf != null ? defaultProf : new StructureArenaProfiles.Profile(
                    structureId, friendlyName, defaultShape, 2, 16, 0, 16, 20, 0, 0
            ));
            this.defaultShape = defaultProf != null ? defaultProf.preferredShape() : defaultShape;
            this.defaultSizeX = defaultProf != null ? defaultProf.customChunkRadiusX() : 0;
            this.defaultSizeZ = defaultProf != null ? defaultProf.customChunkRadiusZ() : 0;
            this.defaultLeaveChunks = defaultProf != null
                    ? Math.clamp((int) Math.round(defaultProf.horizontalExitBufferBlocks() / (double) BLOCKS_PER_CHUNK), 1, 8)
                    : Math.clamp((int) Math.round(this.baseProfile.horizontalExitBufferBlocks() / (double) BLOCKS_PER_CHUNK), 1, 8);
            this.defaultSkyHeadroom = defaultProf != null
                    ? Math.clamp(defaultProf.extraSkyHeadroomBlocks(), 0, 128)
                    : Math.clamp(this.baseProfile.extraSkyHeadroomBlocks(), 0, 128);
            this.defaultVerticalExitBuffer = defaultProf != null
                    ? Math.clamp(defaultProf.verticalExitBufferBlocks(), 4, 64)
                    : Math.clamp(this.baseProfile.verticalExitBufferBlocks(), 4, 64);
            this.defaultBorderStyle = defaultProf != null ? defaultProf.borderStyle() : ArenaBorderStyle.DEFAULT;
            this.defaultBorderColor = defaultProf != null && defaultProf.borderColor() >= 0 ? defaultProf.borderColor() : 0;
            this.defaultBorderAlpha = defaultProf != null && defaultProf.borderAlpha() >= 0.0f ? defaultProf.borderAlpha() : 0.80f;

            ArenaActivationMode.Mode defaultAreaMode = ArenaActivationMode.getDefaultAreaMode(structureId);
            if (defaultAreaMode == null) {
                this.defaultModeChoice = StructureModeChoice.FOLLOW_GLOBAL;
            } else {
                this.defaultModeChoice = switch (defaultAreaMode) {
                    case ALWAYS_ON_ENTER -> StructureModeChoice.ALWAYS_ON_ENTER;
                    case BOSS_ONLY -> StructureModeChoice.BOSS_ONLY;
                    case DISABLED -> StructureModeChoice.DISABLED;
                };
            }
            this.initialModeChoice = StructureModeChoice.fromExplicitOrDefault(structureId);
            this.modeChoice = this.initialModeChoice;
            this.shape = this.baseProfile.preferredShape();
            this.sizeXChunks = Math.clamp(this.baseProfile.customChunkRadiusX(), 0, 24);
            this.sizeZChunks = this.shape == ArenaShape.RECTANGLE
                    ? Math.clamp(this.baseProfile.customChunkRadiusZ(), 0, 24)
                    : this.sizeXChunks;
            this.leaveDistanceChunks = Math.clamp((int) Math.round(this.baseProfile.horizontalExitBufferBlocks() / (double) BLOCKS_PER_CHUNK), 1, 8);
            this.skyHeadroomBlocks = Math.clamp(this.baseProfile.extraSkyHeadroomBlocks(), 0, 128);
            this.verticalExitBufferBlocks = Math.clamp(this.baseProfile.verticalExitBufferBlocks(), 4, 64);
            this.borderStyle = this.baseProfile.borderStyle() != null ? this.baseProfile.borderStyle() : this.defaultBorderStyle;
            this.borderColor = this.baseProfile.borderColor() >= 0 ? this.baseProfile.borderColor() : this.defaultBorderColor;
            this.borderAlpha = this.baseProfile.borderAlpha() >= 0.0f ? this.baseProfile.borderAlpha() : this.defaultBorderAlpha;
        }

        public boolean hasProfileChanges() {
            int effectiveRx = Math.clamp(sizeXChunks, 0, 24);
            int effectiveRz = shape == ArenaShape.RECTANGLE ? Math.clamp(sizeZChunks, 0, 24) : effectiveRx;
            int baseRz = baseProfile.preferredShape() == ArenaShape.RECTANGLE
                    ? baseProfile.customChunkRadiusZ()
                    : baseProfile.customChunkRadiusX();
            int baseExitChunks = Math.clamp((int) Math.round(baseProfile.horizontalExitBufferBlocks() / (double) BLOCKS_PER_CHUNK), 1, 8);
            int effectiveSky = Math.clamp(skyHeadroomBlocks, 0, 128);
            int effectiveVExit = Math.clamp(verticalExitBufferBlocks, 4, 64);
            ArenaBorderStyle baseStyle = baseProfile.borderStyle() != null ? baseProfile.borderStyle() : defaultBorderStyle;
            int baseColor = baseProfile.borderColor() >= 0 ? baseProfile.borderColor() : defaultBorderColor;
            float baseAlpha = baseProfile.borderAlpha() >= 0.0f ? baseProfile.borderAlpha() : defaultBorderAlpha;

            return dirty
                    || shape != baseProfile.preferredShape()
                    || effectiveRx != baseProfile.customChunkRadiusX()
                    || effectiveRz != baseRz
                    || leaveDistanceChunks != baseExitChunks
                    || effectiveSky != baseProfile.extraSkyHeadroomBlocks()
                    || effectiveVExit != baseProfile.verticalExitBufferBlocks()
                    || borderStyle != baseStyle
                    || borderColor != baseColor
                    || Math.abs(borderAlpha - baseAlpha) > 0.01f;
        }

        public void applyIfModified() {
            if (modeChoice != initialModeChoice) {
                ConfigPersistenceManager.saveTargetModeRule("area:" + structureId, modeChoice.toCoreMode());
            }

            if (!hasProfileChanges()) {
                return;
            }

            int effectiveRx = Math.clamp(sizeXChunks, 0, 24);
            int effectiveRz = shape == ArenaShape.RECTANGLE ? Math.clamp(sizeZChunks, 0, 24) : effectiveRx;
            int baseExitChunks = Math.clamp((int) Math.round(baseProfile.horizontalExitBufferBlocks() / (double) BLOCKS_PER_CHUNK), 1, 8);
            // Preserve sub-chunk block precision when the leave slider was not moved
            int exitBlocks = leaveDistanceChunks != baseExitChunks
                    ? Math.clamp(leaveDistanceChunks, 1, 8) * BLOCKS_PER_CHUNK
                    : baseProfile.horizontalExitBufferBlocks();
            int effectiveSky = Math.clamp(skyHeadroomBlocks, 0, 128);
            int effectiveVExit = Math.clamp(verticalExitBufferBlocks, 4, 64);
            StructureArenaProfiles.Profile defaultProf = StructureArenaProfiles.getDefaultProfile(structureId);
            int effectiveVEnter = baseProfile.verticalEnterPaddingBlocks();

            StructureArenaProfiles.Profile updated = new StructureArenaProfiles.Profile(
                    structureId,
                    friendlyName,
                    shape,
                    baseProfile.horizontalEnterPaddingBlocks(),
                    exitBlocks,
                    effectiveVEnter,
                    effectiveVExit,
                    effectiveSky,
                    effectiveRx,
                    effectiveRz,
                    borderStyle,
                    borderColor,
                    borderAlpha
            );
            if (defaultProf != null
                    && shape == defaultProf.preferredShape()
                    && effectiveRx == defaultProf.customChunkRadiusX()
                    && effectiveRz == defaultProf.customChunkRadiusZ()
                    && (exitBlocks == defaultProf.horizontalExitBufferBlocks() || Math.clamp(leaveDistanceChunks, 1, 8) == defaultLeaveChunks)
                    && effectiveSky == defaultProf.extraSkyHeadroomBlocks()
                    && effectiveVExit == defaultProf.verticalExitBufferBlocks()
                    && borderStyle == defaultProf.borderStyle()
                    && borderColor == defaultProf.borderColor()
                    && Math.abs(borderAlpha - defaultProf.borderAlpha()) <= 0.01f) {
                ConfigPersistenceManager.removeStructureProfile(structureId);
            } else {
                ConfigPersistenceManager.saveStructureProfile(updated);
            }
        }
    }

    private static void saveOrRevertSpecialIslandProfile(
            String structureId,
            String friendlyName,
            StructureArenaProfiles.Profile currentProf,
            int verticalExitBuffer,
            int skyHeadroom,
            ArenaBorderStyle borderStyle,
            int borderColor,
            float borderAlpha
    ) {
        StructureArenaProfiles.Profile builtIn = StructureArenaProfiles.getBuiltInProfile(structureId);
        StructureArenaProfiles.Profile base = currentProf != null ? currentProf : builtIn;
        ArenaShape shape = base != null ? base.preferredShape() : ArenaShape.CIRCLE;
        int hEnter = base != null ? base.horizontalEnterPaddingBlocks() : 0;
        int hExit = base != null ? base.horizontalExitBufferBlocks() : 24;
        int vEnter = base != null ? base.verticalEnterPaddingBlocks() : 0;
        int rx = base != null ? base.customChunkRadiusX() : 10;
        int rz = base != null ? base.customChunkRadiusZ() : 10;

        if (builtIn != null
                && shape == builtIn.preferredShape()
                && rx == builtIn.customChunkRadiusX()
                && rz == builtIn.customChunkRadiusZ()
                && hExit == builtIn.horizontalExitBufferBlocks()
                && skyHeadroom == builtIn.extraSkyHeadroomBlocks()
                && verticalExitBuffer == builtIn.verticalExitBufferBlocks()
                && borderStyle == builtIn.borderStyle()
                && borderColor == builtIn.borderColor()
                && Math.abs(borderAlpha - builtIn.borderAlpha()) <= 0.01f) {
            ConfigPersistenceManager.removeStructureProfile(structureId);
        } else {
            ConfigPersistenceManager.saveStructureProfile(new StructureArenaProfiles.Profile(
                    structureId, friendlyName, shape, hEnter, hExit, vEnter, verticalExitBuffer,
                    skyHeadroom, rx, rz, borderStyle, borderColor, borderAlpha
            ));
        }
    }

    private ClothConfigIntegration() {
    }

    public static Screen createScreen(Screen parent) {
        ConfigBuilder builder = ConfigBuilder.create()
                .setParentScreen(parent)
                .setTitle(Component.translatable("config.scme.title"))
                .setTransparentBackground(true);

        ConfigEntryBuilder eb = builder.entryBuilder();
        List<Runnable> pendingSaveActions = new ArrayList<>();
        List<Runnable> pendingWorldArenaActions = new ArrayList<>();
        List<MutableStructureTuning> structureTunings = new ArrayList<>();

        ConfigCategory generalTab = builder.getOrCreateCategory(Component.translatable("config.scme.tab.general"));

        boolean currentEnabled = ArenaDetector.isModEnabled();
        generalTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.general.enabled"),
                        currentEnabled)
                .setDefaultValue(true)
                .setTooltip(
                        Component.translatable("config.scme.general.enabled.tooltip.1"),
                        Component.translatable("config.scme.general.enabled.tooltip.2")
                )
                .setSaveConsumer(val -> {
                    if (val != currentEnabled) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.ENABLED.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        GuiActivationMode currentGuiMode = GuiActivationMode.fromCoreMode(ArenaActivationMode.getGlobalMode());
        generalTab.addEntry(eb.startEnumSelector(
                        Component.translatable("config.scme.general.activation_mode"),
                        GuiActivationMode.class,
                        currentGuiMode)
                .setDefaultValue(GuiActivationMode.ONLY_DURING_BOSS_FIGHT)
                .setEnumNameProvider(e -> Component.literal(((GuiActivationMode) e).label()))
                .setTooltip(
                        Component.translatable("config.scme.general.activation_mode.tooltip.1"),
                        Component.translatable("config.scme.general.activation_mode.tooltip.2"),
                        Component.translatable("config.scme.general.activation_mode.tooltip.3")
                )
                .setSaveConsumer(val -> {
                    if (val != currentGuiMode) {
                        pendingSaveActions.add(() -> ConfigPersistenceManager.saveGlobalMode(val.toCoreMode()));
                    }
                })
                .build());

        Minecraft mc = Minecraft.getInstance();
        boolean inScmeWorld = mc != null && mc.level != null && mc.player != null
                && mc.getConnection() != null
                && mc.getConnection().hasChannel(C2SDismissedArenaActionPayload.TYPE);
        if (inScmeWorld) {
            ArenaZone activeZone = ClientArenaState.getActiveZone();
            boolean canDismissCurrent = activeZone != null
                    && !activeZone.manualLock()
                    && !ClientArenaState.isDismissedLocally(activeZone.dimensionId().toString(), activeZone.id());
            List<DismissedArenaEntry> dismissedList = ClientArenaState.getDismissedArenas();
            if (canDismissCurrent || !dismissedList.isEmpty()) {
                SubCategoryBuilder worldArenasSub = eb.startSubCategory(
                                Component.translatable("config.scme.world_arenas.category"))
                        .setExpanded(canDismissCurrent)
                        .setTooltip(Component.translatable("config.scme.world_arenas.category.tooltip"));

                if (canDismissCurrent) {
                    int blockX = activeZone.centerChunkX() * BLOCKS_PER_CHUNK + 8;
                    int blockZ = activeZone.centerChunkZ() * BLOCKS_PER_CHUNK + 8;
                    worldArenasSub.add(eb.startBooleanToggle(
                                    Component.translatable("config.scme.world_arenas.dismiss_current",
                                            activeZone.displayName(), blockX, blockZ),
                                    false)
                            .setDefaultValue(false)
                            .setYesNoTextSupplier(v -> Component.translatable(
                                    v ? "config.scme.world_arenas.dismiss_yes"
                                            : "config.scme.world_arenas.dismiss_no"))
                            .setTooltip(Component.translatable("config.scme.world_arenas.dismiss_current.tooltip"))
                            .setSaveConsumer(val -> {
                                if (Boolean.TRUE.equals(val)) {
                                    pendingWorldArenaActions.add(() -> {
                                        ClientArenaState.addDismissedArenaLocal(DismissedArenaEntry.fromZone(activeZone));
                                        PacketDistributor.sendToServer(C2SDismissedArenaActionPayload.dismiss(activeZone));
                                    });
                                }
                            })
                            .build());
                }

                for (DismissedArenaEntry entry : dismissedList) {
                    worldArenasSub.add(eb.startBooleanToggle(
                                    Component.translatable("config.scme.world_arenas.dismissed_entry",
                                            entry.displayName(),
                                            entry.centerBlockX(),
                                            entry.centerBlockZ(),
                                            entry.formattedDimensionName()),
                                    true)
                            .setDefaultValue(false)
                            .setYesNoTextSupplier(v -> Component.translatable(
                                    v ? "config.scme.world_arenas.state_dismissed"
                                            : "config.scme.world_arenas.state_restore"))
                            .setTooltip(Component.translatable("config.scme.world_arenas.dismissed_entry.tooltip"))
                            .setSaveConsumer(val -> {
                                if (Boolean.FALSE.equals(val)) {
                                    pendingWorldArenaActions.add(() -> {
                                        ClientArenaState.removeDismissedArenaLocal(entry.dimensionId(), entry.zoneId());
                                        PacketDistributor.sendToServer(
                                                C2SDismissedArenaActionPayload.restore(entry.dimensionId(), entry.zoneId()));
                                    });
                                }
                            })
                            .build());
                }

                generalTab.addEntry(worldArenasSub.build());
            }
        }

        // Generic fallback configuration
        SubCategoryBuilder fallbackSub = eb.startSubCategory(Component.translatable("config.scme.general.fallback_category"))
                .setExpanded(true)
                .setTooltip(Component.translatable("config.scme.general.fallback_category.tooltip"));

        ArenaShape currentFallbackShape = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ArenaShape.fromString(ScmeConfig.BOSS_STRUCTURE_FALLBACK_SHAPE.get(), ArenaShape.SQUARE)
                : ArenaShape.SQUARE;
        fallbackSub.add(eb.startEnumSelector(
                        Component.translatable("config.scme.general.fallback_shape"),
                        ArenaShape.class,
                        currentFallbackShape)
                .setDefaultValue(ArenaShape.SQUARE)
                .setEnumNameProvider(e -> Component.literal(((ArenaShape) e).displayName()))
                .setTooltip(Component.translatable("config.scme.general.fallback_shape.tooltip"))
                .setSaveConsumer(val -> {
                    if (val != currentFallbackShape) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BOSS_STRUCTURE_FALLBACK_SHAPE.set(val.id());
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentExtraChunks = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BOSS_STRUCTURE_EXTRA_CHUNK_MARGIN.get()
                : 1;
        fallbackSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.general.extra_chunk_margin"),
                        currentExtraChunks, 0, 6)
                .setDefaultValue(1)
                .setTextGetter(v -> Component.literal(v + (v == 1 ? " Chunk (" : " Chunks (") + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setTooltip(
                        Component.translatable("config.scme.general.extra_chunk_margin.tooltip.1"),
                        Component.translatable("config.scme.general.extra_chunk_margin.tooltip.2")
                )
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 0, 6);
                    if (clamped != currentExtraChunks) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BOSS_STRUCTURE_EXTRA_CHUNK_MARGIN.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentMinChunkRadius = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BOSS_STRUCTURE_MIN_CHUNK_RADIUS.get()
                : 3;
        fallbackSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.general.min_chunk_radius"),
                        currentMinChunkRadius, 2, 16)
                .setDefaultValue(3)
                .setTextGetter(v -> Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + "m radius)"))
                .setTooltip(Component.translatable("config.scme.general.min_chunk_radius.tooltip"))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 2, 16);
                    if (clamped != currentMinChunkRadius) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BOSS_STRUCTURE_MIN_CHUNK_RADIUS.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentEnterPaddingChunks = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BOSS_STRUCTURE_ENTER_PADDING_CHUNKS.get()
                : 0;
        fallbackSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.general.enter_threshold_chunks"),
                        currentEnterPaddingChunks, 0, 6)
                .setDefaultValue(0)
                .setTextGetter(v -> v == 0
                        ? Component.literal("0 Chunks (Exact Structure Boundary)")
                        : Component.literal(v + (v == 1 ? " Chunk (" : " Chunks (") + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setTooltip(Component.translatable("config.scme.general.enter_threshold_chunks.tooltip"))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 0, 6);
                    if (clamped != currentEnterPaddingChunks) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BOSS_STRUCTURE_ENTER_PADDING_CHUNKS.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentLeaveChunks = ScmeConfig.COMMON_SPEC.isLoaded()
                ? Math.clamp((int) Math.round(ScmeConfig.BOSS_STRUCTURE_HYSTERESIS_BUFFER.get() / 16.0), 1, 6)
                : 1;
        fallbackSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.general.leave_threshold_chunks"),
                        currentLeaveChunks, 1, 6)
                .setDefaultValue(1)
                .setTextGetter(v -> Component.literal(v + (v == 1 ? " Chunk (" : " Chunks (") + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setTooltip(
                        Component.translatable("config.scme.general.leave_threshold_chunks.tooltip.1"),
                        Component.translatable("config.scme.general.leave_threshold_chunks.tooltip.2")
                )
                .setSaveConsumer(val -> pendingSaveActions.add(() -> {
                    int clamped = Math.clamp(val, 1, 6);
                    if (ScmeConfig.COMMON_SPEC.isLoaded() && clamped != currentLeaveChunks) {
                        ScmeConfig.BOSS_STRUCTURE_HYSTERESIS_BUFFER.set(clamped * BLOCKS_PER_CHUNK);
                        ConfigPersistenceManager.markTomlDirty();
                    }
                }))
                .build());

        int currentFallbackSky = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BOSS_STRUCTURE_EXTRA_SKY_HEADROOM.get()
                : 20;
        fallbackSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.general.fallback_sky_headroom"),
                        currentFallbackSky, 0, 128)
                .setDefaultValue(20)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.general.fallback_sky_headroom.tooltip"))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 0, 128);
                    if (clamped != currentFallbackSky) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BOSS_STRUCTURE_EXTRA_SKY_HEADROOM.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentFallbackVExit = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BOSS_STRUCTURE_VERTICAL_EXIT_BUFFER.get()
                : 16;
        fallbackSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.general.fallback_vertical_leave"),
                        currentFallbackVExit, 4, 64)
                .setDefaultValue(16)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.general.fallback_vertical_leave.tooltip"))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 4, 64);
                    if (clamped != currentFallbackVExit) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BOSS_STRUCTURE_VERTICAL_EXIT_BUFFER.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentMinSpanSum = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM.get()
                : 0;
        fallbackSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.general.min_horizontal_span_sum"),
                        currentMinSpanSum, 0, Math.max(300, currentMinSpanSum))
                .setDefaultValue(0)
                .setTextGetter(v -> v == 0
                        ? Component.translatable("config.scme.general.min_horizontal_span_sum.disabled")
                        : Component.literal(v + " blocks (X+Z sum)"))
                .setTooltip(
                        Component.translatable("config.scme.general.min_horizontal_span_sum.tooltip.1"),
                        Component.translatable("config.scme.general.min_horizontal_span_sum.tooltip.2"),
                        Component.translatable("config.scme.general.min_horizontal_span_sum.tooltip.3"),
                        Component.translatable("config.scme.general.min_horizontal_span_sum.tooltip.4")
                )
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 0, 2000);
                    if (clamped != currentMinSpanSum) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        boolean currentConsiderAll = ScmeConfig.COMMON_SPEC.isLoaded()
                && ScmeConfig.CONSIDER_ALL_STRUCTURES.get();
        fallbackSub.add(eb.startBooleanToggle(
                        Component.translatable("config.scme.general.consider_all_structures"),
                        currentConsiderAll)
                .setDefaultValue(false)
                .setTooltip(
                        Component.translatable("config.scme.general.consider_all_structures.tooltip.1"),
                        Component.translatable("config.scme.general.consider_all_structures.tooltip.2"),
                        Component.translatable("config.scme.general.consider_all_structures.tooltip.3")
                )
                .setSaveConsumer(val -> {
                    if (val != currentConsiderAll) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.CONSIDER_ALL_STRUCTURES.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        generalTab.addEntry(fallbackSub.build());

        // Smooth Chunk Transitions (Wave Load / Unload)
        boolean currentSmoothTransitions = !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.SMOOTH_CHUNK_TRANSITIONS.get();
        generalTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.general.smooth_chunk_transitions"),
                        currentSmoothTransitions)
                .setDefaultValue(true)
                .setTooltip(
                        Component.translatable("config.scme.general.smooth_chunk_transitions.tooltip.1"),
                        Component.translatable("config.scme.general.smooth_chunk_transitions.tooltip.2")
                )
                .setSaveConsumer(val -> {
                    if (val != currentSmoothTransitions) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.SMOOTH_CHUNK_TRANSITIONS.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        boolean currentEntityTracking = !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.EXPAND_ENTITY_TRACKING_IN_ARENA.get();
        generalTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.debug.entity_tracking"),
                        currentEntityTracking)
                .setDefaultValue(true)
                .setTooltip(Component.translatable("config.scme.debug.entity_tracking.tooltip"))
                .setSaveConsumer(val -> {
                    if (val != currentEntityTracking) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.EXPAND_ENTITY_TRACKING_IN_ARENA.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        // Arena Fog & Mod Compatibility Configuration
        SubCategoryBuilder fogSub = eb.startSubCategory(Component.translatable("config.scme.category.fog"))
                .setExpanded(true)
                .setTooltip(Component.translatable("config.scme.category.fog.tooltip"));

        boolean currentClearFog = !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get();
        fogSub.add(eb.startBooleanToggle(
                        Component.translatable("config.scme.general.clear_fog"),
                        currentClearFog)
                .setDefaultValue(true)
                .setTooltip(
                        Component.translatable("config.scme.general.clear_fog.tooltip.1"),
                        Component.translatable("config.scme.general.clear_fog.tooltip.2")
                )
                .setSaveConsumer(val -> {
                    if (val != currentClearFog) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        boolean currentShapedFog = !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.ARENA_SHAPED_BORDER_FOG.get();
        fogSub.add(eb.startBooleanToggle(
                        Component.translatable("config.scme.fog.arena_shaped_border_fog"),
                        currentShapedFog)
                .setDefaultValue(true)
                .setTooltip(
                        Component.translatable("config.scme.fog.arena_shaped_border_fog.tooltip.1"),
                        Component.translatable("config.scme.fog.arena_shaped_border_fog.tooltip.2"),
                        Component.translatable("config.scme.fog.arena_shaped_border_fog.tooltip.3")
                )
                .setSaveConsumer(val -> {
                    if (val != currentShapedFog) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.ARENA_SHAPED_BORDER_FOG.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        boolean currentHideDhLods = ScmeConfig.COMMON_SPEC.isLoaded()
                && ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.get();
        fogSub.add(eb.startBooleanToggle(
                        Component.translatable("config.scme.fog.hide_dh_lods"),
                        currentHideDhLods)
                .setDefaultValue(false)
                .setTooltip(
                        Component.translatable("config.scme.fog.hide_dh_lods.tooltip.1"),
                        Component.translatable("config.scme.fog.hide_dh_lods.tooltip.2"),
                        Component.translatable("config.scme.fog.hide_dh_lods.tooltip.3")
                )
                .setSaveConsumer(val -> {
                    if (val != currentHideDhLods) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                                com.eldodoron.scme.client.compat.DistantHorizonsCompat.syncState();
                            }
                        });
                    }
                })
                .build());

        com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode currentAtmosphericsMode =
                com.eldodoron.scme.client.compat.AtmosphericsCompat.getConfiguredFogMode();
        fogSub.add(eb.startEnumSelector(
                        Component.translatable("config.scme.fog.atmospherics_mode"),
                        com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode.class,
                        currentAtmosphericsMode)
                .setDefaultValue(com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode.ADAPT_TO_ARENA)
                .setEnumNameProvider(e -> Component.literal(((com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode) e).displayName()))
                .setTooltip(
                        Component.translatable("config.scme.fog.atmospherics_mode.tooltip.1"),
                        Component.translatable("config.scme.fog.atmospherics_mode.tooltip.2"),
                        Component.translatable("config.scme.fog.atmospherics_mode.tooltip.3")
                )
                .setSaveConsumer(val -> {
                    com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode next =
                            val != null ? val : com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode.ADAPT_TO_ARENA;
                    if (next != currentAtmosphericsMode) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.ATMOSPHERICS_FOG_MODE.set(next.id());
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        generalTab.addEntry(fogSub.build());

        // In-World Arena Borders & Forcefield Configuration
        SubCategoryBuilder borderSub = eb.startSubCategory(Component.translatable("config.scme.category.borders"))
                .setExpanded(true)
                .setTooltip(Component.translatable("config.scme.category.borders.tooltip"));

        ArenaBorderStyle parsedGlobalBorderStyle = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ArenaBorderStyle.fromString(ScmeConfig.GLOBAL_BORDER_STYLE.get(), ArenaBorderStyle.OFF)
                : ArenaBorderStyle.OFF;
        final ArenaBorderStyle currentGlobalBorderStyle = parsedGlobalBorderStyle == ArenaBorderStyle.DEFAULT
                ? ArenaBorderStyle.OFF
                : parsedGlobalBorderStyle;
        borderSub.add(eb.startSelector(
                        Component.translatable("config.scme.borders.global_style"),
                        ArenaBorderStyle.concreteValues(),
                        currentGlobalBorderStyle)
                .setDefaultValue(ArenaBorderStyle.OFF)
                .setNameProvider(e -> Component.literal(e.displayName()))
                .setTooltip(
                        Component.literal("Vanilla world border, barrier icons, honeycomb grid, plain colored barrier, or light pillars."),
                        Component.literal("Renders purely via world geometry in AFTER_WEATHER without altering Minecraft fog.")
                )
                .setSaveConsumer(val -> {
                    if (val != currentGlobalBorderStyle) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.GLOBAL_BORDER_STYLE.set(val.id());
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        double currentGlobalAlpha = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.GLOBAL_BORDER_ALPHA.get()
                : 0.80;
        borderSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.borders.global_alpha"),
                        (int) Math.round(currentGlobalAlpha * 100), 10, 100)
                .setDefaultValue(80)
                .setTextGetter(v -> Component.literal(v + "%"))
                .setTooltip(Component.literal("Global barrier opacity and transparency level (10% to 100%)."))
                .setSaveConsumer(val -> {
                    if (val != (int) Math.round(currentGlobalAlpha * 100)) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.GLOBAL_BORDER_ALPHA.set(Math.clamp(val / 100.0, 0.10, 1.00));
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentGlobalColor = ScmeConfig.COMMON_SPEC.isLoaded()
                ? com.eldodoron.scme.client.border.ArenaBorderColorHelper.parseColor(ScmeConfig.GLOBAL_BORDER_COLOR.get(), 0x3399FF)
                : 0x3399FF;
        borderSub.add(eb.startColorField(
                        Component.translatable("config.scme.borders.global_color"),
                        currentGlobalColor)
                .setDefaultValue(0x3399FF)
                .setTooltip(Component.literal("Global fallback border color when structures do not have an explicit color assigned."))
                .setSaveConsumer(val -> {
                    if (val != null && (val & 0xFFFFFF) != (currentGlobalColor & 0xFFFFFF)) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.GLOBAL_BORDER_COLOR.set(com.eldodoron.scme.client.border.ArenaBorderColorHelper.formatHex(val));
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        double currentProximityScale = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BORDER_WARNING_DISTANCE_SCALE.get()
                : 0.05;
        borderSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.borders.proximity_scale"),
                        (int) Math.round(currentProximityScale * 100), 1, 25)
                .setDefaultValue(5)
                .setTextGetter(v -> Component.literal(v + "% of arena diameter"))
                .setTooltip(Component.literal("Proximity warning threshold as a percentage of arena scale (e.g. 5% = 16 blocks for R=10). Returns early with 0 draw calls when further away."))
                .setSaveConsumer(val -> {
                    if (val != (int) Math.round(currentProximityScale * 100)) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BORDER_WARNING_DISTANCE_SCALE.set(Math.clamp(val / 100.0, 0.01, 0.50));
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int currentMinWarning = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BORDER_MIN_WARNING_DISTANCE.get()
                : 8;
        borderSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.borders.min_distance"),
                        currentMinWarning, 4, 32)
                .setDefaultValue(8)
                .setTextGetter(v -> Component.literal(v + " Blocks"))
                .setTooltip(Component.literal("Minimum safe warning distance in blocks so smaller arenas always have a visible warning buffer."))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 4, 64);
                    if (clamped != currentMinWarning) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.BORDER_MIN_WARNING_DISTANCE.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        generalTab.addEntry(borderSub.build());

        ConfigCategory vanillaTab = builder.getOrCreateCategory(Component.translatable("config.scme.tab.vanilla"));

        // Main End Island
        SubCategoryBuilder endIslandSub = eb.startSubCategory(Component.literal("Main End Island (Ender Dragon)"))
                .setExpanded(true)
                .setTooltip(Component.literal("Anchors chunk loading & rendering to [0, 0] in The End during Ender Dragon fights or End island visits."));

        boolean detectEndIsland = !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.DETECT_MAIN_END_ISLAND.get();
        endIslandSub.add(eb.startBooleanToggle(Component.literal("Enable Main End Island Lock"), detectEndIsland)
                .setDefaultValue(true)
                .setSaveConsumer(val -> {
                    if (val != detectEndIsland) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.DETECT_MAIN_END_ISLAND.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int endChunkRadius = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.MAIN_END_ISLAND_CHUNK_RADIUS.get() : 10;
        endIslandSub.add(eb.startIntSlider(Component.literal("Island Loaded Radius (Chunks)"), endChunkRadius, 3, 24)
                .setDefaultValue(10)
                .setTextGetter(v -> Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + "m radius)"))
                .setTooltip(Component.literal("Chunk radius loaded around (0, 0) for the Main End Island (Default: 10 chunks = 21x21 chunks)."))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 3, 24);
                    if (clamped != endChunkRadius) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.MAIN_END_ISLAND_CHUNK_RADIUS.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int endEnterChunks = ScmeConfig.COMMON_SPEC.isLoaded()
                ? Math.clamp((int) Math.round(ScmeConfig.MAIN_END_ISLAND_ENTER_RADIUS.get() / 16.0), 2, 24)
                : 10;
        int endExitBlocks = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.MAIN_END_ISLAND_EXIT_RADIUS.get() : 184;
        int endLeaveChunks = Math.clamp((int) Math.round(Math.max(16, endExitBlocks - endEnterChunks * 16) / 16.0), 1, 8);

        final int[] savedEndEnterChunks = { endEnterChunks };
        final int[] savedEndLeaveChunks = { endLeaveChunks };

        endIslandSub.add(eb.startIntSlider(Component.literal("Enter Threshold Distance (Chunks)"), endEnterChunks, 2, 24)
                .setDefaultValue(10)
                .setTextGetter(v -> Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setTooltip(Component.literal("Distance in chunks from (0, 0) to activate the Main End Island lock (1 chunk = 16 blocks)."))
                .setSaveConsumer(val -> savedEndEnterChunks[0] = Math.clamp(val, 2, 24))
                .build());

        endIslandSub.add(eb.startIntSlider(Component.literal("Leave Threshold Distance / Breathing Room (Chunks)"), endLeaveChunks, 1, 8)
                .setDefaultValue(2)
                .setTextGetter(v -> Component.literal("+" + v + (v == 1 ? " Chunk (+" : " Chunks (+") + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setTooltip(Component.literal("Extra breathing room in chunks past the enter distance before releasing the Main End Island lock."))
                .setSaveConsumer(val -> {
                    savedEndLeaveChunks[0] = Math.clamp(val, 1, 8);
                    pendingSaveActions.add(() -> {
                        if (ScmeConfig.COMMON_SPEC.isLoaded()
                                && (savedEndEnterChunks[0] != endEnterChunks || savedEndLeaveChunks[0] != endLeaveChunks)) {
                            int enterB = savedEndEnterChunks[0] * BLOCKS_PER_CHUNK;
                            int exitB = enterB + savedEndLeaveChunks[0] * BLOCKS_PER_CHUNK;
                            ScmeConfig.MAIN_END_ISLAND_ENTER_RADIUS.set(Math.clamp(enterB, 16, 512));
                            ScmeConfig.MAIN_END_ISLAND_EXIT_RADIUS.set(Math.clamp(exitB, 32, 600));
                            ConfigPersistenceManager.markTomlDirty();
                        }
                    });
                })
                .build());

        StructureArenaProfiles.Profile endProf = StructureArenaProfiles.getProfile("end_main_island");
        int defEndSky = endProf != null ? Math.clamp(endProf.extraSkyHeadroomBlocks(), 0, 128) : 20;
        int defEndVExit = endProf != null ? Math.clamp(endProf.verticalExitBufferBlocks(), 4, 64) : 12;
        ArenaBorderStyle defEndStyle = endProf != null ? endProf.borderStyle() : ArenaBorderStyle.WORLD_BORDER;
        int defEndColor = endProf != null && endProf.borderColor() != 0 ? endProf.borderColor() : 0xAA00FF;
        float defEndAlpha = endProf != null ? endProf.borderAlpha() : 0.80f;

        final int[] savedEndSky = { defEndSky };
        final int[] savedEndVExit = { defEndVExit };
        final ArenaBorderStyle[] savedEndStyle = { defEndStyle };
        final int[] savedEndColor = { defEndColor };
        final float[] savedEndAlpha = { defEndAlpha };

        endIslandSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.sky_headroom"),
                        defEndSky, 0, 128)
                .setDefaultValue(20)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.structure.sky_headroom.tooltip"))
                .setSaveConsumer(val -> savedEndSky[0] = Math.clamp(val, 0, 128))
                .build());

        endIslandSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.vertical_leave"),
                        defEndVExit, 4, 64)
                .setDefaultValue(12)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.structure.vertical_leave.tooltip"))
                .setSaveConsumer(val -> savedEndVExit[0] = Math.clamp(val, 4, 64))
                .build());

        endIslandSub.add(eb.startEnumSelector(
                        Component.translatable("config.scme.structure.border_style"),
                        ArenaBorderStyle.class,
                        defEndStyle)
                .setDefaultValue(ArenaBorderStyle.WORLD_BORDER)
                .setEnumNameProvider(e -> Component.literal(((ArenaBorderStyle) e).displayName()))
                .setTooltip(Component.translatable("config.scme.structure.border_style.tooltip"))
                .setSaveConsumer(val -> savedEndStyle[0] = (val != null ? val : ArenaBorderStyle.DEFAULT))
                .build());

        endIslandSub.add(eb.startColorField(
                        Component.translatable("config.scme.structure.border_color"),
                        defEndColor)
                .setDefaultValue(0xAA00FF)
                .setTooltip(Component.translatable("config.scme.structure.border_color.tooltip"))
                .setSaveConsumer(val -> savedEndColor[0] = (val != null ? (val & 0xFFFFFF) : 0xAA00FF))
                .build());

        endIslandSub.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.border_alpha"),
                        Math.round(defEndAlpha * 100), 10, 100)
                .setDefaultValue(80)
                .setTextGetter(v -> Component.literal(v + "%"))
                .setTooltip(Component.translatable("config.scme.structure.border_alpha.tooltip"))
                .setSaveConsumer(val -> savedEndAlpha[0] = Math.clamp(val / 100.0f, 0.10f, 1.0f))
                .build());

        pendingSaveActions.add(() -> {
            if (savedEndSky[0] == defEndSky
                    && savedEndVExit[0] == defEndVExit
                    && savedEndStyle[0] == defEndStyle
                    && savedEndColor[0] == defEndColor
                    && Math.round(savedEndAlpha[0] * 100) == Math.round(defEndAlpha * 100)) {
                return;
            }
            saveOrRevertSpecialIslandProfile("end_main_island", "Main End Island", endProf,
                    savedEndVExit[0], savedEndSky[0], savedEndStyle[0], savedEndColor[0], savedEndAlpha[0]);
            saveOrRevertSpecialIslandProfile("minecraft:end_main_island", "Main End Island", endProf,
                    savedEndVExit[0], savedEndSky[0], savedEndStyle[0], savedEndColor[0], savedEndAlpha[0]);
        });

        vanillaTab.addEntry(endIslandSub.build());

        // Built-in Vanilla structures
        addStructureSubCategory(vanillaTab, eb, structureTunings,
                "minecraft:monument", "Ocean Monument (Elder Guardian)", ArenaShape.SQUARE, true);
        addStructureSubCategory(vanillaTab, eb, structureTunings,
                "minecraft:ancient_city", "Ancient City (The Warden - Strict 3D Underground)", ArenaShape.RECTANGLE, false);
        addStructureSubCategory(vanillaTab, eb, structureTunings,
                "minecraft:bastion_remnant", "Nether Bastion Remnant (Piglin Brute - Strict 3D)", ArenaShape.SQUARE, false);
        addStructureSubCategory(vanillaTab, eb, structureTunings,
                "minecraft:fortress", "Nether Fortress (Blaze & Wither Skeleton)", ArenaShape.RECTANGLE, false);
        addStructureSubCategory(vanillaTab, eb, structureTunings,
                "minecraft:trial_chambers", "Trial Chambers (Breeze / Ominous Vault)", ArenaShape.RECTANGLE, false);
        addStructureSubCategory(vanillaTab, eb, structureTunings,
                "minecraft:desert_pyramid", "Desert Temple", ArenaShape.SQUARE, false);

        // Vanilla boss mob toggles
        SubCategoryBuilder vanillaBossesSub = eb.startSubCategory(Component.literal("Vanilla Boss Mob Triggers"))
                .setExpanded(true)
                .setTooltip(Component.literal("Enable or disable individual Vanilla boss mobs as active boss triggers."));

        addBossEntityToggle(vanillaBossesSub, eb, pendingSaveActions, "minecraft:ender_dragon", "Ender Dragon (minecraft:ender_dragon)");
        addBossEntityToggle(vanillaBossesSub, eb, pendingSaveActions, "minecraft:wither", "Wither (minecraft:wither)");
        addBossEntityToggle(vanillaBossesSub, eb, pendingSaveActions, "minecraft:elder_guardian", "Elder Guardian (minecraft:elder_guardian)");
        addBossEntityToggle(vanillaBossesSub, eb, pendingSaveActions, "minecraft:warden", "The Warden (minecraft:warden)");

        vanillaTab.addEntry(vanillaBossesSub.build());

        ConfigCategory advancedTab = builder.getOrCreateCategory(Component.translatable("config.scme.tab.advanced"));

        // L_Ender's Cataclysm
        SubCategoryBuilder cataclysmGroup = eb.startSubCategory(Component.literal("L_Ender's Cataclysm (10 Boss Structures)"))
                .setExpanded(false)
                .setTooltip(Component.literal("Calibrated 3D footprints and shapes for all 10 L_Ender's Cataclysm boss arenas and shrines."));
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:kobolediator_shrine", "Kobolediator Shrine", ArenaShape.SQUARE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:acropolis", "Acropolis (Scylla)", ArenaShape.RECTANGLE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:burning_arena", "Burning Arena (Ignis)", ArenaShape.CIRCLE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:cursed_pyramid", "Cursed Pyramid (Ancient Remnant)", ArenaShape.SQUARE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:ancient_factory", "Ancient Factory (The Harbinger)", ArenaShape.RECTANGLE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:sunken_city", "Sunken City (The Leviathan)", ArenaShape.RECTANGLE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:soul_black_smith", "Soul Blacksmith (Netherite Monstrosity)", ArenaShape.SQUARE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:frosted_prison", "Frosted Prison (Maledictus)", ArenaShape.SQUARE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:ruined_citadel", "Ruined Citadel (Ender Guardian)", ArenaShape.SQUARE);
        addStructureToGroup(cataclysmGroup, eb, structureTunings, "cataclysm:amethyst_nest", "Amethyst Nest (Amethyst Crab)", ArenaShape.DIAMOND);
        advancedTab.addEntry(cataclysmGroup.build());

        // Bosses of Mass Destruction (BOMD)
        SubCategoryBuilder bomdGroup = eb.startSubCategory(Component.literal("Bosses of Mass Destruction (BOMD)"))
                .setExpanded(false)
                .setTooltip(Component.literal("Calibrated footprints for Night Lich, Obsidilith, Nether Gauntlet, and Void Blossom."));
        addStructureToGroup(bomdGroup, eb, structureTunings, "bosses_of_mass_destruction:lich_tower", "Night Lich Tower", ArenaShape.SQUARE);
        addStructureToGroup(bomdGroup, eb, structureTunings, "bosses_of_mass_destruction:obsidilith_arena", "Obsidilith Arena", ArenaShape.CIRCLE);
        addStructureToGroup(bomdGroup, eb, structureTunings, "bosses_of_mass_destruction:gauntlet_arena", "Nether Gauntlet Arena", ArenaShape.SQUARE);
        addStructureToGroup(bomdGroup, eb, structureTunings, "bosses_of_mass_destruction:void_blossom", "Void Blossom Cavern", ArenaShape.CIRCLE);
        advancedTab.addEntry(bomdGroup.build());

        // Draconic Evolution (Chaos Islands)
        SubCategoryBuilder draconicGroup = eb.startSubCategory(Component.literal("Draconic Evolution (Chaos Islands)"))
                .setExpanded(false)
                .setTooltip(Component.literal("Automatic detection for Chaos Guardian Islands in The End."));

        boolean detectChaos = !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.DETECT_DRACONIC_CHAOS_ISLANDS.get();
        draconicGroup.add(eb.startBooleanToggle(Component.literal("Enable Chaos Island Auto-Detection"), detectChaos)
                .setDefaultValue(true)
                .setSaveConsumer(val -> {
                    if (val != detectChaos) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.DETECT_DRACONIC_CHAOS_ISLANDS.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int chaosSeparation = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.CHAOS_ISLAND_SEPARATION.get() : 10000;
        draconicGroup.add(eb.startIntField(Component.literal("Chaos Island Grid Separation (Blocks)"), chaosSeparation)
                .setDefaultValue(10000)
                .setMin(1000)
                .setMax(1000000)
                .setTooltip(Component.literal("Coordinate grid interval in blocks between Chaos Islands in The End (Default: 10000)."))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 1000, 1000000);
                    if (clamped != chaosSeparation) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.CHAOS_ISLAND_SEPARATION.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int chaosChunkRadius = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.CHAOS_ISLAND_CHUNK_RADIUS.get() : 14;
        draconicGroup.add(eb.startIntSlider(Component.literal("Chaos Island Loaded Radius (Chunks)"), chaosChunkRadius, 4, 28)
                .setDefaultValue(14)
                .setTextGetter(v -> Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + "m radius)"))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 4, 28);
                    if (clamped != chaosChunkRadius) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.CHAOS_ISLAND_CHUNK_RADIUS.set(clamped);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        int chaosEnterChunks = ScmeConfig.COMMON_SPEC.isLoaded()
                ? Math.clamp((int) Math.round(ScmeConfig.CHAOS_ISLAND_ENTER_RADIUS.get() / 16.0), 4, 28)
                : 16;
        int chaosExitBlocks = ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.CHAOS_ISLAND_EXIT_RADIUS.get() : 288;
        int chaosLeaveChunks = Math.clamp((int) Math.round(Math.max(16, chaosExitBlocks - chaosEnterChunks * 16) / 16.0), 1, 8);

        final int[] savedChaosEnterChunks = { chaosEnterChunks };
        final int[] savedChaosLeaveChunks = { chaosLeaveChunks };

        draconicGroup.add(eb.startIntSlider(Component.literal("Chaos Island Enter Threshold (Chunks)"), chaosEnterChunks, 4, 28)
                .setDefaultValue(16)
                .setTextGetter(v -> Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setSaveConsumer(val -> savedChaosEnterChunks[0] = Math.clamp(val, 4, 28))
                .build());

        draconicGroup.add(eb.startIntSlider(Component.literal("Chaos Island Leave Distance (Chunks)"), chaosLeaveChunks, 1, 8)
                .setDefaultValue(2)
                .setTextGetter(v -> Component.literal("+" + v + (v == 1 ? " Chunk (+" : " Chunks (+") + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setSaveConsumer(val -> {
                    savedChaosLeaveChunks[0] = Math.clamp(val, 1, 8);
                    pendingSaveActions.add(() -> {
                        if (ScmeConfig.COMMON_SPEC.isLoaded()
                                && (savedChaosEnterChunks[0] != chaosEnterChunks || savedChaosLeaveChunks[0] != chaosLeaveChunks)) {
                            int enterB = savedChaosEnterChunks[0] * BLOCKS_PER_CHUNK;
                            int exitB = enterB + savedChaosLeaveChunks[0] * BLOCKS_PER_CHUNK;
                            ScmeConfig.CHAOS_ISLAND_ENTER_RADIUS.set(Math.clamp(enterB, 64, 512));
                            ScmeConfig.CHAOS_ISLAND_EXIT_RADIUS.set(Math.clamp(exitB, 80, 600));
                            ConfigPersistenceManager.markTomlDirty();
                        }
                    });
                })
                .build());

        StructureArenaProfiles.Profile chaosProf = StructureArenaProfiles.getProfile("draconicevolution:chaos_island");
        int defChaosSky = chaosProf != null ? Math.clamp(chaosProf.extraSkyHeadroomBlocks(), 0, 128) : 24;
        int defChaosVExit = chaosProf != null ? Math.clamp(chaosProf.verticalExitBufferBlocks(), 4, 64) : 16;
        ArenaBorderStyle defChaosStyle = chaosProf != null ? chaosProf.borderStyle() : ArenaBorderStyle.HEX_SHIELD;
        int defChaosColor = chaosProf != null && chaosProf.borderColor() != 0 ? chaosProf.borderColor() : 0xD500F9;
        float defChaosAlpha = chaosProf != null ? chaosProf.borderAlpha() : 0.85f;

        final int[] savedChaosSky = { defChaosSky };
        final int[] savedChaosVExit = { defChaosVExit };
        final ArenaBorderStyle[] savedChaosStyle = { defChaosStyle };
        final int[] savedChaosColor = { defChaosColor };
        final float[] savedChaosAlpha = { defChaosAlpha };

        draconicGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.sky_headroom"),
                        defChaosSky, 0, 128)
                .setDefaultValue(24)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.structure.sky_headroom.tooltip"))
                .setSaveConsumer(val -> savedChaosSky[0] = Math.clamp(val, 0, 128))
                .build());

        draconicGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.vertical_leave"),
                        defChaosVExit, 4, 64)
                .setDefaultValue(16)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.structure.vertical_leave.tooltip"))
                .setSaveConsumer(val -> savedChaosVExit[0] = Math.clamp(val, 4, 64))
                .build());

        draconicGroup.add(eb.startEnumSelector(
                        Component.translatable("config.scme.structure.border_style"),
                        ArenaBorderStyle.class,
                        defChaosStyle)
                .setDefaultValue(ArenaBorderStyle.HEX_SHIELD)
                .setEnumNameProvider(e -> Component.literal(((ArenaBorderStyle) e).displayName()))
                .setTooltip(Component.translatable("config.scme.structure.border_style.tooltip"))
                .setSaveConsumer(val -> savedChaosStyle[0] = (val != null ? val : ArenaBorderStyle.DEFAULT))
                .build());

        draconicGroup.add(eb.startColorField(
                        Component.translatable("config.scme.structure.border_color"),
                        defChaosColor)
                .setDefaultValue(0xD500F9)
                .setTooltip(Component.translatable("config.scme.structure.border_color.tooltip"))
                .setSaveConsumer(val -> savedChaosColor[0] = (val != null ? (val & 0xFFFFFF) : 0xD500F9))
                .build());

        draconicGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.border_alpha"),
                        Math.round(defChaosAlpha * 100), 10, 100)
                .setDefaultValue(85)
                .setTextGetter(v -> Component.literal(v + "%"))
                .setTooltip(Component.translatable("config.scme.structure.border_alpha.tooltip"))
                .setSaveConsumer(val -> savedChaosAlpha[0] = Math.clamp(val / 100.0f, 0.10f, 1.0f))
                .build());

        pendingSaveActions.add(() -> {
            if (savedChaosSky[0] == defChaosSky
                    && savedChaosVExit[0] == defChaosVExit
                    && savedChaosStyle[0] == defChaosStyle
                    && savedChaosColor[0] == defChaosColor
                    && Math.round(savedChaosAlpha[0] * 100) == Math.round(defChaosAlpha * 100)) {
                return;
            }
            saveOrRevertSpecialIslandProfile("draconicevolution:chaos_island", "Chaos Island", chaosProf,
                    savedChaosVExit[0], savedChaosSky[0], savedChaosStyle[0], savedChaosColor[0], savedChaosAlpha[0]);
        });

        advancedTab.addEntry(draconicGroup.build());

        // Integrated Dungeons and Structures (IDAS)
        SubCategoryBuilder idasGroup = eb.startSubCategory(Component.literal("Integrated Dungeons and Structures (IDAS)"))
                .setExpanded(false)
                .setTooltip(Component.literal("Calibrated 3D footprints and shapes for Integrated Dungeons and Structures (IDAS) custom boss dungeons and structures."));
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:labyrinth", "Labyrinth", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:dread_citadel", "Dread Citadel", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:castle", "Castle", ArenaShape.RECTANGLE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:pillager_fortress", "Pillager Fortress", ArenaShape.RECTANGLE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:tinkers_citadel", "Tinker's Citadel", ArenaShape.RECTANGLE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:tinkers_workshop", "Tinker's Workshop", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:ancient_mines", "Ancient Mines", ArenaShape.RECTANGLE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:frozen_crypt", "Frozen Crypt", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:haunted_manor", "Haunted Manor", ArenaShape.RECTANGLE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:nexus", "Nexus", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:necromancers_spire", "Necromancer's Spire", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:enchantingtower", "Enchanting Tower", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:wizard_tower", "Wizard Tower", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:desert_pyramid", "Desert Pyramid", ArenaShape.SQUARE);
        addStructureToGroup(idasGroup, eb, structureTunings, "idas:ruins_of_the_deep", "Ruins of the Deep", ArenaShape.RECTANGLE);
        advancedTab.addEntry(idasGroup.build());

        // The Twilight Forest
        SubCategoryBuilder tfGroup = eb.startSubCategory(Component.literal("The Twilight Forest"))
                .setExpanded(false)
                .setTooltip(Component.literal("Calibrated footprints for Twilight Forest boss courtyards, towers, and lairs."));
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:naga_courtyard", "Naga Courtyard", ArenaShape.SQUARE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:lich_tower", "Lich Tower", ArenaShape.SQUARE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:minoshroom_labyrinth", "Minoshroom Labyrinth", ArenaShape.SQUARE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:hydra_lair", "Hydra Lair", ArenaShape.CIRCLE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:knight_stronghold", "Knight Stronghold", ArenaShape.RECTANGLE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:dark_tower", "Ur-Ghast Dark Tower", ArenaShape.SQUARE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:yeti_cave", "Alpha Yeti Cave", ArenaShape.SQUARE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:aurora_palace", "Snow Queen Aurora Palace", ArenaShape.RECTANGLE);
        addStructureToGroup(tfGroup, eb, structureTunings, "twilightforest:hollow_tree", "Hollow Tree", ArenaShape.CIRCLE);
        advancedTab.addEntry(tfGroup.build());

        // Mowzie's Mobs, Alex's Caves & Blue Skies
        SubCategoryBuilder mowzieGroup = eb.startSubCategory(Component.literal("Mowzie's Mobs, Alex's Caves & Blue Skies"))
                .setExpanded(false)
                .setTooltip(Component.literal("Calibrated footprints for Mowzie's Mobs, Alex's Caves, and Blue Skies boss dungeons."));
        addStructureToGroup(mowzieGroup, eb, structureTunings, "mowziesmobs:wrought_chamber", "Ferrous Wroughtnaut Chamber", ArenaShape.SQUARE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "mowziesmobs:frostmaw_spawn", "Frostmaw Lair", ArenaShape.CIRCLE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "mowziesmobs:umvuthana_grove", "Umvuthi Sunbird Grove", ArenaShape.SQUARE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "mowziesmobs:monastery", "Tongbi Sculptor Monastery", ArenaShape.RECTANGLE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "alexscaves:volcano", "Luxtructosaurus Volcano", ArenaShape.CIRCLE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "alexscaves:forsaken_cabin", "Forsaken Cabin", ArenaShape.SQUARE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "blue_skies:everbright_blinding_dungeon", "Summoner Tower", ArenaShape.SQUARE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "blue_skies:everdawn_blinding_dungeon", "Alchemist Tower", ArenaShape.SQUARE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "blue_skies:nature_dungeon", "Starlit Crusher Dungeon", ArenaShape.RECTANGLE);
        addStructureToGroup(mowzieGroup, eb, structureTunings, "blue_skies:poison_dungeon", "Arachnarch Dungeon", ArenaShape.RECTANGLE);
        advancedTab.addEntry(mowzieGroup.build());

        // Bosses' Rise
        SubCategoryBuilder bossesRiseGroup = eb.startSubCategory(Component.literal("Bosses' Rise"))
                .setExpanded(false)
                .setTooltip(Component.literal("Calibrated 3D footprints, shapes, and boss mob triggers for Bosses' Rise (block_factorys_bosses)."));
        addStructureToGroup(bossesRiseGroup, eb, structureTunings, "block_factorys_bosses:sandworm_nest", "Sirok Sandworm Nest", ArenaShape.SQUARE);
        addStructureToGroup(bossesRiseGroup, eb, structureTunings, "block_factorys_bosses:dragon_tower", "Ashlord Dragon Tower", ArenaShape.CIRCLE);
        addStructureToGroup(bossesRiseGroup, eb, structureTunings, "block_factorys_bosses:underworld_arena", "Helvar Underworld Arena", ArenaShape.RECTANGLE);
        addStructureToGroup(bossesRiseGroup, eb, structureTunings, "block_factorys_bosses:yeti_hideout", "Skor Yeti Hideout", ArenaShape.SQUARE);
        addStructureToGroup(bossesRiseGroup, eb, structureTunings, "block_factorys_bosses:kraken_ship", "Nerakyss Kraken Ship", ArenaShape.RECTANGLE);

        addBossEntityToggle(bossesRiseGroup, eb, pendingSaveActions, "block_factorys_bosses:sandworm", "Sirok, The Sandworm (block_factorys_bosses:sandworm)");
        addBossEntityToggle(bossesRiseGroup, eb, pendingSaveActions, "block_factorys_bosses:infernal_dragon", "Ashlord, The Infernal Dragon (block_factorys_bosses:infernal_dragon)");
        addBossEntityToggle(bossesRiseGroup, eb, pendingSaveActions, "block_factorys_bosses:underworld_knight", "Helvar, the Underworld Knight (block_factorys_bosses:underworld_knight)");
        addBossEntityToggle(bossesRiseGroup, eb, pendingSaveActions, "block_factorys_bosses:yeti", "Skor, The Yeti (block_factorys_bosses:yeti)");
        addBossEntityToggle(bossesRiseGroup, eb, pendingSaveActions, "block_factorys_bosses:kraken", "Nerakyss, The Kraken (block_factorys_bosses:kraken)");
        advancedTab.addEntry(bossesRiseGroup.build());

        // Dynamic Mod-API, Datapack & KubeJS Structure Profiles (shown dynamically; sparse user overrides only)
        java.util.Set<String> alreadyListedIds = new java.util.HashSet<>();
        for (MutableStructureTuning t : structureTunings) {
            alreadyListedIds.add(t.structureId.toLowerCase(java.util.Locale.ROOT));
        }
        java.util.Map<String, StructureArenaProfiles.Profile> dynamicProfiles = new java.util.LinkedHashMap<>();
        StructureArenaProfiles.getModProfilesSnapshot().forEach((k, v) -> {
            if (v != null && v.structureId() != null) {
                String lower = v.structureId().toLowerCase(java.util.Locale.ROOT);
                if (!alreadyListedIds.contains(lower) && !StructureArenaProfiles.isBuiltIn(lower)) {
                    dynamicProfiles.put(lower, v);
                }
            }
        });
        StructureArenaProfiles.getReloadProfilesSnapshot().forEach((k, v) -> {
            if (v != null && v.structureId() != null) {
                String lower = v.structureId().toLowerCase(java.util.Locale.ROOT);
                if (!alreadyListedIds.contains(lower) && !StructureArenaProfiles.isBuiltIn(lower)) {
                    dynamicProfiles.put(lower, v);
                }
            }
        });
        if (!dynamicProfiles.isEmpty()) {
            SubCategoryBuilder dynamicGroup = eb.startSubCategory(Component.literal("Datapack, KubeJS & Mod API Profiles"))
                    .setExpanded(false)
                    .setTooltip(Component.literal("Structure profiles dynamically provided by datapacks, KubeJS server scripts, or third-party mods. Untouched entries are never written to user config."));
            for (StructureArenaProfiles.Profile p : dynamicProfiles.values()) {
                addStructureToGroup(dynamicGroup, eb, structureTunings, p.structureId(), p.friendlyName(), p.preferredShape());
            }
            advancedTab.addEntry(dynamicGroup.build());
        }

        ConfigCategory customTab = builder.getOrCreateCategory(Component.translatable("config.scme.tab.custom_structures"));

        // Custom structure configuration
        SubCategoryBuilder quickAddGroup = eb.startSubCategory(Component.translatable("config.scme.custom.quick_add"))
                .setExpanded(true)
                .setTooltip(Component.translatable("config.scme.custom.quick_add.tooltip"));

        List<String> suggestions = getAvailableStructureSuggestions();
        final String[] quickAddId = { "" };
        final String[] quickAddName = { "" };
        final ArenaShape[] quickAddShape = { ArenaShape.SQUARE };
        final int[] quickAddRadius = { 0 };
        final int[] quickAddEnter = { 2 };
        final int[] quickAddExit = { 10 };
        final int[] quickAddVEnter = { 0 };
        final int[] quickAddVExit = { 16 };
        final int[] quickAddSky = { 20 };
        final ArenaBorderStyle[] quickAddBorderStyle = { ArenaBorderStyle.DEFAULT };
        final int[] quickAddBorderColor = { 0 };
        final int[] quickAddBorderAlpha = { 80 };

        DropdownMenuBuilder<String> dropdown = eb.startStringDropdownMenu(
                        Component.translatable("config.scme.custom.quick_add.select_id"),
                        quickAddId[0])
                .setSuggestionMode(true)
                .setSelections(suggestions)
                .setDefaultValue("")
                .setErrorSupplier(val -> {
                    if (val == null || val.isBlank()) {
                        return Optional.empty();
                    }
                    String clean = val.trim();
                    if (ResourceLocation.tryParse(clean) == null || !clean.contains(":")) {
                        return Optional.of(Component.literal("Invalid ID! Expected lowercase namespace:path (e.g. mymod:arena)"));
                    }
                    return Optional.empty();
                })
                .setTooltip(Component.translatable("config.scme.custom.quick_add.select_id.tooltip"))
                .setSaveConsumer(val -> quickAddId[0] = (val != null ? val.trim() : ""));
        quickAddGroup.add(dropdown.build());

        quickAddGroup.add(eb.startStrField(
                        Component.translatable("config.scme.custom.quick_add.name"),
                        quickAddName[0])
                .setDefaultValue("")
                .setTooltip(Component.translatable("config.scme.custom.quick_add.name.tooltip"))
                .setSaveConsumer(val -> quickAddName[0] = (val != null ? val.trim() : ""))
                .build());

        quickAddGroup.add(eb.startEnumSelector(
                        Component.translatable("config.scme.custom.quick_add.shape"),
                        ArenaShape.class,
                        quickAddShape[0])
                .setDefaultValue(ArenaShape.SQUARE)
                .setEnumNameProvider(e -> Component.literal(((ArenaShape) e).displayName()))
                .setTooltip(Component.translatable("config.scme.custom.quick_add.shape.tooltip"))
                .setSaveConsumer(val -> quickAddShape[0] = (val != null ? val : ArenaShape.SQUARE))
                .build());

        quickAddGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.custom.quick_add.radius"),
                        quickAddRadius[0],
                        0,
                        16)
                .setDefaultValue(0)
                .setTextGetter(v -> v == 0
                        ? Component.literal("0 (Auto-Fit Bounding Box)")
                        : Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + "m)"))
                .setTooltip(Component.translatable("config.scme.custom.quick_add.radius.tooltip"))
                .setSaveConsumer(val -> quickAddRadius[0] = Math.clamp(val, 0, 16))
                .build());

        quickAddGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.custom.quick_add.henter"),
                        quickAddEnter[0],
                        0,
                        16)
                .setDefaultValue(2)
                .setTextGetter(v -> Component.literal(v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.custom.quick_add.henter.tooltip"))
                .setSaveConsumer(val -> quickAddEnter[0] = Math.clamp(val, 0, 16))
                .build());

        quickAddGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.custom.quick_add.hexit"),
                        quickAddExit[0],
                        4,
                        32)
                .setDefaultValue(10)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.custom.quick_add.hexit.tooltip"))
                .setSaveConsumer(val -> quickAddExit[0] = Math.clamp(val, 4, 32))
                .build());

        quickAddGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.custom.quick_add.venter"),
                        quickAddVEnter[0],
                        0,
                        64)
                .setDefaultValue(0)
                .setTextGetter(v -> Component.literal(v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.custom.quick_add.venter.tooltip"))
                .setSaveConsumer(val -> quickAddVEnter[0] = Math.clamp(val, 0, 64))
                .build());

        quickAddGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.custom.quick_add.vexit"),
                        quickAddVExit[0],
                        4,
                        64)
                .setDefaultValue(16)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.custom.quick_add.vexit.tooltip"))
                .setSaveConsumer(val -> quickAddVExit[0] = Math.clamp(val, 4, 64))
                .build());

        quickAddGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.custom.quick_add.sky"),
                        quickAddSky[0],
                        0,
                        128)
                .setDefaultValue(20)
                .setTextGetter(v -> Component.literal(v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.custom.quick_add.sky.tooltip"))
                .setSaveConsumer(val -> quickAddSky[0] = Math.clamp(val, 0, 128))
                .build());

        quickAddGroup.add(eb.startEnumSelector(
                        Component.translatable("config.scme.structure.border_style"),
                        ArenaBorderStyle.class,
                        quickAddBorderStyle[0])
                .setDefaultValue(ArenaBorderStyle.DEFAULT)
                .setEnumNameProvider(e -> Component.literal(((ArenaBorderStyle) e).displayName()))
                .setTooltip(Component.translatable("config.scme.structure.border_style.tooltip"))
                .setSaveConsumer(val -> quickAddBorderStyle[0] = (val != null ? val : ArenaBorderStyle.DEFAULT))
                .build());

        quickAddGroup.add(eb.startColorField(
                        Component.translatable("config.scme.structure.border_color"),
                        quickAddBorderColor[0])
                .setDefaultValue(0)
                .setTooltip(Component.translatable("config.scme.structure.border_color.tooltip"))
                .setSaveConsumer(val -> quickAddBorderColor[0] = (val != null ? (val & 0xFFFFFF) : 0))
                .build());

        quickAddGroup.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.border_alpha"),
                        quickAddBorderAlpha[0],
                        10,
                        100)
                .setDefaultValue(80)
                .setTextGetter(v -> Component.literal(v + "%"))
                .setTooltip(Component.translatable("config.scme.structure.border_alpha.tooltip"))
                .setSaveConsumer(val -> quickAddBorderAlpha[0] = Math.clamp(val, 10, 100))
                .build());

        customTab.addEntry(quickAddGroup.build());

        List<String> currentCustomStructures = new ArrayList<>();
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            for (String entry : ScmeConfig.CUSTOM_STRUCTURES.get()) {
                if (entry == null || entry.isBlank()) continue;
                String clean = entry.trim();
                String entryId = clean.contains("|") ? clean.substring(0, clean.indexOf('|')).trim()
                        : (clean.contains(";") ? clean.substring(0, clean.indexOf(';')).trim() : clean);
                if (!StructureArenaProfiles.isBuiltIn(entryId)) {
                    currentCustomStructures.add(entry);
                }
            }
        }
        final List<String> initialCustomStructures = List.copyOf(currentCustomStructures);
        @SuppressWarnings("unchecked")
        final List<String>[] userCustomStructuresHolder = new List[]{ currentCustomStructures };

        customTab.addEntry(eb.startStrList(
                        Component.translatable("config.scme.custom.structures_list"),
                        currentCustomStructures)
                .setDefaultValue(List.of())
                .setExpanded(true)
                .setCellErrorSupplier(entry -> {
                    if (entry == null || entry.isBlank() || entry.trim().startsWith("#")) {
                        return Optional.empty();
                    }
                    String clean = entry.trim();
                    String delimiter = clean.contains(";") ? ";" : "\\|";
                    String[] parts = clean.split(delimiter);
                    String id = parts[0].trim();
                    if (ResourceLocation.tryParse(id) == null || !id.contains(":")) {
                        return Optional.of(Component.literal("Invalid structure ID: '" + id + "'. Expected lowercase namespace:path."));
                    }
                    return Optional.empty();
                })
                .setTooltip(
                        Component.translatable("config.scme.custom.structures_list.tooltip.1"),
                        Component.translatable("config.scme.custom.structures_list.tooltip.2"),
                        Component.translatable("config.scme.custom.structures_list.tooltip.3"),
                        Component.translatable("config.scme.custom.structures_list.tooltip.4")
                )
                .setSaveConsumer(list -> userCustomStructuresHolder[0] = (list != null ? new ArrayList<>(list) : new ArrayList<>()))
                .build());

        pendingSaveActions.add(() -> {
            List<String> list = userCustomStructuresHolder[0] != null
                    ? new ArrayList<>(userCustomStructuresHolder[0])
                    : new ArrayList<>();
            String id = quickAddId[0];
            boolean hasQuickAdd = id != null && !id.isBlank();
            if (!hasQuickAdd && list.equals(initialCustomStructures)) {
                return;
            }
            if (hasQuickAdd) {
                String name = (quickAddName[0] != null && !quickAddName[0].isBlank())
                        ? quickAddName[0]
                        : StructureArenaProfiles.formatFriendlyName(id);
                ArenaShape shape = quickAddShape[0];
                int r = quickAddRadius[0];
                int hEnter = quickAddEnter[0];
                int hExit = quickAddExit[0];
                int vEnter = quickAddVEnter[0];
                int vExit = quickAddVExit[0];
                int sky = quickAddSky[0];

                ArenaBorderStyle bStyle = quickAddBorderStyle[0];
                int bColor = quickAddBorderColor[0] & 0xFFFFFF;
                float bAlpha = quickAddBorderAlpha[0] / 100.0f;

                String formattedEntry = String.format(
                        Locale.ROOT,
                        "%s|%s|%s|%d|%d|%d|%d|%d|%d|%d|%s|#%06X|%.2f",
                        id, name, shape.name(), hEnter, hExit, vEnter, vExit, sky, r, r,
                        bStyle.name(), bColor, bAlpha
                );

                list.removeIf(entry -> {
                    if (entry == null) {
                        return true;
                    }
                    String clean = entry.trim();
                    String entryId = clean.contains("|") ? clean.substring(0, clean.indexOf('|')).trim()
                            : (clean.contains(";") ? clean.substring(0, clean.indexOf(';')).trim() : clean);
                    return entryId.equalsIgnoreCase(id);
                });
                list.add(formattedEntry);
            }
            ConfigPersistenceManager.saveCustomStructureStrings(list);
        });

        List<String> currentCustomArenas = ScmeConfig.COMMON_SPEC.isLoaded()
                ? new ArrayList<>(ScmeConfig.CUSTOM_ARENAS.get())
                : new ArrayList<>();
        final List<String> initialCustomArenas = List.copyOf(currentCustomArenas);
        customTab.addEntry(eb.startStrList(
                        Component.translatable("config.scme.custom.arenas_list"),
                        currentCustomArenas)
                .setDefaultValue(List.of())
                .setExpanded(true)
                .setCellErrorSupplier(entry -> {
                    if (entry == null || entry.isBlank() || entry.trim().startsWith("#")) {
                        return Optional.empty();
                    }
                    String clean = entry.trim();
                    String delimiter = clean.contains(";") ? ";" : "\\|";
                    String[] parts = clean.split(delimiter);
                    if (parts.length >= 3) {
                        String dim = parts[2].trim();
                        if (ResourceLocation.tryParse(dim) == null || !dim.contains(":")) {
                            return Optional.of(Component.literal("Invalid dimension ID: '" + dim + "'. Expected lowercase namespace:path."));
                        }
                    }
                    return Optional.empty();
                })
                .setTooltip(
                        Component.translatable("config.scme.custom.arenas_list.tooltip.1"),
                        Component.translatable("config.scme.custom.arenas_list.tooltip.2")
                )
                .setSaveConsumer(list -> {
                    if (list != null && !list.equals(initialCustomArenas)) {
                        pendingSaveActions.add(() -> ConfigPersistenceManager.saveCustomArenaStrings(list));
                    }
                })
                .build());

        ConfigCategory debugTab = builder.getOrCreateCategory(Component.translatable("config.scme.tab.debug"));

        boolean currentDevTools = ScmeConfig.COMMON_SPEC.isLoaded()
                && ScmeConfig.ENABLE_DEVELOPER_TOOLS.get();
        debugTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.debug.enable_developer_tools"),
                        currentDevTools)
                .setDefaultValue(false)
                .setTooltip(Component.translatable("config.scme.debug.enable_developer_tools.tooltip"))
                .setSaveConsumer(val -> {
                    if (val != currentDevTools) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.ENABLE_DEVELOPER_TOOLS.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                            if (!val) {
                                ClientArenaState.setDebugOverlayVisible(false);
                                ClientArenaState.setOutlineVisible(false);
                            }
                        });
                    }
                })
                .build());

        boolean currentShowHud = ScmeConfig.COMMON_SPEC.isLoaded()
                && ScmeConfig.SHOW_HUD_INDICATOR.get()
                && ClientArenaState.isHudVisible();
        debugTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.debug.show_hud"),
                        currentShowHud)
                .setDefaultValue(false)
                .setTooltip(Component.translatable("config.scme.debug.show_hud.tooltip"))
                .setSaveConsumer(val -> {
                    if (val != currentShowHud) {
                        pendingSaveActions.add(() -> {
                            ClientArenaState.setHudVisible(val);
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.SHOW_HUD_INDICATOR.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        boolean currentChatNotify = ScmeConfig.COMMON_SPEC.isLoaded()
                && ScmeConfig.SEND_CHAT_NOTIFICATIONS.get();
        debugTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.debug.chat_notifications"),
                        currentChatNotify)
                .setDefaultValue(false)
                .setTooltip(Component.translatable("config.scme.debug.chat_notifications.tooltip"))
                .setSaveConsumer(val -> {
                    if (val != currentChatNotify) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.SEND_CHAT_NOTIFICATIONS.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        boolean currentTelemetry = ClientArenaState.isDebugOverlayVisible();
        debugTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.debug.telemetry_overlay"),
                        currentTelemetry)
                .setDefaultValue(false)
                .setTooltip(Component.translatable("config.scme.debug.telemetry_overlay.tooltip"))
                .setSaveConsumer(val -> pendingSaveActions.add(() -> ClientArenaState.setDebugOverlayVisible(val)))
                .build());

        boolean currentOutline = ClientArenaState.isOutlineVisible();
        debugTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.debug.outline_overlay"),
                        currentOutline)
                .setDefaultValue(false)
                .setTooltip(Component.translatable("config.scme.debug.outline_overlay.tooltip"))
                .setSaveConsumer(val -> pendingSaveActions.add(() -> ClientArenaState.setOutlineVisible(val)))
                .build());

        boolean currentCommands = ScmeConfig.COMMON_SPEC.isLoaded()
                && ScmeConfig.ENABLE_COMMANDS.get();
        debugTab.addEntry(eb.startBooleanToggle(
                        Component.translatable("config.scme.debug.enable_commands"),
                        currentCommands)
                .setDefaultValue(false)
                .setTooltip(Component.translatable("config.scme.debug.enable_commands.tooltip"))
                .setSaveConsumer(val -> {
                    if (val != currentCommands) {
                        pendingSaveActions.add(() -> {
                            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                                ScmeConfig.ENABLE_COMMANDS.set(val);
                                ConfigPersistenceManager.markTomlDirty();
                            }
                        });
                    }
                })
                .build());

        builder.setSavingRunnable(() -> {
            ConfigPersistenceManager.runBatched(() -> {
                // 1. Run pendingSaveActions first (including custom_structures list)
                for (Runnable action : pendingSaveActions) {
                    try {
                        action.run();
                    } catch (Exception e) {
                        Scme.LOGGER.warn("[SCME Config] Failed to apply pending config save action", e);
                    }
                }
                // 2. Apply per-structure tuning sliders AFTER custom_structures so built-in structure changes are never overwritten
                for (MutableStructureTuning tuning : structureTunings) {
                    try {
                        tuning.applyIfModified();
                    } catch (Exception e) {
                        Scme.LOGGER.warn("[SCME Config] Failed to apply structure tuning for '{}'", tuning.structureId, e);
                    }
                }
            });
            for (Runnable worldAction : pendingWorldArenaActions) {
                try {
                    worldAction.run();
                } catch (Exception e) {
                    Scme.LOGGER.warn("[SCME Config] Failed to apply per-world arena dismiss/restore action", e);
                }
            }
            ArenaDetector.reloadConfigArenas();
            refreshInGamePlayers();
        });

        return builder.build();
    }

    private static void addStructureSubCategory(
            ConfigCategory category,
            ConfigEntryBuilder eb,
            List<MutableStructureTuning> tunings,
            String structureId,
            String displayTitle,
            ArenaShape defaultShape,
            boolean expanded
    ) {
        SubCategoryBuilder sub = buildStructureTuningSubCategory(eb, tunings, structureId, displayTitle, defaultShape, expanded);
        category.addEntry(sub.build());
    }

    private static void addStructureToGroup(
            SubCategoryBuilder parentGroup,
            ConfigEntryBuilder eb,
            List<MutableStructureTuning> tunings,
            String structureId,
            String displayTitle,
            ArenaShape defaultShape
    ) {
        SubCategoryBuilder sub = buildStructureTuningSubCategory(eb, tunings, structureId, displayTitle, defaultShape, false);
        parentGroup.add(sub.build());
    }

    private static SubCategoryBuilder buildStructureTuningSubCategory(
            ConfigEntryBuilder eb,
            List<MutableStructureTuning> tunings,
            String structureId,
            String displayTitle,
            ArenaShape defaultShape,
            boolean expanded
    ) {
        MutableStructureTuning existing = null;
        for (MutableStructureTuning t : tunings) {
            if (t.structureId.equalsIgnoreCase(structureId)) {
                existing = t;
                break;
            }
        }
        final MutableStructureTuning tuning = existing != null ? existing : new MutableStructureTuning(structureId, displayTitle, defaultShape);
        if (existing == null) {
            tunings.add(tuning);
        }

        SubCategoryBuilder sub = eb.startSubCategory(Component.literal(displayTitle))
                .setExpanded(expanded)
                .setTooltip(Component.literal("Structure ID: " + structureId).withStyle(ChatFormatting.GRAY));

        sub.add(eb.startEnumSelector(
                        Component.literal("Activation Mode"),
                        StructureModeChoice.class,
                        tuning.modeChoice)
                .setDefaultValue(tuning.defaultModeChoice)
                .setEnumNameProvider(e -> Component.literal(((StructureModeChoice) e).label()))
                .setTooltip(
                        Component.literal("Follow Global Mode (Default): Uses the Global Activation Mode on the General tab."),
                        Component.literal("Always On Enter: Locks immediately upon entering this structure."),
                        Component.literal("Boss Only: Locks only when a live Boss Entity is inside or near this structure."),
                        Component.literal("Disabled: Never lock chunk loading for this structure.")
                )
                .setSaveConsumer(val -> {
                    if (val != tuning.modeChoice) {
                        tuning.modeChoice = val;
                    }
                })
                .build());

        sub.add(eb.startEnumSelector(
                        Component.literal("Arena Shape"),
                        ArenaShape.class,
                        tuning.shape)
                .setDefaultValue(tuning.defaultShape)
                .setEnumNameProvider(e -> Component.literal(((ArenaShape) e).displayName()))
                .setTooltip(Component.literal("Geometric chunk-loading footprint (Square, Circle, Diamond, or Rectangle). Non-rectangular shapes automatically enforce Size Z = Size X."))
                .setSaveConsumer(val -> {
                    if (val != tuning.shape) {
                        tuning.shape = val;
                        tuning.dirty = true;
                    }
                })
                .build());

        sub.add(eb.startIntSlider(
                        Component.literal("Size X (Chunks)"),
                        tuning.sizeXChunks, 0, 24)
                .setDefaultValue(tuning.defaultSizeX)
                .setTextGetter(v -> v == 0
                        ? Component.literal("Auto-Fit BoundingBox")
                        : Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + "m radius)"))
                .setTooltip(Component.literal("0 = Auto-fit from the structure's generated BoundingBox. 2..24 = Fixed chunk radius override."))
                .setSaveConsumer(val -> {
                    int clamped = val == 1 ? 2 : Math.clamp(val, 0, 24);
                    if (clamped != tuning.sizeXChunks) {
                        tuning.sizeXChunks = clamped;
                        tuning.dirty = true;
                    }
                })
                .build());

        sub.add(eb.startIntSlider(
                        Component.literal("Size Z (Chunks - Rectangle Only)"),
                        tuning.sizeZChunks, 0, 24)
                .setDefaultValue(tuning.defaultSizeZ)
                .setTextGetter(v -> v == 0
                        ? Component.literal("Auto-Fit / Same as Size X")
                        : Component.literal(v + " Chunks (" + (v * BLOCKS_PER_CHUNK) + "m radius)"))
                .setTooltip(Component.literal("Independent Z chunk radius when Shape is Rectangle. Automatically forced equal to Size X for Square, Circle, and Diamond."))
                .setSaveConsumer(val -> {
                    int clamped = val == 1 ? 2 : Math.clamp(val, 0, 24);
                    if (clamped != tuning.sizeZChunks) {
                        tuning.sizeZChunks = clamped;
                        tuning.dirty = true;
                    }
                })
                .build());

        sub.add(eb.startIntSlider(
                        Component.literal("Leave Distance / Breathing Room (Chunks)"),
                        tuning.leaveDistanceChunks, 1, 8)
                .setDefaultValue(tuning.defaultLeaveChunks)
                .setTextGetter(v -> Component.literal(v + (v == 1 ? " Chunk (" : " Chunks (") + (v * BLOCKS_PER_CHUNK) + " blocks)"))
                .setTooltip(Component.literal("Distance in chunks past the structure walls before releasing the arena lock (1 chunk = 16 blocks)."))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 1, 8);
                    if (clamped != tuning.leaveDistanceChunks) {
                        tuning.leaveDistanceChunks = clamped;
                        tuning.dirty = true;
                    }
                })
                .build());

        sub.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.sky_headroom"),
                        tuning.skyHeadroomBlocks, 0, 128)
                .setDefaultValue(tuning.defaultSkyHeadroom)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.structure.sky_headroom.tooltip"))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 0, 128);
                    if (clamped != tuning.skyHeadroomBlocks) {
                        tuning.skyHeadroomBlocks = clamped;
                        tuning.dirty = true;
                    }
                })
                .build());

        sub.add(eb.startIntSlider(
                        Component.translatable("config.scme.structure.vertical_leave"),
                        tuning.verticalExitBufferBlocks, 4, 64)
                .setDefaultValue(tuning.defaultVerticalExitBuffer)
                .setTextGetter(v -> Component.literal("+" + v + " Blocks"))
                .setTooltip(Component.translatable("config.scme.structure.vertical_leave.tooltip"))
                .setSaveConsumer(val -> {
                    int clamped = Math.clamp(val, 4, 64);
                    if (clamped != tuning.verticalExitBufferBlocks) {
                        tuning.verticalExitBufferBlocks = clamped;
                        tuning.dirty = true;
                    }
                })
                .build());

        sub.add(eb.startEnumSelector(
                        Component.literal("Border & Forcefield Style"),
                        ArenaBorderStyle.class,
                        tuning.borderStyle)
                .setDefaultValue(tuning.defaultBorderStyle)
                .setEnumNameProvider(e -> Component.literal(((ArenaBorderStyle) e).displayName()))
                .setTooltip(
                        Component.literal("Follow Global Setting (Default): Uses the global border style setting."),
                        Component.literal("Barrier: Vanilla Minecraft barrier texture wall."),
                        Component.literal("Hex Shield: Translucent honeycomb forcefield grid."),
                        Component.literal("Plain Colored Barrier: Solid translucent colored forcefield wall without icons or scanlines."),
                        Component.literal("Pillars: Spaced vertical light ribbons."),
                        Component.literal("Hybrid: Plain colored barrier + world border."),
                        Component.literal("Disabled: Never render borders for this structure.")
                )
                .setSaveConsumer(val -> {
                    if (val != tuning.borderStyle) {
                        tuning.borderStyle = val;
                        tuning.dirty = true;
                    }
                })
                .build());

        int effectiveColor = tuning.borderColor != 0 ? tuning.borderColor : (tuning.defaultBorderColor != 0 ? tuning.defaultBorderColor : 0xFFFFFF);
        sub.add(eb.startColorField(
                        Component.literal("Border Color"),
                        effectiveColor)
                .setDefaultValue(tuning.defaultBorderColor != 0 ? tuning.defaultBorderColor : 0xFFFFFF)
                .setTooltip(Component.literal("In-world color tint for this structure's barrier or forcefield."))
                .setSaveConsumer(val -> {
                    if (val == null) {
                        return;
                    }
                    int rgb = val & 0xFFFFFF;
                    if (rgb != effectiveColor) {
                        tuning.borderColor = rgb;
                        tuning.dirty = true;
                    }
                })
                .build());

        sub.add(eb.startIntSlider(
                        Component.literal("Border Opacity / Alpha (%)"),
                        Math.round(tuning.borderAlpha * 100), 10, 100)
                .setDefaultValue(Math.round(tuning.defaultBorderAlpha * 100))
                .setTextGetter(v -> Component.literal(v + "%"))
                .setTooltip(Component.literal("Transparency tweaker for this structure's forcefield (10% to 100%)."))
                .setSaveConsumer(val -> {
                    int clampedPct = Math.clamp(val, 10, 100);
                    if (clampedPct != Math.round(tuning.borderAlpha * 100)) {
                        tuning.borderAlpha = clampedPct / 100.0f;
                        tuning.dirty = true;
                    }
                })
                .build());

        return sub;
    }

    private static void addBossEntityToggle(
            SubCategoryBuilder group,
            ConfigEntryBuilder eb,
            List<Runnable> pendingSaveActions,
            String entityId,
            String label
    ) {
        boolean currentlyEnabled = ArenaActivationMode.isEntityEnabled(entityId, entityId);
        group.add(eb.startBooleanToggle(Component.literal(label), currentlyEnabled)
                .setDefaultValue(true)
                .setTooltip(Component.literal("When enabled, " + entityId + " counts as an active Boss Entity for Boss-Only mode and arena detection."))
                .setSaveConsumer(val -> {
                    if (val != currentlyEnabled) {
                        pendingSaveActions.add(() ->
                                ConfigPersistenceManager.saveTargetModeRule("entity:" + entityId,
                                        val ? ArenaActivationMode.Mode.ALWAYS_ON_ENTER : ArenaActivationMode.Mode.DISABLED));
                    }
                })
                .build());
    }

    private static final Set<String> CACHED_STRUCTURE_REGISTRY_IDS =
            Collections.synchronizedSet(new TreeSet<>(String.CASE_INSENSITIVE_ORDER));

    public static void clearCachedStructureSuggestions() {
        CACHED_STRUCTURE_REGISTRY_IDS.clear();
    }

    public static List<String> getAvailableStructureSuggestions() {
        Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        synchronized (CACHED_STRUCTURE_REGISTRY_IDS) {
            set.addAll(CACHED_STRUCTURE_REGISTRY_IDS);
        }
        for (String id : StructureArenaProfiles.getAllProfiles().keySet()) {
            set.add(id);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            RegistryAccess regAccess = null;
            if (mc.level != null) {
                regAccess = mc.level.registryAccess();
            } else if (mc.getConnection() != null) {
                regAccess = mc.getConnection().registryAccess();
            }
            if (regAccess != null) {
                regAccess.registry(Registries.STRUCTURE).ifPresent(reg -> {
                    for (ResourceLocation loc : reg.keySet()) {
                        String idStr = loc.toString();
                        set.add(idStr);
                        CACHED_STRUCTURE_REGISTRY_IDS.add(idStr);
                    }
                });
            }
        }
        return new ArrayList<>(set);
    }

    private static void refreshInGamePlayers() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSingleplayerServer() != null) {
            mc.getSingleplayerServer().execute(() -> {
                for (ServerPlayer player : mc.getSingleplayerServer().getPlayerList().getPlayers()) {
                    player.serverLevel().getChunkSource().chunkMap.move(player);
                }
                com.eldodoron.scme.command.ArenaLockCommand.refreshCommandTreeForAll(mc.getSingleplayerServer());
            });
        }
        if (mc != null && mc.levelRenderer != null) {
            mc.levelRenderer.needsUpdate();
        }
    }
}
