package net.kztmc.mc.cinema.entity;

import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.SwingAnimation;

/**
 * Motion shared by all living entities: walking, arms and item use.
 * Independent of the animation time, and stored as integers in the options of the NPC. Part edits are applied on top of it.
 */
public final class EntityMotion {
    private EntityMotion() {}
    /**
     * Walk (-100 to 100 %), 0 = standing.
     * For models swinging with cos, the sign picks the leading leg and the absolute value is the stride.
     * For keyframe models (EntityProfile#walkKeyframe), the absolute value is the position in the walk cycle.
     */
    public static final String WALK = "walk";

    /** Humanoid models only, 1 = aiming */
    public static final String ARMS = "arms";

    /** Progress of using the held item (%). Only one hand is active, and the main hand wins */
    public static final String USE_MAIN = "use_main";
    public static final String USE_OFF = "use_off";

    /** Loaded crossbow (0 or 1). A crossbow being drawn is shown by the use progress */
    public static final String LOADED = "loaded";

    /** Spear attack. The values are indexes into SPEAR_NAMES */
    public static final String SPEAR = "spear";
    public static final String SPEAR_AMOUNT = "spear_amount";
    public static final String[] SPEAR_NAMES = {
            "cinema.ui.right.handmovements.spear.none",
            "cinema.ui.right.handmovements.spear.jab",
            "cinema.ui.right.handmovements.spear.charge"};

    /** 0 % = folded as when standing, 100 % = gliding */
    public static final String ELYTRA = "elytra";

    /** Strength of the kick while the walk slider is at 0 */
    private static final float SWIM_SPEED = 0.6f;

    /** Walk position per tick. One arm stroke takes 26 */
    private static final float SWIM_PHASE_PER_TICK = 0.8f;

    public static final String SWING = "swing";

    public static void apply(Entity e, Map<String, Integer> options, float partialTick) {
        if (!(e instanceof LivingEntity living)) return;

        applyWalk(living, options.getOrDefault(WALK, 0) / 100f, partialTick, e.tickCount + partialTick);

        applyElytra(living, options.getOrDefault(ELYTRA, 0) / 100f);

        int arms = options.getOrDefault(ARMS, 0);
        if (living instanceof Mob mob) {
            mob.setAggressive(arms == 1);   // Zombies raise their arms, skeletons aim the bow
        }

        // The jab is the swing animation that comes with the spear item
        ItemStack mainStack = living.getItemBySlot(EquipmentSlot.MAINHAND);
        int spearMode = isSpear(mainStack) ? options.getOrDefault(SPEAR, 0) : 0;
        int swingPercent = options.getOrDefault(SWING, 0);
        float swing = spearMode == 1 ? options.getOrDefault(SPEAR_AMOUNT, 50) / 100f : swingPercent / 100f;
        applySwing(living, swing, swingAnimationOf(mainStack));
        applyHandUse(living, options, spearMode == 2);
    }

