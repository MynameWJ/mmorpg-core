package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.util.ModCompat;
import net.minecraft.world.entity.Mob;

/**
 * 測試用：真實玩家存檔挨打。sim part = take@攻擊者,攻擊者@挨打的人/挨打的人@次數。
 * 攻擊者寫怪物 ID (. . 代替冒號) 或玩家編號 (照戴飾品)；挨打的人分「不還手」「還手」，飾品「all」「none」。
 */
final class TakeCase {
    private TakeCase() {}

    private static final java.util.Map<java.util.UUID, java.util.Map<String, Double>> HEAL = new java.util.HashMap<>();
    /** 每一口血是誰補的：呼叫 heal 的那一層。 */
    /** 近戰每一下：攻擊力屬性、進我們公式前的傷害、最後扣多少 (SIMDMG)。 */
    static void watch() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, (net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre e) -> {
            if (e.getSource().getEntity() instanceof net.minecraft.server.level.ServerPlayer p && e.getSource().is(net.minecraft.tags.DamageTypeTags.IS_PLAYER_ATTACK)) out(f("揮\t%d\t攻擊力%.1f\t原始%.1f\t扣甲後%.1f\t血%.0f\t%s\t攻速%.2f\t飾品攻%.3f\t%s", server.getTickCount(), p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE), e.getOriginalDamage(), e.getNewDamage(), p.getHealth(), p.getActiveEffects().stream().map(x -> x.getEffect().unwrapKey().get().location().getPath() + (x.getAmplifier() + 1)).toList(), p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED), com.mmorpgcore.logic.TrinketHealth.power(p, 84, p.damageSources().playerAttack(p), e.getEntity())[0], p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE).getModifiers()));
        });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, true, net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent.class, e -> {
            if (e.getEntity() instanceof Mob m && e.getSource().getEntity() instanceof net.minecraft.server.level.ServerPlayer) out(f("去\t%d\t%s\t%.1f\t取消%s\t怪無敵%d", server.getTickCount(), e.getSource().typeHolder().unwrapKey().get().location().getPath(), e.getAmount(), e.isCanceled(), m.invulnerableTime));
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer v && e.getSource().getEntity() instanceof Mob m) out(f("來\t%d\t血%.1f\t盾%.1f\t%s\t%.1f\t取消%s\t無敵%d\t距離%.1f\t怪%s", server.getTickCount(), v.getHealth(), v.getAbsorptionAmount(), e.getSource().typeHolder().unwrapKey().get().location().getPath(), e.getAmount(), e.isCanceled(), v.invulnerableTime, m.distanceTo(v), m.getActiveEffects().stream().map(x -> x.getEffect().unwrapKey().get().location().getPath() + (x.getAmplifier() + 1)).toList()));
        });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, true, net.neoforged.neoforge.event.entity.living.LivingDeathEvent.class, e -> {
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer v) out(f("死\t%d\t取消%s\t血%.1f\t無敵%d", server.getTickCount(), e.isCanceled(), v.getHealth(), v.invulnerableTime));
        });
        com.mmorpgcore.event.RpgEventHandlers.onShield = v -> out(f("擋\t%.1f\t%.1f\t%.1f", v[0], v[1], v[2]));
        com.mmorpgcore.event.RpgEventHandlers.onLate = (a, b) -> out(f("倍\t%.2f\t%.2f", a, b));
    }
    private static void healed(net.neoforged.neoforge.event.entity.living.LivingHealEvent e) {
        if (!(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) || e.isCanceled()) return;
        double real = Math.min(e.getAmount(), p.getMaxHealth() - p.getHealth());
        if (real <= 0) return;
        String who = "?";
        boolean seen = false;
        for (StackTraceElement f : new Throwable().getStackTrace()) {
            if (f.getMethodName().equals("heal")) { seen = true; continue; }
            if (seen) { who = f.getClassName().replaceAll(".*\\.", "") + "." + f.getMethodName().replaceAll("\\$.*", ""); break; }
        }
        HEAL.computeIfAbsent(p.getUUID(), k -> new java.util.TreeMap<>()).merge(who, real, Double::sum);
    }

    static void register() {
        if (System.getenv("SIMDMG") != null) watch();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, TakeCase::healed);
        String[] w = PART.replace("..", ":").split("@");
        int times = Integer.parseInt(w[3]);
        for (String foe : w[1].split(",")) for (String curio : System.getenv().getOrDefault("TAKECURIO", "all;none").split(";")) BATCHES.add(() -> {
            RealTest.count();
            server.setPvpAllowed(true);
            for (String v : w[2].split("/")) for (boolean back : new boolean[] {false, true}) for (int n = 0; n < times; n++) {
                boolean man = !foe.contains(":");
                if (man && foe.equals(v)) continue;
                take(foe, man, Integer.parseInt(v) - 1, curio, back);
            }
        });
    }

    private static void take(String foe, boolean man, int vi, String curio, boolean back) {
        Arena a = arena("挨打");
        a.limit = 20 * 62;
        a.endless = man;
        double[] hp = {0};
        int[] miss = {0};
        java.util.function.Consumer<Bot>[] mind = new java.util.function.Consumer[2];
        a.setup = x -> {
            Bot b = RealTest.make(x, vi);
            mind[0] = b.brain;
            b.brain = null;
            if (man) {
                Bot k = RealTest.make(x, Integer.parseInt(foe) - 1);
                mind[1] = k.brain;
                k.brain = null;
                k.rival = b;
                b.rival = k;
                b.p.moveTo(x.pos.x, x.pos.y, x.pos.z, 0, 0);
                k.p.moveTo(x.pos.x, x.pos.y, x.pos.z + 6, 180, 0);
            } else mob(x, foe, RealTest.level(vi), 0, 6);
        };
        a.tick = x -> {
            Bot b = x.bots.get(0), k = man ? x.bots.get(1) : null;
            if (x.time <= 40) {
                for (Mob m : x.mobs) { m.setNoAi(x.time < 40); m.setHealth(m.getMaxHealth()); }
                if (x.time == 2 || x.time == 5 || x.time == 9 || x.time == 14 || x.time == 20) {
                    miss[0] = RealTest.wear(b, vi, curio);
                    if (k != null) miss[0] += RealTest.wear(k, Integer.parseInt(foe) - 1, System.getenv().getOrDefault("TAKEFOE", "all"));
                }
                for (Bot o : x.bots) { o.p.setHealth(o.p.getMaxHealth()); o.dealt = o.taken = o.healed = 0; o.hits.clear(); o.lowest = 1; if (ModCompat.isLoaded(ModCompat.IRONS_SPELLBOOKS)) SimMods.fill(o); }
                hp[0] = b.p.getMaxHealth();
                if (x.time == 40) { HEAL.remove(b.p.getUUID()); if (back) b.brain = mind[0]; if (k != null) k.brain = mind[1]; CurioCompat.forget(); }
                return;
            }
            if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && b.p.isAlive()) anger(m, b.p);
            if (b.diedAt >= 0 || k != null && k.diedAt >= 0) x.limit = Math.min(x.limit, x.time);
        };
        a.end = x -> {
            Bot b = x.bots.get(0);
            double sec = Math.max(0.05, x.time / 20.0 - 2);
            boolean foeDead = man ? x.bots.get(1).diedAt >= 0 : x.mobs.stream().noneMatch(net.minecraft.world.entity.LivingEntity::isAlive);
            double sum = b.hits.stream().mapToDouble(d -> d).sum(), max = b.hits.stream().mapToDouble(d -> d).max().orElse(0);
            out(f("挨打\t%s\t%s\t%s\t%s\t%s\t%.1f秒\t血%.0f\t%d下\t平均%.2f\t最大%.2f\t每秒受傷%.2f\t每秒回血%.2f\t最低%.0f%%\t還擊每秒%.1f\t缺%d\t%s\t效果%s", man ? RealTest.job(Integer.parseInt(foe) - 1) : foe, RealTest.job(vi), back ? "還手" : "不還手", curio,
                    b.diedAt >= 0 ? "被打死" : foeDead ? "打贏" : "沒死", sec, hp[0], b.hits.size(), b.hits.isEmpty() ? 0 : sum / b.hits.size(), max, b.taken / sec, b.healed / sec, 100 * (b.diedAt >= 0 ? 0 : b.lowest), b.dealt / sec, miss[0],
                    HEAL.getOrDefault(b.p.getUUID(), java.util.Map.of()).entrySet().stream().map(e -> f("%s=%.2f", e.getKey(), e.getValue() / sec)).toList(), b.p.getActiveEffects().stream().map(e -> e.getEffect().unwrapKey().get().location().getPath() + (e.getAmplifier() + 1)).toList()));
            if (System.getenv("SIMDMG") != null) for (var at : net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.holders().toList()) { var in = b.p.getAttribute(at); if (in != null && !in.getModifiers().isEmpty()) out(f("屬性\t%s\t%s\t%.3f\t%s", curio, at.key().location(), in.getValue(), in.getModifiers().stream().map(m -> m.id() + "=" + f("%.2f", m.amount()) + m.operation().name().charAt(m.operation().name().length() - 1)).toList())); }
            for (Bot o : x.bots) { cmd(o.p, "curios clear @s"); cmd(o.p, "curios reset @s"); }
        };
    }
}
