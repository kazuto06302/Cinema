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
 * 生き物(LivingEntity)共通の動き。歩行、腕のポーズ、手に持つものの使用モーション。
 * アニメーション時間とは独立で、NPCごとの options に整数で保存される。
 * ここは「状態を書く層」。将来のPose(部位ごとの角度の調整)は、この上に重ねる。
 */
public final class EntityMotion {
    private EntityMotion() {}
    /**
     * 歩行(%、-100〜100)。0で直立。
     *  - 手足が cos で振れるモデル: プラスとマイナスで前に出る足が入れ替わる。絶対値が歩幅。
     *  - キーフレームで歩くモデル(EntityProfile#walkKeyframe): 絶対値が、歩行の周期のどこにいるか。
     */
    public static final String WALK = "walk";

    /** 腕のポーズ。ヒト型のモデルだけで使う。1 で構える */
    public static final String ARMS = "arms";

    /** 手に持つものの使用モーションの進み具合(%)。メインとオフのどちらか1つだけが有効(メイン優先) */
    public static final String USE_MAIN = "use_main";
    public static final String USE_OFF = "use_off";

    /** クロスボウを装填済みの構えにするか(0/1)。装填中(引いている途中)は、使用モーションで出す */
    public static final String LOADED = "loaded";

    /** 槍の攻撃方法(メインハンドが槍のとき)。番号は SPEAR_NAMES(翻訳キー)の並び */
    public static final String SPEAR = "spear";
    public static final String SPEAR_AMOUNT = "spear_amount";
    public static final String[] SPEAR_NAMES = {
            "cinema.ui.right.handmovements.spear.none",
            "cinema.ui.right.handmovements.spear.jab",
            "cinema.ui.right.handmovements.spear.charge"};

    /** エリトラの開き具合(%)。0 で畳んだ姿(立っているときと同じ)、100 で滑空中の姿 */
    public static final String ELYTRA = "elytra";

    /** 水泳の、足のバタ足の強さ(歩行スライダーが0のとき) */
    private static final float SWIM_SPEED = 0.6f;

    /** 水泳の、1tickあたりの歩行の位置の進み。腕のかきは、26で1周する */
    private static final float SWIM_PHASE_PER_TICK = 0.8f;

    /** 腕を振る進み具合(0〜100%)。ARMS は「構える」(0/1)だけに使う */
    public static final String SWING = "swing";

    /**
     * NPCの状態に反映する。
     * partialTick は、描画に使う補間値(時間スライダーの小数部分)。
     */
    public static void apply(Entity e, Map<String, Integer> options, float partialTick) {
        if (!(e instanceof LivingEntity living)) return;

        applyWalk(living, options.getOrDefault(WALK, 0) / 100f, partialTick, e.tickCount + partialTick);

        applyElytra(living, options.getOrDefault(ELYTRA, 0) / 100f);

        int arms = options.getOrDefault(ARMS, 0);
        if (living instanceof Mob mob) {
            mob.setAggressive(arms == 1);   // 構える: ゾンビは腕を上げ、スケルトンは弓を構える
        }

        // 振る動作。槍は、アイテムが持つ「突き」の動きで振る(突き = 槍の左クリック攻撃)
        ItemStack mainStack = living.getItemBySlot(EquipmentSlot.MAINHAND);
        int spearMode = isSpear(mainStack) ? options.getOrDefault(SPEAR, 0) : 0;
        int swingPercent = options.getOrDefault(SWING, 0);
        float swing = spearMode == 1 ? options.getOrDefault(SPEAR_AMOUNT, 50) / 100f : swingPercent / 100f;
        applySwing(living, swing, swingAnimationOf(mainStack));
        applyHandUse(living, options, spearMode == 2);
    }

    // ---- エリトラ ----

