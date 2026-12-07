package com.nightlancer;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;

/**
 * Полый Копейщик. Своего ИИ нет — всем управляет HauntManager.
 */
public class LancerEntity extends PathAwareEntity {

	public LancerEntity(EntityType<? extends LancerEntity> type, World world) {
		super(type, world);
		this.setPersistent();
		this.setInvulnerable(true);
		this.experiencePoints = 0;
		this.equipStack(EquipmentSlot.MAINHAND, new ItemStack(Items.TRIDENT));
		this.setEquipmentDropChance(EquipmentSlot.MAINHAND, 0.0f);
	}

	public static DefaultAttributeContainer.Builder createLancerAttributes() {
		return MobEntity.createMobAttributes()
			.add(EntityAttributes.GENERIC_MAX_HEALTH, 200.0)
			.add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.3)
			.add(EntityAttributes.GENERIC_FOLLOW_RANGE, 64.0);
	}

	@Override
	public void tick() {
		super.tick();
		if (this.getWorld().isClient) {
			return;
		}
		// "сирота" после перезапуска сервера — убираем
		if (this.age > 40 && !HauntManager.isTracked(this.getUuid())) {
			this.discard();
			return;
		}
		ServerWorld sw = (ServerWorld) this.getWorld();
		if (this.age % 4 == 0) {
			sw.spawnParticles(ParticleTypes.SOUL, getX(), getY() + 1.0, getZ(), 1, 0.25, 0.6, 0.25, 0.01);
		}
		if (this.age % 10 == 0) {
			sw.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getEyeY(), getZ(), 2, 0.15, 0.1, 0.15, 0.0);
		}
	}

	@Override
	public boolean isPushable() {
		return false;
	}

	@Override
	public boolean isFireImmune() {
		return true;
	}

	@Override
	public boolean canHaveStatusEffect(StatusEffectInstance effect) {
		return false;
	}
}
