package net.kztmc.mc.cinema.entity;

import net.kztmc.mc.cinema.entity.profile.*;

/** Registers the classes with behavior such as animations and options. Flags belong in entities.csv */
final class ProfileCatalog {
    private ProfileCatalog() {}

    static void registerAll() {
        animals();
        aquatic();
        monsters();
        golems();
        objects();
        hanging();
        humans();
        tuning();
    }

    private static void animals() {
        reg(new ChickenProfile());
        reg(new ParrotProfile());
        reg(new BatProfile());
        reg(new FrogProfile());
        reg(new SnifferProfile());
        reg(new ArmadilloProfile());
        reg(new CamelProfile());
        reg(new FoxProfile());
        reg(new MooshroomProfile());
        reg(new PolarBearProfile());
        reg(new StriderProfile());
        reg(new WolfProfile());
        reg(new CatProfile());
        reg(new BeeProfile());
        reg(new HorseProfile());
        reg(new LlamaProfile());
        reg(new PandaProfile());
        reg(new SheepProfile());
    }

    private static void aquatic() {
        reg(new GuardianProfile());
        reg(new SquidProfile());
        reg(new FishProfile());
        reg(new TropicalFishProfile());
        reg(new PufferfishProfile());
        reg(new DolphinProfile());
        reg(new TurtleProfile());
        reg(new AxolotlProfile());
    }

    private static void monsters() {
        reg(new CreeperProfile());
        reg(new ShulkerProfile());
        reg(new SlimeProfile());
        reg(new EnderDragonProfile());
        reg(new EndermanProfile());
        reg(new PhantomProfile());
        reg(new EvokerProfile());
        reg(new EvokerFangsProfile());
        reg(new HoglinProfile());
        reg(new WardenProfile());
        reg(new WitherProfile());
        reg(new WitherSkullProfile());
        reg(new BreezeProfile());
        reg(new GhastProfile("minecraft:ghast", true));
        reg(new GhastProfile("minecraft:happy_ghast", false));
    }

    private static void golems() {
        reg(new IronGolemProfile());
        reg(new SnowGolemProfile());
        reg(new CopperGolemProfile());
    }

    private static void objects() {
        reg(new EndCrystalProfile());
        reg(new CushionProfile());
        reg(new FallingBlockProfile());
        reg(new PotionProfile());
    }

    private static void hanging() {
        reg(new ItemFrameProfile());
        reg(new PaintingProfile());
    }

    private static void humans() {
        reg(new PlayerProfile());
        reg(new VillagerProfile());
    }

    /** Values tuned by eye, not flags, so they are in code instead of the table */
    private static void tuning() {
        // Keyframe walk. These are approximate values
        EntityProfiles.ensure("minecraft:creaking").walkKeyframe(2.0f, 7.0f, 0.6f);
        // The model limits its walk to min(0.5, 3 * speed), so 100 % on the slider maps to that limit
        EntityProfiles.ensure("minecraft:warden").walkSpeedMax(1f / 6f);
    }

    private static void reg(EntityProfile profile) {
        EntityProfiles.register(profile);
    }
}