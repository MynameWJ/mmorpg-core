package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.AutoTest.*;

import com.mmorpgcore.entity.ModEntities;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** 給使用者自己試玩：準備好角色、裝備、訓練假人之後就放手，不會自動關閉。 */
final class TryOut {
    private TryOut() {}
    private static final String F = "flame_chase_artifacts:", S = "spartanweaponry:", A = "artifacts:";
    private static final String[][] CHESTS = {
            {"逐火飾品", F + "privilege_random_dice", F + "privilege_kill_red_eye", F + "privilege_energy_sail", F + "privilege_hot_blooded_fist", F + "privilege_high_frequency_chainsaw", F + "mnestia", F + "firefly", F + "origin_sin", F + "hatred_inundate", F + "death_curios", F + "time_curios", F + "earth_curios", F + "strife_curios"},
            {"Artifacts 飾品", A + "power_glove", A + "feral_claws", A + "vampiric_glove", A + "crystal_heart", A + "fire_gauntlet"},
            {"法術 (Iron、Ars)", "irons_spellbooks:netherite_spell_book", "irons_spellbooks:diamond_spell_book", "irons_spellbooks:gold_spell_book", "irons_spellbooks:graybeard_staff", "irons_spellbooks:blood_staff", "irons_spellbooks:mana_ring", "irons_spellbooks:cooldown_ring", "irons_spellbooks:conjurers_talisman",
                    "ars_nouveau:archmage_spell_book", "ars_nouveau:apprentice_spell_book", "ars_nouveau:amulet_of_mana_boost", "ars_nouveau:amulet_of_mana_regen", "ars_nouveau:belt_of_levitation", "ars_nouveau:arcanist_hood", "ars_nouveau:arcanist_robes", "ars_nouveau:arcanist_leggings", "ars_nouveau:arcanist_boots"},
            {"武器", S + "iron_rapier", S + "diamond_rapier", S + "diamond_saber", S + "diamond_katana", S + "diamond_warhammer", S + "silver_longsword", S + "diamond_flanged_mace", S + "diamond_greatsword", "simplyswords:twisted_blade", "simplyswords:brimstone_claymore", "minecraft:netherite_sword", "minecraft:bow", "minecraft:arrow*64", "minecraft:zombie_spawn_egg*16", "minecraft:warden_spawn_egg*4", "mmorpgcore:training_dummy*4"}};

    static void steps() {
        step(5, () -> srv(TryOut::prepare));
        step(30, () -> srv(p -> {
            cmd(p, "curios set currency_wars_curios @s 4");
            cmd(p, "curios set chrysos_heirs_curios @s 4");
            RpgService.data(p);
            AttributeUpdater.reapply(p);
            p.setHealth(p.getMaxHealth());
            com.mmorpgcore.util.RpgSync.sync(p);
            p.sendSystemMessage(Component.literal("§6準備好了。§f箱子裡有飾品和武器，按 §eO §f看「整體」分頁。右鍵稻草人可以調等級、切一般怪或 Boss。"));
        }));
    }

    private static ItemStack item(String id) {
        String[] w = id.split("\\*");
        var i = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(w[0])).orElse(Items.AIR);
        return i == Items.AIR ? ItemStack.EMPTY : new ItemStack(i, w.length > 1 ? Integer.parseInt(w[1]) : 1);
    }

    private static void prepare(ServerPlayer p) {
        var l = p.serverLevel();
        for (var r : List.of(GameRules.RULE_DOMOBSPAWNING, GameRules.RULE_DAYLIGHT, GameRules.RULE_WEATHER_CYCLE)) l.getGameRules().getRule(r).set(false, p.server);
        l.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, p.server);
        l.setDayTime(6000);
        cmd(p, "kill @e[type=minecraft:slime]");
        var d = RpgService.data(p);
        d.setRace("ELF"); d.setPlayerClass("WARRIOR"); d.setFocus("CHEF"); d.setLevel(60);
        d.setStat("STR", 90); d.setStat("VIT", 50); d.setStat("AGI", 37);
        AttributeUpdater.reapply(p);
        p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
        p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
        p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
        p.getInventory().add(new ItemStack(Items.COOKED_BEEF, 64));
        for (int i = 0; i < CHESTS.length; i++) {
            BlockPos at = p.blockPosition().offset(-4 + i * 3, 0, -4);
            l.setBlockAndUpdate(at, Blocks.CHEST.defaultBlockState());
            if (!(l.getBlockEntity(at) instanceof ChestBlockEntity c)) continue;
            c.applyComponents(net.minecraft.core.component.DataComponentMap.builder().set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(CHESTS[i][0])).build(), net.minecraft.core.component.DataComponentPatch.EMPTY);
            int slot = 0;
            for (int k = 1; k < CHESTS[i].length; k++) { ItemStack s = item(CHESTS[i][k]); if (s.isEmpty()) check("試玩物品 " + CHESTS[i][k], false, "沒有這個物品"); else c.setItem(slot++, s); }
        }
        for (int i = 0; i < 2; i++) {
            var m = ModEntities.TRAINING_DUMMY.get().create(l);
            m.moveTo(p.getX() - 1.5 + i * 3, p.getY(), p.getZ() + 4, 180, 0);
            l.addFreshEntity(m);
            m.setDummyLevel(60);
            m.setBoss(i == 1);
        }
    }
}
