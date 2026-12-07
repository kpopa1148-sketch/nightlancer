package com.nightlancer;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Вся логика "охоты":
 *  1. игрок поспал в доме  -> получает метку
 *  2. WAITING   : ждём (по умолчанию — следующую ночь + 45..90 сек)
 *  3. CALLING   : Копейщик появляется вдалеке, зовёт, отступает, если подойти, и подкрадывается, если стоять
 *  4. ABDUCTION : он оказывается рядом, мир темнеет
 *  5. LAIR      : игрока переносит в логово под землёй, где Копейщик его убивает
 */
public final class HauntManager {
	public static final String TAG = "nightlancer_marked";

	// ===== НАСТРОЙКИ =====
	private static final boolean ONLY_AT_NIGHT = true;   // приходить только ночью
	private static final int DELAY_MIN = 20 * 45;        // задержка после пробуждения (тики)
	private static final int DELAY_MAX = 20 * 90;
	private static final int MAX_BLINKS = 6;             // сколько раз он "мигнёт", прежде чем схватить

	private enum Phase { WAITING, CALLING, ABDUCTION, LAIR }

	private static final class Haunt {
		Phase phase = Phase.WAITING;
		int timer;
		int sinceBlink;
		int blinks;
		int strikeAt = -1;
		boolean force;
		UUID lancer;
		Vec3d heading = new Vec3d(1, 0, 0);
		Vec3d origin;
		RegistryKey<World> originWorld;
	}

	private static final Map<UUID, Haunt> HAUNTS = new HashMap<>();
	private static final Random RNG = new Random();

	private static final String[] CALLS = {
		"Иди ко мне…",
		"Я вижу свет в твоём окне.",
		"Не бойся. Подойди ближе.",
		"Там, за холмом, тебя ждут.",
		"Следуй за мной…",
		"Здесь так тихо… пойдём со мной."
	};

