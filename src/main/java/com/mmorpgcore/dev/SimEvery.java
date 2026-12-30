package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * 1~60 級每一等都打。every@種類@對象@slow|fast[@起始等級@結束等級[@時限秒數]]：slow = 有槍 (要即時)、fast = 沒有槍 (加速)。
 * 種類：solo 單挑、team 組隊、weapon.武器 = 拿那種武器單挑、out.武器 = 量輸出、stand = 站著挨打。
 * 對象：實體 ID (冒號寫成 ..)，或 mobs / low5 / high5 / geared。
 */
final class SimEvery {
    private SimEvery() {}

    private static final String[][] TEAMS = {{"GUARDIAN", "PRIEST", "WARRIOR"}, {"GUARDIAN", "PRIEST", "ASSASSIN"}, {"GUARDIAN", "PRIEST", "ARCHER"}, {"GUARDIAN", "PRIEST", "MAGE"},
            {"GUARDIAN", "PRIEST", "GUNNER"}, {"WARRIOR", "MAGE"}, {"MAGE", "GUNNER"}, {"GUARDIAN", "PRIEST", "WARRIOR", "MAGE"}, {"GUARDIAN", "PRIEST", "MAGE", "GUNNER"}};

    private static int limit; // 0 = 照種類預設

    static void register() {
        Thread guard = new Thread(() -> { // 卡住時自己結束，讓下一批繼續
            try { Thread.sleep(35 * 60_000L); } catch (InterruptedException e) { return; }
            System.out.println("[模擬] FAIL 超過 35 分鐘，自動結束");
            Runtime.getRuntime().halt(3);
        });
        guard.setDaemon(true);
        guard.start();
        String[] w = PART.replace("..", ":").split("@");
        String kind = w[1].split("\\.")[0], weapon = w[1].contains(".") ? w[1].split("\\.")[1] : "own", foe = w[2];
        boolean slow = w[3].equals("slow"), gun = weapon.equals("gun") || weapon.equals("strong");
        int from = w.length > 4 ? Integer.parseInt(w[4]) : 1, to = w.length > 5 ? Integer.parseInt(w[5]) : 60;
        limit = w.length > 6 ? Integer.parseInt(w[6]) : 0;
        if (foe.contains(":") && !SimCases.exists(foe)) { out("沒有 " + foe); return; }
        List<String[]> teams = new ArrayList<>();
        if (kind.equals("team")) teams.addAll(Arrays.asList(TEAMS));
        else for (String c : SimCompare.CLASSES) teams.add(new String[] {c});
        teams.removeIf(t -> (gun || weapon.equals("own") && !kind.equals("stand") && List.of(t).contains("GUNNER")) != slow);
        int people = teams.stream().mapToInt(t -> t.length).sum(), per = Math.max(1, (kind.equals("team") ? 110 : 84) / Math.max(1, people));
        if (teams.isEmpty()) return;
        int step = Integer.parseInt(System.getenv().getOrDefault("SIMSTEP", "1")); // 每隔幾級測一次
        if (step > 1) { for (int lv = from; lv <= to; lv += step) { int l = lv; BATCHES.add(() -> { for (int n = 0; n < per; n++) for (String[] t : teams) fight(kind, weapon, foe, l, t); }); } return; }
        for (int lv = from; lv <= to; lv += per) {
            int a = lv, b = Math.min(to, lv + per - 1);
            BATCHES.add(() -> { for (int l = a; l <= b; l++) for (String[] t : teams) fight(kind, weapon, foe, l, t); });
        }
    }

    /** 環境變數 SIMFOE：60 = Boss 固定 60 級、+5 = 比玩家高 5 級。 */
    private static int foeLevel(int lv) {
        String v = System.getenv("SIMFOE");
        return v == null || v.isEmpty() ? lv : v.startsWith("+") ? lv + Integer.parseInt(v.substring(1)) : Integer.parseInt(v);
    }

