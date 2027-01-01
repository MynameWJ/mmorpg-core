package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.item.ChefMark;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import com.mmorpgcore.logic.ClassAbilities;
import com.mmorpgcore.logic.LifeService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;

/** Sim 的測試內容：skills 每個能力有沒有作用；solo / party / mods 打怪；guard 守護者與牧師的組合。 */
final class SimCases {
    private SimCases() {}

    static final int[] LEVELS = {1, 15, 30, 45, 60};

    static void register() {
        if (has("skills")) skills();
        if (has("solo")) solo();
        if (has("dps")) dps();
        if (has("guard")) guard();
        if (has("party")) party();
        if (has("mobs")) mobs();
        if (PART.startsWith("one@")) { String[] w = PART.replace("..", ":").split("@", 3); for (String id : w[2].split(",")) BATCHES.add(() -> { for (int i = 0; i < 4; i++) fight(id, TEAMS[i], Integer.parseInt(w[1]), a -> mob(a, id, Integer.parseInt(w[1]), 0, 9), 200); }); }
        if (PART.startsWith("duel@")) duel(PART.replace("..", ":").split("@"));
        if (PART.startsWith("random@")) SimShow.register(Integer.parseInt(PART.substring(7)));
        if (PART.equals("warden")) wardenDebug();
        if (PART.equals("melee")) SimShow.ranged(2, "WARRIOR", "ASSASSIN", "GUARDIAN", "PRIEST", "ARCHER", "MAGE");
        if (PART.equals("tough")) SimShow.ranged(3, "WARRIOR", "ASSASSIN", "GUARDIAN");
        if (PART.equals("lock")) SimShow.solo("WARRIOR", "ASSASSIN");
        if (PART.equals("guns")) SimShow.ranged(2, "GUNNER");
        if (PART.startsWith("cmp@") || PART.startsWith("now@")) SimCompare.register();
        if (PART.startsWith("spell") && !PART.equals("spells")) SimSpellAll.register();
        if (PART.equals("ring")) RingTest.register();
        if (PART.startsWith("relic")) RelicTest.register();
        if (PART.startsWith("fca") || PART.startsWith("real@")) HealTest.register();
        if (PART.startsWith("heal@")) HealCase.register();
        if (PART.startsWith("trinket@")) TrinketCase.register();
        if (PART.startsWith("predict@")) PredictCase.register();
        if (PART.startsWith("gear@")) GearCase.register();
        if (PART.startsWith("fca")) FcaTest.register();
        if (PART.startsWith("real@")) RealTest.register();
        if (PART.startsWith("take@")) TakeCase.register();
        if (PART.startsWith("blade@") || PART.startsWith("speed@")) BladeCase.register();
        if (PART.startsWith("mix")) SimMix.register();
        if (PART.equals("cook2")) SimCook.register();
        SimEvery.overrides();
        if (PART.startsWith("every@")) SimEvery.register();
        if (PART.startsWith("grid@")) SimGrid.register();
        if (PART.equals("over")) over();
        if (PART.equals("guntop")) gunTops();
        if (PART.startsWith("burst")) burst(PART.equals("burst2") ? new int[] {1, 30, 50} : PART.equals("burst3") ? new int[] {10, 20, 40, 60} : new int[] {1, 10, 20, 30, 40, 50, 60});
        if (PART.equals("cook")) cook();
        if (PART.equals("spells")) spells();
        if (PART.equals("tune")) tune();
        if (PART.equals("stand")) stand();
        if (PART.startsWith("ranged@")) SimShow.ranged(Integer.parseInt(PART.substring(7)), "MAGE", "MAGE:poor", "GUNNER");
        if (PART.startsWith("team@")) team(PART.split("@"));
        if (PART.contains("save")) BATCHES.add(SimCases::save);
    }

    private static final String[][] SQUADS = {{"GUARDIAN", "PRIEST", "WARRIOR"}, {"GUARDIAN", "PRIEST", "MAGE"}, {"GUARDIAN", "WARRIOR"}, {"GUARDIAN", "MAGE"}, {"PRIEST", "WARRIOR"}, {"PRIEST", "MAGE"},
            {"WARRIOR", "WARRIOR"}, {"MAGE", "MAGE"}, {"WARRIOR", "MAGE"}};
    private static final String[][] GUN_SQUADS = {{"GUARDIAN", "PRIEST", "GUNNER"}, {"GUARDIAN", "GUNNER"}, {"PRIEST", "GUNNER"}, {"GUNNER", "GUNNER"}, {"MAGE", "GUNNER"}};
    private static final String[] BOSSES = {"minecraft:warden", "minecraft:wither", "block_factorys_bosses:underworld_knight", "cataclysm:netherite_monstrosity", "cataclysm:ender_guardian", "cataclysm:ignis"};

