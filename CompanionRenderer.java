package comp.client;

import comp.CompanionEntity;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.Identifier;

public class CompanionRenderer extends BipedEntityRenderer<CompanionEntity, PlayerEntityModel<CompanionEntity>> {
    public CompanionRenderer(EntityRendererFactory.Context context) {
        super(context, new PlayerEntityModel<>(context.getPart(EntityModelLayers.PLAYER), false), 0.5f);
    }

    @Override
    public Identifier getTexture(CompanionEntity entity) {
        return Identifier.ofVanilla("textures/entity/player/wide/steve.png");
    }
}
