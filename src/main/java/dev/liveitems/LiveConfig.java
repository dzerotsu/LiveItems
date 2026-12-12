package dev.liveitems;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class LiveConfig {
    /** Which of the profile's models is drawn; a missing one is replaced by the next better one. */
    public enum Detail { LOW, MEDIUM, FULL }

    /** What the renderer really uses: either a preset or the player's own numbers. */
    public record Settings(int fps, Detail detail, boolean livePhysics, boolean contacts, float weight, float hairWeight, float gravity, float inertia,
                           int animationDistance, int modelDistance, boolean guiModels) {}

    public enum Preset {
        ECONOMY(new Settings(15, Detail.LOW, false, false, 3, 3, 1, 1, 12, 24, false)),
        BALANCED(new Settings(30, Detail.MEDIUM, true, true, 3, 3, 1, 1, 24, 48, true)),
        QUALITY(new Settings(60, Detail.FULL, true, true, 3, 3, 1, 1, 32, 64, true)),
        ULTRA(new Settings(120, Detail.FULL, true, true, 3, 3, 1, 1, 64, 128, true)),
        CUSTOM(null);

        final Settings settings;

        Preset(Settings settings) {
            this.settings = settings;
        }
    }

    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLED = B.comment("Replace items with animated models at all").define("enabled", true);
    public static final ModConfigSpec.EnumValue<Preset> PRESET = B
            .comment("ECONOMY, BALANCED, QUALITY, ULTRA or CUSTOM (then the values under [custom] are used)").defineEnum("preset", Preset.BALANCED);

    static {
        B.push("custom");
    }

    public static final ModConfigSpec.IntValue FPS = B.comment("Animation frames per second").defineInRange("fps", 30, 5, 120);
    public static final ModConfigSpec.EnumValue<Detail> DETAIL = B.comment("Which model is used when the profile has several").defineEnum("detail", Detail.MEDIUM);
    public static final ModConfigSpec.BooleanValue LIVE_PHYSICS = B
            .comment("true: hair and cloth are simulated in game, false: the movement recorded in the animation is played").define("livePhysics", true);
    public static final ModConfigSpec.BooleanValue CONTACTS = B
            .comment("Live physics also keeps cloth from passing through other cloth and the body; costs some processor time").define("contacts", true);
    public static final ModConfigSpec.DoubleValue WEIGHT = B.comment("How heavy cloth looks: how fast it falls and settles").defineInRange("weight", 3.0, 1.0, 5.0);
    public static final ModConfigSpec.DoubleValue HAIR_WEIGHT = B.comment("The same for hair").defineInRange("hairWeight", 3.0, 1.0, 5.0);
    public static final ModConfigSpec.DoubleValue GRAVITY = B.defineInRange("gravity", 1.0, 0.0, 3.0);
    public static final ModConfigSpec.DoubleValue INERTIA = B.comment("How much walking and jumping swings hair and cloth").defineInRange("inertia", 1.0, 0.0, 3.0);
    public static final ModConfigSpec.IntValue ANIMATION_DISTANCE = B.comment("Beyond this distance (blocks) models stand still").defineInRange("animationDistance", 24, 0, 128);
    public static final ModConfigSpec.IntValue MODEL_DISTANCE = B.comment("Beyond this distance (blocks) the normal item icon is drawn").defineInRange("modelDistance", 48, 0, 256);
    public static final ModConfigSpec.BooleanValue GUI_MODELS = B.comment("Draw a still model in inventory slots").define("guiModels", true);

    static {
        B.pop();
    }

    public static final ModConfigSpec SPEC = B.build();

    private LiveConfig() {}

    public static Settings get() {
        Settings preset = PRESET.get().settings;
        return preset != null ? preset : new Settings(FPS.get(), DETAIL.get(), LIVE_PHYSICS.get(), CONTACTS.get(), WEIGHT.get().floatValue(), HAIR_WEIGHT.get().floatValue(), GRAVITY.get().floatValue(),
                INERTIA.get().floatValue(), ANIMATION_DISTANCE.get(), MODEL_DISTANCE.get(), GUI_MODELS.get());
    }

    /** Own settings start from the preset that was active, so switching to them changes nothing at first. */
    public static void choose(Preset preset) {
        if (preset == Preset.CUSTOM && PRESET.get() != Preset.CUSTOM) {
            Settings s = get();
            FPS.set(s.fps);
            DETAIL.set(s.detail);
            LIVE_PHYSICS.set(s.livePhysics);
            CONTACTS.set(s.contacts);
            WEIGHT.set((double) s.weight);
            HAIR_WEIGHT.set((double) s.hairWeight);
            GRAVITY.set((double) s.gravity);
            INERTIA.set((double) s.inertia);
            ANIMATION_DISTANCE.set(s.animationDistance);
            MODEL_DISTANCE.set(s.modelDistance);
            GUI_MODELS.set(s.guiModels);
        }
        PRESET.set(preset);
        SPEC.save(); // otherwise a reload of the watched file could bring the old choice back
    }
}
