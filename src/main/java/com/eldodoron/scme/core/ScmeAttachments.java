package com.eldodoron.scme.core;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.api.BoundArenaSpec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * NeoForge Data Attachments registered by SCME.
 */
public final class ScmeAttachments {

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, Scme.MODID);

    /**
     * Persistent entity-bound arena attachment serialized via {@link BoundArenaSpec#CODEC}
     * so {@code .persistent(true)} arenas survive chunk unloads and re-attach cleanly on reload.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<BoundArenaSpec>> BOUND_ARENA =
            ATTACHMENT_TYPES.register("bound_arena", () ->
                    AttachmentType.builder(() -> BoundArenaSpec.EMPTY_SENTINEL)
                            .serialize(BoundArenaSpec.CODEC)
                            .build()
            );

    private ScmeAttachments() {
    }

    public static void register(IEventBus modEventBus) {
        ATTACHMENT_TYPES.register(modEventBus);
    }
}
