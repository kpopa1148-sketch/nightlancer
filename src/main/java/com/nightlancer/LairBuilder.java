package com.nightlancer;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.SkullBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

/**
 * Строит логово глубоко под землёй: зал 15x15x7, колонны, душевые фонари, помост с костром душ.
 * Центр логова = центр пола (c.y — это блок пола).
 */
public final class LairBuilder {
	private static final int R = 7; // половина внутренней ширины
	private static final int H = 7; // внутренняя высота
	private static final int FLAGS = Block.NOTIFY_LISTENERS;

	public static BlockPos pickCenter(ServerWorld w, BlockPos from, Vec3d heading) {
		int y0 = w.getBottomY() + 24; // в обычном мире это y = -40
		double base = Math.atan2(heading.z, heading.x);
		for (int i = 0; i < 8; i++) {
			double a = base + i * Math.PI / 4.0;
			BlockPos c = new BlockPos(from.getX() + (int) (Math.cos(a) * 220), y0, from.getZ() + (int) (Math.sin(a) * 220));
			if (w.getWorldBorder().contains(c)) {
				return c;
			}
		}
		return new BlockPos(from.getX(), y0, from.getZ());
	}

	public static void build(ServerWorld w, BlockPos c) {
		Random rng = new Random(c.asLong());
		int cx = c.getX(), cz = c.getZ(), y0 = c.getY();
		BlockPos.Mutable m = new BlockPos.Mutable();

		BlockState air = Blocks.AIR.getDefaultState();
		BlockState shell = Blocks.BLACKSTONE.getDefaultState();
		BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState();
		BlockState cracked = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.getDefaultState();

		// оболочка
		for (int x = -R - 1; x <= R + 1; x++)
			for (int z = -R - 1; z <= R + 1; z++)
				for (int y = 0; y <= H + 1; y++)
					set(w, m, cx + x, y0 + y, cz + z, shell);

		// внутренний объём
		for (int x = -R; x <= R; x++)
			for (int z = -R; z <= R; z++)
				for (int y = 1; y <= H; y++)
					set(w, m, cx + x, y0 + y, cz + z, air);

		// пол
		for (int x = -R; x <= R; x++)
			for (int z = -R; z <= R; z++)
				set(w, m, cx + x, y0, cz + z, rng.nextInt(5) == 0 ? cracked : brick);

		// колонны
		for (int sx = -1; sx <= 1; sx += 2) {
			for (int sz = -1; sz <= 1; sz += 2) {
				for (int y = 1; y <= H; y++) {
					BlockState s = (y == H || y == 1) ? Blocks.CHISELED_POLISHED_BLACKSTONE.getDefaultState() : brick;
					set(w, m, cx + 4 * sx, y0 + y, cz + 4 * sz, s);
				}
				// подвесные душевые фонари в углах
				set(w, m, cx + 6 * sx, y0 + H, cz + 6 * sz, Blocks.CHAIN.getDefaultState());
				set(w, m, cx + 6 * sx, y0 + H - 1, cz + 6 * sz, Blocks.CHAIN.getDefaultState());
				set(w, m, cx + 6 * sx, y0 + H - 2, cz + 6 * sz,
					Blocks.SOUL_LANTERN.getDefaultState().with(LanternBlock.HANGING, true));
			}
		}

		// помост у северной стены
		for (int x = -2; x <= 2; x++) {
			for (int z = -7; z <= -5; z++) {
				set(w, m, cx + x, y0 + 1, cz + z, brick);
			}
			set(w, m, cx + x, y0 + 1, cz - 4,
				Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
		}
		BlockState candle = Blocks.BLACK_CANDLE.getDefaultState().with(CandleBlock.CANDLES, 3).with(CandleBlock.LIT, true);
		set(w, m, cx - 2, y0 + 2, cz - 7, candle);
		set(w, m, cx + 2, y0 + 2, cz - 7, candle);

		// жаровни с огнём душ
		for (int sx = -1; sx <= 1; sx += 2) {
			set(w, m, cx + 3 * sx, y0, cz - 6, Blocks.SOUL_SOIL.getDefaultState());
			set(w, m, cx + 3 * sx, y0 + 1, cz - 6, Blocks.SOUL_FIRE.getDefaultState());
		}

		// кости, черепа
		for (int i = 0; i < 45; i++) {
			int x = rng.nextInt(2 * R + 1) - R;
			int z = rng.nextInt(2 * R + 1) - R;
			if (Math.abs(x) == 4 && Math.abs(z) == 4) continue;
			if (Math.abs(x) <= 3 && z <= -4) continue; // помост и жаровни
			if (z >= 5 && Math.abs(x) <= 1) continue;   // место, куда телепортируется игрок
			float r = rng.nextFloat();
			BlockState s;
			if (r < 0.4f) s = Blocks.BONE_BLOCK.getDefaultState();
			else if (r < 0.75f) s = Blocks.SKELETON_SKULL.getDefaultState().with(SkullBlock.ROTATION, rng.nextInt(16));
			else s = Blocks.COBWEB.getDefaultState();
			set(w, m, cx + x, y0 + 1, cz + z, s);
		}

		// паутина под потолком
		for (int i = 0; i < 35; i++) {
			int x = rng.nextInt(2 * R + 1) - R;
			int z = rng.nextInt(2 * R + 1) - R;
			if (w.getBlockState(m.set(cx + x, y0 + H, cz + z)).isAir()) {
				set(w, m, cx + x, y0 + H, cz + z, Blocks.COBWEB.getDefaultState());
			}
		}
	}

	private static void set(ServerWorld w, BlockPos.Mutable m, int x, int y, int z, BlockState s) {
		w.setBlockState(m.set(x, y, z), s, FLAGS);
	}

	private LairBuilder() {}
}
