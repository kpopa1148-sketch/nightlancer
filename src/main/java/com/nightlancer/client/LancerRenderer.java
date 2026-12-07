package com.nightlancer.client;

import com.nightlancer.LancerEntity;
import com.nightlancer.NightLancerMod;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public class LancerRenderer extends BipedEntityRenderer<LancerEntity, BipedEntityModel<LancerEntity>> {
	private static final Identifier TEXTURE = new Identifier(NightLancerMod.MOD_ID, "textures/entity/lancer.png");

	public LancerRenderer(EntityRendererFactory.Context ctx) {
		super(ctx, new BipedEntityModel<>(ctx.getPart(EntityModelLayers.ZOMBIE)), 0.0f);
	}

	@Override
	public Identifier getTexture(LancerEntity entity) {
		return TEXTURE;
	}

	@Override
	public void render(LancerEntity entity, float yaw, float tickDelta, MatrixStack matrices,
					   VertexConsumerProvider vertexConsumers, int light) {
		// рука с копьём поднята для броска
		this.model.rightArmPose = BipedEntityModel.ArmPose.THROW_SPEAR;
		super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
	}

	/** Полупрозрачное тело — призрак. */
	@Override
	protected RenderLayer getRenderLayer(LancerEntity entity, boolean showBody, boolean translucent, boolean showOutline) {
		return showOutline ? RenderLayer.getOutline(TEXTURE) : RenderLayer.getEntityTranslucent(TEXTURE);
	}

	/** Светится в темноте, чтобы его было видно издалека. */
	@Override
	protected int getBlockLight(LancerEntity entity, BlockPos pos) {
		return 15;
	}
}
