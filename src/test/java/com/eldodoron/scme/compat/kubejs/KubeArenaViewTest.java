package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.ArenaView;
import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that {@link KubeArenaView} is a non-record JavaBean facade free of record accessor
 * methods that shadow Rhino's JavaBean property resolution, and that wrapping/unwrapping and
 * {@link KubeArenaView#toBuilder()} work faithfully.
 */
class KubeArenaViewTest {

    private static final Set<String> FORBIDDEN_RECORD_ACCESSORS = Set.of(
            "id",
            "profileId",
            "displayName",
            "dimensionId",
            "centerChunkX",
            "centerChunkZ",
            "chunkRadius",
            "chunkRadiusZ",
            "shape",
            "enterRadiusBlocks",
            "enterRadiusBlocksZ",
            "exitRadiusBlocks",
            "exitRadiusBlocksZ",
            "minBlockY",
            "maxBlockY",
            "verticalExitBufferBlocks",
            "manualLock",
            "visuals",
            "metadata"
    );

    @Test
    void kubeArenaViewIsNotARecordAndHasNoConflictingRecordAccessors() {
        assertFalse(KubeArenaView.class.isRecord(), "KubeArenaView must not be a Java record");

        Set<String> zeroArgPublicMethodNames = java.util.Arrays.stream(KubeArenaView.class.getMethods())
                .filter(m -> m.getParameterCount() == 0)
                .map(Method::getName)
                .collect(Collectors.toSet());

        for (String forbidden : FORBIDDEN_RECORD_ACCESSORS) {
            assertFalse(
                    zeroArgPublicMethodNames.contains(forbidden),
                    "KubeArenaView must not expose record-style zero-arg method '" + forbidden + "' that shadows Rhino bean property resolution"
            );
        }
    }

    @Test
    void wrapPreservesNullIsIdempotentAndDelegatesAllGetters() {
        assertNull(KubeArenaView.wrap(null));
        assertTrue(KubeArenaView.wrapList(null).isEmpty());
        assertTrue(KubeArenaView.wrapMap(null).isEmpty());

        ResourceLocation dim = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
        ResourceLocation profile = ResourceLocation.fromNamespaceAndPath("cataclysm", "burning_arena");
        ArenaZone zone = ScmeApi.arenaBuilder("test_arena", dim, 12, -8)
                .profileId(profile)
                .displayName("Burning Arena")
                .shape(ArenaShape.RECTANGLE)
                .radiusXZ(7, 9)
                .enterRadiusXZ(96, 128)
                .exitRadiusXZ(120, 152)
                .yBounds(-16, 180)
                .verticalExitBuffer(24)
                .manualLock(true)
                .borderStyle(ArenaBorderStyle.HEX_SHIELD)
                .borderColor("#FF5500")
                .borderAlpha(0.75f)
                .meta("phase", "2")
                .build();

        KubeArenaView view = KubeArenaView.wrap(zone);
        assertNotNull(view);
        assertSame(view, KubeArenaView.wrap(view));
        assertSame(zone, view.unwrap());
        assertSame(zone, view.unwrapZone());

        assertEquals("test_arena", view.getId());
        assertEquals(profile, view.getProfileId());
        assertEquals("Burning Arena", view.getDisplayName());
        assertEquals(dim, view.getDimensionId());
        assertEquals(12, view.getCenterChunkX());
        assertEquals(-8, view.getCenterChunkZ());
        assertEquals((12 << 4) + 8, view.getCenterBlockX());
        assertEquals((-8 << 4) + 8, view.getCenterBlockZ());
        assertEquals(7, view.getChunkRadius());
        assertEquals(9, view.getChunkRadiusZ());
        assertEquals(ArenaShape.RECTANGLE, view.getShape());
        assertEquals(96, view.getEnterRadiusBlocks());
        assertEquals(128, view.getEnterRadiusBlocksZ());
        assertEquals(120, view.getExitRadiusBlocks());
        assertEquals(152, view.getExitRadiusBlocksZ());
        assertEquals(-16, view.getMinBlockY());
        assertEquals(180, view.getMaxBlockY());
        assertEquals(24, view.getVerticalExitBufferBlocks());
        assertTrue(view.isManualLock());
        assertEquals(java.util.Optional.of(ArenaBorderStyle.HEX_SHIELD), view.getVisuals().borderStyle());
        assertEquals(java.util.Optional.of("#FF5500"), view.getVisuals().borderColor());
        assertEquals(java.util.Optional.of(0.75f), view.getVisuals().borderAlpha());
        assertEquals("2", view.getMetadataValue("phase"));
        assertEquals(Map.of("phase", "2"), view.getMetadata());

        List<KubeArenaView> list = KubeArenaView.wrapList(List.of(zone));
        assertEquals(1, list.size());
        assertEquals("test_arena", list.getFirst().getId());

        Map<String, KubeArenaView> map = KubeArenaView.wrapMap(Map.of("test_arena", zone));
        assertEquals(1, map.size());
        assertEquals("Burning Arena", map.get("test_arena").getDisplayName());
    }

    @Test
    void toBuilderWorksForBothArenaZoneAndCustomArenaView() {
        ResourceLocation dim = ResourceLocation.fromNamespaceAndPath("minecraft", "the_end");
        ArenaZone zone = ScmeApi.arenaBuilder("builder_test", dim, 4, 5)
                .displayName("Original")
                .shape(ArenaShape.CIRCLE)
                .radius(6)
                .meta("k", "v")
                .build();

        ArenaZone rebuilt = KubeArenaView.wrap(zone).toBuilder()
                .displayName("Modified")
                .radius(8)
                .build();
        assertEquals("builder_test", rebuilt.getId());
        assertEquals("Modified", rebuilt.getDisplayName());
        assertEquals(8, rebuilt.getChunkRadius());
        assertEquals("v", rebuilt.getMetadataValue("k"));

        // Non-ArenaZone ArenaView fallback path
        ArenaView customView = new ArenaView() {
            @Override public String getId() { return "custom_view"; }
            @Override public ResourceLocation getProfileId() { return null; }
            @Override public String getDisplayName() { return "Custom View"; }
            @Override public ResourceLocation getDimensionId() { return dim; }
            @Override public int getCenterChunkX() { return 1; }
            @Override public int getCenterChunkZ() { return 2; }
            @Override public int getChunkRadius() { return 5; }
            @Override public int getChunkRadiusZ() { return 5; }
            @Override public ArenaShape getShape() { return ArenaShape.DIAMOND; }
            @Override public int getEnterRadiusBlocks() { return 80; }
            @Override public int getEnterRadiusBlocksZ() { return 80; }
            @Override public int getExitRadiusBlocks() { return 96; }
            @Override public int getExitRadiusBlocksZ() { return 96; }
            @Override public int getMinBlockY() { return -64; }
            @Override public int getMaxBlockY() { return 320; }
            @Override public int getVerticalExitBufferBlocks() { return 16; }
            @Override public boolean isManualLock() { return false; }
            @Override public ArenaVisuals getVisuals() { return ArenaVisuals.EMPTY; }
            @Override public Map<String, String> getMetadata() { return Map.of("src", "custom"); }
        };

        KubeArenaView wrappedCustom = KubeArenaView.wrap(customView);
        assertNull(wrappedCustom.unwrapZone());
        ArenaZone builtFromCustom = wrappedCustom.toBuilder().radius(7).build();
        assertEquals("custom_view", builtFromCustom.getId());
        assertEquals(ArenaShape.DIAMOND, builtFromCustom.getShape());
        assertEquals(7, builtFromCustom.getChunkRadius());
        assertEquals("custom", builtFromCustom.getMetadataValue("src"));
    }

    @Test
    void kubeStructureProfileViewIsNotARecordAndExposesCleanBeanGetters() {
        assertFalse(KubeStructureProfileView.class.isRecord(), "KubeStructureProfileView must not be a Java record");
        Set<String> zeroArgPublicMethodNames = java.util.Arrays.stream(KubeStructureProfileView.class.getMethods())
                .filter(m -> m.getParameterCount() == 0)
                .map(Method::getName)
                .collect(Collectors.toSet());
        for (String forbidden : Set.of("structureId", "displayName", "shape", "defaultMode", "visuals", "customChunkRadiusX", "customChunkRadiusZ")) {
            assertFalse(zeroArgPublicMethodNames.contains(forbidden),
                    "KubeStructureProfileView must not expose record-style zero-arg method '" + forbidden + "'");
        }

        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("cataclysm", "acropolis");
        com.eldodoron.scme.api.StructureProfileSpec spec = com.eldodoron.scme.api.StructureProfileSpec.builder(id)
                .displayName("Acropolis Override")
                .shape(ArenaShape.RECTANGLE)
                .customRadiusXZ(8, 5)
                .borderStyle(ArenaBorderStyle.HEX_SHIELD)
                .borderColor("#000000")
                .borderAlpha(0.03f)
                .build();
        KubeStructureProfileView view = KubeStructureProfileView.wrap(spec);
        assertNotNull(view);
        assertEquals(id, view.getStructureId());
        assertEquals("Acropolis Override", view.getDisplayName());
        assertEquals(ArenaShape.RECTANGLE, view.getShape());
        assertEquals(8, view.getCustomChunkRadiusX());
        assertEquals(5, view.getCustomChunkRadiusZ());
        assertEquals(ArenaBorderStyle.HEX_SHIELD, view.getBorderStyle());
        assertEquals("#000000", view.getBorderColor());
        assertEquals(0.03f, view.getBorderAlpha(), 0.0001f);
        assertEquals("Acropolis Override", view.toBuilder().build().displayName());
    }
}
