package dev.nullcannon;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Config for NULL Cannon. Loaded from {@code config/nullcannon.json}. Missing keys are filled from the
 * bundled {@code nullcannon.default.json} (deep merge), so old config files keep working after an update.
 */
public final class Config {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final String DEFAULT_RESOURCE = "/nullcannon.default.json";
	private static final String FILE_NAME = "nullcannon.json";

	private static Config instance = new Config();

	public String team = "nullcannon";

		public int pearlCount = 25;
		public int testPearlCount = 1;
		public int superPearlCount = 25;
		public int civilizationPearlCount = 50;
		public int civilizationBuildBlocksPerTick = 24;
		public double dropHeight = 50.0;
			public double ringRadius = 35.0;
		public double ringStartAngleDegrees = 0.0;
		public double pearlVerticalJitter = 0.8;
		public double pearlLaunchSpeed = 1.15;
		public double pearlVelocityY = -0.15;
	public int pearlMaxFlightTicks = 400;

	public int spawnPerTick = 3;
	public int equipPerTick = 1;
	public int botJoinTimeoutTicks = 300;
	public int equipDelayTicks = 10;
	public int completionGraceTicks = 60;
		public int sessionTimeoutTicks = 0;
			public boolean abortIfOwnerOffline = false;
		public double lootSweepRadius = 4.0;
		public double targetVisibilityRange = 70.0;
		/** true: soldiers ignore players until one attacks the commander or a soldier (default). */
		public boolean neutralUntilAttacked = true;
		/** Auto-retreat (idea): a bot at or below this health breaks off and falls back to the commander. 0 disables. */
		public float autoRetreatHealth = 6.0F;
		/** Auto-retreat: bot is safe again at or above this health (hysteresis above autoRetreatHealth). */
		public float autoRetreatRecoverHealth = 12.0F;
		/** Auto-retreat: preferred fallback distance from the commander, in blocks. */
		public double autoRetreatDistance = 8.0;
		/** Bridge assist (idea): bots bridge gaps on their route with inventory blocks. 0 disables. */
		public boolean bridgeAssistEnabled = true;
		/** Bridge assist: max gap length (blocks) a single bot will bridge. */
		public int bridgeMaxGap = 8;
		/** Bridge assist: max blocks one bot may place per session bridge run. */
		public int bridgeMaxBlocksPerBot = 32;

		public String namePrefix = "NULL_";
		public int nameHexDigits = 8;

	public boolean testUseTeamTargeting = false;
	public int testAutoFinishTicks = 0;

	public Retreat retreat = new Retreat();
	public Commands commands = new Commands();
	public Civilization civilization = new Civilization();

	public static final class Retreat {
		public String dimension = "minecraft:overworld";
		public double x = 0.0;
		public double y = 300.0;
		public double z = 0.0;
	}

	public static final class Commands {
		public String vexbotRoot = "vexbot";
		public List<String> setup = new ArrayList<>();
		public List<String> setupTest = new ArrayList<>();
		public List<String> teardown = new ArrayList<>();
		public List<String> movementTeamSetup = new ArrayList<>();
		public String spawn = "execute in {dim} run vexbot spawn {name} {x} {y} {z}";
		public String teamAddBot = "vexbot team create {team} addbot {name}";
		public String teamPlayStyle = "vexbot teamplaystyle {team} aggressive";
		// Attack syntax was verified on VexBot 3.3.29; current-version live validation is pending.
		public String attack = "vexbot attack {name} {target}";
		public String stopAttack = "vexbot attack stop {name}";
		public String teamTargetMobs = "vexbot team {team} settings targetmobs {value}";
		public String teamAutoTarget = "vexbot team {team} settings autotarget {value}";
		public String teamTargetPlayers = "vexbot team {team} settings targetplayers false";
		public String teamWanderWhenIdle = "vexbot team {team} settings wander {value}";
		public String teamPlaceBlocksMoving = "vexbot team {team} settings placeblocksmoving {value}";
		public String follow = "vexbot follow {name} {target}";
		public String stopFollow = "vexbot follow {name} stop";
		public String goTo = "vexbot goto {name} {target}";
		public String goToPosition = "vexbot goto {name} {x} {y} {z}";
		public String stopGoTo = "vexbot goto {name} stop";
				public List<String> equip = new ArrayList<>();
				/** Best survival-obtainable enchantment kits, deliberately not applied to Commander. */
				public List<String> maxSurvivalEnchantEquip = new ArrayList<>();
				public List<String> superArtilleryEquip = new ArrayList<>();
			public String superArtilleryTravelWeapon = "item replace entity {name} weapon.mainhand with minecraft:bow 1";
			public String superArtilleryCombatWeapon = "item replace entity {name} weapon.mainhand with minecraft:crossbow 1";
			public List<String> superFlyerEquip = new ArrayList<>();
				public List<String> commanderEquip = new ArrayList<>();
			public List<String> colonelEquip = new ArrayList<>();
			public List<String> superColonelEquip = new ArrayList<>();
			public List<String> commanderSetup = new ArrayList<>();
		public List<String> effects = new ArrayList<>();
		public String clear = "clear {name}";
		public String teleport = "execute in {dim} run tp {name} {x} {y} {z}";
		public String remove = "vexbot kill {name}";
		public String done = "execute as {owner} run msg @s done";
	}

