package com.nightlancer;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class ModEntities {
	public static final EntityType<LancerEntity> LANCER = Registry.register(
		Registries.ENTITY_TYPE,
		new Identifier(NightLancerMod.MOD_ID, "lancer"),
		EntityType.Builder.create(LancerEntity::new, SpawnGroup.MONSTER)
			.setDimensions(0.6f, 1.95f)
			.maxTrackingRange(10)
			.build("lancer")
	);

	public static void register() {
		FabricDefaultAttributeRegistry.register(LANCER, LancerEntity.createLancerAttributes());
	}

	private ModEntities() {}
}
