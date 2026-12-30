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
 * 自然回血、食物、藥水、本模組的回血、法術模組的治療都不算。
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
        if (mods.isEmpty() || !fromTrinket(mods)) return;
        ArrayDeque<Given> book = BOOK.computeIfAbsent(player, k -> new ArrayDeque<>());
        long now = player.level().getGameTime();
        while (!book.isEmpty() && (now - book.peek().time >= WINDOW || now < book.peek().time)) book.poll();
        double used = 0.0;
        for (Given g : book) used += g.amount;
        double left = Math.max(0.0, s.trinketHeal() * WINDOW / 20.0 * player.getMaxHealth() - used);
        double give = Math.min(Math.min(event.getAmount(), missing), left);
        if (give > 0.0) book.add(new Given(now, give));
        event.setAmount((float) give);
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

    /** 從 LivingEntity.heal 往外找第一個不屬於原版與載入器的程式，看它是不是這些模組的。 */
    private static boolean fromTrinket(Set<String> mods) {
        Set<String> modules = new HashSet<>();
        for (String id : mods) {
            var file = ModList.get().getModFileById(id);
            if (file != null) modules.add(file.moduleName());
        }
        return WALKER.walk(frames -> {
            var it = frames.dropWhile(f -> !(f.getMethodName().equals("heal") && f.getClassName().startsWith("net.minecraft."))).skip(1).limit(48).iterator();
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
    public static void clear(ServerPlayer player) { BOOK.remove(player); }
}