	/** Guardrails for runtime civilization packages, placed only through assigned NULL builders. */
	public static final class Civilization {
		public boolean legacyPlanEnabled = false;
		public String terrainModeDefault = "terrace";
		public int maxActiveWorkPackages = 1;
		public int maxWorkPackageBlocks = 250000;
		public int maxBlocksPerTick = 256;
		public int maxTerrainChangePerWorkPackage = 500000;
		public int maxTotalTerrainChange = 5000000;
		public int maxFoundationDepth = 24;
		public int searchRadius = 128;
		public int maxSiteSlopeBlocks = 48;
		public boolean protectPlayerBuilds = true;
		public boolean protectLiquids = true;
		public boolean rollbackEnabled = true;
		public int rollbackMaxBlocks = 2000000;
		public double tickBudgetMs = 5.0;
		public int lagPauseTicks = 40;
		public int retryMaxAttempts = 3;
		public int retryBackoffTicks = 100;
		public String unknownBlockPolicy = "SUBSTITUTE";
		public String licenseGate = "approved_only";
	}

	private Config() {
	}

	public static Config get() {
		return instance;
	}

	/** Loads (or creates) {@code config/nullcannon.json}. Safe to call more than once. */
	public static Config load() {
		Path dir = FabricLoader.getInstance().getConfigDir();
		Path file = dir.resolve(FILE_NAME);
		try {
			Files.createDirectories(dir);
				JsonObject defaults = readDefault();
				JsonObject merged = defaults;
				JsonObject userConfig = null;
				if (Files.exists(file)) {
					try {
						JsonElement user = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
						if (user.isJsonObject()) {
							userConfig = user.getAsJsonObject();
							merged = merge(defaults, userConfig);
					} else {
						NullCannon.LOG.warn("[NULL Cannon] config/nullcannon.json is not a JSON object, using defaults.");
					}
				} catch (Exception e) {
					NullCannon.LOG.error("[NULL Cannon] config/nullcannon.json is broken, using defaults: {}", e.toString());
							}
							}
							if (!merged.has("_boundedSitePreparationMigrated")) {
								JsonObject civilization = merged.getAsJsonObject("civilization");
								if (civilization != null && civilization.has("terrainModeDefault")
									&& "adopt".equalsIgnoreCase(civilization.get("terrainModeDefault").getAsString())) {
									civilization.addProperty("terrainModeDefault", "terrace");
								}
								merged.addProperty("_boundedSitePreparationMigrated", true);
								NullCannon.LOG.info("[NULL Cannon] migrated terrain mode to bounded terrace preparation");
							}
							if (!merged.has("_persistentSessionsMigrated")) {
							if (merged.has("sessionTimeoutTicks") && merged.get("sessionTimeoutTicks").getAsInt() == 12000) {
								merged.addProperty("sessionTimeoutTicks", 0);
							}
							if (merged.has("testAutoFinishTicks") && (merged.get("testAutoFinishTicks").getAsInt() == 1200
								|| merged.get("testAutoFinishTicks").getAsInt() == 200)) {
								merged.addProperty("testAutoFinishTicks", 0);
							}
							if (merged.has("abortIfOwnerOffline") && merged.get("abortIfOwnerOffline").getAsBoolean()) {
								merged.addProperty("abortIfOwnerOffline", false);
							}
							merged.addProperty("_persistentSessionsMigrated", true);
							NullCannon.LOG.info("[NULL Cannon] migrated legacy session timeout defaults to persistent sessions");
						}
						if (!merged.has("_roleEquipmentMigrated")) {
							JsonObject mergedCommands = merged.getAsJsonObject("commands");
							if (mergedCommands != null) {
								appendMissingEntries(mergedCommands, "equip",
									"item replace entity {name} inventory.0 with minecraft:netherite_pickaxe[minecraft:enchantments={\"minecraft:efficiency\":5,\"minecraft:fortune\":3,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} inventory.1 with minecraft:netherite_shovel[minecraft:enchantments={\"minecraft:efficiency\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} inventory.2 with minecraft:netherite_axe[minecraft:enchantments={\"minecraft:efficiency\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} inventory.3 with minecraft:netherite_hoe[minecraft:enchantments={\"minecraft:efficiency\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} inventory.4 with minecraft:torch 64",
									"item replace entity {name} inventory.5 with minecraft:golden_carrot 64");
								appendMissingEntries(mergedCommands, "commanderEquip",
									"item replace entity {name} weapon.mainhand with minecraft:mace[minecraft:enchantments={\"minecraft:density\":5,\"minecraft:wind_burst\":3,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} armor.chest with minecraft:elytra[minecraft:enchantments={\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} inventory.12 with minecraft:netherite_sword 1",
									"item replace entity {name} inventory.13 with minecraft:netherite_chestplate[minecraft:enchantments={\"minecraft:protection\":4,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} inventory.14 with minecraft:wind_charge 64",
									"item replace entity {name} inventory.15 with minecraft:firework_rocket 64",
									"item replace entity {name} inventory.16 with minecraft:netherite_spear[minecraft:enchantments={\"minecraft:lunge\":5,\"minecraft:sharpness\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1");
								appendMissingEntries(mergedCommands, "colonelEquip",
									"item replace entity {name} weapon.mainhand with minecraft:netherite_spear[minecraft:enchantments={\"minecraft:lunge\":5,\"minecraft:sharpness\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
									"item replace entity {name} inventory.12 with minecraft:netherite_sword 1");
								}
								merged.addProperty("_roleEquipmentMigrated", true);
							}
							if (!merged.has("_officerTrimEquipmentMigrated")) {
								JsonObject mergedCommands = merged.getAsJsonObject("commands");
								if (mergedCommands != null) {
									appendMissingEntries(mergedCommands, "commanderEquip",
										"item replace entity {name} inventory.13 with minecraft:netherite_chestplate[minecraft:trim={material:\"minecraft:quartz\",pattern:\"minecraft:silence\"},minecraft:enchantments={\"minecraft:protection\":4,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1");
									appendMissingEntries(mergedCommands, "colonelEquip",
										"item replace entity {name} armor.chest with minecraft:netherite_chestplate[minecraft:trim={material:\"minecraft:quartz\",pattern:\"minecraft:silence\"},minecraft:enchantments={\"minecraft:protection\":4,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1");
								}
									merged.addProperty("_officerTrimEquipmentMigrated", true);
									NullCannon.LOG.info("[NULL Cannon] migrated Commander/Colonel chestplate templates to Silence trim with quartz material");
								}
								if (!merged.has("_commanderTrimmedChestplateWithInventoryElytraMigrated")) {
									JsonObject mergedCommands = merged.getAsJsonObject("commands");
									if (mergedCommands != null && mergedCommands.has("commanderEquip")
										&& mergedCommands.get("commanderEquip").isJsonArray()) {
										JsonArray commanderEquip = mergedCommands.getAsJsonArray("commanderEquip");
										String trimmedChestplate = "item replace entity {name} armor.chest with minecraft:netherite_chestplate[minecraft:trim={material:\"minecraft:quartz\",pattern:\"minecraft:silence\"},minecraft:enchantments={\"minecraft:protection\":4,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1";
										String inventoryElytra = "item replace entity {name} inventory.13 with minecraft:elytra[minecraft:enchantments={\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1";
										for (int i = commanderEquip.size() - 1; i >= 0; i--) {
											String command = commanderEquip.get(i).getAsString();
											if (command.contains(" armor.chest with minecraft:elytra")
												|| command.contains(" inventory.13 with minecraft:netherite_chestplate")) {
												commanderEquip.remove(i);
											}
										}
										if (!commanderEquip.contains(new com.google.gson.JsonPrimitive(trimmedChestplate))) commanderEquip.add(trimmedChestplate);
										if (!commanderEquip.contains(new com.google.gson.JsonPrimitive(inventoryElytra))) commanderEquip.add(inventoryElytra);
									}
									merged.addProperty("_commanderTrimmedChestplateWithInventoryElytraMigrated", true);
									NullCannon.LOG.info("[NULL Cannon] migrated Commander to wear the trimmed chestplate and carry elytra in inventory");
								}
								if (!merged.has("_movementCombatSetupMigrated")) {
						if (userConfig != null) {
							JsonObject mergedCommands = merged.getAsJsonObject("commands");
							if (mergedCommands != null) {
								appendMissingEntries(mergedCommands, "setup",
									"vexbot team {team} settings buildup true",
									"vexbot team {team} settings buildupminheight 1",
									"vexbot team {team} settings placeblocksmoving true");
								appendMissingEntries(mergedCommands, "equip",
									"item replace entity {name} inventory.9 with minecraft:cobblestone 64",
									"item replace entity {name} inventory.10 with minecraft:cobblestone 64");
							}
							NullCannon.LOG.info("[NULL Cannon] migrated existing config with movement/combat setup and building blocks");
						}
							merged.addProperty("_movementCombatSetupMigrated", true);
						}
							if (!merged.has("_safeGotoNavigationMigrated")) {
								if (userConfig != null) {
									JsonObject mergedCommands = merged.getAsJsonObject("commands");
									if (mergedCommands != null) {
										appendMissingEntries(mergedCommands, "setup", "vexbot team {team} settings gotomining off");
										appendMissingEntries(mergedCommands, "teardown", "vexbot team {team} settings gotomining on");
									}
									NullCannon.LOG.info("[NULL Cannon] migrated existing config with safe goto navigation settings");
								}
								merged.addProperty("_safeGotoNavigationMigrated", true);
							}
							if (!merged.has("_idleBehaviorMigrated")) {
							if (userConfig != null) {
								JsonObject mergedCommands = merged.getAsJsonObject("commands");
								if (mergedCommands != null) {
								appendMissingEntries(mergedCommands, "setup",
									"vexbot team {team} settings ignorecreative true",
									"vexbot team {team} settings wanderwhenidle true",
									"vexbot team {team} settings pickuplot true");
							}
						}
							merged.addProperty("_idleBehaviorMigrated", true);
						}
						if (!merged.has("_slowRoamMigrated")) {
							JsonObject mergedCommands = merged.getAsJsonObject("commands");
							if (mergedCommands != null && mergedCommands.has("effects") && mergedCommands.get("effects").isJsonArray()) {
								JsonArray effects = mergedCommands.getAsJsonArray("effects");
								for (int i = 0; i < effects.size(); i++) {
									if ("effect give {name} minecraft:speed 3600 1 true".equals(effects.get(i).getAsString())) {
										effects.set(i, new com.google.gson.JsonPrimitive("effect give {name} minecraft:speed 3600 0 true"));
									}
								}
							}
							merged.addProperty("_slowRoamMigrated", true);
								NullCannon.LOG.info("[NULL Cannon] migrated the default idle movement boost from Speed II to Speed I");
							}
							if (!merged.has("_calmRoamMigrated")) {
								JsonObject mergedCommands = merged.getAsJsonObject("commands");
								if (mergedCommands != null && mergedCommands.has("effects") && mergedCommands.get("effects").isJsonArray()) {
									JsonArray effects = mergedCommands.getAsJsonArray("effects");
									for (int i = effects.size() - 1; i >= 0; i--) {
										String effect = effects.get(i).getAsString();
										if ("effect give {name} minecraft:speed 3600 0 true".equals(effect)
											|| "effect give {name} minecraft:speed 3600 1 true".equals(effect)) {
											effects.remove(i);
										}
									}
								}
								merged.addProperty("_calmRoamMigrated", true);
								NullCannon.LOG.info("[NULL Cannon] removed the default speed effect for calm idle walking");
							}
							if (!merged.has("_targetBotsFriendlyFireMigrated")) {
						JsonObject mergedCommands = merged.getAsJsonObject("commands");
						if (mergedCommands != null) {
							appendMissingEntries(mergedCommands, "setup", "vexbot settings targetbots false");
							appendMissingEntries(mergedCommands, "teardown", "vexbot settings targetbots false");
						}
						merged.addProperty("_targetBotsFriendlyFireMigrated", true);
							NullCannon.LOG.info("[NULL Cannon] migrated VexBot targetbots to false to prevent soldiers targeting one another");
						}
						if (!merged.has("_vexbotKeepBotsWhenEmptyMigrated")) {
							JsonObject mergedCommands = merged.getAsJsonObject("commands");
							if (mergedCommands != null) {
								appendMissingEntries(mergedCommands, "setup", "vexbot settings leavewhenempty off");
							}
							merged.addProperty("_vexbotKeepBotsWhenEmptyMigrated", true);
							NullCannon.LOG.info("[NULL Cannon] migrated VexBot to keep NULL fake players connected while no human players are online");
						}
						if (!merged.has("_teamPlayerTargetingRestrictedMigrated")) {
							JsonObject mergedCommands = merged.getAsJsonObject("commands");
							if (mergedCommands != null) {
								appendMissingEntries(mergedCommands, "setup", "vexbot team {team} settings targetmobs true");
								appendMissingEntries(mergedCommands, "setup", "vexbot team {team} settings targetplayers false");
								appendMissingEntries(mergedCommands, "setup", "vexbot team {team} settings autotarget true");
								appendMissingEntries(mergedCommands, "setupTest", "vexbot team {team} settings targetplayers false");
								appendMissingEntries(mergedCommands, "teardown",
									"vexbot team {team} settings targetmobs false",
									"vexbot team {team} settings autotarget false");
							}
							merged.addProperty("_teamPlayerTargetingRestrictedMigrated", true);
							NullCannon.LOG.info("[NULL Cannon] migrated team settings to enable mob hunting and disable automatic player targeting");
						}
						JsonObject commands = merged.getAsJsonObject("commands");
					if (commands != null && commands.has("goToPosition")
						&& "vexbot goto {name} pos {x} {y} {z}".equals(commands.get("goToPosition").getAsString())) {
						commands.addProperty("goToPosition", "vexbot goto {name} {x} {y} {z}");
						NullCannon.LOG.info("[NULL Cannon] migrated commands.goToPosition to VexBot 3.3.29 coordinate syntax");
					}
					if (commands != null && commands.has("attack")
						&& "vexbot attack playerName {target} botName {name}".equals(commands.get("attack").getAsString())) {
						commands.addProperty("attack", "vexbot attack {name} {target}");
						NullCannon.LOG.info("[NULL Cannon] migrated commands.attack to VexBot 3.3.29 syntax 'vexbot attack <bot> <player>'");
					}
						if (commands != null && commands.has("stopAttack")
							&& "vexbot attack stop botName {name}".equals(commands.get("stopAttack").getAsString())) {
							commands.addProperty("stopAttack", "vexbot attack stop {name}");
							NullCannon.LOG.info("[NULL Cannon] migrated commands.stopAttack to VexBot 3.3.29 syntax 'vexbot attack stop <bot>'");
						}
						if (!merged.has("_superColonelFlyerKitMigrated") && commands != null) {
							JsonArray colonel = commands.has("colonelEquip") && commands.get("colonelEquip").isJsonArray()
								? commands.getAsJsonArray("colonelEquip") : new JsonArray();
							JsonArray superColonel = commands.has("superColonelEquip") && commands.get("superColonelEquip").isJsonArray()
								? commands.getAsJsonArray("superColonelEquip") : new JsonArray();
							String baseSpear = "item replace entity {name} weapon.mainhand with minecraft:netherite_spear[minecraft:enchantments={\"minecraft:lunge\":5,\"minecraft:sharpness\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1";
							String[] flyerEntries = {
								"item replace entity {name} weapon.mainhand with minecraft:mace[minecraft:enchantments={\"minecraft:density\":5,\"minecraft:wind_burst\":3,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
								"item replace entity {name} inventory.13 with minecraft:elytra[minecraft:enchantments={\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1",
								"item replace entity {name} inventory.14 with minecraft:wind_charge 64",
								"item replace entity {name} inventory.15 with minecraft:firework_rocket 64",
								"item replace entity {name} inventory.16 with minecraft:firework_rocket 64",
								"item replace entity {name} inventory.17 with minecraft:netherite_spear[minecraft:enchantments={\"minecraft:lunge\":5,\"minecraft:sharpness\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1"
							};
							for (String entry : flyerEntries) {
								for (int i = colonel.size() - 1; i >= 0; i--) {
									if (entry.equals(colonel.get(i).getAsString())) colonel.remove(i);
								}
								if (!containsString(superColonel, entry)) superColonel.add(entry);
							}
							if (!containsString(colonel, baseSpear)) colonel.add(baseSpear);
							commands.add("colonelEquip", colonel);
							commands.add("superColonelEquip", superColonel);
								merged.addProperty("_superColonelFlyerKitMigrated", true);
								NullCannon.LOG.info("[NULL Cannon] separated Colonel flyer equipment into superColonelEquip");
							}
							if (!merged.has("_superFlyerElytraMaceMigrated") && commands != null) {
								merged.addProperty("_superFlyerElytraMaceMigrated", true);
								NullCannon.LOG.info("[NULL Cannon] retired unsupported per-bot elytramace difficulty template");
							}
							if (!merged.has("_superFlyerChestElytraMigrated") && commands != null) {
								JsonArray flyers = commands.has("superFlyerEquip") && commands.get("superFlyerEquip").isJsonArray()
									? commands.getAsJsonArray("superFlyerEquip") : new JsonArray();
								for (int i = 0; i < flyers.size(); i++) {
									JsonElement element = flyers.get(i);
									if (element.isJsonPrimitive() && element.getAsString().contains("inventory.15")
										&& element.getAsString().contains("minecraft:elytra")) {
										flyers.set(i, new JsonPrimitive(element.getAsString().replace("inventory.15", "armor.chest")));
									}
								}
								commands.add("superFlyerEquip", flyers);
								merged.addProperty("_superFlyerChestElytraMigrated", true);
								NullCannon.LOG.info("[NULL Cannon] migrated flyer elytra from inventory.15 to armor.chest");
							}
							if (!merged.has("_superArtilleryBowOnlyMigrated") && commands != null) {
									if (commands.has("superArtilleryEquip") && commands.get("superArtilleryEquip").isJsonArray()) {
										JsonArray artillery = commands.getAsJsonArray("superArtilleryEquip");
										for (int i = artillery.size() - 1; i >= 0; i--) {
											if (artillery.get(i).isJsonPrimitive()
												&& artillery.get(i).getAsString().contains("minecraft:crossbow")) {
												artillery.remove(i);
											}
										}
									}
									merged.addProperty("_superArtilleryBowOnlyMigrated", true);
									NullCannon.LOG.info("[NULL Cannon] removed the persistent super-artillery crossbow so VexBot keeps the bow equipped");
								}
								if (!merged.has("_vexbotBowCombatMigrated") && commands != null) {
									appendMissingEntries(commands, "setup", "vexbot team {team} settings usebows true");
						merged.addProperty("_vexbotBowCombatMigrated", true);
						NullCannon.LOG.info("[NULL Cannon] enabled VexBot team bow combat for ranged NULL roles");
					}
					if (!merged.has("_vexbotElytraMaceTechniqueMigrated") && commands != null) {
						appendMissingEntries(commands, "setup", "vexbot team {team} settings useelytramace true");
						merged.addProperty("_vexbotElytraMaceTechniqueMigrated", true);
						NullCannon.LOG.info("[NULL Cannon] enabled VexBot native elytra-mace technique for NULL teams");
					}
					if (!merged.has("_superFlyerElytraMaceOrderMigrated") && commands != null) {
									JsonArray flyers = commands.has("superFlyerEquip") && commands.get("superFlyerEquip").isJsonArray()
										? commands.getAsJsonArray("superFlyerEquip") : new JsonArray();
										for (int i = flyers.size() - 1; i >= 0; i--) {
											if (flyers.get(i).isJsonPrimitive() && flyers.get(i).getAsString().equals("vexbot difficulty player {name} knob elytramace 5")) {
												flyers.remove(i);
											}
										}
											commands.add("superFlyerEquip", flyers);
											merged.addProperty("_superFlyerElytraMaceOrderMigrated", true);
											NullCannon.LOG.info("[NULL Cannon] removed unsupported per-bot elytramace difficulty template");
									}
								if (!merged.has("_invalidElytramaceKnobRemovedMigrated") && commands != null) {
									String unsupportedElytraMace = "vexbot difficulty player {name} knob elytramace 5";
									boolean removed = removeStringCommand(commands, "commanderSetup", unsupportedElytraMace);
									removed |= removeStringCommand(commands, "superFlyerEquip", unsupportedElytraMace);
									merged.addProperty("_invalidElytramaceKnobRemovedMigrated", true);
									if (removed) NullCannon.LOG.warn("[NULL Cannon] removed unsupported VexBot elytramace difficulty command from existing config; team useelytramace remains enabled");
								}
								// VexBot 3.3.59 renamed/removed keys that older defaults sent:
								// wanderwhenidle is now "wander", pickuplot no longer exists, and
								// attackrange is melee reach 1.0-6.0 (64 is rejected). Drop the
								// stale lines so sessions stop logging "Unknown setting" errors.
								if (!merged.has("_vexBot359SettingsMigrated") && commands != null) {
									boolean removed = removeStringCommand(commands, "setup", "vexbot team {team} settings pickuplot true");
									removed |= removeStringCommand(commands, "setup", "vexbot team {team} settings wanderwhenidle true");
									removed |= removeStringCommand(commands, "setup", "vexbot team {team} settings attackrange 64");
									removed |= removeStringCommand(commands, "setupTest", "vexbot team {team} settings pickuplot true");
									removed |= removeStringCommand(commands, "setupTest", "vexbot team {team} settings wanderwhenidle true");
									appendMissingEntries(commands, "setup", "vexbot team {team} settings wander true");
									merged.addProperty("_vexBot359SettingsMigrated", true);
									if (removed) NullCannon.LOG.info("[NULL Cannon] migrated VexBot 3.3.59 setting keys (wanderwhenidle->wander, dropped pickuplot and attackrange 64)");
								}
								if (!merged.has("_soldierBannerShieldMigrated") && commands != null) {
									JsonElement equipValue = commands.get("equip");
									JsonArray equip = equipValue != null && equipValue.isJsonArray() ? equipValue.getAsJsonArray() : new JsonArray();
									for (int i = equip.size() - 1; i >= 0; i--) {
										JsonElement value = equip.get(i);
										if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
											&& value.getAsString().contains("weapon.offhand with minecraft:totem_of_undying")) {
											equip.remove(i);
										}
									}
									String bannerShield = "item replace entity {name} weapon.offhand with minecraft:shield[minecraft:base_color=black,minecraft:banner_patterns=[{pattern:\"minecraft:rhombus\",color:\"gray\"},{pattern:\"minecraft:circle\",color:\"white\"}],minecraft:enchantments={\"minecraft:unbreaking\":3,\"minecraft:mending\":1}] 1";
									appendMissingEntries(commands, "equip", bannerShield);
										merged.addProperty("_soldierBannerShieldMigrated", true);
										NullCannon.LOG.info("[NULL Cannon] replaced soldier offhand totems with enchanted banner shields");
								}
							Config loaded = GSON.fromJson(merged, Config.class);
			instance = loaded == null ? new Config() : loaded;
			instance.sanitize();
			// Always write the merged result back so new keys show up in the file.
			Files.writeString(file, GSON.toJson(merged), StandardCharsets.UTF_8);
			NullCannon.LOG.info("[NULL Cannon] config loaded from {}", file.toAbsolutePath());
		} catch (IOException e) {
			NullCannon.LOG.error("[NULL Cannon] could not read/write config, using built-in defaults: {}", e.toString());
			instance = new Config();
			instance.sanitize();
		}
		return instance;
	}

	private void sanitize() {
		if (team == null || team.isBlank()) team = "nullcannon";
			if (pearlCount < 1) pearlCount = 1;
			if (pearlCount > 200) pearlCount = 200;
			if (testPearlCount < 1) testPearlCount = 1;
			if (superPearlCount < 3) superPearlCount = 3;
			if (superPearlCount > 200) superPearlCount = 200;
			if (civilizationPearlCount < 50) civilizationPearlCount = 50;
			if (civilizationPearlCount > 200) civilizationPearlCount = 200;
			if (civilizationBuildBlocksPerTick < 1) civilizationBuildBlocksPerTick = 1;
			if (civilizationBuildBlocksPerTick > 256) civilizationBuildBlocksPerTick = 256;
		if (pearlMaxFlightTicks < 20) pearlMaxFlightTicks = 20;
		if (spawnPerTick < 1) spawnPerTick = 1;
		if (equipPerTick < 1) equipPerTick = 1;
		if (sessionTimeoutTicks < 0) sessionTimeoutTicks = 0;
		if (testAutoFinishTicks < 0) testAutoFinishTicks = 0;
			if (ringRadius < 0) ringRadius = 0;
			if (pearlLaunchSpeed <= 0.0) pearlLaunchSpeed = 1.15;
			if (lootSweepRadius < 1) lootSweepRadius = 1;
			if (targetVisibilityRange < 1.0) targetVisibilityRange = 1.0;
			if (targetVisibilityRange > 256.0) targetVisibilityRange = 256.0;
			if (autoRetreatHealth < 0.0F) autoRetreatHealth = 0.0F;
			if (autoRetreatHealth > 20.0F) autoRetreatHealth = 20.0F;
			if (autoRetreatRecoverHealth < autoRetreatHealth) autoRetreatRecoverHealth = autoRetreatHealth;
			if (autoRetreatRecoverHealth > 20.0F) autoRetreatRecoverHealth = 20.0F;
			if (autoRetreatDistance < 2.0) autoRetreatDistance = 2.0;
			if (autoRetreatDistance > 64.0) autoRetreatDistance = 64.0;
			if (bridgeMaxGap < 1) bridgeMaxGap = 1;
			if (bridgeMaxGap > 16) bridgeMaxGap = 16;
			if (bridgeMaxBlocksPerBot < 0) bridgeMaxBlocksPerBot = 0;
			if (bridgeMaxBlocksPerBot > 256) bridgeMaxBlocksPerBot = 256;
			if (retreat == null) retreat = new Retreat();
			if (retreat.dimension == null || retreat.dimension.isBlank()) retreat.dimension = "minecraft:overworld";
			if (civilization == null) civilization = new Civilization();
			if (civilization.terrainModeDefault == null || civilization.terrainModeDefault.isBlank()) civilization.terrainModeDefault = "adopt";
			civilization.terrainModeDefault = civilization.terrainModeDefault.toLowerCase(java.util.Locale.ROOT);
			if (!civilization.terrainModeDefault.equals("adopt") && !civilization.terrainModeDefault.equals("terrace") && !civilization.terrainModeDefault.equals("level")) civilization.terrainModeDefault = "adopt";
			if (civilization.maxActiveWorkPackages < 1) civilization.maxActiveWorkPackages = 1;
			if (civilization.maxActiveWorkPackages > 4) civilization.maxActiveWorkPackages = 4;
			if (civilization.maxWorkPackageBlocks < 1024) civilization.maxWorkPackageBlocks = 1024;
			if (civilization.maxBlocksPerTick < 1) civilization.maxBlocksPerTick = 1;
			if (civilization.maxBlocksPerTick > 4096) civilization.maxBlocksPerTick = 4096;
			if (civilization.maxTerrainChangePerWorkPackage < 0) civilization.maxTerrainChangePerWorkPackage = 0;
			if (civilization.maxTotalTerrainChange < 0) civilization.maxTotalTerrainChange = 0;
			if (civilization.maxFoundationDepth < 0) civilization.maxFoundationDepth = 0;
			if (civilization.searchRadius < 16) civilization.searchRadius = 16;
			if (civilization.maxSiteSlopeBlocks < 1) civilization.maxSiteSlopeBlocks = 1;
			if (civilization.rollbackMaxBlocks < 0) civilization.rollbackMaxBlocks = 0;
			if (civilization.tickBudgetMs <= 0.0) civilization.tickBudgetMs = 5.0;
			if (civilization.lagPauseTicks < 1) civilization.lagPauseTicks = 1;
			if (civilization.retryMaxAttempts < 1) civilization.retryMaxAttempts = 1;
			if (civilization.retryBackoffTicks < 1) civilization.retryBackoffTicks = 1;
			if (commands == null) commands = new Commands();
			if (commands.vexbotRoot == null || commands.vexbotRoot.isBlank()) commands.vexbotRoot = "vexbot";
			if (commands.teamPlayStyle == null || commands.teamPlayStyle.isBlank()) commands.teamPlayStyle = "vexbot teamplaystyle {team} aggressive";
			if (commands.teamAutoTarget == null || commands.teamAutoTarget.isBlank()) {
				commands.teamAutoTarget = "vexbot team {team} settings autotarget {value}";
			}
			if (commands.teamTargetPlayers == null || commands.teamTargetPlayers.isBlank()) {
				commands.teamTargetPlayers = "vexbot team {team} settings targetplayers false";
			}
			if (commands.teamPlaceBlocksMoving == null || commands.teamPlaceBlocksMoving.isBlank()) {
			commands.teamPlaceBlocksMoving = "vexbot team {team} settings placeblocksmoving {value}";
		}
		if (commands.setup == null) commands.setup = new ArrayList<>();
		if (commands.setupTest == null) commands.setupTest = new ArrayList<>();
		if (commands.teardown == null) commands.teardown = new ArrayList<>();
		if (commands.movementTeamSetup == null) commands.movementTeamSetup = new ArrayList<>();
			if (commands.equip == null) commands.equip = new ArrayList<>();
			if (commands.maxSurvivalEnchantEquip == null) commands.maxSurvivalEnchantEquip = new ArrayList<>();
			if (commands.superArtilleryEquip == null) commands.superArtilleryEquip = new ArrayList<>();
			if (commands.superArtilleryTravelWeapon == null || commands.superArtilleryTravelWeapon.isBlank()) {
				commands.superArtilleryTravelWeapon = "item replace entity {name} weapon.mainhand with minecraft:bow 1";
			}
			if (commands.superArtilleryCombatWeapon == null || commands.superArtilleryCombatWeapon.isBlank()) {
				commands.superArtilleryCombatWeapon = "item replace entity {name} weapon.mainhand with minecraft:crossbow 1";
			}
			if (commands.superFlyerEquip == null) commands.superFlyerEquip = new ArrayList<>();
			if (commands.superColonelEquip == null) commands.superColonelEquip = new ArrayList<>();
		if (commands.commanderEquip == null) commands.commanderEquip = new ArrayList<>();
		if (commands.colonelEquip == null) commands.colonelEquip = new ArrayList<>();
		if (commands.commanderSetup == null) commands.commanderSetup = new ArrayList<>();
		if (commands.effects == null) commands.effects = new ArrayList<>();
		if (namePrefix == null) namePrefix = "NULL_";
		if (nameHexDigits < 4) nameHexDigits = 4;
		if (nameHexDigits > 10) nameHexDigits = 10;
		if (namePrefix.length() + nameHexDigits > 16) namePrefix = "NULL_";
	}

	private static JsonObject readDefault() throws IOException {
		try (InputStream in = Config.class.getResourceAsStream(DEFAULT_RESOURCE)) {
			if (in == null) {
				NullCannon.LOG.warn("[NULL Cannon] bundled {} not found, using code defaults.", DEFAULT_RESOURCE);
				return new JsonObject();
			}
			return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	private static JsonObject merge(JsonObject base, JsonObject over) {
		JsonObject out = base.deepCopy();
		for (Map.Entry<String, JsonElement> e : over.entrySet()) {
			JsonElement cur = out.get(e.getKey());
			if (cur != null && cur.isJsonObject() && e.getValue().isJsonObject()) {
				out.add(e.getKey(), merge(cur.getAsJsonObject(), e.getValue().getAsJsonObject()));
			} else {
				out.add(e.getKey(), e.getValue().deepCopy());
			}
		}
		return out;
	}

	private static void appendMissingEntries(JsonObject commands, String key, String... entries) {
		JsonElement current = commands.get(key);
		JsonArray array;
		if (current != null && current.isJsonArray()) {
			array = current.getAsJsonArray();
		} else {
			array = new JsonArray();
			commands.add(key, array);
		}
		for (String entry : entries) {
			boolean present = false;
			for (JsonElement value : array) {
				if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && entry.equals(value.getAsString())) {
					present = true;
					break;
				}
			}
			if (!present) {
					array.add(entry);
				}
			}
		}

		private static boolean removeStringCommand(JsonObject commands, String key, String command) {
			JsonElement current = commands.get(key);
			if (current == null || !current.isJsonArray()) return false;
			JsonArray array = current.getAsJsonArray();
			boolean removed = false;
			for (int i = array.size() - 1; i >= 0; i--) {
				JsonElement value = array.get(i);
				if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && command.equals(value.getAsString())) {
					array.remove(i);
					removed = true;
				}
			}
			return removed;
		}

		private static boolean containsString(JsonArray array, String value) {
			for (JsonElement element : array) {
				if (element.isJsonPrimitive() && value.equals(element.getAsString())) return true;
			}
			return false;
		}
	}
