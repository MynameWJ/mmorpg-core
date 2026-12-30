package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.RelicTest.*;
import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.logic.BurstLimit;
import com.mmorpgcore.logic.Overview;
import com.mmorpgcore.network.OverviewPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;

/** 測試用：每個模組的每一件飾品，戴前戴後各量一次，看「整體」分頁有沒有寫對。sim part = trinket@等級。 */
final class TrinketCase {
    private TrinketCase() {}
    private static final int EACH = 14, HITS = 16;
    record Item(String id, String slot) {}

    static void register() { int lv = Integer.parseInt(PART.split("@")[1]); RelicTest.listen();
        if (PART.split("@").length > 2) { // trinket@等級@名字,名字 = 只測這幾件，逐下印出來
            TRACE = true;
            com.mmorpgcore.event.RpgEventHandlers.onLate = (t, l) -> SEEN.append(f(" %.3f->%.3f", t, l));
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, (net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> SEEN.append(f(" [%s %s 原%.1f 實%.2f]", e.getEntity().getType().toShortString(), e.getSource().getMsgId(), e.getOriginalDamage(), e.getNewDamage())));
        }
        BATCHES.add(() -> run(lv, false)); BATCHES.add(() -> run(lv, true)); }

    static List<Item> items() {
        List<Item> all = new ArrayList<>();
        for (var i : BuiltInRegistries.ITEM) {
            String id = BuiltInRegistries.ITEM.getKey(i).toString();
            if (id.startsWith("minecraft:")) continue;
            var tags = new ItemStack(i).getTags().map(t -> t.location()).toList();
            String curio = tags.stream().filter(t -> t.getNamespace().equals("curios")).map(ResourceLocation::getPath).sorted().findFirst().orElse(null);
            if (curio != null) all.add(new Item(id, curio));
            else if (tags.stream().anyMatch(t -> t.getNamespace().equals("accessories")) || tags.stream().anyMatch(t -> t.getPath().startsWith("accessories"))) all.add(new Item(id, null));
        }
        if (TRACE) { List<String> only = List.of(PART.split("@")[2].split(",")); all.removeIf(w -> !only.contains(w.id.split(":")[1])); }
        return all;
    }

    private static Object cap(ServerPlayer p) throws ReflectiveOperationException {
        return Class.forName("io.wispforest.accessories.api.AccessoriesCapability").getMethod("get", net.minecraft.world.entity.LivingEntity.class).invoke(null, p);
    }

