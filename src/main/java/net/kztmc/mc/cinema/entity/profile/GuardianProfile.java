package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** The spikes and the tail use their own state, so repeat the vanilla update for resting in water */
public final class GuardianProfile extends EntityProfile {
    private static final class State {
        float spikes;
        float tail;
        float tailSpeed;

        void step() {
            tailSpeed += (0.125f - tailSpeed) * 0.2f;
            tail += tailSpeed;
            spikes += (1.0f - spikes) * 0.06f;   // A larger factor extends the spikes sooner
        }
    }

    public GuardianProfile() {
        super("minecraft:guardian", "minecraft:elder_guardian");
        defaultAnim(20);   // Spikes extended
    }

    @Override
    public void applyAnim(Entity e, float time) {
        int n = (int) Math.floor(time);
        State s = new State();
        for (int i = 0; i < Math.min(n, 400); i++) s.step();

        float spikesO = s.spikes;
        float tailO = s.tail;
        s.step();

        EntityReflect.setFloat(e, "clientSideSpikesAnimationO", spikesO);
        EntityReflect.setFloat(e, "clientSideSpikesAnimation", s.spikes);
        EntityReflect.setFloat(e, "clientSideTailAnimationO", tailO);
        EntityReflect.setFloat(e, "clientSideTailAnimation", s.tail);
        EntityReflect.setFloat(e, "clientSideTailAnimationSpeed", s.tailSpeed);
    }
}