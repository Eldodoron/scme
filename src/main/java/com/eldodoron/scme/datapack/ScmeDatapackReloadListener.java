package com.eldodoron.scme.datapack;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.core.ArenaZone;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Live-reloadable datapack JSON loader for SCME structure profiles
 * ({@code data/<namespace>/scme_structure_profiles/<id>.json}) and static coordinate arenas
 * ({@code data/<namespace>/scme_arenas/<id>.json}).
 * <p>
 * Registered via {@link AddReloadListenerEvent} (NOT {@code DataPackRegistryEvent.NewRegistry})
 * so changes apply immediately on {@code /reload} and fire {@code ScmeReloadEvent} on the
 * main server thread after JSON parsing completes.
 */
public final class ScmeDatapackReloadListener {

    public static final String STRUCTURE_PROFILES_DIRECTORY = "scme_structure_profiles";
    public static final String STATIC_ARENAS_DIRECTORY = "scme_arenas";

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private volatile Map<ResourceLocation, StructureProfileSpec> stagedProfiles = Map.of();

    private ScmeDatapackReloadListener() {
    }

    /**
     * Registers both datapack JSON reload listeners in deterministic order
     * (structure profiles first, then static arenas + {@code ScmeReloadEvent} commit).
     */
    public static void register(AddReloadListenerEvent event) {
        ScmeDatapackReloadListener coordinator = new ScmeDatapackReloadListener();
        event.addListener(coordinator.new StructureProfilesListener());
        event.addListener(coordinator.new StaticArenasListener());
    }

    /**
     * Parses a single {@code scme_structure_profiles/<id>.json} entry using
     * {@link StructureProfileSpec#CODEC}, inferring {@code structure_id} from {@code fileId}
     * if omitted in the JSON.
     */
    public static Optional<StructureProfileSpec> parseStructureProfile(
            ResourceLocation fileId,
            @Nullable JsonElement json
    ) {
        if (fileId == null || json == null || !json.isJsonObject()) {
            return Optional.empty();
        }
        DataResult<StructureProfileSpec> result = StructureProfileSpec.CODEC.parse(JsonOps.INSTANCE, json);
        Optional<StructureProfileSpec> parsed = result.resultOrPartial(
                err -> Scme.LOGGER.warn("[SCME] Failed to parse structure profile datapack '{}': {}", fileId, err)
        );
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        StructureProfileSpec spec = parsed.get();
        if (spec.hasPlaceholderStructureId()) {
            spec = spec.withStructureId(fileId);
        }
        return Optional.of(spec);
    }

    /**
     * Parses a single {@code scme_arenas/<id>.json} entry using {@link ArenaZone#CODEC},
     * inferring {@code id} (and {@code display_name} / {@code profile_id}) from {@code fileId}
     * if omitted in the JSON, and always forcing {@code manualLock = false}.
     */
    public static Optional<ArenaZone> parseStaticArena(
            ResourceLocation fileId,
            @Nullable JsonElement json
    ) {
        if (fileId == null || json == null || !json.isJsonObject()) {
            return Optional.empty();
        }
        DataResult<ArenaZone> result = ArenaZone.CODEC.parse(JsonOps.INSTANCE, json);
        Optional<ArenaZone> parsed = result.resultOrPartial(
                err -> Scme.LOGGER.warn("[SCME] Failed to parse static arena datapack '{}': {}", fileId, err)
        );
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        ArenaZone zone = parsed.get();
        boolean needsId = zone.id() == null || zone.id().isBlank();
        String resolvedId = needsId ? fileId.toString() : zone.id();
        String resolvedDisplayName = (zone.displayName() == null || zone.displayName().isBlank())
                ? resolvedId
                : zone.displayName();
        ResourceLocation resolvedProfileId = zone.profileId() != null
                ? zone.profileId()
                : fileId;

        if (needsId || !resolvedDisplayName.equals(zone.displayName()) || !resolvedProfileId.equals(zone.profileId()) || zone.manualLock()) {
            zone = new ArenaZone(
                    resolvedId,
                    resolvedDisplayName,
                    zone.dimensionId(),
                    zone.centerChunkX(),
                    zone.centerChunkZ(),
                    zone.chunkRadius(),
                    zone.chunkRadiusZ(),
                    zone.shape(),
                    zone.enterRadiusBlocks(),
                    zone.enterRadiusBlocksZ(),
                    zone.exitRadiusBlocks(),
                    zone.exitRadiusBlocksZ(),
                    zone.minBlockY(),
                    zone.maxBlockY(),
                    zone.verticalExitBufferBlocks(),
                    false,
                    resolvedProfileId,
                    zone.visuals(),
                    zone.metadata()
            );
        }
        return Optional.of(zone);
    }

