package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.logic.ClassAbilities;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;

/**
 * 隨機組隊實戰。play-show.sh 在真的 MC 視窗裡打、使用者旁觀；sim.sh "random@次數" 不開視窗大量重複。
 * 輸出隨機抽：槍手 40%、法師 40%、戰士 20%。隊伍：輸出＋輸出、輸出＋補、輸出＋坦，三隊同時各打一場。
 */
final class SimShow {
    private SimShow() {}

    static final int[] LEVELS = {20, 35, 50, 60};
    static final String[] BOSSES = {"minecraft:warden", "minecraft:wither", "block_factorys_bosses:underworld_knight", "cataclysm:netherite_monstrosity", "cataclysm:ender_guardian", "cataclysm:ignis"};
    private static final String[] MOB_NAMES = {"一般怪", "鐵裝鑽斧骷髏"};
    /** 第幾個視窗 (0~3)：前兩個打 20、35 級，後兩個打 50、60 級；偶數打小怪與原版 Boss，奇數打模組 Boss。-1 = 全部。 */
    static final int PANE = Integer.getInteger("mmorpgcore.pane", -1);
    private static final Random DICE = new Random(20261223 + PANE * 77);
    private static int round, total;
    private static Arena watched;

    static ServerPlayer viewer() { return server.getPlayerList().getPlayers().stream().filter(p -> !p.getGameProfile().getName().startsWith("Bot")).findFirst().orElse(null); }

    static String output() {
        int n = DICE.nextInt(100);
        return n < 40 ? "GUNNER" : n < 80 ? "MAGE" : "WARRIOR";
    }

