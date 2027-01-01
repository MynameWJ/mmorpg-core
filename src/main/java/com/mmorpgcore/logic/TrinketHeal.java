package com.mmorpgcore.logic;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;

/**
 * 其他模組的飾品回血：戰鬥中每秒最多回最大血量的幾分之幾，脫離戰鬥不限制。
 * 看「是誰叫玩家回血」：身上 (或附近隊友身上) 飾品所屬的模組直接叫的才算。
 * 飾品給的再生狀態也算。自然回血、食物、自己喝的藥水、本模組的回血、法術模組的治療都不算。
 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class TrinketHeal {
    private TrinketHeal() {}

    private static final double AURA = 32.0;
    private static final int WINDOW = 40; // 2 秒一結，讓一次回比較多的飾品不會被切掉
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private record Given(long time, double amount) {}
    private static final Map<ServerPlayer, ArrayDeque<Given>> BOOK = new WeakHashMap<>();

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHeal(LivingHealEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getAmount() <= 0.0F || !RpgService.isRealPlayer(player)) return;
        RpgSetting s = RpgSetting.get();
        double missing = player.getMaxHealth() - player.getHealth();
        if (s.trinketHeal() <= 0.0 || missing <= 0.0 || !ClassAbilities.fighting(player)) return;
        Set<String> mods = trinketMods(player, s.trinketHealExempt());
        if (mods.isEmpty() || !fromTrinket(mods, "heal") && !regen(player)) return;
        ArrayDeque<Given> book = BOOK.computeIfAbsent(player, k -> new ArrayDeque<>());
        long now = player.level().getGameTime();
        while (!book.isEmpty() && (now - book.peek().time >= WINDOW || now < book.peek().time)) book.poll();
        double used = 0.0;
        for (Given g : book) used += g.amount;
        double left = Math.max(0.0, s.trinketHeal() * WINDOW / 20.0 * player.getMaxHealth() - used);
        double give = Math.min(Math.min(event.getAmount(), missing), left);
        List<String> known = ConfigManager.mob().trinketMods();
        if (CurioCompat.wearsOther(player, known) && !CurioCompat.cursed(player)) give = TrinketGuard.heal(player, give);
        if (give > 0.0) book.add(new Given(now, give));
        event.setAmount((float) give);
    }

    /** 飾品給的狀態 (再生、力量)：每一級各給到什麼時候 (好幾件飾品會輪流給不同級)。自己喝的藥水等級更高的話就不算飾品的。 */
    private static final Map<ServerPlayer, Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, Map<Integer, Long>>> GIFTS = new WeakHashMap<>();
    private static final List<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>> WATCH = List.of(net.minecraft.world.effect.MobEffects.REGENERATION, net.minecraft.world.effect.MobEffects.DAMAGE_BOOST, net.minecraft.world.effect.MobEffects.DIG_SPEED, net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, net.minecraft.world.effect.MobEffects.ABSORPTION);

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEffect(net.neoforged.neoforge.event.entity.living.MobEffectEvent.Added event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getEffectInstance() == null || WATCH.stream().noneMatch(w -> event.getEffectInstance().is(w))) return;
        RpgSetting s = RpgSetting.get();
        if (!RpgService.isRealPlayer(player)) return;
        Set<String> mods = trinketMods(player, s.trinketHealExempt());
        if (mods.isEmpty() || !fromTrinket(mods, "addEffect")) return;
        int length = event.getEffectInstance().isInfiniteDuration() ? 1200 : event.getEffectInstance().getDuration();
        GIFTS.computeIfAbsent(player, k -> new java.util.HashMap<>()).computeIfAbsent(event.getEffectInstance().getEffect(), k -> new java.util.HashMap<>())
                .merge(event.getEffectInstance().getAmplifier(), player.level().getGameTime() + length, Math::max);
    }

    /** 別人的飾品丟過來的虛弱：玩家的攻擊力只有十幾，扣掉八點等於打不動人，所以對玩家無效 (對怪物照舊)。 */
    @SubscribeEvent
    public static void onWeaken(net.neoforged.neoforge.event.entity.living.MobEffectEvent.Applicable event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getEffectInstance() == null || !event.getEffectInstance().is(net.minecraft.world.effect.MobEffects.WEAKNESS)) return;
        RpgSetting s = RpgSetting.get();
        if (s.trinketWeaken() || !RpgService.isRealPlayer(player)) return;
        Set<String> mods = trinketMods(player, s.trinketHealExempt());
        if (!mods.isEmpty() && fromTrinket(mods, "addEffect")) event.setResult(net.neoforged.neoforge.event.entity.living.MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
    }

    /** 被飾品虛弱的怪：到什麼時候。 */
    private static final Map<net.minecraft.world.entity.Mob, Long> WEAK = new WeakHashMap<>();

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onWeakenMob(net.neoforged.neoforge.event.entity.living.MobEffectEvent.Added event) {
        if (!(event.getEntity() instanceof net.minecraft.world.entity.Mob mob) || mob.level().isClientSide || event.getEffectInstance() == null || !event.getEffectInstance().is(net.minecraft.world.effect.MobEffects.WEAKNESS)) return;
        long now = mob.level().getGameTime(), end = now + (event.getEffectInstance().isInfiniteDuration() ? 1200 : event.getEffectInstance().getDuration());
        if (WEAK.getOrDefault(mob, 0L) >= end) return;
        List<String> known = ConfigManager.mob().trinketMods();
        Set<String> mods = new HashSet<>();
        for (Player near : mob.level().players()) if (near.distanceToSqr(mob) <= AURA * AURA) for (String id : CurioCompat.otherSources(near, known)) if (id.indexOf(':') < 0) mods.add(id);
        if (!mods.isEmpty() && fromTrinket(mods, "addEffect")) WEAK.put(mob, end);
    }

    /** 飾品給怪的虛弱讓牠的攻擊力剩幾成 (1 = 沒有)。 */
    public static double weakened(net.minecraft.world.entity.Mob mob) {
        if (!mob.hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS) || WEAK.getOrDefault(mob, 0L) < mob.level().getGameTime()) return 1.0;
        var attack = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        if (attack == null) return 1.0;
        double with = attack.getValue(), without = TrinketHealth.total(attack, Set.of("minecraft:effect.weakness"));
        return without <= 0.0 || with >= without ? 1.0 : Math.max(0.05, with / without);
    }

    /** 飾品給的抗性讓這一下剩幾成 (1 = 沒有)。 */
    public static double resisted(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source) {
        var r = net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE;
        if (source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_EFFECTS) || source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_RESISTANCE) || !gifted(player, r)) return 1.0;
        return Math.max(0.2, 1.0 - 0.2 * (player.getEffect(r).getAmplifier() + 1));
    }

    /** 身上這個狀態現在是不是飾品給的。 */
    static boolean gifted(ServerPlayer player, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
        Map<Integer, Long> given = GIFTS.getOrDefault(player, Map.of()).get(effect);
        var now = player.getEffect(effect);
        return given != null && now != null && given.entrySet().stream().anyMatch(g -> g.getKey() >= now.getAmplifier() && g.getValue() >= player.level().getGameTime());
    }

    /** 現在這一口是不是飾品給的再生補的。 */
    private static boolean regen(ServerPlayer player) {
        if (!RpgSetting.get().trinketHealEffects() || !gifted(player, net.minecraft.world.effect.MobEffects.REGENERATION)) return false;
        return WALKER.walk(frames -> frames.dropWhile(f -> !(f.getMethodName().equals("heal") && f.getClassName().startsWith("net.minecraft."))).skip(1).limit(6)
                .anyMatch(f -> f.getClassName().equals("net.minecraft.world.effect.RegenerationMobEffect")));
    }

    /** 自己與附近玩家戴的飾品屬於哪些模組 (飾品光環會幫隊友回血)。 */
    private static Set<String> trinketMods(ServerPlayer player, List<String> exempt) {
        List<String> known = ConfigManager.mob().trinketMods();
        Set<String> out = new HashSet<>();
        for (Player near : player.level().players()) {
            if (near != player && near.distanceToSqr(player) > AURA * AURA) continue;
            for (String id : CurioCompat.otherSources(near, known)) if (id.indexOf(':') < 0 && !exempt.contains(id)) out.add(id);
        }
        return out;
    }

    /** 從 LivingEntity 的 heal 或 addEffect 往外找第一個不屬於原版與載入器的程式，看它是不是這些模組的。 */
    private static boolean fromTrinket(Set<String> mods, String call) {
        Set<String> modules = new HashSet<>();
        for (String id : mods) {
            var file = ModList.get().getModFileById(id);
            if (file != null) modules.add(file.moduleName());
        }
        return WALKER.walk(frames -> {
            var it = frames.dropWhile(f -> !(f.getMethodName().equals(call) && f.getClassName().startsWith("net.minecraft."))).skip(1).limit(48).iterator();
            while (it.hasNext()) {
                StackWalker.StackFrame f = it.next();
                String cls = f.getClassName(), method = f.getMethodName();
                if (cls.startsWith("net.minecraft.")) {
                    if (method.indexOf('$') >= 0 && mods.stream().anyMatch(mixedIn(method))) return true; // 用 mixin 塞進原版的
                    if (cls.startsWith("net.minecraft.world.food.") || cls.startsWith("net.minecraft.world.effect.")) return false; // 自然回血、藥水
                    continue;
                }
                if (cls.startsWith("java.") || cls.startsWith("jdk.") || cls.startsWith("net.neoforged.")) continue;
                String module = f.getDeclaringClass().getModule().getName();
                return module != null && modules.contains(module);
            }
            return false;
        });
    }

    private static Predicate<String> mixedIn(String method) { return id -> method.contains("$" + id + "$"); }

    /** 自動測試用：重新計算這段時間回了多少。 */
    public static void clear(ServerPlayer player) { BOOK.remove(player); GIFTS.remove(player); }
}
