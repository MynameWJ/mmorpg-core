package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.util.ModCompat;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.*;

/** 測試用：真實存檔的刺客拿指定的紅櫻。blade@對象,..@次數；speed@次數 = 攻速掃描。環境變數 SPEEDFIX = 被無敵時間吃掉的那一下補回幾成。 */
final class BladeCase {
    private static final int MAN = 4;
    private static final Map<UUID, TreeMap<String, double[]>> LOG = new HashMap<>();
    private static final double FIX = Double.parseDouble(System.getenv().getOrDefault("SPEEDFIX", "0"));
    private record Key(UUID who, int target) {}
    private static final Map<Key, double[]> BANK = new HashMap<>(); // {存了幾下, 上次打中多重, 上次時間}

    static void register() {
        if (System.getenv("SIMDMG") != null) TakeCase.watch();
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingDamageEvent.Post e) -> {
            if (e.getSource().getEntity() instanceof ServerPlayer p && e.getEntity() != p) { double[] v = LOG.computeIfAbsent(p.getUUID(), k -> new TreeMap<>()).computeIfAbsent(e.getSource().typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("?"), k -> new double[2]); v[0]++; v[1] += e.getNewDamage(); }
        });
        if (FIX > 0) NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, LivingIncomingDamageEvent.class, e -> {
            if (!(e.getSource().getEntity() instanceof ServerPlayer p) || e.getSource().getDirectEntity() != p || !e.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK)) return;
            LivingEntity t = e.getEntity();
            double[] b = BANK.computeIfAbsent(new Key(p.getUUID(), t.getId()), k -> new double[3]);
            double now = level.getGameTime();
            if (now - b[2] > 40) b[0] = 0;
            if (e.isCanceled() || t.invulnerableTime > 10) { if (b[1] > 0) b[0] = Math.min(1, b[0] + Math.min(1, e.getAmount() / b[1])); return; }
            b[1] = e.getAmount(); b[2] = now;
            e.setAmount((float) (e.getAmount() * (1 + FIX * b[0])));
            b[0] = 0;
        });
        String[] w = PART.replace("..", ":").split("@");
        if (w[0].equals("speed")) { String[] guns = w[2].split("/");
            for (String weapon : guns) BATCHES.add(() -> { RealTest.count(); for (double s : new double[] {1.6, 1.8, 2.0, 2.2, 2.34, 2.5, 2.86, 3.34, 4, 5, 6.7}) for (int n = 0; n < Integer.parseInt(w[1]); n++) run(weapon, "dummy", "none", s); });
            return;
        }
        for (String curio : w[3].split("/")) for (String foe : w[1].split(",")) BATCHES.add(() -> { RealTest.count(); for (String weapon : w[4].split("/")) for (int n = 0; n < Integer.parseInt(w[2]); n++) run(weapon, foe, curio, 0); });
    }

    private static ItemStack cherry;
    private static ItemStack cherry(Bot b) {
        if (cherry != null) return cherry.copy();
        ItemStack s = ItemStack.EMPTY;
        for (int i = 0; i < 80 && !s.getDescriptionId().contains("crimsoncherry"); i++) { SimGrid.arm(b, "bladeL:" + i); s = b.p.getMainHandItem(); }
        CompoundTag t = (CompoundTag) s.save(level.registryAccess()), c = t.getCompound("components"), st = c.getCompound("slashblade:blade_state");
        st.putInt("refine", 62); st.putInt("proudSoul", 91300); st.putInt("killCount", 6098);
        CompoundTag lv = new CompoundTag(), en = new CompoundTag();
        for (String e : "minecraft:sharpness=5 minecraft:smite=5 minecraft:bane_of_arthropods=5 minecraft:power=5 minecraft:sweeping_edge=3 minecraft:fire_aspect=2 minecraft:fire_protection=4 minecraft:feather_falling=3 minecraft:looting=3 minecraft:thorns=1 minecraft:unbreaking=3 minecraft:mending=1 eternal_starlight:fearless=2 kaleidoscope_end:void_echo=2 ars_nouveau:reactive=4 dungeons_arise:ensnaring=4 kaleidoscope_end:void_assault=2 deeperdarker:catalysis=3 farmersdelight:backstabbing=3 dungeons_arise:discharge=3".split(" ")) lv.putInt(e.split("=")[0], Integer.parseInt(e.split("=")[1]));
        en.put("levels", lv); c.put("minecraft:enchantments", en); c.put("slashblade:blade_state", st); t.put("components", c);
        cherry = ItemStack.parse(level.registryAccess(), t).orElseThrow();
        out("紅櫻 " + cherry.save(level.registryAccess()));
        return cherry.copy();
    }

    /** 拿掉一部分：refine = 鍛造數歸零，soul = 耀魂與斬殺歸零，mod = 模組附魔，ench = 全部附魔，其他 = 名稱含這個字的附魔。 */
    private static ItemStack strip(ItemStack in, String[] what) {
        CompoundTag t = (CompoundTag) in.save(level.registryAccess()), c = t.getCompound("components"), st = c.getCompound("slashblade:blade_state"), lv = c.getCompound("minecraft:enchantments").getCompound("levels");
        for (String w : what) {
            if (w.equals("refine")) st.putInt("refine", 0);
            else if (w.equals("soul")) { st.putInt("proudSoul", 0); st.putInt("killCount", 0); }
            else for (String k : List.copyOf(lv.getAllKeys())) if (w.equals("ench") || w.equals("mod") && !k.startsWith("minecraft:") || k.contains(w)) lv.remove(k);
        }
        return ItemStack.parse(level.registryAccess(), t).orElseThrow();
    }

    private static void run(String weapon, String foe, String curio, double speed) {
        Arena a = arena("紅櫻");
        boolean dummy = foe.startsWith("dummy"), boss = foe.contains(":");
        a.endless = dummy;
        a.limit = 20 * (2 + (dummy ? 30 : boss ? 120 : 90));
        double[] info = new double[3];
        Consumer<Bot>[] mind = new Consumer[1];
        a.setup = x -> {
            Bot b = RealTest.make(x, MAN);
            if (!weapon.equals("own")) {
                Map<EquipmentSlot, ItemStack> wear = new EnumMap<>(EquipmentSlot.class);
                for (EquipmentSlot s : EquipmentSlot.values()) wear.put(s, b.p.getItemBySlot(s).copy());
                ItemStack blade = cherry(b);
                SimGrid.arm(b, "blade" + weapon.charAt(0) + ":0");
                if (weapon.indexOf('~') > 0) blade = strip(blade, weapon.substring(weapon.indexOf('~') + 1).split(","));
                wear.put(EquipmentSlot.MAINHAND, blade);
                wear.forEach((s, i) -> b.p.setItemSlot(s, i));
                if (speed > 0) b.brain = Sim::melee;
            }
            mind[0] = b.brain; b.brain = null;
            int lv = RealTest.level(MAN);
            if (dummy) { Mob m = mob(x, "mmorpgcore:training_dummy", lv, 0, 2); ((TrainingDummy) m).setDummyLevel(lv); ((TrainingDummy) m).setBoss(foe.endsWith("boss")); }
            else if (boss) mob(x, foe, lv, 0, 9);
            else SimCompare.pack(x, foe, lv);
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            if (x.time > 40) {
                if (x.time == 200) { info[1] = b.p.getAttributeValue(Attributes.ATTACK_SPEED); info[2] = b.p.getAttributeValue(Attributes.ATTACK_DAMAGE); }
                if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && b.p.isAlive() && !dummy) anger(m, b.p);
                return;
            }
            for (Mob m : x.mobs) { if (!dummy) m.setNoAi(x.time < 40); m.setHealth(m.getMaxHealth()); }
            if (x.time == 2 || x.time == 5 || x.time == 9 || x.time == 14 || x.time == 20) info[0] = RealTest.wear(b, MAN, curio.startsWith("none") ? "none" : curio);
            b.p.setHealth(b.p.getMaxHealth()); b.dealt = b.taken = 0; b.lowest = 1;
            if (ModCompat.isLoaded(ModCompat.IRONS_SPELLBOOKS)) SimMods.fill(b);
            if (x.time == 38 && speed > 0) { AttributeInstance i = b.p.getAttribute(Attributes.ATTACK_SPEED); i.addOrReplacePermanentModifier(new AttributeModifier(ResourceLocation.parse("mmorpgcore:test_speed"), 0, AttributeModifier.Operation.ADD_VALUE)); i.addOrReplacePermanentModifier(new AttributeModifier(ResourceLocation.parse("mmorpgcore:test_speed"), speed - i.getValue(), AttributeModifier.Operation.ADD_VALUE)); }
            if (curio.startsWith("none+")) { b.p.removeAllEffects(); b.p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST, 999999, Integer.parseInt(curio.substring(5)) - 1)); }
            if (x.time == 40) { info[1] = b.p.getAttributeValue(Attributes.ATTACK_SPEED); info[2] = b.p.getAttributeValue(Attributes.ATTACK_DAMAGE); b.brain = mind[0]; CurioCompat.forget(); LOG.remove(b.p.getUUID()); if (dummy) ((TrainingDummy) x.mobs.get(0)).reset(); }
        };
        a.end = x -> {
            Bot b = x.bots.get(0);
            double sec = Math.max(0.05, x.time / 20.0 - 2), sum = dummy ? ((TrainingDummy) x.mobs.get(0)).total(b.p.getUUID()) : b.dealt;
            boolean win = !dummy && x.mobs.stream().noneMatch(LivingEntity::isAlive);
            out(f("刀\t%s\t%s\t%s\t%s\t%s\t%.1f\t%.1f\t最低%.0f%%\t攻擊%.2f\t攻速%.2f\t缺%.0f\t%s\t%s", weapon, foe, curio, speed > 0 ? speed : "-", win ? "贏" : b.diedAt >= 0 ? "倒" : "到時", sec, sum / sec, b.diedAt >= 0 ? 0 : 100 * b.lowest, info[2], info[1], info[0],
                    LOG.getOrDefault(b.p.getUUID(), new TreeMap<>()).entrySet().stream().map(e -> f("%s:%.1f下/秒x%.1f", e.getKey().replaceAll(".*:", ""), e.getValue()[0] / sec, e.getValue()[1] / e.getValue()[0])).toList(),
                    b.p.getActiveEffects().stream().map(e -> e.getEffect().unwrapKey().get().location().getPath() + (e.getAmplifier() + 1)).toList()));
            b.p.getAttribute(Attributes.ATTACK_SPEED).removeModifier(ResourceLocation.parse("mmorpgcore:test_speed"));
            cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
        };
    }
}