    /**
     * Parses raw datapack JSON maps and invokes {@link ScmeApi#fireReloadEventAndApply}
     * to commit reload-scoped profiles, modes, and static arenas atomically.
     */
    public static void applyDatapackMaps(
            @Nullable Map<ResourceLocation, JsonElement> rawProfiles,
            @Nullable Map<ResourceLocation, JsonElement> rawArenas
    ) {
        Map<ResourceLocation, StructureProfileSpec> parsedProfiles = new LinkedHashMap<>();
        if (rawProfiles != null) {
            for (Map.Entry<ResourceLocation, JsonElement> entry : rawProfiles.entrySet()) {
                parseStructureProfile(entry.getKey(), entry.getValue())
                        .ifPresent(spec -> parsedProfiles.put(spec.structureId(), spec));
            }
        }

        Map<String, ArenaZone> parsedArenas = new LinkedHashMap<>();
        if (rawArenas != null) {
            for (Map.Entry<ResourceLocation, JsonElement> entry : rawArenas.entrySet()) {
                parseStaticArena(entry.getKey(), entry.getValue())
                        .ifPresent(zone -> parsedArenas.put(zone.id(), zone));
            }
        }

        ScmeApi.fireReloadEventAndApply(parsedProfiles, parsedArenas, null, null);
    }

    private final class StructureProfilesListener extends SimpleJsonResourceReloadListener {

        private StructureProfilesListener() {
            super(GSON, STRUCTURE_PROFILES_DIRECTORY);
        }

        @Override
        protected void apply(
                Map<ResourceLocation, JsonElement> objects,
                ResourceManager resourceManager,
                ProfilerFiller profiler
        ) {
            Map<ResourceLocation, StructureProfileSpec> parsed = new LinkedHashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> entry : objects.entrySet()) {
                parseStructureProfile(entry.getKey(), entry.getValue())
                        .ifPresent(spec -> parsed.put(spec.structureId(), spec));
            }
            stagedProfiles = parsed;
            if (!parsed.isEmpty()) {
                Scme.LOGGER.info("[SCME] Loaded {} datapack structure profile(s).", parsed.size());
            }
        }
    }

    private final class StaticArenasListener extends SimpleJsonResourceReloadListener {

        private StaticArenasListener() {
            super(GSON, STATIC_ARENAS_DIRECTORY);
        }

        @Override
        protected void apply(
                Map<ResourceLocation, JsonElement> objects,
                ResourceManager resourceManager,
                ProfilerFiller profiler
        ) {
            Map<String, ArenaZone> parsedArenas = new LinkedHashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> entry : objects.entrySet()) {
                parseStaticArena(entry.getKey(), entry.getValue())
                        .ifPresent(zone -> parsedArenas.put(zone.id(), zone));
            }
            Map<ResourceLocation, StructureProfileSpec> profiles = stagedProfiles;
            ScmeApi.fireReloadEventAndApply(profiles, parsedArenas, null, null);
            if (!parsedArenas.isEmpty()) {
                Scme.LOGGER.info("[SCME] Loaded {} datapack static arena(s).", parsedArenas.size());
            }
        }
    }
}
