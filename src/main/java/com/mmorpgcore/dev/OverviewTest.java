package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.AutoTest.*;

import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.data.ShownStats;
import com.mmorpgcore.logic.Overview;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.OverviewPayload;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.ModCompat;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 面板「整體」分頁：每一格要對得回真正的裝備，合計要等於遊戲裡真正的數值。 */
final class OverviewTest {
    private OverviewTest() {}

    private static final EquipmentSlot[] WORN = {EquipmentSlot.MAINHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final List<ItemStack> had = new ArrayList<>();
    private static final boolean FCA = ModCompat.isLoaded("flame_chase_artifacts") && ModCompat.isLoaded("curios");

    private static RpgStatusScreen screen() { return mc().screen instanceof RpgStatusScreen s ? s : null; }
    private static void at(int row, int column) { RpgStatusScreen.point(row == -9 ? null : screen().overviewAt(row, column)); }
    private static int was;
    /** 沒戴飾品、拿打中會加傷的武器 (對沒護甲的三倍)。 */
    private static final boolean RAPIER = !FCA && ModCompat.isLoaded("spartanweaponry");
    private static OverviewPayload.Row row(OverviewPayload o, String key) { return o.rows().stream().filter(r -> r.key().equals(key)).findFirst().orElse(null); }
    private static double gear(OverviewPayload.Row r, String item) {
        return r == null ? 0 : r.parts().stream().filter(p -> p.group() == OverviewPayload.GEAR && p.name().getString().equals(item)).mapToDouble(OverviewPayload.Part::amount).sum();
    }

    /** 單獨跑：先選好角色。 */
    static void alone() {
        step(5, () -> srv(p -> {
            var d = RpgService.data(p);
            d.setRace("ELF"); d.setFocus("CHEF"); d.setPlayerClass(com.mmorpgcore.config.RpgSetting.get().magicMode() && !"melee".equals(System.getProperty("mmorpgcore.part")) ? "MAGE" : "WARRIOR"); d.setLevel(60);
            d.setStat("INT", 100); d.setStat("STR", 20); d.setStat("VIT", 20); d.setStat("AGI", 15);
            AttributeUpdater.reapply(p);
            com.mmorpgcore.util.RpgSync.sync(p);
        }));
        step(10, () -> mc().setScreen(new RpgStatusScreen()));
        steps();
    }

    static void steps() {
        step(5, () -> srv(p -> {
            had.clear();
            for (EquipmentSlot s : WORN) had.add(p.getItemBySlot(s).copy());
            ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
            chest.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("測試胸甲"));
            p.setItemSlot(EquipmentSlot.CHEST, chest);
            p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
            p.setItemSlot(EquipmentSlot.MAINHAND, RAPIER ? new ItemStack(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("spartanweaponry:iron_rapier"))) : new ItemStack(Items.DIAMOND_SWORD));
            p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 1200, 1));
            if (FCA) for (String c : new String[] {"currency_wars_curios 0 @s with flame_chase_artifacts:privilege_energy_sail", "currency_wars_curios 1 @s with flame_chase_artifacts:privilege_kill_red_eye",
                    "currency_wars_curios 2 @s with flame_chase_artifacts:energy_sail", "chrysos_heirs_curios 0 @s with flame_chase_artifacts:death_curios", "currency_wars_curios 3 @s with flame_chase_artifacts:privilege_random_dice"}) {
                cmd(p, "curios set " + c.split(" ")[0] + " @s 4");
                cmd(p, "curios replace " + c);
            }
            if (FCA && ModCompat.isLoaded("artifacts")) { cmd(p, "curios set hands @s 2"); cmd(p, "curios replace hands 0 @s with artifacts:power_glove"); }
            if (FCA && ModCompat.isLoaded("enigmaticlegacyplus")) { cmd(p, "curios set spellstone @s 1"); cmd(p, "curios replace spellstone 0 @s with enigmaticlegacyplus:golem_heart"); cmd(p, "curios set charm @s 2"); cmd(p, "curios replace charm 0 @s with enigmaticlegacyplus:monster_charm"); }
        }));
        step(25, () -> check("點擊 tab_OVERVIEW", screen() != null && screen().press("tab_OVERVIEW"), ""));
        step(5, () -> srv(OverviewTest::verify));
        if (FCA) for (int i = 0; i < 12; i++) step(4, () -> srv(OverviewTest::strike));
        if (FCA) step(3, () -> srv(p -> {
            var o = Overview.of(p);
            check("飾品打中時的加傷有量到", o.trinkets() && o.mob().hits() > 0 && o.boss().hits() > 0 && Math.abs(o.mob().given() - 1) > 0.01 && o.mob().raw() >= o.mob().given() - 1e-9 && o.boss().raw() >= o.boss().given() - 1e-9, o.mob() + " " + o.boss());
        }));
        if (RAPIER) {
            for (int i = 0; i < 6; i++) step(4, () -> srv(OverviewTest::swing));
            step(3, () -> srv(p -> { var o = Overview.of(p); check("武器打中時的加傷有量到", o.kind() == OverviewPayload.BY_GEAR && o.boss().given() > 1.5, o.kind() + " " + o.boss()); }));
        }
        await(() -> !OverviewPayload.current.rows().isEmpty(), 100, () -> { });
        step(30, () -> { at(-9, 0); });
        step(5, () -> { shot("08_overview"); at(0, -1); });
        step(5, () -> { shot("08_overview_total"); at(-1, 0); });
        step(5, () -> { shot("08_overview_gear"); at(-1, 1); });
        step(5, () -> { shot("08_overview_trinket"); at(-1, 2); });
        step(5, () -> { shot("08_overview_stat"); at(index("minecraft:generic.attack_damage"), 0); });
        step(5, () -> { shot("08_overview_attack"); at(index("minecraft:generic.max_health"), -1); });
        step(5, () -> { shot("08_overview_health"); if (FCA || RAPIER) at(damages(), 1); });
        step(5, () -> { if (FCA || RAPIER) shot("08_overview_late"); at(index("swing:boss"), -1); });
        step(5, () -> { if (index("swing:boss") > 0) shot("08_overview_swing"); at(-9, 0); });
        // 沒有權限的玩家：同樣幾個提示再看一次
        step(3, () -> { was = mc().player.hasPermissions(2) ? 4 : 0; mc().player.setPermissionLevel(0); at(0, -1); });
        step(5, () -> { shot("08_player_total"); at(-1, 1); });
        step(5, () -> { shot("08_player_trinket"); if (FCA || RAPIER) at(damages(), 1); });
        step(5, () -> { if (FCA || RAPIER) shot("08_player_late"); at(index("swing:boss"), -1); });
        step(5, () -> { if (index("swing:boss") > 0) shot("08_player_swing"); at(index("minecraft:generic.max_health"), -1); });
        step(5, () -> { shot("08_player_health"); at(-9, 0); mc().player.setPermissionLevel(was); });
        step(3, () -> srv(p -> {
            for (int i = 0; i < WORN.length; i++) p.setItemSlot(WORN[i], had.get(i));
            p.removeEffect(MobEffects.DAMAGE_BOOST);
            if (FCA) cmd(p, "curios clear @s");
        }));
    }

    private static int damages() { return (int) OverviewPayload.current.rows().stream().filter(r -> r.key().startsWith(OverviewPayload.DAMAGE)).count(); }
    private static int index(String key) {
        var rows = OverviewPayload.current.rows();
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).key().equals(key)) return i + (OverviewPayload.current.trinkets() ? 2 : 0);
        return 0;
    }

    private static void swing(ServerPlayer p) {
        for (var type : List.of(EntityType.HUSK, EntityType.WARDEN)) {
            var m = type.create(p.serverLevel());
            m.setNoAi(true);
            m.setPos(p.position().add(2, 0, 0));
            m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(0);
            p.serverLevel().addFreshEntity(m);
            RelicTest.ready(p);
            p.attack(m);
            m.discard();
        }
    }

    private static void strike(ServerPlayer p) {
        for (var type : List.of(EntityType.ZOMBIE, EntityType.WARDEN)) {
            var m = type.create(p.serverLevel());
            m.setNoAi(true);
            m.setPos(p.position().add(2, 0, 0));
            p.serverLevel().addFreshEntity(m);
            m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(5000);
            m.setHealth(5000);
            m.hurt(p.damageSources().playerAttack(p), 8);
            m.discard();
        }
    }

    private static void verify(ServerPlayer p) {
        CurioCompat.forget();
        ShownStats.update(p);
        OverviewPayload o = Overview.of(p);
        StringBuilder bad = new StringBuilder();
        for (var r : o.rows()) {
            if (r.key().startsWith(OverviewPayload.DAMAGE)) {
                var a = switch (r.key().substring(OverviewPayload.DAMAGE.length())) { case "MELEE" -> ShownStats.MELEE; case "RANGED" -> ShownStats.RANGED; case "MAGIC" -> ShownStats.MAGIC; default -> ShownStats.GUN; };
                if (!r.key().endsWith("GUN") && Math.abs(r.total(-1) - 1 - p.getAttributeValue(a)) > 0.002) bad.append(r.key()).append(' ').append(r.total(-1) - 1).append('/').append(p.getAttributeValue(a)).append("  ");
            } else if (!r.key().equals(OverviewPayload.CUT) && !r.key().startsWith(OverviewPayload.SWING)) {
                AttributeInstance inst = p.getAttribute(BuiltInRegistries.ATTRIBUTE.getHolder(net.minecraft.resources.ResourceLocation.parse(r.key())).get());
                double real = inst.getAttribute().value().sanitizeValue(r.total(-1));
                if (Math.abs(real - inst.getValue()) > 1.0E-4 * Math.max(1, Math.abs(real))) bad.append(r.key()).append(' ').append(real).append('/').append(inst.getValue()).append("  ");
            }
        }
        check("整體頁的合計 = 遊戲真正的數值", bad.isEmpty() && o.rows().size() > 5, o.rows().size() + " 列 " + bad);
        var armor = row(o, "minecraft:generic.armor");
        check("整體頁認得是哪件裝備", Math.abs(gear(armor, "測試胸甲") - 8) < 1e-6, armor == null ? "沒有護甲列" : armor.parts().toString());
        var attack = row(o, "minecraft:generic.attack_damage");
        check("整體頁認得武器與藥水", attack != null && attack.parts().stream().anyMatch(x -> x.group() == OverviewPayload.GEAR) && attack.parts().stream().anyMatch(x -> x.group() == OverviewPayload.OTHER), "" + (attack == null ? "" : attack.parts()));
        boolean swings = !List.of("MAGE", "ARCHER", "GUNNER").contains(RpgService.data(p).getPlayerClass());
        check("整體頁的普攻列 (近戰與輔助職業才有)", o.rows().stream().filter(r -> r.key().startsWith(OverviewPayload.SWING)).count() == (swings ? 2 : 0), RpgService.data(p).getPlayerClass());
        check("整體頁有屬性點", o.rows().stream().anyMatch(r -> r.parts().stream().anyMatch(x -> x.group() == OverviewPayload.STAT)), "");
        for (String id : new String[] {"artifacts:power_glove", "enigmaticlegacyplus:golem_heart"}) {
            if (!FCA || !ModCompat.isLoaded(id.split(":")[0])) continue;
            String name = new ItemStack(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id))).getHoverName().getString();
            check("整體頁寫得出是哪一件飾品：" + id, o.rows().stream().anyMatch(r -> r.parts().stream().anyMatch(x -> x.group() == OverviewPayload.TRINKET && x.name().getString().equals(name))), name);
        }
        if (FCA) check("整體頁認得飾品", o.rows().stream().anyMatch(r -> r.parts().stream().anyMatch(x -> x.group() == OverviewPayload.TRINKET)) && o.trinkets(), "沒有固定加成的 " + o.silent().stream().map(Component::getString).toList());
    }
}
