package com.nightlancer;

import net.fabricmc.api.ModInitializer;

public class NightLancerMod implements ModInitializer {
	public static final String MOD_ID = "nightlancer";

	@Override
	public void onInitialize() {
		ModEntities.register();
		HauntManager.init();
	}
}