    static void register(int repeat) {
        for (int lv : LEVELS) {
            if (PANE >= 0 && lv >= 50 != PANE >= 2) continue;
            if (PANE % 2 != 1) for (int kind = 0; kind < 2; kind++) for (int diff : new int[] {-5, 0, 5}) {
                int k = kind;
                if (lv + diff > 60) continue; // 遊戲裡怪物不會超過 60 級
                add(repeat, lv, MOB_NAMES[k] + "x5 Lv." + (lv + diff) + (diff == 0 ? "（同等）" : diff > 0 ? "（高5等）" : "（低5等）"), 60, x -> {
                    for (int i = 0; i < 5; i++) {
                        Mob m = mob(x, k == 1 || i == 3 ? "minecraft:skeleton" : i == 4 ? "minecraft:spider" : "minecraft:zombie", lv + diff, i * 2 - 4, 8);
                        if (k == 0) continue;
                        armor(m, "iron", 0);
                        m.setItemSlot(EquipmentSlot.MAINHAND, item("minecraft:diamond_axe"));
                        ((AbstractSkeleton) m).reassessWeaponGoal();
                    }
                });
            }
            for (String id : BOSSES) {
                if (PANE >= 0 && id.startsWith("minecraft:") != (PANE % 2 == 0)) continue;
                if (!BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(id))) { out("沒有 " + id); continue; }
                add(repeat, lv, BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(id)).getDescription().getString() + " Lv." + lv, 75, x -> mob(x, id, lv, 0, 9));
            }
        }
    }

    /** 改拿近戰武器；主屬性不是力量的職業 (牧師) 把那份點數換成力量。 */
    private static void melee(Bot b, String hand) {
        var d = com.mmorpgcore.logic.RpgService.data(b.p);
        String main = mainStat(b.cls);
        if (!main.equals("STR")) {
            d.setStat("STR", d.getStat("STR") + d.getStat(main));
            d.setStat(main, 0);
            com.mmorpgcore.util.AttributeUpdater.reapply(b.p);
        }
        sword(b);
        if (hand.equals("axe")) b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(item("minecraft:" + SWORD[b.tier] + "_axe"), Enchantments.SHARPNESS, SHARP[b.tier]));
    }

    /** 各職業單挑伏守者：真的會倒 / 鎖血打到死，看純輸出。視窗 0~3 各打一個等級。 */
    static void solo(String... who) {
        for (int lv : LEVELS) {
            if (PANE >= 0 && LEVELS[PANE] != lv) continue;
            for (boolean lock : new boolean[] {false, true}) for (int n = 0; n < 2; n++) {
                total++;
                BATCHES.add(() -> {
                    round++;
                    for (String w : who) { // 職業[:sword|axe]
                        String c = w.split(":")[0], hand = w.contains(":") ? w.split(":")[1] : "";
                        String kind = (lock ? "單人鎖血" : "單人") + (hand.isEmpty() ? "" : hand.equals("axe") ? "・斧" : "・劍");
                        Arena a = arena(kind);
                        a.limit = (lock ? 240 : 120) * 20;
                        a.setup = x -> {
                            Bot b = bot(x, c, lv);
                            label(b);
                            if (!hand.isEmpty()) melee(b, hand);
                            if (c.equals("GUARDIAN")) {
                                b.p.setItemInHand(InteractionHand.OFF_HAND, enchant(new ItemStack(Items.SHIELD), Enchantments.UNBREAKING, 0));
                                b.shield = true;
                            }
                            mob(x, "minecraft:warden", lv, 0, 9);
                            if (SHOW) tell("§7[" + round + "/" + total + "] §b" + kind + " §f" + cls(b) + " Lv." + lv + " §7對 §c伏守者 血" + (int) x.mobs.get(0).getMaxHealth());
                        };
                        a.tick = x -> {
                            Bot b = x.bots.get(0);
                            b.p.setInvulnerable(lock);
                            if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive()) anger(m, b.p);
                        };
                        a.end = x -> { x.bots.get(0).p.setInvulnerable(false); end(x, kind, lv, "伏守者 血" + (int) x.mobs.get(0).getMaxHealth()); };
                    }
                    if (SHOW) camera(LIVE.get(0));
                });
            }
        }
    }

    /** 遠程互比：法師和神槍手各自單挑伏守者、打 5 隻小怪。都會受傷 (鎖血時伏守者不會追人，不準)。 */
    static void ranged(int repeat, String... who) {
        for (int foe = 0; foe < 3; foe++) {
            int k = foe;
            String name = new String[] {"伏守者", "一般怪x5", "鐵裝鑽斧骷髏x5"}[k];
            if (SHOW) total++;
            BATCHES.add(() -> {
                round++;
                for (int lv : LEVELS) for (int r = 0; r < repeat; r++) for (String w : who) {
                    if (PANE >= 0 && LEVELS[PANE] != lv) continue; // 四個等級同時打
                    String c = w.split(":")[0], kind = w.contains(":") ? "單人・運氣差" : "單人";
                    Arena a = arena(kind);
                    a.limit = (k == 0 ? 180 : 90) * 20;
                    a.setup = x -> {
                        Bot b = bot(x, c, lv);
                        b.poor = w.contains(":");
                        label(b);
                        if (c.equals("GUARDIAN")) {
                            b.p.setItemInHand(InteractionHand.OFF_HAND, enchant(new ItemStack(Items.SHIELD), Enchantments.UNBREAKING, 0));
                            b.shield = true;
                        }
                        if (SHOW) tell("§7[" + round + "/" + total + "] §f" + cls(b) + " Lv." + lv + " §7單挑 §c" + name);
                        if (k == 0) mob(x, "minecraft:warden", lv, 0, 9);
                        else for (int i = 0; i < 5; i++) {
                            Mob m = mob(x, k == 2 || i == 3 ? "minecraft:skeleton" : i == 4 ? "minecraft:spider" : "minecraft:zombie", lv, i * 2 - 4, 8);
                            if (k == 1) continue;
                            armor(m, "iron", 0);
                            m.setItemSlot(EquipmentSlot.MAINHAND, item("minecraft:diamond_axe"));
                            ((AbstractSkeleton) m).reassessWeaponGoal();
                        }
                    };
                    a.tick = x -> { if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive()) anger(m, x.bots.get(0).p); };
                    a.end = x -> end(x, kind, lv, name);
                }
                if (SHOW) camera(LIVE.get(0));
            });
        }
    }

    /** 七個職業用三種打法單挑伏守者：站著不還手、站定不動對打、拉打。 */
    static void styles(int repeat) {
        String[] names = {"站著挨打", "站定對打", "拉打"};
        for (int n = 0; n < 3; n++) {
            int style = n;
            total++;
            BATCHES.add(() -> {
                round++;
                if (SHOW) tell("§e[" + round + "/" + total + "] " + names[style] + "：七個職業單挑伏守者");
                for (int lv : LEVELS) for (int r = 0; r < repeat; r++) for (String c : new String[] {"WARRIOR", "ASSASSIN", "GUARDIAN", "PRIEST", "ARCHER", "MAGE", "GUNNER"}) {
                    if (PANE >= 0 && LEVELS[PANE] != lv) continue;
                    Arena a = arena(names[style]);
                    a.limit = 120 * 20;
                    a.setup = x -> {
                        Bot b = bot(x, c, lv);
                        label(b);
                        b.style = style;
                        if (style == 0) b.brain = null;
                        else if (c.equals("GUARDIAN")) {
                            b.p.setItemInHand(InteractionHand.OFF_HAND, enchant(new ItemStack(Items.SHIELD), Enchantments.UNBREAKING, 0));
                            b.shield = true;
                        }
                        mob(x, "minecraft:warden", lv, 0, style == 2 ? 9 : 0);
                    };
                    a.tick = x -> { if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive()) anger(m, x.bots.get(0).p); };
                    a.end = x -> end(x, names[style], lv, "伏守者");
                }
                if (SHOW) camera(LIVE.get(0));
            });
        }
    }

    private static void add(int repeat, int lv, String foe, int seconds, java.util.function.Consumer<Arena> spawn) {
        total++;
        BATCHES.add(() -> {
            round++;
            for (int r = 0; r < repeat; r++) for (String kind : new String[] {"輸出＋輸出", "輸出＋補", "輸出＋坦"}) {
                List<String> team = new ArrayList<>();
                if (kind.endsWith("坦")) team.add("GUARDIAN"); // 坦站前面，怪先看到他
                team.add(output());
                if (kind.endsWith("＋輸出")) team.add(output());
                if (kind.endsWith("補")) team.add("PRIEST");
                if (PART.equals("tank") && !kind.endsWith("坦")) continue; // 骰子照骰，隊伍才會和上次一模一樣，可以直接比
                Arena a = arena(kind);
                a.limit = seconds * 20;
                a.setup = x -> {
                    for (String c : team) {
                        Bot b = bot(x, c, lv);
                        label(b);
                        if (!c.equals("GUARDIAN")) continue;
                        b.p.setItemInHand(InteractionHand.OFF_HAND, enchant(new ItemStack(Items.SHIELD), Enchantments.UNBREAKING, 0));
                        b.shield = true;
                        b.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
                    }
                    Sim.party(x);
                    spawn.accept(x);
                    if (SHOW) tell("§7[" + round + "/" + total + "] §b" + kind + " §f" + names(x) + " Lv." + lv + " §7對 §c" + foe);
                };
                a.tick = x -> { if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && m.getTarget() == null) x.bots.stream().filter(b -> b.p.isAlive()).findFirst().ifPresent(b -> anger(m, b.p)); };
                a.end = x -> end(x, kind, lv, foe);
            }
            if (SHOW) camera(LIVE.get(0));
        });
    }

    private static String cls(Bot b) { return RpgSetting.get().className(b.cls); }
    private static String names(Arena x) { return String.join("＋", x.bots.stream().map(SimShow::cls).toList()); }
    static void tell(String s) { server.getPlayerList().broadcastSystemMessage(Component.literal(s), false); }

    /** 頭上顯示主職。 */
    static void label(Bot b) {
        if (!SHOW) return;
        var board = server.getScoreboard();
        String name = b.p.getScoreboardName();
        PlayerTeam t = board.getPlayerTeam(name);
        if (t == null) t = board.addPlayerTeam(name);
        t.setPlayerPrefix(Component.literal("[" + cls(b) + "] "));
        board.addPlayerToTeam(name, t);
    }

    private static void end(Arena x, String kind, int lv, String foe) {
        boolean win = x.mobs.stream().noneMatch(LivingEntity::isAlive);
        long dead = x.bots.stream().filter(b -> b.diedAt >= 0).count();
        double left = 100 * x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum() / Math.max(1, x.mobHealth);
        String who = String.join("　", x.bots.stream().map(b -> cls(b) + (b.diedAt >= 0 ? f("%d秒倒下", b.diedAt / 20) : f("最低%.0f%%血", b.lowest * 100))
                + f(" 傷害%.0f 受傷%.0f", b.dealt, b.taken) + (b.guarded > 0 ? f(" 幫扛%.0f", b.guarded) : "")).toList());
        String result = win ? "贏" : dead == x.bots.size() ? "輸" : "時間到";
        out(f("實戰\t%s\t%d\t%s\t%s\t%s\t%.0f\t%d\t%.0f\t", kind, lv, foe, names(x), result, x.time / 20.0, dead, left)
                + String.join("\t", x.bots.stream().map(b -> f("%s:%d:%.1f:%.2f:%.2f:%.2f:%.2f", b.cls, b.diedAt < 0 ? -1 : b.diedAt / 20, b.dealt / Math.max(1, (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0),
                        b.taken / b.p.getMaxHealth(), b.healed / b.p.getMaxHealth(), b.guarded / b.p.getMaxHealth(), b.lowest) + ":" + b.hits.stream().filter(h -> h >= 0.3).count()).toList()));
        if (!SHOW) return;
        tell((win ? "§a[贏] " : dead == x.bots.size() ? "§c[輸] " : "§e[時間到] ") + "§f" + f("%.0f秒", x.time / 20.0) + (win ? "" : f(" 怪剩%.0f%%", left)) + " §7" + who);
        if (x == watched) for (Arena o : LIVE) if (o != x && !o.done) { camera(o); break; }
    }

    static void camera(Arena a) {
        watched = a;
        ServerPlayer v = viewer();
        if (v == null) return;
        if (v.gameMode.getGameModeForPlayer() != GameType.SPECTATOR) v.setGameMode(GameType.SPECTATOR);
        v.teleportTo(level, a.pos.x - 13, a.pos.y + 8, a.pos.z + 1, -90, 28);
    }

    /** 主機世界開好後呼叫。 */
    static void begin(ServerPlayer host) {
        for (String c : new String[] {"gamerule announceAdvancements false", "gamerule showDeathMessages false", "gamerule sendCommandFeedback false"}) cmd(host, c);
        host.setGameMode(GameType.SPECTATOR);
        host.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, -1, 0, false, false));
        start(host.server);
        if (PART.startsWith("cmp@") || PART.startsWith("now@")) SimCompare.register();
        else if (PART.equals("all")) for (int i = 0; i < 2; i++) ranged(1, "WARRIOR", "ASSASSIN", "GUARDIAN", "PRIEST", "ARCHER", "MAGE", "GUNNER");
        else if (PART.equals("styles")) styles(2);
        else if (PART.equals("solo")) solo("PRIEST", "GUARDIAN", "WARRIOR", "MAGE", "GUNNER");
        else if (PART.equals("melee")) solo("ASSASSIN:sword", "WARRIOR:axe", "PRIEST:sword");
        else for (int i = 0; i < 2; i++) register(1); // 每種打兩遍，職業重新抽
        tell("§a隨機組隊實戰（視窗 " + (PANE + 1) + "）：共 " + total + " 輪，每輪三隊同時打。你是旁觀者，可以自己飛");
    }

    static void done() {
        tell("§a全部打完了，結果已經存檔，5 秒後自動關閉");
        AutoTest.closeLater();
    }
}