    /** 2~3 人隊伍的各種組合。team@melee|gun@mobs|boss|focus：小怪 (低五級、同級、高五級)、Boss (坦在前)、Boss 只追輸出。 */
    private static void team(String[] w) {
        String[][] squads = w[1].equals("gun") ? GUN_SQUADS : SQUADS;
        if (w[2].equals("mobs")) for (int lv : new int[] {30, 55}) for (int diff : new int[] {-5, 0, 5}) BATCHES.add(() -> {
            for (String[] t : squads) for (int r = 0; r < 3; r++) {
                squad("一般怪x5 " + (diff > 0 ? "+" : "") + diff, t, lv, x -> {
                    for (int k = 0; k < 5; k++) mob(x, k == 4 ? "minecraft:spider" : k == 3 ? "minecraft:skeleton" : "minecraft:zombie", lv + diff, k * 2 - 4, 8);
                }, 90, false);
                squad("鐵裝鑽斧骷髏x5 " + (diff > 0 ? "+" : "") + diff, t, lv, x -> {
                    for (int k = 0; k < 5; k++) {
                        Mob m = mob(x, "minecraft:skeleton", lv + diff, k * 2 - 4, 8);
                        armor(m, "iron", 0);
                        m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, item("minecraft:diamond_axe"));
                        ((net.minecraft.world.entity.monster.AbstractSkeleton) m).reassessWeaponGoal();
                    }
                }, 90, false);
            }
        });
        else for (int lv : new int[] {30, 60}) for (int half = 0; half < 2; half++) {
            int h = half;
            boolean focus = w[2].equals("focus");
            BATCHES.add(() -> {
                for (int i = h * 3; i < h * 3 + 3; i++) {
                    String id = BOSSES[i];
                    if (!exists(id)) { out("沒有 " + id); continue; }
                    for (String[] t : squads) for (int r = 0; r < 3; r++) squad(id, t, lv, x -> mob(x, id, lv, 0, 9), 120, focus);
                }
            });
        }
    }

    /** focus = 怪只追最後一個人 (輸出)，看坦和補能讓他多活多久。 */
    private static void squad(String name, String[] t, int lv, Consumer<Arena> spawn, int seconds, boolean focus) {
        fight(name + " " + String.join("+", t), t, lv, x -> {
            for (Bot b : x.bots) if (b.cls.equals("GUARDIAN")) {
                b.p.setItemInHand(InteractionHand.OFF_HAND, enchant(new ItemStack(Items.SHIELD), net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 0));
                b.shield = true;
                b.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
            }
            spawn.accept(x);
        }, seconds);
        if (!focus) return;
        Arena a = LIVE.get(LIVE.size() - 1);
        a.tick = x -> {
            Bot last = x.bots.get(x.bots.size() - 1);
            if (!last.p.isAlive()) x.limit = Math.min(x.limit, x.time + 1);
            else for (Mob m : x.mobs) if (m.isAlive()) { if (x.time % 20 == 0) anger(m, last.p); else m.setTarget(last.p); }
        };
    }

    static final String[][] DUEL = {{"WARRIOR"}, {"WARRIOR", "GUARDIAN"}, {"WARRIOR", "PRIEST"}, {"WARRIOR", "GUARDIAN", "PRIEST"}};

    /** 怪只追第一個人 (預設戰士)：沒守護者、有守護者時各能扛幾下。duel@等級@id,id[@職業] */
    private static void duel(String[] w) {
        int lv = Integer.parseInt(w[1]);
        for (String id : w[2].split(",")) BATCHES.add(() -> {
            if (!exists(id)) return;
            for (String[] team : DUEL) for (int r = 0; r < 3; r++) {
                String[] t = team.clone();
                if (w.length > 3) t[0] = w[3];
                Arena a = arena(id + " " + name(t));
                a.limit = 90 * 20;
                a.setup = x -> {
                    for (String c : t) bot(x, c, lv);
                    if (t.length > 1) Sim.party(x);
                    mob(x, id, lv, 0, 7);
                };
                a.tick = x -> {
                    if (!x.bots.get(0).p.isAlive()) x.time = x.limit;
                    else for (Mob m : x.mobs) if (m.isAlive()) m.setTarget(x.bots.get(0).p);
                };
                a.end = x -> {
                    Bot b = x.bots.get(0);
                    Mob m = x.mobs.get(0);
                    var big = b.hits.stream().filter(h -> h >= 1).toList();
                    out(f("扛傷\t%s\tLv%d\t%s\t%d下\t平均%.1f\t最大%.1f\t血%.0f\t%s\t怪剩%.0f%%/%.0f\t%s", x.name, lv, b.diedAt >= 0 ? "死@" + b.diedAt / 20 + "秒" : "活", big.size(),
                            big.stream().mapToDouble(h -> h).average().orElse(0), big.stream().mapToDouble(h -> h).max().orElse(0), b.p.getMaxHealth(),
                            x.bots.stream().skip(1).map(o -> o.cls.charAt(0) + f("最低%.0f%%扛%.0f", o.lowest * 100, o.guarded)).toList(),
                            100 * m.getHealth() / m.getMaxHealth(), m.getMaxHealth(), big.stream().limit(9).map(h -> f("%.0f", h)).toList()));
                };
            }
        });
    }

    /** 各職業站著不還手，被同一隻同等怪打到死，各撐幾下。 */
    private static void stand() {
        for (String foe : new String[] {"伏守者", "殭屍", "鑽斧骷髏"}) BATCHES.add(() -> {
            for (int lv : new int[] {20, 35, 50, 60}) for (String c : new String[] {"WARRIOR", "ASSASSIN", "GUARDIAN", "PRIEST", "ARCHER", "MAGE", "GUNNER"}) for (int r = 0; r < 2; r++) {
                Arena a = arena(foe);
                a.limit = 150 * 20;
                a.setup = x -> {
                    Bot b = bot(x, c, lv);
                    b.brain = null;
                    Mob m = mob(x, foe.equals("伏守者") ? "minecraft:warden" : foe.equals("殭屍") ? "minecraft:zombie" : "minecraft:skeleton", lv, 0, -3);
                    if (!foe.equals("鑽斧骷髏")) return;
                    m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, item("minecraft:diamond_axe"));
                    ((net.minecraft.world.entity.monster.AbstractSkeleton) m).reassessWeaponGoal();
                };
                a.tick = x -> { if (x.time % 40 == 0) for (Mob m : x.mobs) anger(m, x.bots.get(0).p); };
                a.end = x -> {
                    Bot b = x.bots.get(0);
                    var hits = b.hits.stream().filter(h -> h >= 0.3).toList();
                    out(f("站著\t%s\t%d\t%s\t%s\t%d\t%.2f\t%.1f\t%.1f", foe, lv, c, b.diedAt >= 0 ? "倒" : "活", hits.size(), hits.stream().mapToDouble(h -> h).average().orElse(0), b.p.getMaxHealth(),
                            (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0));
                };
            }
        });
    }

    /** 伏守者為什麼打一陣子就不出手。 */
    private static void wardenDebug() {
        BATCHES.add(() -> {
            for (int mode = 1; mode < 3; mode++) {
                int md = mode;
                Arena a = arena("伏守者除錯" + mode);
                a.limit = 30 * 20;
                a.setup = x -> { bot(x, "WARRIOR", 60); mob(x, "minecraft:warden", 60, 0, 9); };
                a.tick = x -> {
                    Bot b = x.bots.get(0);
                    var w = (net.minecraft.world.entity.monster.warden.Warden) x.mobs.get(0);
                    if (md == 0 && x.time % 40 == 0 || md == 1 && x.time == 0 || md == 2 && w.getTarget() != b.p) anger(w, b.p);
                    if (x.time % 20 != 0) return;
                    var br = w.getBrain();
                    var see = br.getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES);
                    var path = w.getNavigation().getPath();
                    out(f("除錯%d %ds 血%.0f 距離%.2f 摸得到%s 看得到%s 視線%s 走%s 路%s 完%s 地%s 玩家(%.2f,%.3f,%.2f)地%s 怪(%.2f,%.3f,%.2f) 找不到路%s 速%.3f 效果%s 騎%s 活動中%s", md, x.time / 20, b.p.getHealth(), w.distanceTo(b.p), w.isWithinMeleeAttackRange(b.p),
                            see.isPresent() && see.get().contains(b.p), w.hasLineOfSight(b.p), br.hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET), path == null ? "無" : path.getNodeCount() + "/" + path.getNextNodeIndex(), w.getNavigation().isDone(), w.onGround(),
                            b.p.getX() - x.pos.x, b.p.getY(), b.p.getZ() - x.pos.z, b.p.onGround(), w.getX() - x.pos.x, w.getY(), w.getZ() - x.pos.z,
                            br.hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE), w.getAttributeValue(Attributes.MOVEMENT_SPEED), w.getActiveEffects().size(), w.getVehicle(),
                            br.getRunningBehaviors().stream().map(o -> o.debugString()).toList()));
                };
                a.end = x -> { };
            }
        });
    }

    /** 調近戰扛傷：戰士站著挨打、戰士與守護者單挑伏守者，列出每一下的時間與傷害。 */
    private static void tune() {
        BATCHES.add(() -> {
            for (int lv : new int[] {20, 35, 50, 60}) for (int k = 0; k < 8; k++) for (int r = 0; r < 3; r++) {
                int kind = k % 4, foe = k / 4; // 後四種換成 5 隻鐵裝鑽斧骷髏與 5 隻一般怪
                Arena a = arena(new String[] {"戰士挨打", "戰士單挑", "守護者單挑", "守護者挨打", "戰士打骷髏", "戰士打一般怪", "守護者打骷髏", "守護者打一般怪"}[k]);
                List<String> log = new java.util.ArrayList<>();
                int[] seen = {0};
                a.limit = 180 * 20;
                a.setup = x -> {
                    Bot b = bot(x, kind < 2 ? "WARRIOR" : "GUARDIAN", lv);
                    if (kind >= 2) {
                        b.p.setItemInHand(InteractionHand.OFF_HAND, enchant(new ItemStack(Items.SHIELD), net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 0));
                        b.shield = true;
                    }
                    if (foe == 1) {
                        for (int i = 0; i < 5; i++) {
                            Mob m = mob(x, kind % 2 == 0 || i == 3 ? "minecraft:skeleton" : i == 4 ? "minecraft:spider" : "minecraft:zombie", lv, i * 2 - 4, 8);
                            if (kind % 2 == 1) continue;
                            armor(m, "iron", 0);
                            m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, item("minecraft:diamond_axe"));
                            ((net.minecraft.world.entity.monster.AbstractSkeleton) m).reassessWeaponGoal();
                        }
                        return;
                    }
                    if (kind == 0 || kind == 3) b.brain = null;
                    mob(x, "minecraft:warden", lv, 0, kind == 0 || kind == 3 ? 0 : 9);
                };
                a.tick = x -> {
                    Bot b = x.bots.get(0);
                    if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive()) anger(m, b.p);
                    for (; seen[0] < b.hits.size(); seen[0]++) if (log.size() < 14) log.add(f("%.1f:%.1f", x.time / 20.0, b.hits.get(seen[0])));
                };
                a.end = x -> {
                    Bot b = x.bots.get(0);
                    Mob m = x.mobs.stream().filter(LivingEntity::isAlive).findFirst().orElse(x.mobs.get(0));
                    out(f("調整\t%s\t%d\t%s\t%.1f\t%d下\t怪剩%.0f%%\t最低%.0f%%\t血%.0f\t%s", x.name, lv, b.diedAt >= 0 ? "倒" : m.isAlive() ? "時間到" : "贏", (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0, b.hits.size(),
                            100 * x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum() / x.mobHealth, b.lowest * 100, b.p.getMaxHealth(), log));
                };
            }
        });
    }

    private static boolean has(String p) { return PART.isEmpty() || List.of(PART.split("\\+")).contains(p); }
    static double v(Bot b, String name) { return RpgSetting.get().virtualBonus(RpgService.data(b.p), name); }
    static double near(double a, double b) { return Math.abs(a - b); }

    /** 不會動也打不死的靶。 */
    static Mob target(Arena a, double z) {
        Mob m = mob(a, "minecraft:zombie", 1, 0, z);
        m.setNoAi(true);
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
        m.setHealth(m.getMaxHealth());
        return m;
    }

    static double hit(Bot b, Mob m, float raw) {
        m.setHealth(m.getMaxHealth());
        m.invulnerableTime = 0;
        float before = m.getHealth();
        com.mmorpgcore.logic.BurstLimit.clear(b.p); // 量單下傷害，不看連續輸出
        m.hurt(b.p.damageSources().playerAttack(b.p), raw);
        return before - m.getHealth();
    }

    static double hurt(Bot b, Mob from, float raw) {
        b.p.setHealth(b.p.getMaxHealth());
        b.p.invulnerableTime = 0;
        float before = b.p.getHealth();
        b.p.hurt(b.p.damageSources().mobAttack(from), raw);
        return before - b.p.getHealth();
    }

    private static void one(String name, Consumer<Arena> run, Consumer<Arena> later, int ticks) {
        Arena a = arena(name);
        a.endless = true;
        a.limit = Math.max(2, ticks);
        a.setup = x -> safe(name, () -> run.accept(x));
        a.end = x -> safe(name, () -> later.accept(x));
    }

    private static void safe(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { t.printStackTrace(); check(name, false, "例外 " + t); }
    }

    // ------------------------------------------------------------------ 能力
    private static void skills() {
        BATCHES.add(() -> {
            Arena all = arena("0~60 級逐級");
            Bot b = bot(all, "WARRIOR", 1);
            all.endless = true;
            all.limit = 2;
            all.setup = a -> safe("逐級", () -> levels(b));
            Arena jobs = arena("副職逐級");
            Bot j = bot(jobs, "WARRIOR", 1);
            jobs.endless = true;
            jobs.limit = 2;
            jobs.setup = a -> safe("副職逐級", () -> jobLevels(j));
        });
        BATCHES.add(SimCases::fighters);
        BATCHES.add(SimCases::guns);
        BATCHES.add(SimCases::support);
        BATCHES.add(SimCases::life);
    }

    /** 每個主職、每一級：屬性點、能力取代規則、殘留。 */
    private static void levels(Bot b) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(b.p);
        for (String cls : RpgRules.CLASSES) {
            if (!s.isActiveClass(cls)) continue;
            int bad = 0;
            String first = "";
            double lastHealth = 0;
            StringBuilder curve = new StringBuilder();
            for (int lv = 1; lv <= 60; lv++) {
                d.resetStats();
                d.setPlayerClass(cls);
                RpgService.setLevel(b.p, lv);
                boolean points = d.getStatusPoints() == 3 * (lv - 1);
                int start = 0;
                for (String st : List.of("STR", "DEX", "INT", "AGI", "VIT")) start += s.statPoints(d, st);
                double hp = b.p.getAttributeValue(Attributes.MAX_HEALTH);
                boolean ok = points && start == 5 && hp >= lastHealth - 1e-6;
                // 能力只會變強，而且同一種只算最高的一階
                for (var step : s.classDef(cls).abilities().steps().entrySet()) for (var e : step.getValue()) {
                    if (step.getKey() > lv || !e.isVirtual()) continue;
                    double want = 0;
                    for (var st2 : s.classDef(cls).abilities().steps().headMap(lv, true).values()) for (var e2 : st2) if (e2.virtualName().equals(e.virtualName())) want = e2.amount();
                    if (e.virtualName().equals("draw_speed")) want += s.statPoints(d, "DEX") * 0.0025; // 靈巧也會加
                    if (near(s.virtualBonus(d, e.virtualName()), want) > 1e-9) { ok = false; first = "Lv." + lv + " " + e.virtualName() + " " + s.virtualBonus(d, e.virtualName()) + "≠" + want; }
                }
                if (!ok) { bad++; if (first.isEmpty()) first = "Lv." + lv + " 點 " + d.getStatusPoints() + " 送 " + start + " 血 " + lastHealth + "→" + hp; }
                lastHealth = hp;
                if (lv == 1 || lv % 15 == 0) curve.append(f(" Lv%d 血%.1f 甲%.1f", lv, hp, b.p.getAttributeValue(Attributes.ARMOR)));
            }
            check("主職 1~60 " + s.className(cls), bad == 0, bad == 0 ? curve.toString() : bad + " 級不對：" + first);
        }
        d.setPlayerClass("WARRIOR");
        RpgService.setLevel(b.p, 60);
        double armor = b.p.getAttributeValue(Attributes.ARMOR), speed = b.p.getAttributeValue(Attributes.MOVEMENT_SPEED);
        for (String cls : RpgRules.CLASSES) { d.setPlayerClass(cls); AttributeUpdater.reapply(b.p); }
        d.setPlayerClass("WARRIOR");
        AttributeUpdater.reapply(b.p);
        check("換過所有主職再換回來，沒有殘留", near(armor, b.p.getAttributeValue(Attributes.ARMOR)) < 1e-6 && near(speed, b.p.getAttributeValue(Attributes.MOVEMENT_SPEED)) < 1e-6, "");
        double hours = 0;
        for (int lv = 1; lv < 60; lv++) hours += s.requiredXp("WARRIOR", lv);
        out(f("主職 1→60 需要經驗 %.0f", hours));
    }

    private static void jobLevels(Bot b) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(b.p);
        for (String job : RpgRules.JOBS) {
            int bad = 0;
            String first = "";
            for (String focus : RpgRules.JOBS) {
                d.setFocus(focus);
                for (String o : RpgRules.JOBS) d.setLifeXp(o, 0);
                int cap = focus.equals(job) ? 50 : 20;
                for (int lv = 0; lv <= 60; lv++) {
                    d.setLifeXp(job, s.jobThreshold(lv));
                    AttributeUpdater.reapply(b.p);
                    int got = s.jobLevel(d, job);
                    if (got != Math.min(cap, lv)) { bad++; if (first.isEmpty()) first = focus + " Lv." + lv + "→" + got; }
                }
            }
            // 真的一點一點給經驗，會停在上限
            d.setFocus(job);
            d.setLifeXp(job, 0);
            double total = 0;
            for (int i = 0; i < 40000 && s.jobLevel(d, job) < 50; i++) total += LifeService.grant(b.p, job, 10, "測試");
            double after = LifeService.grant(b.p, job, 10, "測試");
            check("副職 0~60 " + s.jobName(job), bad == 0 && s.jobLevel(d, job) == 50 && after == 0,
                    bad > 0 ? bad + " 級不對：" + first : f("專精上限 50、非專精 20；升滿經驗 %.0f (約 %.1f 小時)", total, total / 3600));
        }
        d.setFocus("CHEF");
        for (String o : RpgRules.JOBS) d.setLifeXp(o, 0);
        AttributeUpdater.reapply(b.p);
    }

    private static void fighters() {
        for (int lv : LEVELS) {
            one("職業傷害 Lv." + lv, a -> {
                Bot b = bot(a, "WARRIOR", lv);
                Mob m = target(a, -4);
                PlayerRpgData d = RpgService.data(b.p);
                double[] r = new double[2];
                String[] cls = {"NONE", "WARRIOR"};
                for (int i = 0; i < 2; i++) {
                    d.resetStats();
                    d.setPlayerClass(cls[i]);
                    AttributeUpdater.reapply(b.p);
                    r[i] = 1e9;
                    for (int n = 0; n < 12; n++) r[i] = Math.min(r[i], hit(b, m, 20));
                }
                check("戰士 Lv." + lv + " 近戰變強", r[1] > r[0] * 1.08 && r[1] < r[0] * 1.25, f("%.1f → %.1f", r[0], r[1]));
            }, a -> { }, 2);
        }
        for (int lv : new int[] {15, 30, 60}) {
            List<Double> hits = new ArrayList<>();
            Arena a = arena("連打");
            a.endless = true;
            a.limit = 200;
            a.setup = x -> { Bot b = bot(x, "WARRIOR", lv); b.brain = null; RpgService.data(b.p).setStat("AGI", 0); AttributeUpdater.reapply(b.p); target(x, -4); };
            a.tick = x -> { if (x.time % 12 == 0) hits.add(hit(x.bots.get(0), x.mobs.get(0), 20)); };
            a.end = x -> {
                double lo = hits.stream().mapToDouble(h -> h).min().orElse(0), last = 1e9;
                for (int i = 9; i < hits.size(); i++) last = Math.min(last, hits.get(i));
                double want = lv >= 60 ? 1.15 : lv >= 30 ? 1.10 : 1.0;
                check("戰士連打 Lv." + lv, near(last / lo, want) < 0.02, f("第 1 下 %.1f → 第 10 下 %.1f (x%.2f，應為 x%.2f)", lo, last, last / lo, want));
            };
        }
        for (int lv : new int[] {30, 45, 60}) one("擊殺效果", a -> {
            Bot b = bot(a, "WARRIOR", lv);
            Mob m = mob(a, "minecraft:zombie", 1, 0, -4);
            m.setNoAi(true);
            b.p.setHealth(b.p.getMaxHealth() / 2);
            float before = b.p.getHealth();
            m.hurt(b.p.damageSources().playerAttack(b.p), 5000);
            double got = b.p.getHealth() - before, want = lv >= 45 ? 0.05 * ClassAbilities.standardHealth(b.p) : 0;
            check("戰士擊殺回血 Lv." + lv, near(got, want) < 0.05, f("+%.2f", got));
        }, a -> { }, 2);
        for (int lv : new int[] {1, 45, 60}) one("偷襲", a -> {
            Bot b = bot(a, "ASSASSIN", lv);
            Mob m = target(a, -4);
            m.setTarget(null);
            RpgService.data(b.p).setStat("AGI", 0);
            AttributeUpdater.reapply(b.p);
            double sneak = hit(b, m, 20), normal = 1e9;
            m.setTarget(b.p);
            for (int i = 0; i < 12; i++) normal = Math.min(normal, hit(b, m, 20));
            double want = lv >= 45 ? 1.40 : 1.25;
            check("刺客偷襲 Lv." + lv, sneak / normal > want - 0.03 && (lv < 60 ? sneak / normal < 2.6 : sneak / normal > want * 1.4), f("平常 %.1f、偷襲 %.1f (x%.2f)", normal, sneak, sneak / normal));
            Mob victim = mob(a, "minecraft:zombie", 1, 2, -4);
            victim.setNoAi(true);
            victim.hurt(b.p.damageSources().playerAttack(b.p), 5000);
            double again = hit(b, m, 20), next = 1e9;
            for (int i = 0; i < 8; i++) next = Math.min(next, hit(b, m, 20));
            check("刺客擊殺後可再偷襲 Lv." + lv, lv >= 30 ? again / next > want - 0.03 : again / next < 2.2 && next <= again, f("%.1f / %.1f", again, next));
        }, a -> { }, 2);
        for (int lv : new int[] {15, 30, 60}) one("距離", a -> {
            Bot b = bot(a, "ARCHER", lv);
            RpgSetting s = RpgSetting.get();
            Mob close = target(a, -4), far = target(a, 20.5);
            PlayerRpgData d = RpgService.data(b.p);
            double n = ClassAbilities.distance(d, b.p, close), f = ClassAbilities.distance(d, b.p, far);
            double want = lv >= 60 ? 1.15 : lv >= 30 ? 1.10 : 1.0;
            check("弓箭手距離 Lv." + lv, near(n, 1) < 1e-6 && near(f, want) < 1e-6, f("近 x%.2f 遠 x%.2f", n, f));
        }, a -> { }, 2);
        // 射 100 箭看省了幾支
        for (int lv : new int[] {30, 45}) {
            Arena a = arena("省箭");
            a.endless = true;
            a.limit = 2300;
            a.setup = x -> { bot(x, "ARCHER", lv); target(x, 6); };
            a.tick = x -> x.mobs.get(0).setHealth(1024);
            a.end = x -> {
                Bot b = x.bots.get(0);
                int left = b.p.getInventory().countItem(Items.ARROW), used = 320 - left;
                double save = 1 - used / (double) Math.max(1, b.shots);
                check("弓箭手省箭 Lv." + lv, b.shots > 60 && (lv < 45 ? Math.abs(save) < 0.05 : save > 0.06 && save < 0.36), f("射 %d、用掉 %d (省 %.0f%%)", b.shots, used, save * 100));
            };
        }
        if (RpgSetting.get().magicMode()) one("範圍法術", a -> {
            Bot b = bot(a, "MAGE", 60);
            b.brain = null;
            double[] got = new double[8];
            for (int i = 0; i < 8; i++) {
                Mob m = target(a, 3 + i);
                float before = m.getHealth();
                m.hurt(b.p.damageSources().indirectMagic(b.p, b.p), 20);
                got[i] = before - m.getHealth();
            }
            check("範圍法術第 5 隻起減半", near(got[4] / got[3], 0.5) < 0.3 && got[7] < got[0] * 0.8, java.util.Arrays.toString(got));
        }, a -> { }, 2);
        if (RpgSetting.get().magicMode()) for (int lv : new int[] {1, 15, 30, 45, 60}) {
            double[] m0 = new double[1];
            one("法師", a -> {
                Bot b = bot(a, "MAGE", lv);
                b.brain = null;
                PlayerRpgData d = RpgService.data(b.p);
                d.resetStats();
                d.setPlayerClass("NONE");
                AttributeUpdater.reapply(b.p);
                double none = SimMods.max(b);
                d.setPlayerClass("MAGE");
                AttributeUpdater.reapply(b.p);
                double max = SimMods.max(b);
                SimMods.mana(b, 0);
                Mob m = mob(a, "minecraft:zombie", 1, 0, -4);
                m.setNoAi(true);
                m.hurt(b.p.damageSources().playerAttack(b.p), 5000);
                double got = SimMods.mana(b), want = lv >= 45 ? max * 0.10 : 0;
                check("法師魔力與擊殺回魔 Lv." + lv, max >= none + (lv >= 15 ? 50 : 0) && near(got, want) < 1.5, f("魔力 %.0f→%.0f、擊殺 +%.1f", none, max, got));
            }, a -> { }, 2);
        }
    }

    static int level(Bot b, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> e) { return b.p.hasEffect(e) ? b.p.getEffect(e).getAmplifier() + 1 : 0; }

    private static int marked(Bot b, net.minecraft.world.item.Item item, boolean mark) {
        int n = 0;
        for (int i = 0; i < b.p.getInventory().getContainerSize(); i++) {
            ItemStack s = b.p.getInventory().getItem(i);
            if (s.is(item) && s.has(ChefMark.TYPE) == mark) n += s.getCount();
        }
        ItemStack c = b.p.containerMenu.getCarried();
        return n + (c.is(item) && c.has(ChefMark.TYPE) == mark ? c.getCount() : 0);
    }

    private static void put(Object o, String field, Object value) throws Exception {
        var f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, value);
    }

    private static void click(Bot b, net.minecraft.core.BlockPos pos) {
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos).add(0, 0.4, 0), net.minecraft.core.Direction.UP, pos, false);
        b.p.gameMode.useItemOn(b.p, level, b.p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }

    private static net.minecraft.world.level.block.Block block(String id) { return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(id)); }

    /** 廚師標記：真的從鍋子、工作台拿料理，再放到地上吃。 */
    private static void cook() {
        BATCHES.add(() -> one("料理清單", a -> {
            java.util.Map<String, Integer> by = new java.util.TreeMap<>();
            java.util.Set<String> handless = new java.util.TreeSet<>();
            for (var i : LifeService.chefDishes(level)) {
                var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i);
                by.merge(id.getNamespace(), 1, Integer::sum);
                if (!new ItemStack(i).has(net.minecraft.core.component.DataComponents.FOOD)) handless.add(id.getPath());
            }
            java.util.Set<String> missed = new java.util.TreeSet<>();
            for (var i : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
                var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i);
                if (LifeService.chefMod(id) && new ItemStack(i).has(net.minecraft.core.component.DataComponents.FOOD) && !LifeService.chefDishes(level).contains(i)) missed.add(id.getPath());
            }
            check("料理清單", by.getOrDefault("kaleidoscope_cookery", 0) > 40 && by.getOrDefault("farmersdelight", 0) > 20, by + "，只能放著吃的 " + handless + "，不算料理的食物 " + missed);
        }, a -> { }, 2));
        BATCHES.add(() -> one("配方", a -> {
            java.util.Map<String, int[]> n = new java.util.TreeMap<>();
            for (var h : level.getRecipeManager().getRecipes()) {
                var t = net.minecraft.core.registries.BuiltInRegistries.RECIPE_SERIALIZER.getKey(h.value().getSerializer());
                if (t == null || !LifeService.chefMod(t) && !LifeService.chefMod(h.id())) continue;
                int[] c = n.computeIfAbsent(t.toString(), k -> new int[4]);
                c[0]++;
                try { var o = h.value().getResultItem(level.registryAccess()); if (o == null || o.isEmpty()) c[1]++; else if (!o.has(net.minecraft.core.component.DataComponents.FOOD)) c[2]++; } catch (Throwable e) { c[3]++; }
                if (h.id().getPath().matches(".*(baozi|pot_soup|fried_egg|dumpling|cooked_rice|stuffed_pumpkin|roast_chicken|pork_bone_soup)$")) System.out.println("[配方] " + h.id() + " " + t + " → " + h.value().getResultItem(level.registryAccess()) + " " + h.value().getClass().getSimpleName());
            }
            StringBuilder b = new StringBuilder();
            n.forEach((k, v) -> b.append(k).append(java.util.Arrays.toString(v)).append(" "));
            check("配方類型 [總數, 沒成品, 不能吃, 例外]", true, b.toString());
        }, a -> { }, 2));
        for (boolean chef : new boolean[] {true, false}) BATCHES.add(() -> {
            String who = chef ? "廚師" : "不是廚師";
            Arena pot = arena("炒鍋");
            pot.endless = true;
            pot.limit = 60;
            var dish = LifeService.chefDishes(level).stream().filter(i -> i instanceof net.minecraft.world.item.BlockItem b && b.getBlock().getClass().getSimpleName().equals("FoodBiteBlock")).min(java.util.Comparator.comparing(Object::toString)).orElseThrow();
            net.minecraft.core.BlockPos[] at = new net.minecraft.core.BlockPos[2];
            int[] seen = new int[8];
            pot.setup = a -> safe("炒鍋", () -> {
                Bot b = bot(a, "WARRIOR", 60);
                b.brain = null;
                b.p.getInventory().clearContent();
                focus(b, "CHEF", chef ? 40 : 0);
                at[0] = b.p.blockPosition().offset(2, 0, 0);
                at[1] = b.p.blockPosition().offset(0, 0, 2);
                level.setBlock(at[1], Blocks.AIR.defaultBlockState(), 3);
                b.p.getInventory().setItem(20, new ItemStack(dish, 3)); // 原本就有、不是自己做的
                level.setBlock(at[0], block("kaleidoscope_cookery:pot").defaultBlockState(), 3);
                try {
                    var be = level.getBlockEntity(at[0]);
                    put(be, "result", new ItemStack(dish, 2));
                    put(be, "carrier", net.minecraft.world.item.crafting.Ingredient.of(Items.BOWL));
                    put(be, "status", FINISHED);
                } catch (Exception e) { throw new IllegalStateException(e); }
            });
            pot.tick = a -> safe("炒鍋", () -> {
                Bot b = a.bots.get(0);
                switch (a.time) {
                    case 10 -> { b.p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOWL, 8)); click(b, at[0]); }
                    case 14 -> {
                        seen[0] = marked(b, dish, true);
                        seen[1] = marked(b, dish, false);
                        ItemStack one = new ItemStack(dish);
                        for (int i = 0; i < b.p.getInventory().getContainerSize(); i++) if (b.p.getInventory().getItem(i).is(dish) && b.p.getInventory().getItem(i).has(ChefMark.TYPE)) one = b.p.getInventory().getItem(i).copyWithCount(1);
                        b.p.setItemInHand(InteractionHand.MAIN_HAND, one);
                        b.p.getFoodData().setFoodLevel(6);
                        click(b, at[1].below());
                    }
                    case 18 -> { b.p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); seen[2] = level.getBlockState(at[1]).is(((net.minecraft.world.item.BlockItem) dish).getBlock()) ? 1 : 0; seen[3] = level(b, MobEffects.DIG_SPEED); }
                    case 22 -> click(b, at[1]);
                    case 26 -> seen[4] = level(b, MobEffects.DIG_SPEED);
                    default -> { }
                }
            });
            pot.end = a -> check("森羅物語鍋子 " + who, seen[0] == (chef ? 2 : 0) && seen[1] == (chef ? 3 : 5), f("%s：做 2 個、原本帶著 3 個 → 有標記 %d、沒標記 %d", dish, seen[0], seen[1]));
            Arena table = arena("放桌上吃");
            table.endless = true;
            table.limit = 64;
            table.setup = a -> bot(a, "WARRIOR", 60).brain = null;
            table.end = a -> check("放桌上吃 " + who, seen[2] == 1 && seen[3] == 0 && seen[4] == (chef ? 1 : 0), f("有放下=%d，放下時效果 %d，咬一口後挖掘加速 %d", seen[2], seen[3], seen[4]));

            Arena fd = arena("農夫樂事鍋子");
            fd.endless = true;
            fd.limit = 30;
            var stew = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("farmersdelight:beef_stew"));
            int[] got = new int[4];
            fd.setup = a -> safe("農夫樂事鍋子", () -> {
                Bot b = bot(a, "WARRIOR", 60);
                b.brain = null;
                b.p.getInventory().clearContent();
                focus(b, "CHEF", chef ? 50 : 0);
                var pos = b.p.blockPosition().offset(2, 0, 0);
                level.setBlock(pos, block("farmersdelight:cooking_pot").defaultBlockState(), 3);
                try {
                    var be = level.getBlockEntity(pos);
                    var inv = (net.neoforged.neoforge.items.ItemStackHandler) be.getClass().getMethod("getInventory").invoke(be);
                    inv.setStackInSlot(8, new ItemStack(stew, 5));
                    b.p.openMenu((net.minecraft.world.MenuProvider) be, buf -> buf.writeBlockPos(pos));
                } catch (Exception e) { throw new IllegalStateException(e); }
            });
            fd.tick = a -> safe("農夫樂事鍋子", () -> {
                Bot b = a.bots.get(0);
                var menu = b.p.containerMenu;
                int slot = -1;
                for (int i = 0; i < menu.slots.size(); i++) if (menu.slots.get(i).getClass().getSimpleName().contains("Result") && menu.slots.get(i).getItem().is(stew)) slot = i;
                if (a.time == 6 && slot >= 0) menu.clicked(slot, 1, net.minecraft.world.inventory.ClickType.PICKUP, b.p); // 右鍵拿一半
                if (a.time == 9) { got[0] = marked(b, stew, true); got[1] = marked(b, stew, false); }
                if (a.time == 10 && slot >= 0) menu.clicked(slot, 0, net.minecraft.world.inventory.ClickType.QUICK_MOVE, b.p); // Shift 拿剩下的
                if (a.time == 14) { got[2] = marked(b, stew, true); got[3] = marked(b, stew, false); b.p.closeContainer(); }
            });
            fd.end = a -> check("農夫樂事鍋子 " + who, chef ? got[0] == 3 && got[1] == 0 && got[2] == 5 && got[3] == 0 : got[2] == 0 && got[3] == 5, f("拿一半：有標記 %d、沒標記 %d；全部拿完：有標記 %d、沒標記 %d", got[0], got[1], got[2], got[3]));
        });
    }

    private static final int FINISHED = 2;

    /** 每個職業正常打法，5 秒內對同一個目標最多打多少，和標準線比較。 */
    private static void burst(int[] levels) {
        java.util.Map<java.util.UUID, Double> top = new java.util.HashMap<>();
        com.mmorpgcore.logic.BurstLimit.onTotal = (p, v) -> top.merge(p.getUUID(), v, Math::max);
        for (int lv : levels) BATCHES.add(() -> {
            for (String cls : new String[] {"WARRIOR", "ASSASSIN", "ARCHER", "MAGE"}) { // 槍械有自己的換算，不經過標準線
                Arena a = arena("正常輸出");
                a.endless = true;
                a.limit = 400;
                a.setup = x -> { top.remove(bot(x, cls, lv).p.getUUID()); target(x, 6); };
                a.tick = x -> { x.mobs.get(0).setHealth(1024); x.bots.get(0).p.setHealth(x.bots.get(0).p.getMaxHealth()); if (cls.equals("MAGE") && x.time % 20 == 0) SimMods.fill(x.bots.get(0)); };
                a.end = x -> {
                    double got = top.getOrDefault(x.bots.get(0).p.getUUID(), 0.0), line = RpgSetting.get().burstLine(lv);
                    check("正常輸出不超過標準線 Lv." + lv + " " + cls, got > 1 && got <= line, f("5 秒最多 %.0f，線 %.0f", got, line));
                };
            }
        });
    }

    /** 比原版最強還強的槍：列出改前改後，並實際開槍比較打身體與爆頭。 */
    private static void gunTops() {
        BATCHES.add(() -> one("槍械上限", a -> {
            RpgSetting s = RpgSetting.get();
            int cut = 0, base = 0, bad = 0;
            for (var id : com.mmorpgcore.compat.GunCompat.allGuns()) {
                var g = com.mmorpgcore.compat.GunCompat.gun(id);
                double raw = s.gunRawQuality(g), q = s.gunQuality(g), hr = raw * g.headTotal(), hq = s.gunHeadQuality(g);
                if (id.getNamespace().equals("tacz")) { base++; if (Math.abs(raw - q) > 1e-9 || Math.abs(hr - hq) > 1e-9 || Math.abs(s.gunHeadFactor(g) - 1) > 1e-6) bad++; }
                if (q > raw + 1e-9 || hq > hr + 1e-9) bad++;
                if (raw - q > 1e-9 || hr - hq > 1e-9) { cut++; com.mojang.logging.LogUtils.getLogger().info("[模擬] 槍 {} {} 身體 {} → {} 爆頭 {} → {}", g.type(), id, f("%.2f", raw), f("%.2f", q), f("%.2f", hr), f("%.2f", hq)); }
            }
            for (String t : RpgSetting.GUN_TYPES.keySet()) com.mojang.logging.LogUtils.getLogger().info("[模擬] 基準 {} 身體 {} 爆頭 {}", t, f("%.2f", s.gunTop(t, false)), f("%.2f", s.gunTop(t, true)));
            check("槍械上限：原版不變、沒有槍變強", bad == 0 && base > 60, "原版 " + base + " 把，變弱 " + cut + " 把，異常 " + bad);
        }, a -> { }, 2));
        BATCHES.add(() -> {
            for (String id : new String[] {"tacz:ai_awp", "tacz:m107", "bluearchive:otogi", "bluearchive:haruna", "emxarms:emx_pmg90eos", "bluearchive:hina"}) {
                var g = com.mmorpgcore.compat.GunCompat.gun(net.minecraft.resources.ResourceLocation.parse(id));
                if (g == null) continue;
                Arena a = arena("爆頭 " + id);
                a.endless = true;
                a.limit = 400;
                double[] best = {0, 0};
                float[] hp = {0};
                a.setup = x -> {
                    Bot b = bot(x, "WARRIOR", 1);
                    SimMods.equip(b, id);
                    Mob m = mob(x, "minecraft:zombie", 1, 0, -6);
                    m.setNoAi(true);
                    for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) m.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
                    m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1024);
                    m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(0);
                };
                a.tick = x -> {
                    if (x.time < 60) return;
                    Mob m = x.mobs.get(0);
                    int k = (x.time - 60) % 40, head = x.time < 220 ? 0 : 1;
                    if (k == 0) {
                        m.setHealth(m.getMaxHealth());
                        hp[0] = m.getHealth();
                        SimMods.magazine(x.bots.get(0), 4);
                        SimMods.fireAt(x.bots.get(0), m, head == 1 ? m.getEyeY() : m.getY() + 0.8);
                    }
                    if (k == 30 && hp[0] > m.getHealth()) { double v = hp[0] - m.getHealth(); best[head] = best[head] == 0 ? v : Math.min(best[head], v); } // 取最小，避開暴擊
                };
                a.end = x -> {
                    double want = g.head() * RpgSetting.get().gunHeadFactor(g);
                    check("實際開槍 " + id, best[0] > 0 && near(best[1] / best[0], want) < 0.05, f("打身體 %.1f，爆頭 %.1f = %.2f 倍，應為 %.2f 倍 (槍包原本 %.2f)", best[0], best[1], best[1] / best[0], want, g.head()));
                };
            }
        });
    }

    /** 超強的法術、來源不明的傷害要打折；正常的一下完全不變。 */
    private static void over() {
        for (int lv : new int[] {1, 20, 40}) for (boolean magic : new boolean[] {true, false}) one("超強傷害", a -> {
            Bot b = bot(a, "MAGE", lv);
            b.brain = null;
            double line = RpgSetting.get().burstLine(lv);
            double[] total = {0}, c = new double[2], sum = new double[2];
            var old = com.mmorpgcore.logic.BurstLimit.onTotal;
            com.mmorpgcore.logic.BurstLimit.onTotal = (p, v) -> { if (p == b.p) total[0] = v; };
            for (int i = 0; i < 2; i++) {
                Mob m = mob(a, "minecraft:cow", lv, i * 3 - 1, -4);
                m.setNoAi(true);
                m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1024);
                m.setHealth(m.getMaxHealth());
                float before = m.getHealth();
                m.hurt(magic ? b.p.damageSources().indirectMagic(b.p, b.p) : b.p.damageSources().explosion(b.p, b.p), (float) (i == 0 ? line * 0.3 : line * 3));
                sum[i] = total[0];
                c[i] = (before - m.getHealth()) / total[0];
            }
            com.mmorpgcore.logic.BurstLimit.onTotal = old;
            double want = Math.pow(sum[1] / line, 0.4) * line / sum[1];
            check((magic ? "法術" : "不明來源") + "超標打折 Lv." + lv, sum[0] < line && sum[1] > line * 2 && c[0] > 0 && near(c[1] / c[0], want) < 0.02,
                    f("線 %.0f，原本 %.0f → 實際 %.0f (%.0f%%)，應為 %.0f%%；正常一下 %.0f → %.0f", line, sum[1], c[1] / c[0] * sum[1], c[1] / c[0] * 100, want * 100, sum[0], c[0] * sum[0]));
        }, a -> { }, 2);
    }

    /** 量法師目前的法術：同一秒內打在同一隻身上的原始傷害最多多少 (打折公式的基準)。 */
    private static final java.util.Map<java.util.UUID, java.util.ArrayDeque<double[]>> SPELL = new java.util.HashMap<>();
    private static final java.util.Map<java.util.UUID, Double> SPELL_TOP = new java.util.HashMap<>();

    private static void spells() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre e) -> {
            if (!(e.getSource().getEntity() instanceof ServerPlayer p) || p.getMainHandItem().is(Items.IRON_SWORD)) return;
            if (e.getSource().getDirectEntity() == p && e.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK)) return;
            var q = SPELL.computeIfAbsent(p.getUUID(), k -> new java.util.ArrayDeque<>());
            int now = p.server.getTickCount();
            q.add(new double[] {now, e.getOriginalDamage(), e.getEntity().getId()});
            q.removeIf(x -> now - x[0] >= 20);
            double sum = q.stream().filter(x -> x[2] == e.getEntity().getId()).mapToDouble(x -> x[1]).sum();
            SPELL_TOP.merge(p.getUUID(), sum, Math::max);
        });
        // 平常打法：照模擬玩家自己的選擇連續放 40 秒
        BATCHES.add(() -> { for (int lv : new int[] {1, 10, 20, 30, 35, 45, 50, 60}) spellArena("平常打法 Lv." + lv, lv, 800, null, 0); });
        // 每一種法術的最高等級各放幾次
        for (int k = 0; k < SimMods.SPELLS.length; k += 8) {
            int from = k;
            BATCHES.add(() -> { for (int n = from; n < Math.min(from + 8, SimMods.SPELLS.length); n++) spellArena("滿級 " + SimMods.SPELLS[n], 60, 200, SimMods.SPELLS[n], SimMods.spell(SimMods.SPELLS[n]).getMaxLevel()); });
        }
    }

    private static void spellArena(String name, int lv, int ticks, String id, int spellLevel) {
        Arena a = arena(name);
        a.endless = true;
        a.limit = ticks;
        a.setup = x -> {
            Bot b = bot(x, "MAGE", lv);
            SPELL_TOP.remove(b.p.getUUID());
            target(x, 8);
            if (id != null) b.brain = y -> {
                Sim.look(y.p, x.mobs.get(0).getBoundingBox().getCenter());
                if (y.p.tickCount % 40 == 0) { SimMods.fill(y); SimMods.castOn(y, id, spellLevel); }
            };
        };
        a.tick = x -> { x.mobs.get(0).setHealth(1024); if (x.time % 20 == 0) SimMods.fill(x.bots.get(0)); };
        a.end = x -> check(name, true, f("同一秒最多 %.1f", SPELL_TOP.getOrDefault(x.bots.get(0).p.getUUID(), 0.0)));
    }

    private static void guns() {
        if (RpgSetting.get().gunMode()) for (int lv : new int[] {15, 30, 60}) one("神槍手", a -> {
            Bot b = bot(a, "GUNNER", lv);
            b.brain = null;
            SimMods.magazine(b, 5);
            Mob m = mob(a, "minecraft:zombie", 1, 0, -4);
            m.setNoAi(true);
            m.hurt(b.p.damageSources().playerAttack(b.p), 5000);
            int got = SimMods.magazine(b);
            check("神槍手擊殺補彈 Lv." + lv, lv >= 30 ? got >= 9 && got <= 11 : got == 5, "5 → " + got);
        }, a -> { }, 2);
    }

    /** 守護者與牧師。 */
    private static void support() {
        for (int lv : LEVELS) one("守護減傷", a -> {
            Bot g = bot(a, "GUARDIAN", lv);
            Mob m = target(a, -4);
            PlayerRpgData d = RpgService.data(g.p);
            d.setStat("AGI", 0);
            g.p.getInventory().clearContent();
            d.setPlayerClass("NONE");
            AttributeUpdater.reapply(g.p);
            double none = 0, own = 0;
            double keep = ClassAbilities.ownReduction(g.p, true);
            d.setPlayerClass("GUARDIAN");
            AttributeUpdater.reapply(g.p);
            keep = ClassAbilities.ownReduction(g.p, true) / keep;
            double want = (1 - (lv >= 45 ? 0.20 : lv >= 30 ? 0.16 : 0.12)) * 0.9;
            check("守護者單人減傷 Lv." + lv, near(keep, want) < 1e-6, f("受傷 x%.3f", keep));
        }, a -> { }, 2);
        for (double dist : new double[] {0, 9, 11, 15, 20}) for (int lv : new int[] {1, 15, 30, 60}) one("分擔", a -> {
            Bot v = bot(a, "WARRIOR", lv), g = bot(a, "GUARDIAN", lv);
            for (Bot b : a.bots) { RpgService.data(b.p).setStat("AGI", 0); b.p.getInventory().clearContent(); AttributeUpdater.reapply(b.p); b.p.setHealth(b.p.getMaxHealth()); b.brain = null; }
            Mob m = target(a, 6);
            v.p.moveTo(a.pos.x, a.pos.y, a.pos.z);
            g.p.moveTo(a.pos.x - dist, a.pos.y, a.pos.z);
            double alone = hurt(v, m, 4);
            Sim.party(a);
            float gh = g.p.getHealth();
            double with = hurt(v, m, 4), lost = gh - g.p.getHealth();
            boolean active = dist <= (lv >= 60 ? 16 : lv >= 30 ? 12 : lv >= 15 ? 10 : 8);
            double share = lv >= 60 ? 0.40 : lv >= 30 ? 0.30 : lv >= 15 ? 0.20 : 0.05, cap = 0.20 * ClassAbilities.standardHealth(g.p);
            double want = active ? Math.min(alone * share, cap) : 0;
            check("守護者分擔 Lv." + lv + " 距離 " + (int) dist, near(alone - with, want) < 0.06 && near(lost, want * (lv >= 45 ? 0.80 : lv >= 30 ? 0.84 : 0.88)) < 0.08,
                    f("隊友 %.2f→%.2f，守護者 -%.2f", alone, with, lost));
        }, a -> { }, 2);
        // 四個守護者 + 1：只有一個人扛，不會互相套娃；互打也不會無限迴圈
        one("多守護者", a -> {
            Bot v = bot(a, "ARCHER", 60);
            for (int i = 0; i < 4; i++) bot(a, "GUARDIAN", 60);
            Mob m = target(a, 6);
            for (Bot b : a.bots) { b.brain = null; RpgService.data(b.p).setStat("AGI", 0); AttributeUpdater.reapply(b.p); b.p.setHealth(b.p.getMaxHealth()); b.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
            Sim.party(a);
            float[] h = new float[5];
            for (int i = 0; i < 5; i++) h[i] = a.bots.get(i).p.getHealth();
            v.p.invulnerableTime = 0;
            v.p.hurt(v.p.damageSources().mobAttack(m), 30);
            int carried = 0;
            for (int i = 1; i < 5; i++) if (a.bots.get(i).p.getHealth() < h[i] - 0.01) carried++;
            check("4 守護者：一下只有 1 人分擔", carried == 1, carried + " 人");
            double[] g = new double[5];
            for (int i = 0; i < 5; i++) { a.bots.get(i).guarded = 0; }
            for (int n = 0; n < 40; n++) { v.p.invulnerableTime = 0; v.p.setHealth(v.p.getMaxHealth()); v.p.hurt(v.p.damageSources().mobAttack(m), 30); }
            double std = ClassAbilities.standardHealth(v.p), max = 0;
            for (int i = 1; i < 5; i++) max = Math.max(max, a.bots.get(i).guarded);
            check("同一秒 40 下：每個守護者最多扛標準血 40%", max <= std * 0.4 + 1e-3, f("最多 %.1f / 標準 %.0f", max, std));
            Bot g1 = a.bots.get(1);
            float before = g1.p.getHealth();
            hurt(g1, m, 30);
            check("守護者被打時由別的守護者分擔，沒有迴圈", g1.p.isAlive(), "");
        }, a -> { }, 2);
        one("停扛", a -> {
            Bot v = bot(a, "ARCHER", 60), g = bot(a, "GUARDIAN", 60);
            Mob m = target(a, 6);
            for (Bot b : a.bots) { b.brain = null; b.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
            Sim.party(a);
            double stop = RpgSetting.get().ability("guard_stop") * g.p.getMaxHealth();
            g.p.setHealth((float) stop + 0.5F);
            for (int n = 0; n < 5; n++) hurt(v, m, 60);
            check("守護者不會因分擔死亡，剩 30% 停止", g.p.getHealth() >= stop - 0.01, f("血 %.1f / 線 %.1f", g.p.getHealth(), stop));
        }, a -> { }, 2);
        // 舉盾反彈：10 隻
        Arena shield = arena("反彈");
        shield.endless = true;
        shield.limit = 600;
        shield.setup = a -> {
            Bot g = bot(a, "GUARDIAN", 60);
            g.p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, enchant(new ItemStack(Items.SHIELD), net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 0));
            g.p.moveTo(a.pos.x, a.pos.y, a.pos.z);
            g.brain = b -> { Mob t = b.arena.mobs.stream().filter(LivingEntity::isAlive).findFirst().orElse(null); if (t != null) look(b.p, t.getEyePosition()); if (!b.p.isUsingItem()) b.p.startUsingItem(InteractionHand.OFF_HAND); b.p.setHealth(b.p.getMaxHealth()); };
            for (int i = 0; i < 10; i++) mob(a, "minecraft:zombie", 60, -3 + i * 0.6, 4);
        };
        shield.end = a -> {
            double perMob = a.bots.get(0).dealt / 10 / 30;
            double hp = a.mobHealth / 10;
            check("舉盾被 10 隻圍毆 30 秒：反彈不會變成主力輸出", perMob * 60 < hp * 1.2, f("反彈總共 %.0f，每隻每秒 %.2f (怪血 %.0f)，打死 %d 隻", a.bots.get(0).dealt, perMob, hp, a.mobs.stream().filter(m -> !m.isAlive()).count()));
        };
        // 牧師每 2 秒補一次；兩個牧師不疊；60 級一次兩人
        for (int lv : LEVELS) for (int priests = 1; priests <= 3; priests += 2) {
            int pn = priests;
            double[] start = new double[1];
            Arena a = arena("牧師");
            a.endless = true;
            a.limit = 201;
            a.setup = x -> {
                Bot v = bot(x, "WARRIOR", lv);
                for (int i = 0; i < pn; i++) bot(x, "PRIEST", lv);
                for (Bot b : x.bots) b.brain = null;
                v.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
                for (int i = 1; i <= pn; i++) x.bots.get(i).p.moveTo(x.pos.x + 3, x.pos.y, x.pos.z);
                v.p.getFoodData().setFoodLevel(10);
                v.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
                v.p.setHealth(100);
                start[0] = 100;
                Sim.party(x);
            };
            a.tick = x -> { for (Bot b : x.bots) ClassAbilities.markCombat(b.p); };
            a.end = x -> {
                Bot v = x.bots.get(0), p = x.bots.get(1);
                double got = v.p.getHealth() - start[0], each = ClassAbilities.healAmount(p.p);
                v.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                check(pn + " 個牧師 Lv." + lv + " 10 秒補血", got >= each * 4 - 0.1 && got <= each * 5.05 + 1, f("共 +%.1f，每次 %.2f (標準血 %.0f 的 %.1f%%)", got, each, ClassAbilities.standardHealth(p.p), each / ClassAbilities.standardHealth(p.p) * 100));
            };
        }
        for (int lv : new int[] {30, 45}) one("瀕死", a -> {
            Bot v = bot(a, "WARRIOR", lv), p = bot(a, "PRIEST", lv);
            for (Bot b : a.bots) { b.brain = null; b.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
            Mob m = target(a, 6);
            RpgService.data(v.p).setStat("AGI", 0);
            AttributeUpdater.reapply(v.p);
            Sim.party(a);
            v.p.setHealth(v.p.getMaxHealth() * 0.25F);
            v.p.invulnerableTime = 0;
            v.p.hurt(v.p.damageSources().mobAttack(m), 6);
            double first = v.p.getHealth() / v.p.getMaxHealth();
            v.p.setHealth(v.p.getMaxHealth() * 0.1F);
            v.p.invulnerableTime = 0;
            v.p.hurt(v.p.damageSources().mobAttack(m), 0.5F);
            double second = v.p.getHealth() / v.p.getMaxHealth();
            check("牧師瀕死急救 Lv." + lv, lv >= 45 ? first > 0.3 && second < 0.11 : first < 0.26, f("第一次後 %.0f%%、一分鐘內第二次 %.0f%%", first * 100, second * 100));
        }, a -> { }, 2);
        if (RpgSetting.get().magicMode()) for (int lv : new int[] {1, 15, 60}) {
            String[] cls = {"WARRIOR", "PRIEST"};
            double[] got = new double[2];
            Arena[] as = new Arena[2];
            for (int i = 0; i < 2; i++) {
                int n = i;
                Arena a = as[i] = arena("補血法術");
                a.endless = true;
                a.limit = 220;
                a.setup = x -> {
                    Bot b = bot(x, cls[n], lv), mate = bot(x, "WARRIOR", lv);
                    SimMods.mage(b);
                    b.brain = mate.brain = null;
                    b.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
                    mate.p.moveTo(x.pos.x + 1.5, x.pos.y, x.pos.z);
                    Sim.party(x);
                    for (Bot q : x.bots) q.p.getFoodData().setFoodLevel(10);
                    mate.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
                    mate.p.setHealth(4);
                    SimMods.castOn(b, "cloud_of_regeneration", 3);
                };
                a.end = x -> {
                    got[n] = x.bots.get(1).healed;
                    x.bots.get(1).p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                    if (n == 1) check("牧師補血法術 Lv." + lv, lv >= 15 ? near(got[1] / got[0], 1.4) < 0.06 : near(got[1] / got[0], 1) < 0.06, f("一般 %.1f、牧師 %.1f", got[0], got[1]));
                };
            }
        }
    }

    private static int nibble(net.minecraft.world.entity.projectile.FishingHook hook) {
        try {
            var f = net.minecraft.world.entity.projectile.FishingHook.class.getDeclaredField("nibble");
            f.setAccessible(true);
            return f.getInt(hook);
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    private static void focus(Bot b, String job, int lv) {
        PlayerRpgData d = RpgService.data(b.p);
        d.setFocus(job);
        for (String j : RpgRules.JOBS) d.setLifeXp(j, 0);
        d.setLifeXp(job, RpgSetting.get().jobThreshold(lv));
        AttributeUpdater.reapply(b.p);
    }

    private static int breakMany(Bot b, net.minecraft.world.level.block.state.BlockState st, net.minecraft.world.item.Item drop, int n) {
        BlockPos pos = b.p.blockPosition().offset(2, 0, 0);
        int got = 0;
        for (int i = 0; i < n; i++) {
            if (st.getBlock() instanceof CropBlock) level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
            level.setBlock(pos, st, 2);
            b.p.gameMode.destroyBlock(pos);
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) { if (e.getItem().is(drop)) got += e.getItem().getCount(); e.discard(); }
        }
        return got;
    }

    private static void life() {
        one("料理判定", a -> {
            Bot b = bot(a, "WARRIOR", 60);
            var all = LifeService.dishes(level);
            java.util.Map<String, Integer> by = new java.util.TreeMap<>();
            for (var i : all) by.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i).getNamespace(), 1, Integer::sum);
            check("森羅物語的料理會自動判定", !ModCompat.isLoaded("kaleidoscope_cookery") || by.getOrDefault("kaleidoscope_cookery", 0) > 20, by.toString());
            focus(b, "CHEF", 0);
            cmd(b.p, "rpg admin setjob @s miner 35");
            cmd(b.p, "rpg admin setjob @s CHEF 35");
            PlayerRpgData d = RpgService.data(b.p);
            check("管理指令設定副職等級", RpgSetting.get().jobLevel(d, "CHEF") == 35 && RpgSetting.get().jobLevel(d, "MINER") == 20, "專精廚師 35、非專精礦工 " + RpgSetting.get().jobLevel(d, "MINER"));
        }, a -> { }, 2);
        for (int lv : new int[] {0, 10, 20, 30, 40, 50}) {
            one("廚師", a -> {
                Bot b = bot(a, "WARRIOR", 60), mate = bot(a, "WARRIOR", 60), far = bot(a, "WARRIOR", 60);
                for (Bot x : a.bots) { x.brain = null; x.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
                far.p.moveTo(a.pos.x + 20, a.pos.y, a.pos.z);
                Sim.party(a);
                focus(b, "CHEF", lv);
                LifeService.clearCooldowns();
                float max = b.p.getMaxHealth();
                ItemStack food = new ItemStack(Items.RABBIT_STEW), bought = food.copy();
                var fp = food.get(net.minecraft.core.component.DataComponents.FOOD);
                boolean plain = !ModCompat.isLoaded("farmersdelight") && LifeService.isDish(level, new ItemStack(Items.BREAD)); // 農夫樂事的麵包是麵團烤的，也算料理
                ChefMark mark = LifeService.chefMark(b.p);
                if (mark != null) food.set(ChefMark.TYPE, mark);
                LifeService.onEat(mate.p, bought, fp);
                boolean none = mate.p.getActiveEffects().isEmpty();
                LifeService.onEat(mate.p, food, fp); // 別人吃廚師做的
                int haste = level(mate, MobEffects.DIG_SPEED), speed = level(mate, MobEffects.MOVEMENT_SPEED), night = level(mate, MobEffects.NIGHT_VISION);
                int time = haste == 0 ? 0 : mate.p.getEffect(MobEffects.DIG_SPEED).getDuration();
                double wantTime = (lv >= 40 ? 6 : 3) * 1200 * LifeService.quality(fp);
                check("廚師料理藥效 Lv." + lv, !plain && none && (mark == null) == (lv < 10) && haste == (lv >= 50 ? 2 : lv >= 10 ? 1 : 0) && speed == (lv >= 20 ? 1 : 0) && night == (lv >= 40 ? 1 : 0)
                                && (lv < 10 || near(time, wantTime) < 2) && mate.p.getMaxHealth() == max, f("挖掘 %d、移速 %d、夜視 %d，%d 秒；沒標記的沒效果=%b，血上限不變", haste, speed, night, time / 20, none));
                mate.p.removeAllEffects();
                LifeService.clearCooldowns();
                ItemStack pot = food.copy();
                b.p.setItemInHand(InteractionHand.MAIN_HAND, pot);
                boolean unmarked = LifeService.serve(b.p, bought), ok = LifeService.serve(b.p, pot);
                check("廚師上菜 Lv." + lv, !unmarked && ok == (lv >= 30) && (level(mate, MobEffects.DIG_SPEED) > 0) == ok && level(far, MobEffects.DIG_SPEED) == 0, "上菜=" + ok);
                boolean twice = LifeService.serve(b.p, food.copy());
                check("上菜有冷卻 Lv." + lv, !twice, "");
            }, a -> { }, 2);
            one("礦工", a -> {
                Bot b = bot(a, "WARRIOR", 60);
                b.brain = null;
                b.p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
                focus(b, "MINER", lv);
                double speed = b.p.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
                for (int i = 0; i < 3; i++) level.setBlock(b.p.blockPosition().offset(-5, i, 0), Blocks.DIAMOND_ORE.defaultBlockState(), 2);
                double xp = RpgService.data(b.p).getLifeXp("MINER");
                int got = breakMany(b, Blocks.DIAMOND_ORE.defaultBlockState(), Items.DIAMOND, 400);
                double ws = lv >= 50 ? 1.2 : lv >= 10 ? 1.1 : 1.0, we = lv >= 40 ? 0.2 : lv >= 20 ? 0.1 : 0;
                double gained = RpgService.data(b.p).getLifeXp("MINER") - xp;
                check("礦工 Lv." + lv, near(speed, ws) < 1e-6 && near(got / 400.0 - 1, we) < 0.07 && (lv == 50 ? gained == 0 : gained > 0), f("挖速 x%.2f、400 顆礦掉 %d 顆、經驗 +%.0f", speed, got, gained));
            }, a -> { }, 2);
            one("農夫", a -> {
                Bot b = bot(a, "WARRIOR", 60);
                b.brain = null;
                focus(b, "FARMER", lv);
                int n = 1500;
                // 收成會加經驗，固定等級
                double base = RpgSetting.get().jobThreshold(lv);
                int got = 0;
                for (int i = 0; i < 30; i++) { RpgService.data(b.p).setLifeXp("FARMER", base); got += breakMany(b, ((CropBlock) Blocks.WHEAT).getStateForAge(7), Items.WHEAT, 50); }
                double bump = lv >= 50 ? 0.10 : lv >= 30 ? 0.05 : 0;
                double want = 1 + 4 * bump + (1 - bump) * lv * 0.01;
                check("農夫收成 Lv." + lv, near(got / (double) n, want) < 0.09, f("平均 %.2f 份 (應為 %.2f)", got / (double) n, want));
            }, a -> { }, 2);
        }
        for (int lv : new int[] {0, 20, 50}) {
            int[] c = new int[2];
            double[] xp = new double[1];
            Arena a = arena("漁夫");
            a.endless = true;
            a.limit = 20 * 60 * 8;
            a.setup = x -> {
                Bot b = bot(x, "WARRIOR", 60);
                focus(b, "FISHER", lv);
                b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(new ItemStack(Items.FISHING_ROD), net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 0));
                b.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
                for (BlockPos q : BlockPos.betweenClosed(at(x, -7, -3, 2), at(x, 7, -1, 16))) level.setBlock(q, Blocks.WATER.defaultBlockState(), 2);
                xp[0] = RpgService.data(b.p).getLifeXp("FISHER");
                b.brain = z -> {
                    look(z.p, z.arena.pos.add(0, 1.2, 9));
                    if (z.p.fishing == null) { if (z.nextUse <= z.arena.time) { z.p.gameMode.useItem(z.p, level, z.p.getMainHandItem(), InteractionHand.MAIN_HAND); z.nextUse = z.arena.time + 10; } }
                    else if (nibble(z.p.fishing) > 0) {
                        z.p.gameMode.useItem(z.p, level, z.p.getMainHandItem(), InteractionHand.MAIN_HAND);
                        z.nextUse = z.arena.time + 10;
                        c[0]++;
                    }
                };
            };
            a.end = x -> check("漁夫釣魚 8 分鐘 Lv." + lv, c[0] > 5, f("釣到 %d 次，平均 %.1f 秒一次，經驗 +%.0f", c[0], 480.0 / Math.max(1, c[0]), RpgService.data(x.bots.get(0).p).getLifeXp("FISHER") - xp[0]));
        }
    }

    // ------------------------------------------------------------------ 打怪
    static final String[] CLASSES = {"WARRIOR", "ASSASSIN", "GUARDIAN", "ARCHER", "MAGE", "GUNNER", "PRIEST"};

    static void fight(String name, String[] cls, int lv, Consumer<Arena> spawn, int seconds) {
        Arena a = arena(name);
        a.limit = seconds * 20;
        a.setup = x -> {
            for (String c : cls) bot(x, c, lv);
            if (cls.length > 1) Sim.party(x);
            spawn.accept(x);
        };
        a.tick = x -> { if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && m.getTarget() == null) x.bots.stream().filter(b -> b.p.isAlive()).findFirst().ifPresent(b -> anger(m, b.p)); };
        a.end = x -> result(x, lv);
    }

    static void result(Arena x, int lv) {
        int alive = (int) x.mobs.stream().filter(LivingEntity::isAlive).count();
        double left = x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum();
        StringBuilder s = new StringBuilder();
        for (Bot b : x.bots) {
            double std = ClassAbilities.standardHealth(b.p);
            s.append(f("\t%s:%s dps%.1f 受傷%.2f血/%.0f秒 補%.2f血 扛%.2f血 最低%.0f%%", b.cls, b.diedAt >= 0 ? "死@" + b.diedAt / 20 : "活", b.dealt / Math.max(1, (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0),
                    b.taken / std, x.time / 20.0, b.healed / std, b.guarded / std, b.lowest * 100));
        }
        long dead = x.bots.stream().filter(b -> b.diedAt >= 0).count();
        out(f("戰鬥\t%s\tLv%d\t%s\t%.0f秒\t死%d\t怪剩%d(%.0f%%)", x.name, lv, alive == 0 ? "贏" : dead == x.bots.size() ? "輸" : "超時", x.time / 20.0, dead, alive, 100 * left / Math.max(1, x.mobHealth)) + s);
    }

    private static boolean usable(String c) { return RpgSetting.get().isActiveClass(c); }

    private static final int REPEAT = Integer.getInteger("mmorpgcore.repeat", 3);

    private static void solo() {
        for (boolean gun : new boolean[] {false, true}) for (int lv : LEVELS) for (int half = 0; half < 2; half++) {
            int h = half;
            BATCHES.add(() -> {
                for (String c : CLASSES) {
                    if (!usable(c) || c.equals("GUNNER") != gun) continue;
                    for (int r = 0; r < REPEAT; r++) {
                        if (h == 0 || gun) {
                            fight("單挑殭屍", new String[] {c}, lv, a -> mob(a, "minecraft:zombie", lv, 0, 6), 60);
                            fight("殭屍x3", new String[] {c}, lv, a -> { for (int k = 0; k < 3; k++) mob(a, "minecraft:zombie", lv, k * 2 - 2, 7); }, 60);
                        }
                        if (h == 1 && !gun || h == 0 && gun) {
                            fight("穿裝殭屍", new String[] {c}, lv, a -> geared(a, false, lv, 0, 6), 90);
                            fight("穿裝骷髏弓", new String[] {c}, lv, a -> geared(a, true, lv, 0, 10), 90);
                        }
                    }
                }
            });
        }
    }

    /** 站著不動的靶打 60 秒：各職業的持續輸出 (法師會用完魔力、弓箭與槍不受彈藥限制)。 */
    private static void dps() {
        for (boolean gun : new boolean[] {false, true}) BATCHES.add(() -> {
            for (int lv : LEVELS) for (String c : CLASSES) {
                if (!usable(c) || c.equals("GUNNER") != gun) continue;
                for (int r = 0; r < 2; r++) {
                    boolean geared = r == 1;
                    Arena a = arena(geared ? "持續輸出 穿裝靶" : "持續輸出 靶");
                    a.endless = true;
                    a.limit = 60 * 20;
                    a.setup = x -> {
                        bot(x, c, lv);
                        Mob m = geared ? geared(x, false, lv, 0, 6) : mob(x, "minecraft:zombie", lv, 0, 6);
                        m.setNoAi(true);
                        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
                    };
                    a.tick = x -> x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth());
                    a.end = x -> result(x, lv);
                }
            }
        });
    }

    static final String[][] TEAMS = {
        {"WARRIOR", "ASSASSIN", "ARCHER", "MAGE", "WARRIOR"}, // 沒坦沒補
        {"GUARDIAN", "ASSASSIN", "ARCHER", "MAGE", "WARRIOR"},
        {"WARRIOR", "PRIEST", "ARCHER", "MAGE", "ASSASSIN"},
        {"GUARDIAN", "PRIEST", "WARRIOR", "ARCHER", "MAGE"}, // 標準隊
        {"GUARDIAN", "PRIEST"}, {"GUARDIAN", "ARCHER"}, {"PRIEST", "WARRIOR"},
        {"GUARDIAN", "GUARDIAN", "GUARDIAN", "GUARDIAN", "PRIEST"},
        {"GUARDIAN", "PRIEST", "PRIEST", "PRIEST", "WARRIOR"},
    };

    static String name(String[] t) {
        StringBuilder s = new StringBuilder();
        for (String c : t) s.append(RpgSetting.get().className(c).charAt(0));
        return s.toString();
    }

    private static void party() {
        String[] foes = {"minecraft:warden", "minecraft:wither", "swarm", "geared"};
        for (int lv : new int[] {30, 60}) for (String foe : foes) BATCHES.add(() -> {
            for (String[] t : TEAMS) for (int r = 0; r < 2; r++) fight(foe.replace("minecraft:", "") + " " + name(t), t, lv, a -> {
                if (foe.equals("swarm")) for (int k = 0; k < 4 * t.length; k++) mob(a, k % 3 == 2 ? "minecraft:skeleton" : "minecraft:zombie", lv, k % 10 - 5, 8 + k / 10 * 2);
                else if (foe.equals("geared")) for (int k = 0; k < 2 * t.length; k++) geared(a, k % 3 == 2, lv, k - t.length, 9);
                else mob(a, foe, lv, 0, 9);
            }, 240);
        });
    }

    /** 守護者與牧師的極端組合：怪站在中間一直打同一個人，看分擔與補血。 */
    private static void guard() {
        String[][] t = {{"ARCHER"}, {"GUARDIAN"}, {"ARCHER", "GUARDIAN"}, {"ARCHER", "PRIEST"}, {"ARCHER", "GUARDIAN", "PRIEST"}, {"ARCHER", "GUARDIAN", "GUARDIAN", "GUARDIAN", "PRIEST"},
            {"ARCHER", "GUARDIAN", "PRIEST", "PRIEST", "PRIEST"}};
        for (int lv : new int[] {30, 60}) for (int foes : new int[] {1, 3}) BATCHES.add(() -> {
            for (String[] team : t) for (int r = 0; r < 2; r++) {
                Arena a = arena(foes + " 隻殭屍打 " + name(team));
                a.endless = true;
                a.limit = 120 * 20;
                a.setup = x -> {
                    for (String c : team) { Bot b = bot(x, c, lv); b.brain = null; }
                    for (int i = 0; i < x.bots.size(); i++) x.bots.get(i).p.moveTo(x.pos.x + (i == 0 ? 0 : 4), x.pos.y, x.pos.z - 2 + i);
                    x.bots.get(0).p.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                    if (team.length > 1) Sim.party(x);
                    for (int k = 0; k < foes; k++) mob(x, "minecraft:zombie", lv, k - 1, 3);
                };
                a.tick = x -> { for (Mob m : x.mobs) if (x.bots.get(0).p.isAlive()) m.setTarget(x.bots.get(0).p); else x.time = x.limit; };
                a.end = x -> { x.bots.get(0).p.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0); result(x, lv); };
            }
        });
    }

    static final String[] SMALL = {"minecraft:spider", "minecraft:creeper", "minecraft:enderman", "minecraft:blaze", "minecraft:wither_skeleton", "minecraft:piglin_brute", "minecraft:hoglin", "minecraft:vindicator", "minecraft:ravager",
        "block_factorys_bosses:flaming_skeleton_guard_sword", "block_factorys_bosses:flaming_skeleton_guard_fireball", "block_factorys_bosses:frozen_skeleton", "block_factorys_bosses:soul_skeleton", "block_factorys_bosses:soul_knight_wither_skeleton", "block_factorys_bosses:crossbow_pirate", "block_factorys_bosses:pirate_rook", "block_factorys_bosses:pirate_captain",
        "cataclysm:deepling", "cataclysm:deepling_brute", "cataclysm:koboleton", "cataclysm:draugr", "cataclysm:elite_draugr", "cataclysm:royal_draugr", "cataclysm:ignited_revenant", "cataclysm:ignited_berserker", "cataclysm:the_watcher", "cataclysm:endermaptera", "cataclysm:urchinkin", "cataclysm:cindaria", "cataclysm:amethyst_crab", "cataclysm:kobolediator", "cataclysm:wadjet", "cataclysm:aptrgangr", "cataclysm:coralssus", "cataclysm:the_prowler", "cataclysm:ender_golem"};
    static final String[] BOSS = {"block_factorys_bosses:underworld_knight", "block_factorys_bosses:yeti", "block_factorys_bosses:sandworm", "block_factorys_bosses:infernal_dragon", "block_factorys_bosses:kraken",
        "cataclysm:netherite_monstrosity", "cataclysm:ignis", "cataclysm:ender_guardian", "cataclysm:the_harbinger", "cataclysm:the_leviathan", "cataclysm:ancient_remnant", "cataclysm:maledictus", "cataclysm:scylla"};

    private static void mobs() {
        for (int lv : new int[] {20, 60}) for (int part = 0; part < 2; part++) {
            int q = part;
            BATCHES.add(() -> {
                for (int i = q; i < SMALL.length; i += 2) {
                    String id = SMALL[i];
                    if (!exists(id)) continue;
                    for (int r = 0; r < 2; r++) fight(id, new String[] {r == 0 ? "WARRIOR" : "ARCHER"}, lv, a -> mob(a, id, lv, 0, 7), 90);
                }
            });
        }
        for (int lv : new int[] {40, 60}) for (int part = 0; part < 2; part++) {
            int q = part;
            BATCHES.add(() -> {
                for (int i = q; i < BOSS.length; i += 2) {
                    String id = BOSS[i];
                    if (!exists(id)) continue;
                    fight(id, TEAMS[0], lv, a -> mob(a, id, lv, 0, 9), 300);
                    fight(id, TEAMS[3], lv, a -> mob(a, id, lv, 0, 9), 300);
                }
            });
        }
    }

    static boolean exists(String id) {
        boolean ok = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.containsKey(net.minecraft.resources.ResourceLocation.parse(id));
        if (ok) ok = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.parse(id)).create(level) instanceof Mob;
        if (!ok) out("沒有這種怪 " + id);
        return ok;
    }

    /** 用伺服器備份裡真正的玩家檔測試 1.x → 2.0：savetest/orig 是解壓出來的副本。 */
    private static void save() {
        one("舊存檔", a -> {
            Bot b = bot(a, "WARRIOR", 1);
            java.io.File[] files = new java.io.File("../../savetest/orig/world/playerdata").listFiles((d, n) -> n.endsWith(".dat"));
            RpgSetting s = RpgSetting.get();
            var ops = level.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            for (java.io.File file : files) {
                try {
                    var tag = net.minecraft.nbt.NbtIo.readCompressed(file.toPath(), net.minecraft.nbt.NbtAccounter.unlimitedHeap())
                            .getCompound("neoforge:attachments").get("mmorpgcore:player_rpg_data");
                    PlayerRpgData old = PlayerRpgData.CODEC.parse(ops, tag).getOrThrow();
                    PlayerRpgData d = PlayerRpgData.CODEC.parse(ops, tag).getOrThrow();
                    String who = file.getName().substring(0, 8);
                    b.p.setData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA, d);
                    RpgService.migrate(b.p);
                    AttributeUpdater.reapply(b.p);
                    int before = old.getStatusPoints() + old.spentPoints();
                    boolean prof = List.of("MELEE", "RANGED", "MAGIC", "CRAFT_LIFE").stream().allMatch(k -> old.getProficiencyExp(k) == d.getProficiencyExp(k));
                    check("升級 " + who, d.getLevel() == old.getLevel() && d.getXp() == old.getXp() && d.getStatusPoints() == before && d.spentPoints() == 0
                            && d.getPlayerClass().equals("NONE") && d.getFocus().equals("NONE") && d.getRace().equals(old.getRace()) && prof
                            && d.getEatenFoods().equals(old.getEatenFoods()) && d.getVersion() == 2,
                            f("Lv.%d %s/%s 點數 %d→%d (應有 %d)、生活熟練 %.0f", old.getLevel(), old.getRace(), old.getPlayerClass(), before, d.getStatusPoints(), s.totalPointsForLevel(old.getLevel()), old.getProficiencyExp("CRAFT_LIFE")));
                    // 選主職、副職
                    d.setPlayerClass("GUARDIAN");
                    LifeService.chooseFocus(b.p, "FARMER");
                    d.setStat("VIT", 10);
                    d.setStatusPoints(d.getStatusPoints() - 10);
                    double want = Math.floor((s.profLevel(old.getProficiencyExp("CRAFT_LIFE")) + 0.0) * 50 / s.profMaxLevel());
                    check("生活熟練換成農夫 " + who, d.hasIdentity() && s.jobLevel(d, "FARMER") >= want && d.getProficiencyExp("CRAFT_LIFE") == 0,
                            f("生活 Lv.%d → 農夫 Lv.%d", s.profLevel(old.getProficiencyExp("CRAFT_LIFE")), s.jobLevel(d, "FARMER")));
                    // 存檔再讀，不會又退一次
                    PlayerRpgData again = PlayerRpgData.CODEC.parse(ops, PlayerRpgData.CODEC.encodeStart(ops, d).getOrThrow()).getOrThrow();
                    b.p.setData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA, again);
                    RpgService.migrate(b.p);
                    check("重新登入不會再退點 " + who, again.getPlayerClass().equals("GUARDIAN") && again.getStat("VIT") == 10 && again.getStatusPoints() == before - 10
                            && again.getLifeXp("FARMER") == d.getLifeXp("FARMER") && again.getFocus().equals("FARMER"), "");
                } catch (java.io.IOException e) { throw new RuntimeException(e); }
            }
        }, a -> { }, 2);
    }
}
