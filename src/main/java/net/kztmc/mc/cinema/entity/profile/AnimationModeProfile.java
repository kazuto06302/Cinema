package net.kztmc.mc.cinema.entity.profile;

import java.util.Locale;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.profile.animation.AnimationStates;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/**
 * Base for profiles where a mode plays exactly one AnimationState, moved by the time slider.
 * If a length in seconds is given, 0 to 40 on the slider covers the whole motion. Without one (loops such as idle) it plays at
 * its real speed.
 * The elapsed time is set through ageInTicks of the render state, since the start tick is an integer and would lose precision.
 */
public abstract class AnimationModeProfile extends EntityProfile {
    /** Upper end of the time slider, same as the default animTickMax */
    private static final float FIT_TICKS = 40f;

    private final String optionKey;
    private final String[] fields;
    private final float[] seconds;

    protected AnimationModeProfile(String optionKey, String label, String[] names, String[] fields, String... ids) {
        this(optionKey, label, names, fields, null, ids);
    }

    /**
     * fields: AnimationState field per mode, null = plays nothing
     * seconds: length per mode, null or 0 = real speed
     */
    protected AnimationModeProfile(String optionKey, String label, String[] names, String[] fields,
                                   float[] seconds, String... ids) {
        super(ids);
        this.optionKey = optionKey;
        this.fields = fields;
        this.seconds = seconds != null ? seconds.clone() : new float[fields.length];
        choice(optionKey, label, 0, names);
    }

    private int modeOf(Map<String, Integer> options) {
        return Mth.clamp(options.getOrDefault(optionKey, 0), 0, fields.length - 1);
    }

    private float scaleOf(int mode) {
        return seconds[mode] > 0f ? seconds[mode] * 20f / FIT_TICKS : 1f;
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int mode = modeOf(options);
        for (int i = 0; i < fields.length; i++) {
            if (fields[i] == null) continue;
            if (i == mode) {
                AnimationStates.play(e, fields[i]);
            } else {
                AnimationStates.stop(e, fields[i]);
            }
        }
        onMode(e, mode, time);
    }

    @Override
    public void adjustRenderState(Entity e, Object state, float time, Map<String, Integer> options) {
        int mode = modeOf(options);
        if (fields[mode] != null) {
            EntityReflect.setFloat(state, "ageInTicks", time * scaleOf(mode));
        }
    }

    /** Settings of a mode other than the AnimationState, such as flags */
    protected void onMode(Entity e, int mode, float time) {}

    public String optionKey() {
        return optionKey;
    }

    public boolean hasField(int mode) {
        return mode >= 0 && mode < fields.length && fields[mode] != null;
    }

    public float secondsOf(int mode) {
        return seconds[mode];
    }

    public void setSeconds(int mode, float value) {
        seconds[mode] = value;
    }

    public String secondsLine() {
        StringBuilder sb = new StringBuilder("new float[] {");
        for (int i = 0; i < seconds.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(String.format(Locale.ROOT, "%.2ff", seconds[i]));
        }
        return sb.append("}").toString();
    }
}