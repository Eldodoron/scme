package com.eldodoron.scme.datapack;

import com.eldodoron.scme.Scme;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jetbrains.annotations.Nullable;

/**
 * Dynamic registry tag keys recognized by SCME for boss structure and boss entity discovery.
 */
public final class ScmeTags {

    public static final TagKey<Structure> SCME_BOSS_STRUCTURES = TagKey.create(
            Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(Scme.MODID, "boss_structures")
    );

    public static final TagKey<Structure> COMMON_BOSS_STRUCTURES = TagKey.create(
            Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath("c", "boss_structures")
    );

    public static final TagKey<Structure> MINECRAFT_BOSS_STRUCTURES = TagKey.create(
            Registries.STRUCTURE,
            ResourceLocation.withDefaultNamespace("boss_structures")
    );

    public static final TagKey<EntityType<?>> SCME_BOSS_ENTITIES = TagKey.create(
            Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(Scme.MODID, "boss_entities")
    );

    private ScmeTags() {
    }

    /**
     * Returns {@code true} if {@code holder} belongs to any recognized boss structure tag
     * ({@code #scme:boss_structures}, {@code #c:boss_structures}, or {@code #minecraft:boss_structures}).
     */
    public static boolean isBossStructureTagged(@Nullable Holder<Structure> holder) {
        if (holder == null) {
            return false;
        }
        return holder.is(SCME_BOSS_STRUCTURES)
                || holder.is(COMMON_BOSS_STRUCTURES)
                || holder.is(MINECRAFT_BOSS_STRUCTURES);
    }

    /**
     * Resolves {@code structure} in {@code structureRegistry} and checks whether it matches
     * any recognized boss structure tag.
     */
    public static boolean isBossStructureTagged(
            @Nullable Registry<Structure> structureRegistry,
            @Nullable Structure structure
    ) {
        if (structureRegistry == null || structure == null) {
            return false;
        }
        return structureRegistry.getResourceKey(structure)
                .flatMap(structureRegistry::getHolder)
                .map(ScmeTags::isBossStructureTagged)
                .orElse(false);
    }

    /**
     * Returns {@code true} if {@code entityType} belongs to {@code #scme:boss_entities}.
     */
    public static boolean isBossEntityTagged(@Nullable EntityType<?> entityType) {
        return entityType != null && entityType.is(SCME_BOSS_ENTITIES);
    }
}
