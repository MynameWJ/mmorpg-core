package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.RelicTest.*;
import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.event.RpgEventHandlers;
import com.mmorpgcore.logic.Mitigation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 測試用：其他模組的每把武器、每套防具，面板寫的跟真的打、真的被打比。sim part = gear@等級。 */
final class GearCase {
    private GearCase() {}
    private static final int EACH = 20, N = 12;
    private static final java.util.Set<String> SEEN = new java.util.TreeSet<>();
    private record Load(String kind, String name, List<Item> items) {}

    static void register() {
        RelicTest.listen();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> {
            if (e.getEntity() instanceof TrainingDummy) SEEN.add(e.getSource().typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("?") + (e.getSource().getDirectEntity() == e.getSource().getEntity() ? "" : "(間接)") + f(" 原%.1f", e.getOriginalDamage()));
        });
        int lv = Integer.parseInt(PART.split("@")[1]);
        String only = PART.split("@").length > 2 ? PART.split("@")[2] : null; // gear@等級@名字 = 只測這些，逐下印
        if (only != null) {
            com.mmorpgcore.event.RpgEventHandlers.onLate = (t, l) -> out(f("  算 %.3f->%.3f", t, l));
            var bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
            bus.addListener((net.neoforged.neoforge.event.entity.player.CriticalHitEvent e) -> out(f("揮 攻擊%.2f 蓄力%.2f 暴%s", e.getEntity().getAttributeValue(Attributes.ATTACK_DAMAGE), e.getEntity().getAttackStrengthScale(0.5F), e.isCriticalHit())));
            bus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, true, (net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent e) -> out(f("  進 %s 原%.2f 現%.2f 取消%s", e.getSource().typeHolder().unwrapKey().get().location(), e.getOriginalAmount(), e.getAmount(), e.isCanceled())));
            bus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, (net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> out(f("  扣 %s %.2f", e.getSource().typeHolder().unwrapKey().get().location(), e.getNewDamage())));
        }
        BATCHES.add(() -> { List<Load> all = loads(); if (only != null) all.removeIf(l -> !l.name.matches(".*(" + only + ").*")); int half = (all.size() + 3) / 4; for (int i = 0; i < all.size(); i += half) run(lv, all.subList(i, Math.min(all.size(), i + half))); });
    }

    private static List<Load> loads() {
        List<Load> out = new ArrayList<>();
        Map<String, List<Item>> sets = new TreeMap<>();
        for (Item i : BuiltInRegistries.ITEM) {
            var id = BuiltInRegistries.ITEM.getKey(i);
            if (id.getNamespace().equals("minecraft") && !id.getPath().matches("(diamond|netherite)_.*")) continue;
            if (i instanceof ArmorItem a) {
                if (a.getType() == ArmorItem.Type.BODY) continue;
                sets.computeIfAbsent(id.getNamespace() + ":" + id.getPath().replaceAll("_?(helmet|hat|hood|crown|mask|helm|chestplate|tunic|robes?|leggings|pants|boots|shoes|head|chest|legs|feet)", ""), k -> new ArrayList<>()).add(i);
                continue;
            }
            double[] atk = {0};
            try { new ItemStack(i).forEachModifier(EquipmentSlot.MAINHAND, (at, m) -> { if (at.is(Attributes.ATTACK_DAMAGE)) atk[0] += m.amount(); }); } catch (RuntimeException e) { continue; }
            if (atk[0] > 0.5) out.add(new Load("武器", id.toString(), List.of(i)));
        }
        sets.forEach((k, v) -> out.add(new Load("防具", k, v)));
        return out;
    }

    private static void run(int lv, List<Load> loads) {
        Arena a = arena("裝備");
        a.endless = true;
        a.limit = 100 + loads.size() * EACH;
        double[][] got = new double[3][];
        double[] bare = {0};
        a.setup = x -> {
            Bot b = bot(x, "PRIEST", lv);
            b.brain = null;
            for (String t : new String[] {"mmorpgcore:training_dummy", "mmorpgcore:training_dummy", "minecraft:zombie", "minecraft:warden"}) {
                Mob m = mob(x, t, lv, 0, 2);
                m.setNoAi(true); m.setSilent(true);
                if (m instanceof TrainingDummy d) { d.setDummyLevel(lv); d.setBoss(x.mobs.size() == 2); }
                m.getAttribute(Attributes.ARMOR).setBaseValue(0);
            }
            strip(b);
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            for (Mob m : x.mobs) m.setHealth(m.getMaxHealth());
            b.p.setHealth(b.p.getMaxHealth());
            int t = (int) x.time - 40;
            if (t == -10) { strip(b); }
            if (t == -2) bare[0] = taken(b, x);
            if (t < 0 || t / EACH >= loads.size()) return;
            Load l = loads.get(t / EACH);
            switch (t % EACH) {
                case 0 -> strip(b);
                case 2 -> {
                    if (l.kind.equals("武器")) b.p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(l.items.get(0)));
                    else for (Item i : l.items) { EquipmentSlot s = ((ArmorItem) i).getEquipmentSlot(); if (b.p.getItemBySlot(s).isEmpty()) b.p.setItemSlot(s, new ItemStack(i)); }
                }
                case 9, 10, 11 -> { for (int i = 0; i < 2; i++) PredictCase.hit(b, x, i, "PRIEST", N); }
                case 12 -> got[0] = PredictCase.expect(b, "PRIEST");
                case 13 -> { SEEN.clear(); got[1] = new double[] {PredictCase.hit(b, x, 0, "PRIEST", N), PredictCase.hit(b, x, 1, "PRIEST", N)}; }
                case 14 -> got[2] = new double[] {PredictCase.hit(b, x, 2, "PRIEST", N), PredictCase.hit(b, x, 3, "PRIEST", N)};
                case 16 -> {
                    String more = "";
                    if (l.kind.equals("防具")) {
                        double cut = Mitigation.of(b.p).gear();
                        double t2 = taken(b, x);
                        more = f("\t減傷\t%.1f\t%.1f\t%d件\t%.2f\t%.2f\t%.2f", 100 * cut, 100 * (1 - t2 / bare[0]), l.items.size(), t2, bare[0], ConfigManager.mob().standardHealth(lv) * 0.4);
                    }
                    out(f("裝備\t%s\t%s\t%.2f\t%.2f\t%.2f\t%.2f\t%.2f\t%.2f%s", l.kind, l.name, got[0][0], got[1][0], got[2][0], got[0][1], got[1][1], got[2][1], more) + "\t" + String.join(",", SEEN));
                }
                default -> { }
            }
        };
        a.end = x -> strip(x.bots.get(0));
    }

    private static void strip(Bot b) {
        for (EquipmentSlot s : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) b.p.setItemSlot(s, ItemStack.EMPTY);
        b.p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
        TrinketCase.clear(b);
        b.p.setAbsorptionAmount(0);
    }

    /** 同級殭屍打一下，打之前 (沒算護甲) 是標準血量的四成，跟面板用的一樣。回傳平均掉多少。 */
    private static double taken(Bot b, Arena x) {
        Mob z = x.mobs.get(2);
        z.setPos(b.p.position().add(0, 0, 2));
        double raw = 3; // 換算成「扣護甲之前剛好是標準血量四成」，跟面板用的一下相同
        for (int i = 0; i < 3; i++) { double r0 = raw; b.p.invulnerableTime = 0; b.p.setHealth(b.p.getMaxHealth()); one(b.p, () -> b.p.hurt(src(z, "minecraft:mob_attack"), (float) r0)); raw = ConfigManager.mob().standardHealth(z.getData(ModAttachments.MOB_DATA).getLevel()) * 0.4 / Math.max(1.0E-3, z.getData(ModAttachments.MOB_DATA).getLastHit()); }
        double hit = raw;
        double sum = 0;
        for (int i = 0; i < 16; i++) {
            b.p.setHealth(b.p.getMaxHealth()); b.p.setAbsorptionAmount(0); b.p.invulnerableTime = 0; RpgEventHandlers.clearHits(b.p);
            for (EquipmentSlot s : EquipmentSlot.values()) if (b.p.getItemBySlot(s).isDamageableItem()) b.p.getItemBySlot(s).setDamageValue(0);
            b.p.getRandom().setSeed(TrinketCase.seed(i)); // 不要閃避
            double got = one(b.p, () -> b.p.hurt(src(z, "minecraft:mob_attack"), (float) hit));
            sum += got;
        }
        z.setPos(b.p.position().add(0, 110, 0));
        return sum / 16;
    }
}