    static void clear(Bot b) {
        cmd(b.p, "curios clear @s");
        if (com.mmorpgcore.util.ModCompat.isLoaded("accessories")) try {
            Object c = cap(b.p);
            if (c != null) for (Object e : new ArrayList<>((List<?>) Class.forName("io.wispforest.accessories.api.AccessoriesCapability").getMethod("getAllEquipped").invoke(c))) {
                Object ref = e.getClass().getMethod("reference").invoke(e);
                Class.forName("io.wispforest.accessories.api.slot.SlotReference").getMethod("setStack", ItemStack.class).invoke(ref, ItemStack.EMPTY);
            }
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
        b.p.removeAllEffects();
        for (String k : List.copyOf(b.p.getPersistentData().getAllKeys())) if (!k.startsWith("mmorpg")) b.p.getPersistentData().remove(k);
    }

    static boolean equip(Bot b, Item w) {
        ItemStack s = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(w.id)));
        if (w.slot != null) { cmd(b.p, "curios replace " + w.slot + " 0 @s with " + w.id); return true; }
        try {
            return Class.forName("io.wispforest.accessories.api.AccessoriesCapability").getMethod("attemptToEquipAccessory", ItemStack.class).invoke(cap(b.p), s) != null;
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    private static Map<String, Map<ResourceLocation, AttributeModifier>> look(ServerPlayer p) {
        Map<String, Map<ResourceLocation, AttributeModifier>> out = new TreeMap<>();
        for (var a : BuiltInRegistries.ATTRIBUTE.holders().toList()) {
            AttributeInstance i = p.getAttribute(a);
            if (i == null) continue;
            Map<ResourceLocation, AttributeModifier> m = new HashMap<>();
            for (AttributeModifier x : i.getModifiers()) if (Math.abs(x.amount()) > 1e-7) m.put(x.id(), x);
            out.put(a.key().location().toString(), m);
        }
        return out;
    }

    /** 不會暴擊的亂數，戴前戴後用同一組。 */
    private static final java.util.Map<Integer, Long> SEEDS = new HashMap<>();
    static long seed(int i) {
        return SEEDS.computeIfAbsent(i, n -> {
            for (long s = 100000L * n; ; s++) { // 飾品先用掉幾個亂數也不會輪到暴擊
                var r = net.minecraft.util.RandomSource.create(s);
                boolean ok = true;
                for (int k = 0; k < 18 && ok; k++) ok = r.nextFloat() > 0.3F;
                if (ok) return s;
            }
        });
    }

    private static boolean TRACE;
    private static final StringBuilder SEEN = new StringBuilder();
    private static double hits(Bot b, Arena x, int which) {
        Mob m = x.mobs.get(which), other = x.mobs.get(1 - which);
        m.setPos(b.p.position().add(0, 0, 2)); other.setPos(b.p.position().add(0, 70, 0)); // 範圍傷害不要掃到另一隻
        double sum = 0;
        for (int i = 0; i < HITS; i++) {
            full(m); m.invulnerableTime = 0; m.setAbsorptionAmount(0); m.removeAllEffects(); BurstLimit.clear(b.p); b.p.setHealth(b.p.getMaxHealth());
            b.p.getRandom().setSeed(seed(i));
            var s = b.p.damageSources().playerAttack(b.p);
            // 固定打 10 點：飾品加的攻擊力不會算進來，所以它引起的武器等級折扣也要扣掉
            double f = com.mmorpgcore.logic.GearScaling.weaponFactor(b.p, com.mmorpgcore.logic.RpgService.data(b.p).getLevel(), s, m, 10);
            double got = one(m, () -> m.hurt(s, 10));
            if (TRACE && i < 3) out(f("追蹤 第%d下 打%s 掉血%.2f 折扣%.3f 記錄:%s", i, m.getType().toShortString(), got, f, SEEN)); SEEN.setLength(0);
            sum += got / f;
        }
        return sum / HITS;
    }

    /** pair = 身上另外先戴一件同模組的，看分不分得出是哪一件。 */
    private static void run(int lv, boolean pair) {
        List<Item> all = items();
        Arena a = arena("飾品顯示");
        a.endless = true;
        a.limit = 60 + all.size() * EACH;
        @SuppressWarnings("unchecked") Map<String, Map<ResourceLocation, AttributeModifier>>[] was = new Map[1];
        double[] plain = new double[2];
        Map<String, int[]> mods = new TreeMap<>();
        a.setup = x -> {
            Bot b = bot(x, "WARRIOR", lv);
            b.brain = null;
            Set<String> slots = new HashSet<>();
            for (Item w : all) if (w.slot != null && slots.add(w.slot)) cmd(b.p, "curios set " + w.slot + " @s 2");
            for (String t : new String[] {"minecraft:zombie", "minecraft:warden"}) { Mob m = mob(x, t, lv, 0, 2); m.setNoAi(true); m.setSilent(true); }
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            for (Mob m : x.mobs) m.setHealth(m.getMaxHealth());
            b.p.setHealth(b.p.getMaxHealth());
            int t = (int) x.time - 40;
            if (t < 0 || t / EACH >= all.size()) return;
            Item w = all.get(t / EACH);
            switch (t % EACH) {
                case 0 -> clear(b);
                case 1 -> {
                    if (!pair || w.slot == null) return;
                    List<Item> same = all.stream().filter(q -> q.slot != null && !q.id.equals(w.id) && q.id.split(":")[0].equals(w.id.split(":")[0])).toList();
                    if (!same.isEmpty()) { Item q = same.get((t / EACH * 7) % same.size()); cmd(b.p, "curios replace " + q.slot + " 1 @s with " + q.id); }
                }
                case 5 -> { CurioCompat.forget(); was[0] = look(b.p); for (int i = 0; i < 2; i++) plain[i] = hits(b, x, i); }
                case 6 -> { if (!equip(b, w)) out("顯示\t" + w.id + "\t戴不上"); }
                case 12 -> check(b, x, w, was[0], plain, pair, mods);
                default -> { }
            }
        };
        a.end = x -> {
            mods.forEach((k, v) -> out(f("顯示合計\t%s\t%s\t共%d件\t有固定加成%d\t打中加傷%d\t錯%d\t只寫模組名%d", pair ? "兩件" : "單件", k, v[0], v[1], v[2], v[3], v[4])));
            clear(x.bots.get(0)); cmd(x.bots.get(0).p, "curios reset @s");
        };
    }

    private static boolean vague(OverviewPayload.Part q, int[] c) {
        boolean yes = q.name().getString().endsWith(" 的效果") || q.name().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t && t.getKey().startsWith("effect.");
        if (yes) c[4]++;
        return yes;
    }

    private static void check(Bot b, Arena x, Item w, Map<String, Map<ResourceLocation, AttributeModifier>> was, double[] plain, boolean pair, Map<String, int[]> mods) {
        CurioCompat.forget();
        ServerPlayer p = b.p;
        String name = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(w.id))).getHoverName().getString();
        int[] c = mods.computeIfAbsent(w.id.split(":")[0], k -> new int[5]);
        boolean[] on = {false};
        CurioCompat.eachWorn(p, (s, g) -> on[0] |= BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(w.id));
        if (!on[0]) { out("顯示\t" + w.id + "\t" + name + "\t沒戴上"); return; }
        c[0]++;
        var now = look(p);
        OverviewPayload o = Overview.of(p);
        List<String> bad = new ArrayList<>();
        int gives = 0;
        for (var e : now.entrySet()) {
            var before = was.getOrDefault(e.getKey(), Map.of());
            List<AttributeModifier> fresh = e.getValue().values().stream().filter(m -> !m.id().getNamespace().equals("mmorpgcore") && (before.get(m.id()) == null || Math.abs(before.get(m.id()).amount() - m.amount()) > 1e-7)).toList();
            if (e.getKey().startsWith("mmorpgcore:")) { if (!fresh.isEmpty()) bad.add("沒列出的能力 " + e.getKey()); continue; }
            var row = o.rows().stream().filter(r -> r.key().equals(e.getKey())).findFirst().orElse(null);
            if (row != null) {
                var inst = p.getAttribute(BuiltInRegistries.ATTRIBUTE.getHolder(ResourceLocation.parse(e.getKey())).get());
                double want = inst.getAttribute().value().sanitizeValue(row.total(-1));
                if (Math.abs(want - inst.getValue()) > 1e-4 * Math.max(1, Math.abs(want))) bad.add("合計不符 " + e.getKey() + " " + want + "/" + inst.getValue());
            }
            if (fresh.isEmpty()) continue;
            gives += fresh.size();
            for (AttributeModifier m : fresh) {
                boolean ok = row != null && row.parts().stream().anyMatch(q -> q.group() == OverviewPayload.TRINKET && (q.name().getString().equals(name) || pair && vague(q, c)) && Math.abs(q.amount() - m.amount()) < 1e-9);
                if (!ok) bad.add("沒寫是這件 " + e.getKey() + " " + m.id() + " " + m.amount() + " → " + (row == null ? "沒這列" : row.parts().stream().filter(q -> Math.abs(q.amount() - m.amount()) < 1e-9).map(q -> OverviewPayload.GEAR == q.group() ? "裝備:" + q.name().getString() : (q.group() == OverviewPayload.TRINKET ? "飾品:" : "其他:") + q.name().getString()).toList()));
            }
        }
        boolean silent = o.silent().stream().anyMatch(s -> s.getString().equals(name));
        boolean listed = silent || o.rows().stream().anyMatch(r -> r.parts().stream().anyMatch(q -> q.group() == OverviewPayload.TRINKET && q.name().getString().equals(name)));
        if (!listed) bad.add("整件沒出現");
        double[] real = new double[2];
        for (int i = 0; i < 2; i++) real[i] = plain[i] <= 0 ? 0 : hits(b, x, i) / plain[i];
        o = Overview.of(p);
        boolean late = false;
        for (int i = 0; i < 2; i++) {
            var l = i == 0 ? o.mob() : o.boss();
            if (Math.abs(real[i] - 1) > 0.03 || Math.abs(l.given() - 1) > 0.03) late = true;
            if (!pair && l.hits() != HITS) bad.add("記了 " + l.hits() + " 下");
            if (!pair && Math.abs(real[i] / l.given() - 1) > 0.05) bad.add(f("%s加傷 真%.3f 面板%.3f(原%.3f,%d下)", i == 0 ? "怪" : "Boss", real[i], l.given(), l.raw(), l.hits()));
        }
        if (gives > 0) c[1]++;
        if (late) c[2]++;
        if (!bad.isEmpty()) c[3]++;
        out(f((pair ? "兩件" : "單件") + "顯示\t%s\t%s\t%s\t加成%d\t怪%.2f/%.2f\tBoss%.2f/%.2f\t%s", w.id, name, bad.isEmpty() ? "PASS" : "FAIL", gives, real[0], o.mob().given(), real[1], o.boss().given(), String.join(" ； ", bad)));
    }
}