    /** 環境變數 SIMSET：暫時改設定，「mob|區段|項目|值」用 ~ 隔開。 */
    static void overrides() {
        String v = System.getenv("SIMSET");
        out("SIMFOE=" + System.getenv("SIMFOE") + " SIMSET=" + v);
        if (v == null || v.isEmpty()) return;
        try {
            for (String one : v.split("~")) { String[] p = one.split("\\|"); com.mmorpgcore.config.ConfigManager.edit(p[0].equals("mob"), p[1], p[2], p[3]); }
            com.mmorpgcore.config.ConfigManager.loadAll();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static void fight(String kind, String weapon, String foe, int lv, String[] team) {
        boolean still = kind.equals("out"), many = !foe.contains(":");
        Arena a = arena(kind);
        a.endless = still;
        a.limit = 20 * (limit > 0 ? limit : still ? 10 : kind.equals("team") ? 120 : 60);
        double[] low = {1};
        int[] weak = {0, 0}; // 打中弱點次數、復活次數
        a.setup = x -> {
            for (String c : team) {
                Bot b = bot(x, c, lv);
                FcaTest.bare(b);
                SimCompare.arm(b, weapon);
                RelicTest.dress(b);
                if (kind.equals("stand")) b.brain = null;
                if (team.length > 1 && c.equals("GUARDIAN")) b.p.moveTo(x.pos.x, x.pos.y, x.pos.z); // 坦站前面
            }
            if (team.length > 1) Sim.party(x);
            if (many) SimCompare.pack(x, foe, lv);
            else {
                Mob m = mob(x, foe, foeLevel(lv), 0, kind.equals("stand") ? 0 : still ? -2 : 9);
                if (still) m.setNoAi(true);
            }
        };
        a.tick = x -> {
            Bot first = x.bots.get(0);
            FcaTest.late(x);
            if (still) {
                x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth());
                if (x.time % 20 == 0 && (weapon.equals("magic") || weapon.equals("own") && first.cls.equals("MAGE"))) SimMods.fill(first);
                return;
            }
            if (low[0] < 0.05 && left(x) > 0.5) { weak[1]++; low[0] = 1; } // 假死後滿血復活的 Boss，剩血從新的一條命算
            if (!many && weakSpot(x)) weak[0]++;
            low[0] = Math.min(low[0], left(x)); // 有的 Boss 打倒玩家會補血，所以記最低
            if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && (team.length == 1 || m.getTarget() == null)) x.bots.stream().filter(b -> b.p.isAlive()).findFirst().ifPresent(b -> anger(m, b.p));
        };
        a.end = x -> {
            long dead = x.bots.stream().filter(b -> b.diedAt >= 0).count();
            boolean win = !still && x.mobs.stream().noneMatch(LivingEntity::isAlive);
            double sec = x.time / 20.0;
            out(f("每級\t%s\t%s\t%s\t%d\t%s\t%s\t%.1f\t%.1f\t%.1f\t%d\t%s", kind, weapon, foe, lv, String.join("+", team), still ? "-" : win ? "贏" : dead == x.bots.size() ? "倒" : "時間到", sec, 100 * (win ? 0 : low[0]),
                    x.bots.stream().mapToDouble(b -> b.dealt).sum() / Math.max(0.05, sec), dead,
                    String.join(" ", x.bots.stream().map(b -> f("%.0f/%.0f/%.0f", b.dealt / Math.max(0.05, (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0), b.diedAt >= 0 ? b.diedAt / 20.0 : -1, b.lowest * 100)).toList())) + "\t弱點" + weak[0] + " 復活" + weak[1]);
        };
    }

    /** 有的 Boss 身上會冒出弱點 (騎在牠身上、打得到的非生物)，不打就一直無敵。出現 0.6 秒後摸得到的近戰去打，都搆不到才由遠程打。 */
    private static boolean weakSpot(Arena x) {
        for (Mob m : x.mobs) for (net.minecraft.world.entity.Entity e : List.copyOf(m.getPassengers())) {
            if (e instanceof LivingEntity || !e.isPickable() || e.isRemoved() || e.tickCount < 12) continue;
            Bot far = null;
            for (Bot b : x.bots) {
                if (!b.p.isAlive()) continue;
                boolean near = List.of("WARRIOR", "ASSASSIN", "GUARDIAN").contains(b.cls);
                if (!near) { if (far == null && !b.cls.equals("PRIEST")) far = b; continue; }
                if (Math.sqrt(e.getBoundingBox().distanceToSqr(b.p.getEyePosition())) > 3.2 || b.p.getAttackStrengthScale(0) < 0.9) continue;
                b.p.stopUsingItem();
                look(b.p, e.getBoundingBox().getCenter());
                b.p.attack(e);
                return e.isRemoved();
            }
            if (far != null && e.tickCount >= 24 && far.p.hasLineOfSight(m)) { // 遠程只算破防，傷害不計
                e.hurt(far.p.damageSources().playerAttack(far.p), 2.1f);
                return e.isRemoved();
            }
        }
        return false;
    }

    private static double left(Arena x) { return x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum() / Math.max(1, x.mobHealth); }
}