	// ===== РЕГИСТРАЦИЯ =====
	public static void init() {
		// Поспал в "доме" -> метка
		EntitySleepEvents.START_SLEEPING.register((entity, pos) -> {
			if (entity instanceof ServerPlayerEntity p
				&& p.interactionManager.getGameMode().isSurvivalLike()
				&& isInsideHouse(p.getServerWorld(), pos)) {
				p.addCommandTag(TAG);
			}
		});

		ServerTickEvents.END_SERVER_TICK.register(HauntManager::tick);

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayerEntity p) {
				end(p, true);
			}
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> end(handler.player, false));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> HAUNTS.clear());

		// /lancer haunt  — запустить сразу (для теста), /lancer cancel — отменить
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
			dispatcher.register(CommandManager.literal("lancer")
				.requires(src -> src.hasPermissionLevel(2))
				.then(CommandManager.literal("haunt").executes(ctx -> {
					ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
					boolean ok = forceStart(p);
					ctx.getSource().sendFeedback(() -> Text.literal(ok ? "Он уже идёт за тобой…" : "Работает только в Верхнем мире."), false);
					return ok ? 1 : 0;
				}))
				.then(CommandManager.literal("cancel").executes(ctx -> {
					ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
					end(p, false);
					ctx.getSource().sendFeedback(() -> Text.literal("Охота отменена."), false);
					return 1;
				}))));
	}

	public static boolean isTracked(UUID lancerId) {
		for (Haunt h : HAUNTS.values()) {
			if (lancerId.equals(h.lancer)) return true;
		}
		return false;
	}

	public static boolean forceStart(ServerPlayerEntity p) {
		if (p.getServerWorld().getRegistryKey() != World.OVERWORLD) return false;
		end(p, false);
		Haunt h = new Haunt();
		h.force = true;
		h.timer = 40;
		HAUNTS.put(p.getUuid(), h);
		return true;
	}

	// ===== ПРОВЕРКА "ДОМА" =====
	/** Над кроватью есть крыша и минимум в 6 из 8 направлений в радиусе 7 блоков есть стена. */
	private static boolean isInsideHouse(ServerWorld w, BlockPos bed) {
		if (w.getTopY(Heightmap.Type.MOTION_BLOCKING, bed.getX(), bed.getZ()) <= bed.getY() + 1) {
			return false; // над головой открытое небо
		}
		int walls = 0;
		for (int i = 0; i < 8; i++) {
			double a = i * Math.PI / 4.0;
			boolean hit = false;
			for (int d = 1; d <= 7 && !hit; d++) {
				BlockPos p = BlockPos.ofFloored(bed.getX() + 0.5 + Math.cos(a) * d, bed.getY() + 1, bed.getZ() + 0.5 + Math.sin(a) * d);
				hit = !w.getBlockState(p).getCollisionShape(w, p).isEmpty();
			}
			if (hit) walls++;
		}
		return walls >= 6;
	}

	// ===== ГЛАВНЫЙ ЦИКЛ =====
	private static void tick(MinecraftServer server) {
		for (ServerPlayerEntity p : new ArrayList<>(server.getPlayerManager().getPlayerList())) {
			if (!p.isAlive()) {
				if (HAUNTS.containsKey(p.getUuid())) end(p, true);
				continue;
			}
			Haunt h = HAUNTS.get(p.getUuid());
			if (h == null) {
				if (!p.getCommandTags().contains(TAG)) continue;
				h = new Haunt();
				h.timer = DELAY_MIN + RNG.nextInt(DELAY_MAX - DELAY_MIN);
				HAUNTS.put(p.getUuid(), h);
			}
			switch (h.phase) {
				case WAITING -> tickWaiting(p, h);
				case CALLING -> tickCalling(p, h);
				case ABDUCTION -> tickAbduction(p, h);
				case LAIR -> tickLair(p, h);
			}
		}
	}

	private static void tickWaiting(ServerPlayerEntity p, Haunt h) {
		ServerWorld w = p.getServerWorld();
		if (p.isSleeping()) return; // отсчёт начинается после пробуждения
		if (!h.force) {
			if (w.getRegistryKey() != World.OVERWORLD) return;
			if (!p.interactionManager.getGameMode().isSurvivalLike()) return;
			if (ONLY_AT_NIGHT && !isNight(w)) return;
		}
		if (--h.timer > 0) return;

		if (!spawnLancer(p, h)) {
			h.timer = 100; // не нашлось места — попробуем позже
			return;
		}
		h.phase = Phase.CALLING;
		h.timer = 0;
		h.sinceBlink = 0;
		h.blinks = 0;
		h.origin = p.getPos();
		h.originWorld = w.getRegistryKey();

		LancerEntity e = lancer(p.getServer(), h);
		if (e != null) {
			lookAt(p, e);
			effect(p, StatusEffects.DARKNESS, 80, 0);
		}
		sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_ENDERMAN_STARE, 1.0f, 0.5f);
	}

	private static void tickCalling(ServerPlayerEntity p, Haunt h) {
		ServerWorld w = p.getServerWorld();
		LancerEntity e = lancer(p.getServer(), h);
		if (e == null || w.getRegistryKey() != World.OVERWORLD) {
			restart(p, h, 200);
			return;
		}
		h.timer++;
		h.sinceBlink++;
		face(e, p.getPos());

		// "зов": замедление, тьма, сердцебиение, голос
		if (h.timer % 20 == 0) effect(p, StatusEffects.SLOWNESS, 60, 0);
		if (h.timer % 400 == 100) effect(p, StatusEffects.DARKNESS, 120, 0);
		if (h.timer % 90 == 0) sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1.0f, 0.7f);
		if (h.timer % 150 == 60) sound(w, e.getX(), e.getY(), e.getZ(), SoundEvents.ENTITY_PHANTOM_AMBIENT, 1.2f, 0.5f);
		if (h.timer % 120 == 30) say(p, CALLS[(h.timer / 120) % CALLS.length]);

		double d = e.distanceTo(p);

		if (d > 40) { // убежал слишком далеко — он снова рядом
			blinkTo(w, e, p, p.getPos().add(h.heading.multiply(18)));
			return;
		}
		if (d <= 4.5 || h.blinks >= MAX_BLINKS) {
			startAbduction(p, e, h);
			return;
		}
		if (d < 7.0) { // подошёл — он отступает дальше, заманивая
			h.blinks++;
			h.sinceBlink = 0;
			Vec3d dir = rotate(h.heading, (RNG.nextDouble() - 0.5) * 0.9);
			blinkTo(w, e, p, p.getPos().add(dir.multiply(15 + RNG.nextInt(6))));
		} else if (h.sinceBlink > 240) { // стоишь на месте — он подкрадывается
			h.blinks++;
			h.sinceBlink = 0;
			Vec3d away = new Vec3d(e.getX() - p.getX(), 0, e.getZ() - p.getZ()).normalize();
			double nd = Math.max(d - 6.0, 3.5);
			blinkTo(w, e, p, p.getPos().add(away.multiply(nd)));
		}
	}

	private static void startAbduction(ServerPlayerEntity p, LancerEntity e, Haunt h) {
		ServerWorld w = p.getServerWorld();
		h.phase = Phase.ABDUCTION;
		h.timer = 0;
		Vec3d away = new Vec3d(e.getX() - p.getX(), 0, e.getZ() - p.getZ());
		if (away.lengthSquared() < 0.01) away = h.heading;
		away = away.normalize();
		blinkTo(w, e, p, p.getPos().add(away.multiply(2.3)));
		face(e, p.getPos());
		lookAt(p, e);
		say(p, "Пойдём. Тебя уже ждут.");
		sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_ELDER_GUARDIAN_CURSE, 1.0f, 0.6f);
	}

	private static void tickAbduction(ServerPlayerEntity p, Haunt h) {
		LancerEntity e = lancer(p.getServer(), h);
		if (e == null) {
			restart(p, h, 200);
			return;
		}
		ServerWorld w = p.getServerWorld();
		h.timer++;
		face(e, p.getPos());
		if (h.timer % 5 == 1) effect(p, StatusEffects.SLOWNESS, 20, 6); // не двинуться
		if (h.timer == 10) effect(p, StatusEffects.DARKNESS, 100, 0);
		if (h.timer == 20) sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1.5f, 0.6f);
		if (h.timer == 35) effect(p, StatusEffects.BLINDNESS, 60, 0);
		if (h.timer >= 60) goToLair(p, e, h);
	}

	private static void goToLair(ServerPlayerEntity p, LancerEntity e, Haunt h) {
		ServerWorld w = p.getServerWorld();
		BlockPos c = LairBuilder.pickCenter(w, p.getBlockPos(), h.heading);
		LairBuilder.build(w, c);

		p.teleport(w, c.getX() + 0.5, c.getY() + 1.0, c.getZ() + 6.5, 180f, 0f); // лицом на север, к помосту
		e.refreshPositionAndAngles(c.getX() + 0.5, c.getY() + 2.0, c.getZ() - 5.5, 0f, 0f);

		h.phase = Phase.LAIR;
		h.timer = 0;
		h.strikeAt = -1;
	}

	private static void tickLair(ServerPlayerEntity p, Haunt h) {
		ServerWorld w = p.getServerWorld();
		LancerEntity e = lancer(p.getServer(), h);
		h.timer++;
		if (e == null) {
			strike(p, null, h);
			return;
		}
		face(e, p.getPos());
		if (h.timer % 5 == 0) effect(p, StatusEffects.SLOWNESS, 20, 2);
		if (h.timer % 100 == 0) sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1.2f, 0.7f);

		if (h.timer == 20) say(p, "Добро пожаловать в моё логово.");
		if (h.timer == 60) say(p, "Ты построил хороший дом. Тёплый. Уютный. А я смотрел в твоё окно.");
		if (h.timer == 105) say(p, "Все, кто засыпает в своих стенах, рано или поздно приходят сюда.");

		if (h.strikeAt >= 0) {
			if (h.timer >= h.strikeAt) strike(p, e, h);
			return;
		}

		double d = e.distanceTo(p);
		if (h.timer >= 100 && h.timer % 30 == 0) {
			if (d <= 2.8) {
				h.strikeAt = h.timer + 30;
				effect(p, StatusEffects.DARKNESS, 60, 0);
				effect(p, StatusEffects.SLOWNESS, 40, 6);
				say(p, "Спи.");
				sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_ELDER_GUARDIAN_CURSE, 1.2f, 0.5f);
			} else {
				Vec3d away = new Vec3d(e.getX() - p.getX(), 0, e.getZ() - p.getZ()).normalize();
				double nd = Math.max(d * 0.55, 2.2);
				Vec3d to = p.getPos().add(away.multiply(nd));
				puff(w, e);
				sound(w, e.getX(), e.getY(), e.getZ(), SoundEvents.ENTITY_ENDERMAN_TELEPORT, 0.9f, 0.5f);
				e.refreshPositionAndAngles(to.x, p.getY(), to.z, e.getYaw(), 0f);
				puff(w, e);
			}
		}
		if (h.timer > 20 * 50) strike(p, e, h); // страховка: не затягиваем вечно
	}

	private static void strike(ServerPlayerEntity p, LancerEntity e, Haunt h) {
		ServerWorld w = p.getServerWorld();
		sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_TRIDENT_HIT, 1.5f, 0.6f);
		sound(w, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, 1.5f, 0.5f);
		w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, p.getX(), p.getY() + 1, p.getZ(), 60, 0.4, 0.8, 0.4, 0.08);
		w.spawnParticles(ParticleTypes.CRIT, p.getX(), p.getY() + 1, p.getZ(), 40, 0.4, 0.8, 0.4, 0.3);

		if (!p.interactionManager.getGameMode().isSurvivalLike()) {
			// креатив/наблюдатель: не убиваем, возвращаем назад (удобно для тестов)
			returnHome(p, h);
			end(p, false);
			return;
		}
		p.damage(ModDamage.spear(w, e), 1_000_000f);
		if (p.isAlive()) p.kill();
		// дальше всё чистит AFTER_DEATH -> end()
	}

	// ===== ВСПОМОГАТЕЛЬНОЕ =====
	private static void end(ServerPlayerEntity p, boolean removeTag) {
		Haunt h = HAUNTS.remove(p.getUuid());
		if (h != null) discardLancer(p.getServer(), h);
		if (removeTag) p.removeCommandTag(TAG);
	}

	private static void restart(ServerPlayerEntity p, Haunt h, int delay) {
		discardLancer(p.getServer(), h);
		h.lancer = null;
		h.phase = Phase.WAITING;
		h.timer = delay;
		h.blinks = 0;
		h.sinceBlink = 0;
	}

	private static void returnHome(ServerPlayerEntity p, Haunt h) {
		if (h.origin == null || h.originWorld == null) return;
		ServerWorld ow = p.getServer().getWorld(h.originWorld);
		if (ow != null) {
			p.teleport(ow, h.origin.x, h.origin.y, h.origin.z, p.getYaw(), p.getPitch());
		}
	}

	private static void discardLancer(MinecraftServer server, Haunt h) {
		if (h.lancer == null || server == null) return;
		for (ServerWorld w : server.getWorlds()) {
			Entity e = w.getEntity(h.lancer);
			if (e != null) e.discard();
		}
	}

	private static LancerEntity lancer(MinecraftServer server, Haunt h) {
		if (h.lancer == null) return null;
		Entity ent = server.getOverworld().getEntity(h.lancer);
		return (ent instanceof LancerEntity le && le.isAlive()) ? le : null;
	}

	private static boolean spawnLancer(ServerPlayerEntity p, Haunt h) {
		ServerWorld w = p.getServerWorld();
		for (int i = 0; i < 16; i++) {
			double a = RNG.nextDouble() * Math.PI * 2;
			double dist = 16 + RNG.nextInt(7);
			int x = MathHelper.floor(p.getX() + Math.cos(a) * dist);
			int z = MathHelper.floor(p.getZ() + Math.sin(a) * dist);
			BlockPos stand = findStand(w, x, z, p.getBlockY());
			if (stand == null) continue;

			LancerEntity e = ModEntities.LANCER.create(w);
			if (e == null) return false;
			e.refreshPositionAndAngles(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0f, 0f);
			face(e, p.getPos());
			w.spawnEntity(e);
			h.lancer = e.getUuid();
			h.heading = new Vec3d(Math.cos(a), 0, Math.sin(a));
			return true;
		}
		return false;
	}

	/** Ищет ближайшее по высоте место, где можно стоять (твёрдый пол, 2 блока воздуха). */
	private static BlockPos findStand(ServerWorld w, int x, int z, int aroundY) {
		if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return null;
		for (int i = 0; i <= 24; i++) {
			for (int s = -1; s <= 1; s += 2) {
				int y = aroundY + s * i;
				if (y <= w.getBottomY() + 1 || y >= w.getTopY() - 2) continue;
				BlockPos feet = new BlockPos(x, y, z);
				if (w.getBlockState(feet).getCollisionShape(w, feet).isEmpty()
					&& w.getBlockState(feet.up()).getCollisionShape(w, feet.up()).isEmpty()
					&& w.getFluidState(feet).isEmpty()
					&& w.getBlockState(feet.down()).isSolidBlock(w, feet.down())) {
					return feet;
				}
			}
		}
		return null;
	}

	private static void blinkTo(ServerWorld w, LancerEntity e, ServerPlayerEntity p, Vec3d to) {
		BlockPos stand = findStand(w, MathHelper.floor(to.x), MathHelper.floor(to.z), p.getBlockY());
		if (stand == null) return;
		puff(w, e);
		sound(w, e.getX(), e.getY(), e.getZ(), SoundEvents.ENTITY_ENDERMAN_TELEPORT, 0.8f, 0.5f);
		e.refreshPositionAfterTeleport(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
		face(e, p.getPos());
		puff(w, e);
	}

	private static void puff(ServerWorld w, LancerEntity e) {
		w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, e.getX(), e.getY() + 1, e.getZ(), 25, 0.3, 0.8, 0.3, 0.02);
		w.spawnParticles(ParticleTypes.LARGE_SMOKE, e.getX(), e.getY() + 1, e.getZ(), 12, 0.3, 0.8, 0.3, 0.01);
	}

	private static void face(LancerEntity e, Vec3d target) {
		double dx = target.x - e.getX();
		double dz = target.z - e.getZ();
		float yaw = (float) (MathHelper.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
		e.setYaw(yaw);
		e.setHeadYaw(yaw);
		e.setBodyYaw(yaw);
	}

	/** Рывком разворачивает камеру игрока к Копейщику. */
	private static void lookAt(ServerPlayerEntity p, LancerEntity e) {
		Vec3d d = e.getEyePos().subtract(p.getEyePos());
		float yaw = (float) (MathHelper.atan2(d.z, d.x) * (180.0 / Math.PI)) - 90.0f;
		float pitch = (float) -(MathHelper.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * (180.0 / Math.PI));
		p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), yaw, pitch);
	}

	private static Vec3d rotate(Vec3d v, double ang) {
		double c = Math.cos(ang), s = Math.sin(ang);
		return new Vec3d(v.x * c - v.z * s, 0, v.x * s + v.z * c);
	}

	private static boolean isNight(ServerWorld w) {
		long t = w.getTimeOfDay() % 24000L;
		return t >= 13000L && t <= 23000L;
	}

	private static void effect(ServerPlayerEntity p, StatusEffect eff, int duration, int amp) {
		p.addStatusEffect(new StatusEffectInstance(eff, duration, amp, false, false, false));
	}

	private static void sound(ServerWorld w, double x, double y, double z, SoundEvent s, float vol, float pitch) {
		w.playSound(null, x, y, z, s, SoundCategory.HOSTILE, vol, pitch);
	}

	private static void say(ServerPlayerEntity p, String msg) {
		p.sendMessage(Text.literal("<Полый Копейщик> ").formatted(Formatting.DARK_AQUA)
			.append(Text.literal(msg).formatted(Formatting.GRAY, Formatting.ITALIC)), false);
	}

	private HauntManager() {}
}
