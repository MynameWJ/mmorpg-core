package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** 其他魔法、槍械模組打同級殭屍 10 秒，看傷害怎麼被處理。 */
final class SimMix {
    /** 準備好之後每 tick 呼叫一次 fire，回傳下一次要等幾 tick。 */
    interface Shot { double fire(Bot b, Mob m) throws Exception; }
    record Case(String mod, String id, String cls, java.util.function.Consumer<Bot> ready, Shot shot) {}
    private static final Map<UUID, List<Object[]>> LOG = new HashMap<>();
    static final List<Case> ALL = new ArrayList<>();

    static void load(String only) {
        if (only.isEmpty() || only.equals("goety")) try { Goety.add(); } catch (Throwable t) { t.printStackTrace(); out("goety 失敗 " + t); }
        if (only.isEmpty() || only.equals("wizards")) try { Wiz.add(); } catch (Throwable t) { t.printStackTrace(); out("wizards 失敗 " + t); }
        if (only.isEmpty() || only.equals("pointblank")) try { PB.add(); } catch (Throwable t) { t.printStackTrace(); out("pointblank 失敗 " + t); }
        if (only.isEmpty() || only.equals("engine")) try { Eng.add(); } catch (Throwable t) { out("spell_engine 失敗 " + t); }
        if (only.isEmpty() || only.equals("jeg")) try { Jeg.add(); } catch (Throwable t) { out("jeg 失敗 " + t); }
        if (only.isEmpty() || only.equals("scguns")) try { Scg.add(); } catch (Throwable t) { out("scguns 失敗 " + t); }
        if (only.isEmpty() || only.equals("superb")) try { SBW.add(); } catch (Throwable t) { t.printStackTrace(); out("superb 失敗 " + t); }
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (LivingDamageEvent.Pre e) -> { var l = LOG.get(e.getEntity().getUUID()); if (l != null) l.add(new Object[] {e.getSource().typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("?"), e.getSource().getDirectEntity() == null ? "-" : e.getSource().getDirectEntity() instanceof ServerPlayer ? "玩家" : e.getSource().getDirectEntity().getClass().getSimpleName(), e.getSource().getEntity() instanceof ServerPlayer, (double) e.getOriginalDamage(), 0.0, ""}); });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingDamageEvent.Post e) -> { var l = LOG.get(e.getEntity().getUUID()); if (l != null && !l.isEmpty()) { l.get(l.size() - 1)[4] = (double) e.getNewDamage(); l.get(l.size() - 1)[5] = "-"; } });
        if (PART.startsWith("mixuse@")) { use(PART.substring(7).split(",")); return; }
        String only = PART.contains("@") ? PART.split("@")[1] : "";
        load(only);
        out("共 " + ALL.size() + " 種");
        for (int lv : new int[] {1, 20, 40, 60}) for (int i = 0; i < ALL.size(); i += 40) { int from = i; BATCHES.add(() -> { for (int k = from; k < Math.min(ALL.size(), from + 40); k++) one(ALL.get(k), lv); }); }
    }

    /** 不認識的模組：每個物品先按住右鍵 5 秒，再揮左鍵 5 秒，看傷害被判成什麼。 */
    static void use(String[] mods) {
        List<Item> items = new ArrayList<>();
        for (Item i : BuiltInRegistries.ITEM) {
            var k = BuiltInRegistries.ITEM.getKey(i);
            if (Arrays.asList(mods).contains(k.getNamespace()) && !(i instanceof BlockItem) && !(i instanceof SpawnEggItem) && !(i instanceof ArmorItem) && i.components().get(net.minecraft.core.component.DataComponents.FOOD) == null) items.add(i);
        }
        out("物品 " + items.size());
        for (int lv : new int[] {1, 60}) for (int i = 0; i < items.size(); i += 40) { int from = i; BATCHES.add(() -> { for (int k = from; k < Math.min(items.size(), from + 40); k++) useOne(items.get(k), lv); }); }
    }

    private static void useOne(Item item, int lv) {
        String id = BuiltInRegistries.ITEM.getKey(item).toString();
        Arena a = arena("使用"); a.endless = true; a.limit = 225;
        a.setup = x -> {
            Bot b = bot(x, "WARRIOR", lv); b.brain = null; b.p.getInventory().clearContent();
            Mob m = mob(x, "minecraft:zombie", lv, 0, 0); m.setNoAi(true);
            for (EquipmentSlot s : EquipmentSlot.values()) m.setItemSlot(s, ItemStack.EMPTY);
            m.getAttribute(Attributes.ARMOR).setBaseValue(0); m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100000); m.setHealth(m.getMaxHealth());
            LOG.put(m.getUUID(), new ArrayList<>());
            hold(b, new ItemStack(item)); b.p.getAbilities().instabuild = true;
        };
        int[] mark = {0};
        a.tick = x -> {
            Bot b = x.bots.get(0); Mob m = x.mobs.get(0); ServerPlayer p = b.p;
            m.setHealth(m.getMaxHealth()); p.setHealth(p.getMaxHealth()); p.clearFire();
            m.setPos(x.pos.x, x.pos.y, x.pos.z); m.setDeltaMovement(0, 0, 0);
            p.moveTo(x.pos.x, x.pos.y, x.pos.z - 2.6, 0, 0); look(p, m.position().add(0, 1.0, 0));
            try {
                if (x.time > 10 && x.time < 115) {
                    if (!p.isUsingItem()) p.gameMode.useItem(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND);
                    else if (p.getTicksUsingItem() > 32) p.releaseUsingItem();
                } else if (x.time == 115) { p.stopUsingItem(); }
                else if (x.time > 122) { if (mark[0] == 0) mark[0] = Math.max(1, LOG.get(m.getUUID()).size() + 1); if (x.time % 14 == 0) { p.attack(m); p.swing(InteractionHand.MAIN_HAND); } }
            } catch (Throwable t) { /* 有些物品要客戶端，略過 */ }
        };
        a.end = x -> {
            x.bots.get(0).p.getAbilities().instabuild = false;
            List<Object[]> l = LOG.remove(x.mobs.get(0).getUUID());
            Map<String, double[]> by = new TreeMap<>();
            for (int i = 0; i < l.size(); i++) { Object[] o = l.get(i); if (!(boolean) o[2]) continue; double[] v = by.computeIfAbsent((mark[0] > 0 && i + 1 >= mark[0] ? "左鍵" : "右鍵") + "\t" + o[5] + "\t" + o[0] + "\t" + o[1], k -> new double[3]); v[0]++; v[1] = Math.max(v[1], (double) o[3]); v[2] += (double) o[4]; }
            by.forEach((k, v) -> out(f("使用\t%s\t%d\t%s\t%.0f\t%.1f\t%.1f", id, lv, k, v[0], v[1], v[2] / 5)));
        };
    }

    static void one(Case c, int lv) {
        Arena a = arena("搭配"); a.endless = true; a.limit = 215;
        double[] next = {15}, lost = {0}; String[] err = {""}; int[] shots = {0};
        a.setup = x -> {
            Bot b = bot(x, c.cls, lv); b.brain = null;
            Mob m = mob(x, "minecraft:zombie", lv, 0, 0); m.setNoAi(true);
            for (EquipmentSlot s : EquipmentSlot.values()) m.setItemSlot(s, ItemStack.EMPTY);
            m.getAttribute(Attributes.ARMOR).setBaseValue(0);
            m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100000); m.setHealth(m.getMaxHealth());
            LOG.put(m.getUUID(), new ArrayList<>());
            try { c.ready.accept(b); } catch (Throwable t) { err[0] = t.toString(); }
        };
        a.tick = x -> {
            Bot b = x.bots.get(0); Mob m = x.mobs.get(0);
            double d = m.getMaxHealth() - m.getHealth(); if (d > 0) { lost[0] += d; m.setHealth(m.getMaxHealth()); }
            b.p.setHealth(b.p.getMaxHealth());
            m.setPos(x.pos.x, x.pos.y, x.pos.z); m.setDeltaMovement(0, 0, 0);
            b.p.moveTo(x.pos.x, x.pos.y, x.pos.z - 4, 0, 0);
            look(b.p, m.position().add(0, 0.8, 0));
            try { int n = 0; while (x.time >= next[0] && n++ < 8) { next[0] += Math.max(0.2, c.shot.fire(b, m)); shots[0]++; } } catch (Throwable t) { if (err[0].isEmpty()) { err[0] = t.toString(); if (lv == 1) t.printStackTrace(); } next[0] = 1e9; }
        };
        a.end = x -> {
            Bot b = x.bots.get(0); b.p.getAbilities().instabuild = false;
            List<Object[]> l = LOG.remove(x.mobs.get(0).getUUID());
            Map<String, List<Object[]>> by = new TreeMap<>(); for (Object[] o : l) by.computeIfAbsent(o[0] + "/" + o[1] + "/" + (((boolean) o[2]) ? "算玩家" : "不算玩家"), k -> new ArrayList<>()).add(o);
            String top = ""; double best = 0; List<Object[]> t = List.of();
            for (var e : by.entrySet()) { double s = e.getValue().stream().mapToDouble(o -> (double) o[4]).sum(); if (s >= best) { best = s; top = e.getKey(); t = e.getValue(); } }
            double[] raw = t.stream().mapToDouble(o -> (double) o[3]).sorted().toArray(), fin = t.stream().mapToDouble(o -> (double) o[4]).sorted().toArray();
            out(f("搭配\t%s\t%s\t%d\t%s\t%d\t%.1f\t%.1f\t%.1f\t%.1f\t%s\t%s", c.mod, c.id, lv, c.cls, shots[0], raw.length == 0 ? 0 : raw[raw.length - 1], t.isEmpty() ? 0.0 : (double) t.get(0)[4], fin.length == 0 ? 0 : fin[fin.length - 1], lost[0] / 10, top.isEmpty() ? "沒打到" : top, err[0]));
        };
    }

    static void hold(Bot b, ItemStack s) { b.p.setItemInHand(InteractionHand.MAIN_HAND, s); }

    static final class Goety {
        static void add() {
            for (Item i : BuiltInRegistries.ITEM) if (i instanceof com.Polarice3.Goety.common.items.magic.MagicFocus f) {
                var spell = f.getSpell(); String id = BuiltInRegistries.ITEM.getKey(i).getPath();
                if (spell == null || spell instanceof com.Polarice3.Goety.api.magic.ISummonSpell) continue;
                boolean breath = spell instanceof com.Polarice3.Goety.api.magic.IBreathingSpell || spell instanceof com.Polarice3.Goety.common.magic.EverChargeSpell;
                ALL.add(new Case("詭厄巫法", id, "MAGE", b -> hold(b, item("goety:dark_wand")), (b, m) -> {
                    var st = spell.defaultStats(); ItemStack w = b.p.getMainHandItem();
                    spell.SpellResult(level, b.p, w, st);
                    return breath ? 1 : Math.max(5, spell.defaultCastDuration() + spell.defaultSpellCooldown());
                }));
            }
        }
    }

    static final class Wiz {
        static void add() {
            net.spell_engine.api.spell.registry.SpellRegistry.stream(server.overworld()).filter(h -> h.key().location().getNamespace().equals("wizards")).forEach(h -> {
                var s = h.value(); if (s.active == null) return;
                String path = h.key().location().getPath(), school = path.startsWith("arcane") ? "arcane" : path.startsWith("fire") ? "fire" : "frost";
                for (boolean top : new boolean[] {false, true}) ALL.add(new Case("魔法使", path + (top ? "+獄髓法杖法袍" : "+新手法杖"), "MAGE", b -> {
                    ItemStack w = item("wizards:" + (top ? "staff_netherite_" + school : "wand_novice"));
                    var c = net.spell_engine.api.spell.container.SpellContainer.EMPTY;
                    w.set(net.spell_engine.api.spell.SpellDataComponents.SPELL_CONTAINER, new net.spell_engine.api.spell.container.SpellContainer(net.spell_engine.api.spell.container.SpellContainer.ContentType.MAGIC, "", "", 0, List.of("wizards:" + path)));
                    hold(b, w);
                    if (top) for (int i = 0; i < 4; i++) b.p.setItemSlot(SLOTS[i], item("wizards:netherite_" + school + "_robe_" + new String[] {"head", "chest", "legs", "feet"}[i]));
                    b.p.getAbilities().instabuild = true;
                }, (b, m) -> {
                    boolean channel = s.active.cast.channel != null;
                    net.spell_engine.internals.SpellExecution.performSpell(level, b.p, h, net.spell_engine.internals.target.SpellTarget.SearchResult.of(m), channel ? net.spell_engine.internals.casting.SpellCast.Action.CHANNEL : net.spell_engine.internals.casting.SpellCast.Action.RELEASE, 1.0F);
                    if (channel) return Math.max(1, s.active.cast.channelTicks());
                    double cd = s.cost != null && s.cost.cooldown != null ? s.cost.cooldown.duration : 0;
                    return Math.max(4, 20 * (s.active.cast.duration + cd) + 1);
                }));
            });
        }
    }

    static final class PB {
        static void add() {
            for (Item i : BuiltInRegistries.ITEM) if (i instanceof com.vicmatskiv.pointblank.item.GunItem g) {
                ALL.add(new Case("PointBlank", BuiltInRegistries.ITEM.getKey(i).toString(), "GUNNER", b -> hold(b, new ItemStack(g)), (b, m) -> {
                    for (int n = 0; n < Math.max(1, g.getPelletCount()); n++) g.hurtEntity(b.p, new EntityHitResult(m, m.position().add(0, 0.6, 0)), null, b.p.getMainHandItem());
                    return g.getRpm() <= 0 ? 20 : Math.max(1.0, 1200.0 / g.getRpm());
                }));
            }
        }
    }

    static final class SBW {
        static void add() {
            for (Item i : BuiltInRegistries.ITEM) if (i instanceof com.atsuishio.superbwarfare.item.gun.GunItem g) {
                ALL.add(new Case("卓越前線", BuiltInRegistries.ITEM.getKey(i).getPath(), "GUNNER", b -> { ItemStack k = new ItemStack(g); var gd = com.atsuishio.superbwarfare.data.gun.GunData.Companion.from(k); gd.initialize(); gd.save(); hold(b, k); }, (b, m) -> {
                    var d = com.atsuishio.superbwarfare.data.gun.GunData.Companion.from(b.p.getMainHandItem()); var z = d.compute();
                    d.ammo.set(Math.max(1, z.getMagazine())); d.virtualAmmo.set(100);
                    b.p.getMainHandItem().setDamageValue(0); // 不讓耐久用完
                    var fe = b.p.getMainHandItem().getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM);
                    if (fe != null) for (int n = 0; n < 50 && fe.receiveEnergy(1_000_000, false) > 0; n++) { } // 充電槍：補滿電
                    d.bolt.needed.set(false); // 拉栓槍：幫忙拉栓，時間算在下面
                    g.shoot(d, b.p, 0.0, true, null);
                    return (z.getRpm() <= 0 ? 20 : Math.max(1.0, 1200.0 / z.getRpm())) + Math.max(0, z.getBoltActionTime());
                }));
            }
        }
    }

    /** 沒調過的 spell_engine 技能模組：用自己職業的武器放。 */
    static final class Eng {
        static void learn(ItemStack w, List<String> ids) {
            w.set(net.spell_engine.api.spell.SpellDataComponents.SPELL_CONTAINER, new net.spell_engine.api.spell.container.SpellContainer(net.spell_engine.api.spell.container.SpellContainer.ContentType.ANY, "", "", 0, ids));
        }

        static void add() {
            net.spell_engine.api.spell.registry.SpellRegistry.stream(server.overworld()).filter(h -> List.of("paladins", "rogues", "archers").contains(h.key().location().getNamespace())).forEach(h -> {
                var s = h.value(); if (s.active == null) return;
                var id = h.key().location();
                ALL.add(new Case(id.getNamespace(), id.getPath(), switch (id.getNamespace()) { case "paladins" -> "GUARDIAN+PRIEST"; case "rogues" -> "WARRIOR+ASSASSIN"; default -> "ARCHER"; }, b -> {
                    SimCompare.arm(b, "own");
                    ItemStack w = b.p.getMainHandItem(); // 技能要登記在武器上才放得出來
                    learn(w, List.of(id.toString()));
                    b.p.getAbilities().instabuild = true;
                }, (b, m) -> {
                    boolean channel = s.active.cast.channel != null;
                    net.spell_engine.internals.SpellExecution.performSpell(level, b.p, h, net.spell_engine.internals.target.SpellTarget.SearchResult.of(m), channel ? net.spell_engine.internals.casting.SpellCast.Action.CHANNEL : net.spell_engine.internals.casting.SpellCast.Action.RELEASE, 1.0F);
                    if (channel) return Math.max(1, s.active.cast.channelTicks());
                    double cd = s.cost != null && s.cost.cooldown != null ? s.cost.cooldown.duration : 0;
                    return Math.max(4, 20 * (s.active.cast.duration + cd) + 1);
                }));
            });
        }
    }

    static final class Jeg {
        static void add() {
            for (Item i : BuiltInRegistries.ITEM) if (i instanceof ttv.migami.jeg.item.GunItem g)
                ALL.add(new Case("JEG", BuiltInRegistries.ITEM.getKey(i).getPath(), "GUNNER", b -> { hold(b, g.getDefaultInstance()); b.p.getAbilities().instabuild = true; }, (b, m) -> {
                    ItemStack k = b.p.getMainHandItem();
                    k.setDamageValue(0);
                    ttv.migami.jeg.item.GunItem.clearTriggerLock(k);
                    g.tryShoot(level, b.p, InteractionHand.MAIN_HAND); // 冷卻、卡彈、過熱都照它自己的規則
                    return 1;
                }));
        }
    }

    static final class Scg {
        static void add() {
            for (Item i : BuiltInRegistries.ITEM) if (i instanceof top.ribs.scguns.item.GunItem g)
                ALL.add(new Case("SCG", BuiltInRegistries.ITEM.getKey(i).getPath(), "GUNNER", b -> hold(b, new ItemStack(i)), (b, m) -> {
                    ItemStack k = b.p.getMainHandItem();
                    k.setDamageValue(0);
                    net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, k, t -> t.putInt("AmmoCount", 20));
                    var fe = k.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM);
                    if (fe != null) for (int n = 0; n < 50 && fe.receiveEnergy(1_000_000, false) > 0; n++) { }
                    top.ribs.scguns.common.network.ServerPlayHandler.handleShoot(new top.ribs.scguns.network.message.C2SMessageShoot(b.p.getYRot(), b.p.getXRot()), b.p);
                    return Math.max(1, g.getModifiedGun(k).getGeneral().getRate());
                }));
        }
    }
}
