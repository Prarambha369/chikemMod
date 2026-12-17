package mr.bashyal.chikemmod.client;

import com.mojang.blaze3d.platform.InputConstants;
import mr.bashyal.chikemmod.ChikemMod;
import mr.bashyal.chikemmod.entity.MountableChickenEntity;
import mr.bashyal.chikemmod.network.DashRequestC2SPayload;
import mr.bashyal.chikemmod.registry.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.chicken.Chicken;

/**
 * Client-side initializer for ChickenMod.
 * Handles entity renderers, key bindings, and client events.
 */
public class ChickenmodClient implements ClientModInitializer {
    private static final KeyMapping.Category DASH_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("chikem-mod", "keybindings"));

    private static KeyMapping dashKey;
    private static boolean initialized;

    /**
     * Initializes client-side features: renderers and other client-side setup.
     */
    @Override
    public void onInitializeClient() {
        if (initialized) {
            ChikemMod.LOGGER.warn("ChickenmodClient already initialized; skipping duplicate registration");
            return;
        }
        initialized = true;

        dashKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.chikem-mod.dash",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_J,
                DASH_CATEGORY
        ));

        // Register mountable chicken renderer. Minecraft 26.4 moved entity renderers from
        // Fabric's EntityRendererRegistry into the BuiltInClientRegistries.ENTITY_RENDERER
        // registry, keyed by the entity type's id (same mechanism vanilla uses).
        registerMountableChickenRenderer();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || !dashKey.consumeClick()) {
                return;
            }

            Entity vehicle = client.player.getVehicle();
            if (vehicle instanceof MountableChickenEntity) {
                ClientPlayNetworking.send(DashRequestC2SPayload.INSTANCE);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static void registerMountableChickenRenderer() {
        Identifier entityId = BuiltInRegistries.ENTITY_TYPE.getKey(ModEntities.MOUNTABLE_CHICKEN);
        ResourceKey<EntityRendererProvider<?>> key =
                ResourceKey.create(ClientRegistries.ENTITY_RENDERER, entityId);
        Registry.register(BuiltInClientRegistries.ENTITY_RENDERER, key,
                (EntityRendererProvider<Chicken>) MountableChickenRenderer::new);
    }
}
