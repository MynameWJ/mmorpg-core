package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.ModCompat;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

/**
 * 測試用：把真實玩家的存檔 (環境變數 REALDIR) 原樣穿到假人身上打：等級、配點、熟練度、盔甲、武器、飾品。
 * sim part = real@對象,對象@隊伍/隊伍@次數。隊伍 = 玩家編號，2+3 = 組隊；對象寫 mobs、high5 或怪物 ID，後面可加 #等級。
 * 環境變數 REALCURIO：all = 照戴，nofca = 拿掉 Flame Chase，none = 全拿掉。
 */
final class RealTest {
    private RealTest() {}

    record Man(CompoundTag tag, PlayerRpgData rpg) {}
    private static final List<Man> MEN = new ArrayList<>();
    private static final String CURIO = System.getenv().getOrDefault("REALCURIO", "all");

    private static void read() {
        if (!MEN.isEmpty()) return;
        try (var s = Files.list(Path.of(System.getenv("REALDIR")))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".dat")).sorted().toList()) {
                CompoundTag t = NbtIo.readCompressed(p, NbtAccounter.unlimitedHeap());
                MEN.add(new Man(t, PlayerRpgData.CODEC.parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE), t.getCompound("neoforge:attachments").get("mmorpgcore:player_rpg_data")).getOrThrow()));
            }
        } catch (IOException e) { throw new RuntimeException(e); }
    }

    static ItemStack stack(Tag t) { return ItemStack.parse(level.registryAccess(), t).orElse(ItemStack.EMPTY); }

    static int count() { read(); return MEN.size(); }
    static int level(int i) { return MEN.get(i).rpg.getLevel(); }
    static String job(int i) { return MEN.get(i).rpg.getPlayerClass(); }
    static Bot make(Arena x, int i) { return make(x, MEN.get(i)); }
    static int wear(Bot b, int i) { return wear(b, MEN.get(i)); }
    static int wear(Bot b, int i, String curio) { return wear(b, MEN.get(i), curio); }

    private static Bot make(Arena x, Man m) {
        PlayerRpgData r = m.rpg;
        Bot b = bot(x, r.getPlayerClass(), r.getLevel());
        b.p.removeAllEffects();
        cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
        for (String k : List.copyOf(b.p.getPersistentData().getAllKeys())) if (k.startsWith(FcaTest.M)) b.p.getPersistentData().remove(k);
        ListTag inv = m.tag.getList("Inventory", Tag.TAG_COMPOUND);
        ItemStack hand = ItemStack.EMPTY;
        for (Tag t : inv) { // 真正打架用的那把
            ItemStack s = stack(t);
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
            if (hand.isEmpty() && switch (r.getPlayerClass()) {
                case "GUNNER" -> id.equals("tacz:modern_kinetic_gun");
                case "MAGE" -> id.endsWith("_staff");
                default -> id.endsWith("sword") || id.startsWith("slashblade:slashblade");
            }) hand = s;
        }
        if (System.getenv("HAND_ASSASSIN") != null && r.getPlayerClass().equals("ASSASSIN")) // 換成檔案裡指定的武器
            try { hand = stack(net.minecraft.nbt.TagParser.parseTag(Files.readString(Path.of(System.getenv("HAND_ASSASSIN"))))); out("刺客改拿 " + hand.getHoverName().getString()); } catch (Exception e) { throw new RuntimeException(e); }
        switch (r.getPlayerClass()) {
            case "GUNNER" -> {
                String gun = hand.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getString("GunId");
                SimGrid.arm(b, "gun:" + gun);
            }
            case "MAGE" -> { SimCompare.arm(b, "own"); b.p.setItemInHand(InteractionHand.MAIN_HAND, hand.copy()); }
            default -> { if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(hand.getItem()).getNamespace().equals("slashblade")) SimGrid.arm(b, "bladeL:0"); else SimCompare.arm(b, "melee"); b.p.setItemInHand(InteractionHand.MAIN_HAND, hand.copy()); }
        }
        for (EquipmentSlot s : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) b.p.setItemSlot(s, ItemStack.EMPTY);
        for (Tag t : inv) {
            int slot = ((CompoundTag) t).getByte("Slot");
            EquipmentSlot to = switch (slot) { case 100 -> EquipmentSlot.FEET; case 101 -> EquipmentSlot.LEGS; case 102 -> EquipmentSlot.CHEST; case 103 -> EquipmentSlot.HEAD; case -106 -> EquipmentSlot.OFFHAND; default -> null; };
            if (to != null) b.p.setItemSlot(to, stack(t));
        }
        PlayerRpgData copy = PlayerRpgData.CODEC.parse(NbtOps.INSTANCE, PlayerRpgData.CODEC.encodeStart(NbtOps.INSTANCE, r).getOrThrow()).getOrThrow();
        b.p.setData(ModAttachments.PLAYER_DATA, copy);
        AttributeUpdater.reapply(b.p);
        return b;
    }

    /** 飾品欄要過幾拍才準備好，沒戴上的再戴一次。回傳還缺幾件。 */
    @SuppressWarnings("unchecked")
    private static int wear(Bot b, Man m) { return wear(b, m, CURIO); }
    private static int wear(Bot b, Man m, String curio) {
        int miss = 0;
        for (Tag c : m.tag.getCompound("neoforge:attachments").getCompound("curios:inventory").getList("Curios", Tag.TAG_COMPOUND)) {
            CompoundTag h = ((CompoundTag) c).getCompound("StacksHandler").getCompound("Stacks");
            String slot = ((CompoundTag) c).getString("Identifier");
            for (Tag t : h.getList("Items", Tag.TAG_COMPOUND)) {
                ItemStack s = stack(t);
                if (s.isEmpty()) continue; // 沒裝那個模組
                String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
                if (curio.startsWith("-") && Arrays.stream(curio.substring(1).split(",")).anyMatch(id::contains) || curio.startsWith("+") && Arrays.stream(curio.substring(1).split(",")).noneMatch(id::contains)) continue;
                if (curio.equals("none") || curio.equals("nofca") && id.startsWith(FcaTest.M)) continue;
                if (com.mmorpgcore.compat.CurioCompat.wearsAny(b.p, List.of(id))) continue;
                miss++;
                int i = ((CompoundTag) t).getInt("Slot");
                if (i > 0 || slot.equals("chrysos_heirs_curios")) grow(b, slot, i + 1);
                cmd(b.p, "curios replace " + slot + " " + i + " @s with " + id);
            }
        }
        com.mmorpgcore.compat.CurioCompat.forget();
        return miss;
    }
    private static final java.util.Map<String, Integer> SIZE = new java.util.HashMap<>();
    private static void grow(Bot b, String slot, int want) {
        String k = b.arena.hashCode() + b.p.getStringUUID() + slot;
        if (SIZE.getOrDefault(k, 0) >= want) return;
        SIZE.put(k, want);
        cmd(b.p, "curios set " + slot + " @s " + want);
    }

    private static void fight(String target, String team, int turn) {
        List<Man> men = Arrays.stream(team.split("\\+")).map(s -> MEN.get(Integer.parseInt(s) - 1)).toList();
        int top = men.stream().mapToInt(m -> m.rpg.getLevel()).max().orElse(1);
        String foe = target.split("#")[0];
        int lv = foe.startsWith("tower") ? towerLevel(Integer.parseInt(target.split("#")[1]), top) : target.contains("#") ? Integer.parseInt(target.split("#")[1]) : top;
        Arena a = arena("真人");
        a.limit = 20 * (foe.contains(":") || foe.equals("towerboss") ? TRIAL >= 0 ? 360 : 180 : 90);
        double[] low = {1};
        int[] miss = {0};
        double[] hp = new double[men.size()];
        a.setup = x -> {
            for (Man m : men) make(x, m);
            if (men.size() > 1) party(x);
            if (foe.startsWith("tower")) tower(x, foe, Integer.parseInt(target.split("#")[1]), men);
            else if (foe.contains(":")) mob(x, foe, lv, 0, 9); else SimCompare.pack(x, foe, lv);
        };
        a.tick = x -> {
            if (x.time <= 40) { // 先穿好再開打
                for (Mob m : x.mobs) { m.setNoAi(x.time < 40); m.setHealth(m.getMaxHealth()); }
                if (x.time == 2 || x.time == 5 || x.time == 9 || x.time == 14 || x.time == 20) { miss[0] = 0; for (int i = 0; i < men.size(); i++) miss[0] += wear(x.bots.get(i), men.get(i)); }
                for (int i = 0; i < men.size(); i++) { Bot b = x.bots.get(i); b.p.setHealth(b.p.getMaxHealth()); b.dealt = 0; b.taken = 0; b.lowest = 1; hp[i] = b.p.getMaxHealth(); if (ModCompat.isLoaded(ModCompat.IRONS_SPELLBOOKS)) SimMods.fill(b); }
            }
            if (TRIAL >= 0 && x.time > 40 && foe.equals("towerboss")) ward(x, Integer.parseInt(target.split("#")[1]));
            low[0] = Math.min(low[0], x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum() / Math.max(1, x.mobHealth));
            if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && (men.size() == 1 || m.getTarget() == null)) x.bots.stream().filter(b -> b.p.isAlive()).findFirst().ifPresent(b -> anger(m, b.p));
        };
        a.end = x -> {
            boolean win = x.mobs.stream().noneMatch(LivingEntity::isAlive);
            double sec = Math.max(0.05, x.time / 20.0 - 2);
            long dead = x.bots.stream().filter(b -> b.diedAt >= 0).count();
            out(f("真\t%s\t%d\t%s\t%s\t%s\t%.1f\t%.1f\t%.1f\t%d\t缺%d\t%s", target.startsWith("tower") ? target.replace("#", "") : foe, lv, team, CURIO, win ? "贏" : dead == x.bots.size() ? "倒" : "時間到", sec, 100 * (win ? 0 : low[0]), x.bots.stream().mapToDouble(b -> b.dealt).sum() / sec, dead, miss[0],
                    String.join(" ", java.util.stream.IntStream.range(0, men.size()).mapToObj(i -> f("%s:%.0f血/%.1f傷/%.0f低", x.bots.get(i).cls, hp[i], x.bots.get(i).dealt / sec, 100 * x.bots.get(i).lowest)).toList())));
            for (Bot b : x.bots) { cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s"); }
        };
    }

    // ------------------------------------------------------------------ 燼天之塔的怪 (塔的模組在 mods 裡時)。倍率照塔的 Run.spawn / climb 抄，不含護盾機制與詞綴
    /** 塔裡怪物等級 = 樓層 (60 層後每 2 層 +1)，不低於隊伍最高等級。 */
    private static int towerLevel(int floor, int top) { return Math.max(top, floor <= 60 ? floor : 60 + (floor - 60) / 2); }
    private static final String[] BOSS = System.getenv().getOrDefault("TOWER_BOSS", "").split(",");
    private static final String[][] SMALL = java.util.Arrays.stream(System.getenv().getOrDefault("TOWER_SMALL", "").split(";")).map(s -> s.split(",")).toArray(String[][]::new);
    private static final double DODGE = Double.parseDouble(System.getenv().getOrDefault("DODGE", "0.5"));

    private static void tower(Arena x, String kind, int floor, List<Man> men) {
        int top = men.stream().mapToInt(m -> m.rpg.getLevel()).max().orElse(1), lv = towerLevel(floor, top), zone = Math.min(9, (floor - 1) / 10), n = Math.max(2, men.size());
        boolean boss = kind.equals("towerboss");
        int count = boss ? 1 : 5;
        for (int i = 0; i < count; i++) {
            Mob m = mob(x, "mmorpgtower:" + (boss ? BOSS[zone] : SMALL[zone][i % 2]), lv, i - count / 2, 9);
            double more = (boss ? 0.35 + 0.25 * n : 0.6 + 0.25 * n) * climb(floor, top, boss, true), hurt = (boss ? 0.62 : 0.75) * climb(floor, top, boss, false);
            var d = m.getData(ModAttachments.MOB_DATA);
            d.setDamage(d.getDamage() * hurt);
            var h = m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            double was = h.getValue();
            h.addOrReplacePermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(net.minecraft.resources.ResourceLocation.parse("mmorpgtower:tower"), more - 1, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            d.setGuard(d.getGuard() * Math.max(1, was * more / h.getValue()));
            m.setHealth(m.getMaxHealth());
        }
    }
    private static double climb(int floor, int top, boolean boss, boolean hp) {
        double low = Math.min(1, top / 60.0), w = low * low, s = Math.sqrt(Math.min(60, floor)), ease = !boss ? 1 : hp ? 0.55 + 0.45 * low : 0.65 + 0.35 * low;
        return ease * Math.max(1 + floor * (hp ? 0.008 : 0.002), 1 + (boss ? hp ? 0.08 : 0.02 : hp ? 0.22 : 0.08) * s * w);
    }

    /** 護盾機制 (照塔的 Trial 抄)。環境變數 TRIAL = 每次解開的機率，-1 = 不算護盾。假人不會走位，解機制固定花 9 秒。 */
    private static final double TRIAL = Double.parseDouble(System.getenv().getOrDefault("TRIAL", "-1"));
    private static final int SOLVE = 180, DOWN = 130;
    private static final class Ward { int gate, idle, left, down, fails, solved; boolean on; }
    private static final java.util.Map<Mob, Ward> WARDS = new java.util.WeakHashMap<>();
    private static void ward(Arena x, int floor) {
        Mob m = x.mobs.get(0);
        if (!m.isAlive()) return;
        Ward w = WARDS.computeIfAbsent(m, k -> new Ward());
        double[] gates = floor > 90 ? new double[] {0.8, 0.6, 0.4, 0.2} : new double[] {0.7, 0.35};
        List<Bot> up = x.bots.stream().filter(b -> b.diedAt < 0 && b.p.isAlive()).toList();
        if (w.down > 0 && --w.down == 0) m.setNoAi(false);
        if (!w.on) {
            if (w.gate < gates.length && m.getHealth() <= m.getMaxHealth() * gates[w.gate]) { m.setHealth((float) (m.getMaxHealth() * gates[w.gate++])); w.on = true; w.idle = 24; w.down = 0; m.setNoAi(true); }
            return;
        }
        if (w.idle > 0) { if (--w.idle == 0) { w.left = SOLVE; m.setNoAi(false); } return; }
        if (--w.left > 0) return;
        if (up.size() >= 2 && m.getRandom().nextDouble() < TRIAL) { w.on = false; w.solved++; w.down = DOWN; m.setNoAi(true); return; }
        w.fails++;
        for (Bot b : up) { float hp = b.p.getHealth() - b.p.getMaxHealth() * 0.6F; b.p.setAbsorptionAmount(0); if (hp > 0) b.p.setHealth(hp); else b.p.hurt(b.p.damageSources().genericKill(), Float.MAX_VALUE); }
        m.heal(m.getMaxHealth() * 0.05F);
        w.idle = 60; m.setNoAi(true);
    }

    static void register() { if (System.getenv("SIMDMG") != null) TakeCase.watch();
        if (TRIAL >= 0) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, (net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent e) -> {
            Ward w = e.getEntity() instanceof Mob m ? WARDS.get(m) : null;
            if (w != null && w.on) e.setCanceled(true); else if (w != null && w.down > 0) e.setAmount(e.getAmount() * 1.5F);
        });
        if (PART.contains("tower")) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, (net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent e) -> { // 假人不會閃招，用機率代替
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p && e.getSource().getEntity() != null && net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getSource().getEntity().getType()).getNamespace().equals("mmorpgtower") && p.getRandom().nextDouble() < DODGE) e.setCanceled(true);
        });
        String[] w = PART.replace("..", ":").split("@");
        int times = w.length > 3 ? Integer.parseInt(w[3]) : 3;
        for (String foe : w[1].split(",")) BATCHES.add(() -> { read(); for (String team : w[2].split("/")) for (int n = 0; n < times; n++) fight(foe, team, n); });
    }
}
