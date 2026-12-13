package comp.client;

import comp.CompanionsMod;
import comp.Payloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public class CompanionsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(CompanionsMod.COMPANION, CompanionRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenMenu.ID, (payload, context) ->
                context.client().setScreen(new MenuScreen(payload.entityId())));
    }
}