    /** 背中に羽が出る装備か(エリトラと、同じように滑空できるもの) */
    public static boolean isElytra(ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.GLIDER);
    }

    /** 羽の角度(ラジアン)。NPCはティックされず、バニラの計算が動かないので、直接書く。数値は ElytraAnimationState と同じ */
    private static void applyElytra(LivingEntity living, float open) {
        boolean crouching = living.getPose() == Pose.CROUCHING;
        setWings(living, "rotX", crouching ? 0.6981317f : 0.2617994f, 0.34906584f, open);
        setWings(living, "rotY", crouching ? 0.08726646f : 0f, 0f, open);
        setWings(living, "rotZ", crouching ? -0.7853982f : -0.2617994f, -1.5707964f, open);
    }

    private static void setWings(LivingEntity living, String field, float folded, float opened, float open) {
        float value = folded + (opened - folded) * open;
        EntityReflect.setFloat(living.elytraAnimationState, field, value);
        EntityReflect.setFloat(living.elytraAnimationState, field + "Old", value);   // 補間されても、同じ値になるように
    }

    // ---- アイテムの判定 ----

    public static boolean isSpear(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ItemTags.SPEARS);
    }

    /** 食べ物・飲み物を持っているときの、使用モーションの初期値(%)。食べているところの見た目になる */
    public static int defaultUse(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        String animation = stack.getUseAnimation().name();
        return animation.equals("EAT") || animation.equals("DRINK") ? 50 : 0;
    }

    private static SwingAnimation swingAnimationOf(ItemStack stack) {
        return stack.getOrDefault(DataComponents.ATTACK_ANIMATION, SwingAnimation.DEFAULT);
    }

    // ---- 歩行 ----

    /**
     * 描画側の歩行の位置は「位置 - 強さ × (1 - 補間値)」なので、補間値の分を足して、表示される位置が指定どおりになるようにする。
     */
    private static void applyWalk(LivingEntity living, float walk, float partialTick, float time) {
        WalkAnimationState state = living.walkAnimation;
        EntityProfile profile = EntityProfiles.of(living);
        float cycle = profile.walkCyclePosition();

        float speed;
        float position;
        if (cycle > 0f) {
            // キーフレームの歩行は、強さが少しで飽和するので、スライダーは周期の位置として使う。振れ幅は、プロフィールの値
            float amount = Math.min(1f, Math.abs(walk));
            speed = amount > 0f ? profile.walkKeyframeIntensity() : 0f;
            position = amount * cycle;
        } else if (living.getPose() == Pose.SWIMMING) {
            // 水泳: 腕のかきと足のバタ足は、歩行の位置で決まる。時間スライダーで、位相が動く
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

    // ---- 腕を振る ----

    /**
     * 腕を振る動作。LivingEntity#swingState(SwingState)の次の状態を使う。
     *   currentSwing : 振りの情報(種類)。null だと、描画側が「振っていない」と扱う
     *   oldAnimation / animation : 進み具合(0〜1)。同じ値にして、補間値に左右されないようにする
     */
    private static void applySwing(LivingEntity living, float swing, SwingAnimation animation) {
        Object swingState = EntityReflect.getObject(living, "swingState");
        if (swingState == null) return;

        var current = living.getCurrentSwing();   // 振っていないときは null
        if (swing > 0f) {
            if (current == null || !current.animation().equals(animation)) {   // 種類が変わったら、振り直す
                EntityReflect.setObject(swingState, "currentSwing", null);
                living.swing(InteractionHand.MAIN_HAND, animation, false);
            }
        } else if (current != null) {
            EntityReflect.setObject(swingState, "currentSwing", null);
        }

        EntityReflect.setFloat(swingState, "oldAnimation", swing);
        EntityReflect.setFloat(swingState, "animation", swing);
    }

    // ---- 手に持つものの使用モーション ----

    /**
     * 弓を引く・トライデントを構える・盾を構える・食べる・槍で突進する、など。
     * NPCはティックされないので、使用中の状態(使っているアイテム・残り時間・フラグ)を直接書く。
     * 描画側は「使用時間 - 残り時間」で、引き絞りの進み具合を決める。
     * @param spearCharge 槍の突進(チャージ)を、メインハンドの使用モーションとして出す
     */
    private static void applyHandUse(LivingEntity living, Map<String, Integer> options, boolean spearCharge) {
        ItemStack mainStack = living.getItemBySlot(EquipmentSlot.MAINHAND);
        ItemStack offStack = living.getItemBySlot(EquipmentSlot.OFFHAND);

        // クロスボウの装填済み(矢をつがえた構え)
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
        // 装填済みのクロスボウは、「引いている途中」ではなく、構えた姿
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
            if (living.isUsingItem()) {   // 使用を解除する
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
        EntityReflect.invokeFirst(living, List.of("setLivingEntityFlag"), 1, true);                              // 使用中
        EntityReflect.invokeFirst(living, List.of("setLivingEntityFlag"), 2, hand == InteractionHand.OFF_HAND);  // オフハンドか
    }

    /** 100%に当たる、使用の時間(tick) */
    private static int fullUseTicks(ItemStack stack, int duration) {
        if (stack.is(Items.BOW)) return 20;
        if (stack.is(Items.CROSSBOW)) return 25;
        if (stack.is(Items.TRIDENT)) return 10;
        if (isSpear(stack)) return 40;
        return duration > 0 && duration < 400 ? duration : 20;   // 食べ物などは、本来の使用時間。盾などの長いものは、20
    }
}