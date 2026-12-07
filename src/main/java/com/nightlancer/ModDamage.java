package com.nightlancer;

import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageType;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

public final class ModDamage {
	public static final RegistryKey<DamageType> LANCER_SPEAR =
		RegistryKey.of(RegistryKeys.DAMAGE_TYPE, new Identifier(NightLancerMod.MOD_ID, "lancer_spear"));

	/** Урон, который не блокируют ни броня, ни тотем, ни эффекты. */
	public static DamageSource spear(ServerWorld world, Entity attacker) {
		RegistryEntry<DamageType> type = world.getRegistryManager().get(RegistryKeys.DAMAGE_TYPE).entryOf(LANCER_SPEAR);
		return new DamageSource(type, attacker);
	}

	private ModDamage() {}
}