    public static boolean isElytra(ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.GLIDER);
    }

    /** Written directly, because NPCs are not ticked. The values match ElytraAnimationState */
    private static void applyElytra(LivingEntity living, float open) {
        boolean crouching = living.getPose() == Pose.CROUCHING;
        setWings(living, "rotX", crouching ? 0.6981317f : 0.2617994f, 0.34906584f, open);
        setWings(living, "rotY", crouching ? 0.08726646f : 0f, 0f, open);
        setWings(living, "rotZ", crouching ? -0.7853982f : -0.2617994f, -1.5707964f, open);
    }

    private static void setWings(LivingEntity living, String field, float folded, float opened, float open) {
        float value = folded + (opened - folded) * open;
        EntityReflect.setFloat(living.elytraAnimationState, field, value);
        EntityReflect.setFloat(living.elytraAnimationState, field + "Old", value);   // Same value, so interpolation changes nothing
    }

    public static boolean isSpear(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ItemTags.SPEARS);
    }

    /** Shows food and drinks being consumed by default */
    public static int defaultUse(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        String animation = stack.getUseAnimation().name();
        return animation.equals("EAT") || animation.equals("DRINK") ? 50 : 0;
    }

    private static SwingAnimation swingAnimationOf(ItemStack stack) {
        return stack.getOrDefault(DataComponents.ATTACK_ANIMATION, SwingAnimation.DEFAULT);
    }

    /** Rendering uses "position - speed * (1 - partialTick)", so add that part back to show exactly this position */
    private static void applyWalk(LivingEntity living, float walk, float partialTick, float time) {
        WalkAnimationState state = living.walkAnimation;
        EntityProfile profile = EntityProfiles.of(living);
        float cycle = profile.walkCyclePosition();

        float speed;
        float position;
        if (cycle > 0f) {
            // Keyframe walks saturate at a low speed, so the slider picks the position in the cycle instead
            float amount = Math.min(1f, Math.abs(walk));
            speed = amount > 0f ? profile.walkKeyframeIntensity() : 0f;
            position = amount * cycle;
        } else if (living.getPose() == Pose.SWIMMING) {
            // Swimming strokes follow the walk position, so the time slider moves them
            speed = (walk != 0f ? walk : SWIM_SPEED) * profile.walkSpeedMax();
            position = time * SWIM_PHASE_PER_TICK;
        } else {
            speed = walk * profile.walkSpeedMax();
            position = profile.walkPhase();
        }

        EntityReflect.setFloat(state, "speedOld", speed);
        EntityReflect.setFloat(state, "speed", speed);
        EntityReflect.setFloat(state, "position", position + speed * (1.0f - partialTick));
    }

    /**
     * currentSwing: kind of swing, null = not swinging
     * oldAnimation, animation: progress from 0 to 1, written with the same value so interpolation changes nothing
     */
    private static void applySwing(LivingEntity living, float swing, SwingAnimation animation) {
        Object swingState = EntityReflect.getObject(living, "swingState");
        if (swingState == null) return;

        var current = living.getCurrentSwing();
        if (swing > 0f) {
            if (current == null || !current.animation().equals(animation)) {   // The kind changed, so start a new swing
                EntityReflect.setObject(swingState, "currentSwing", null);
                living.swing(InteractionHand.MAIN_HAND, animation, false);
            }
        } else if (current != null) {
            EntityReflect.setObject(swingState, "currentSwing", null);
        }

        EntityReflect.setFloat(swingState, "oldAnimation", swing);
        EntityReflect.setFloat(swingState, "animation", swing);
    }

    /**
     * Bows, tridents, shields, food, spear charges and so on.
     * NPCs are not ticked, so the item, the remaining time and the flags are written directly.
     * spearCharge: show a spear charge as the use of the main hand
     */
    private static void applyHandUse(LivingEntity living, Map<String, Integer> options, boolean spearCharge) {
        ItemStack mainStack = living.getItemBySlot(EquipmentSlot.MAINHAND);
        ItemStack offStack = living.getItemBySlot(EquipmentSlot.OFFHAND);

        boolean loaded = options.getOrDefault(LOADED, 0) == 1;
        for (ItemStack held : List.of(mainStack, offStack)) {
            if (held.is(Items.CROSSBOW)) {
                if (loaded) {
                    held.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStackTemplate(Items.ARROW)));
                } else {
                    held.remove(DataComponents.CHARGED_PROJECTILES);
                }
            }
        }

        int main = spearCharge
                ? options.getOrDefault(SPEAR_AMOUNT, 50)
                : options.getOrDefault(USE_MAIN, defaultUse(mainStack));
        int off = options.getOrDefault(USE_OFF, defaultUse(offStack));
        // A loaded crossbow is held ready, not being drawn
        if (loaded && mainStack.is(Items.CROSSBOW)) main = 0;
        if (loaded && offStack.is(Items.CROSSBOW)) off = 0;

        EquipmentSlot slot;
        InteractionHand hand;
        int percent;
        if (main > 0 && !mainStack.isEmpty()) {
            slot = EquipmentSlot.MAINHAND;
            hand = InteractionHand.MAIN_HAND;
            percent = main;
        } else if (off > 0 && !offStack.isEmpty()) {
            slot = EquipmentSlot.OFFHAND;
            hand = InteractionHand.OFF_HAND;
            percent = off;
        } else {
            if (living.isUsingItem()) {
                EntityReflect.setObject(living, "useItem", ItemStack.EMPTY);
                EntityReflect.setInt(living, "useItemRemaining", 0);
                EntityReflect.invokeFirst(living, List.of("setLivingEntityFlag"), 1, false);
                EntityReflect.invokeFirst(living, List.of("setLivingEntityFlag"), 2, false);
            }
            return;
        }

        ItemStack stack = living.getItemBySlot(slot);
        int duration = stack.getUseDuration(living);
        int used = Math.round(fullUseTicks(stack, duration) * percent / 100f);
        EntityReflect.setObject(living, "useItem", stack);
        EntityReflect.setInt(living, "useItemRemaining", duration - used);
        EntityReflect.invokeFirst(living, List.of("setLivingEntityFlag"), 1, true);                              // Using an item
        EntityReflect.invokeFirst(living, List.of("setLivingEntityFlag"), 2, hand == InteractionHand.OFF_HAND);  // Off hand
    }

    /** Ticks that count as 100 % */
    private static int fullUseTicks(ItemStack stack, int duration) {
        if (stack.is(Items.BOW)) return 20;
        if (stack.is(Items.CROSSBOW)) return 25;
        if (stack.is(Items.TRIDENT)) return 10;
        if (isSpear(stack)) return 40;
        return duration > 0 && duration < 400 ? duration : 20;   // Food uses its real duration, long ones such as shields use 20
    }
}