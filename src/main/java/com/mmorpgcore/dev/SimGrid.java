package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.ModCompat;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

/**
 * 大表：grid@對象@slow|fast@起始等級@結束等級@間隔。環境變數 SIMFILE = 清單檔，一行一種：隊伍|武器|配點|種族|副職，* = 預設。
 * 武器：own / melee / bow / magic / gun、item:物品ID、gun:槍ID、spell:法術、staff:法杖ID。配點：力/靈/智/敏/體 的百分比。
 * grid@dump = 列出遊戲裡所有武器、槍、法術。
 */
final class SimGrid {
    private SimGrid() {}

    private static final String[] STATS = {"STR", "DEX", "INT", "AGI", "VIT"};

    static void register() {
        String[] w = PART.replace("..", ":").split("@");
        if (w[1].equals("dump")) { BATCHES.add(SimGrid::dump); return; }
        if (w[1].equals("kits")) { BATCHES.add(SimGun::kits); return; }
        if (w[1].equals("dummy")) SimGun.listen();
        Thread guard = new Thread(() -> { // 卡住時自己結束
            try { Thread.sleep(75 * 60_000L); } catch (InterruptedException e) { return; }
            System.out.println("[模擬] FAIL 超過 75 分鐘，自動結束");
            Runtime.getRuntime().halt(3);
        });
        guard.setDaemon(true);
        guard.start();
        List<String> cases;
        try { cases = Files.readAllLines(Path.of(System.getenv("SIMFILE"))).stream().filter(s -> !s.isBlank()).toList(); } catch (Exception e) { throw new RuntimeException(e); }
        int from = Integer.parseInt(w[3]), to = Integer.parseInt(w[4]), step = Integer.parseInt(w[5]);
        List<Runnable> now = new ArrayList<>();
        int people = 0;
        for (String c : cases) for (int lv = from; lv <= to; lv += step) {
            int n = c.split("\\|")[0].split("\\+").length, l = lv;
            if (people + n > (cases.get(0).contains("mix:") ? 24 : 96)) { List<Runnable> done = now; BATCHES.add(() -> done.forEach(Runnable::run)); now = new ArrayList<>(); people = 0; }
            now.add(() -> fight(w[1], l, c));
            people += n;
        }
        List<Runnable> rest = now;
        BATCHES.add(() -> rest.forEach(Runnable::run));
    }

    private static void fight(String foe, int lv, String line) {
        String[] c = line.split("\\|"), team = c[0].split("\\+");
        Arena a = arena("大表");
        a.limit = 20 * (foe.equals("dummy") ? 30 : foe.contains(":") ? 180 : 90);
        double[] low = {1};
        a.setup = x -> {
            for (String cls : team) {
                Bot b = bot(x, cls, lv);
                PlayerRpgData d = RpgService.data(b.p);
                if (!c[3].equals("*")) d.setRace(c[3]);
                if (!c[4].equals("*")) { d.setFocus(c[4]); d.setLifeXp(c[4], 10_000_000); }
                if (!c[2].equals("*")) build(b, d, c[2]);
                FcaTest.bare(b);
                arm(b, c[1]);
                RelicTest.dress(b);
                AttributeUpdater.reapply(b.p);
                b.p.setHealth(b.p.getMaxHealth());
                if (ModCompat.isLoaded(ModCompat.IRONS_SPELLBOOKS)) SimMods.fill(b);
                if (team.length > 1 && cls.equals("GUARDIAN")) b.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
            }
            if (team.length > 1) party(x);
            if (foe.equals("dummy")) SimGun.dummy(x, lv); else if (foe.contains(":")) mob(x, foe, lv, 0, 9); else SimCompare.pack(x, foe, lv);
        };
        a.tick = x -> {
            FcaTest.late(x);
            boolean magic = c[1].startsWith("spell:") || c[1].startsWith("near:");
            if (magic && x.time % 10 == 0) SimMods.sic(x);
            if (!c[1].startsWith("plus") && !magic) cull(); // 黑洞、火牆會留很久，不能當卡住的子彈清掉
            for (Mob m : x.mobs) if (List.of("jeg", "scguns").contains(BuiltInRegistries.ITEM.getKey(m.getMainHandItem().getItem()).getNamespace())) m.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); // 槍模組會發槍給怪，收走才比得出武器
            low[0] = Math.min(low[0], x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum() / Math.max(1, x.mobHealth));
            if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && (team.length == 1 || m.getTarget() == null)) x.bots.stream().filter(b -> b.p.isAlive()).findFirst().ifPresent(b -> anger(m, b.p));
        };
        a.end = x -> {
            boolean win = x.mobs.stream().noneMatch(LivingEntity::isAlive);
            long dead = x.bots.stream().filter(b -> b.diedAt >= 0).count();
            double sec = x.time / 20.0;
            for (Bot b : x.bots) { int[] n = CASTS.remove(b); if (n != null) out(f("施放\t%d\t%s\t%d\t%d\t%d", lv, line, n[0], n[1], n[2])); }
            out(f("格\t%s\t%d\t%s\t%s\t%.1f\t%.1f\t%.1f\t%d\t%s", foe, lv, line, win ? "贏" : dead == x.bots.size() ? "倒" : "時間到", sec, 100 * (win ? 0 : low[0]),
                    x.bots.stream().mapToDouble(b -> b.dealt).sum() / Math.max(0.05, sec), dead,
                    (foe.equals("dummy") ? f("%d/%d ", SimGun.HITS.get(x.mobs.get(0).getUUID())[0], SimGun.HITS.get(x.mobs.get(0).getUUID())[1]) : "") + String.join(" ", x.bots.stream().map(b -> f("%.1f/%.0f/%.0f", b.dealt / Math.max(0.05, (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0), b.diedAt >= 0 ? b.diedAt / 20.0 : -1, b.lowest * 100)).toList())));
        };
    }

    /** 施放次數、一次要的魔力、魔力上限。 */
    private static final java.util.Map<Bot, int[]> CASTS = new java.util.IdentityHashMap<>();

    private static void build(Bot b, PlayerRpgData d, String text) {
        String[] s = text.split("/");
        int pts = 3 * (b.level - 1), used = 0, top = 0;
        int[] give = new int[5];
        for (int i = 0; i < 5; i++) { int v = Integer.parseInt(s[i]); give[i] = pts * v / 100; used += give[i]; if (v > Integer.parseInt(s[top])) top = i; }
        give[top] += pts - used;
        for (int i = 0; i < 5; i++) d.setStat(STATS[i], give[i]);
    }

    static void arm(Bot b, String w) {
        int suit = w.indexOf('^'); // 武器^法師套：照原本拿武器，再換上鐵魔法的整套法袍（附魔等級跟原本盔甲一樣）
        if (suit >= 0) { arm(b, w.substring(0, suit)); robe(b, w.substring(suit + 1)); return; }
        int k = w.indexOf(':');
        if (w.startsWith("near:") && !b.cls.equals("MAGE")) { SimCompare.arm(b, "own"); return; } // 近身法術隊：只有法師用
        if (k < 0 || w.equals("*")) { SimCompare.arm(b, w.equals("*") ? "own" : w); return; }
        String id = w.substring(k + 1);
        switch (w.substring(0, k)) {
            case "item" -> {
                SimCompare.arm(b, "melee");
                ItemStack s = item(id);
                if (s.isEmpty()) throw new IllegalArgumentException("沒有 " + id);
                if (s.getItem() instanceof BowItem) {
                    SimCompare.arm(b, "bow");
                    b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(s, Enchantments.POWER, SHARP[b.tier]));
                } else if (s.getItem() instanceof CrossbowItem) {
                    SimCompare.arm(b, "bow");
                    b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(s, Enchantments.PIERCING, 0));
                    if (id.contains("heavy_crossbow")) b.p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("spartanweaponry:bolt").getItem(), 64)); // 重弩只吃弩箭
                    b.brain = SimGrid::crossbow;
                } else b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(s, Enchantments.SHARPNESS, SHARP[b.tier]));
            }
            case "gun" -> {
                SimCompare.arm(b, "melee");
                b.p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                b.shield = false;
                var data = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(ResourceLocation.parse(id)).orElseThrow().getGunData();
                SimMods.gunner(b, id, data.getAmmoAmount(), data.getFireModeSet().contains(com.tacz.guns.api.item.gun.FireMode.AUTO));
            }
            case "kit" -> { // 槍ID#配件,配件
                SimCompare.arm(b, "melee");
                b.p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                b.shield = false;
                SimGun.arm(b, id);
            }
            case "spell", "near" -> { // near = 貼著怪放，給近身法術用
                SimCompare.arm(b, "magic");
                boolean near = w.startsWith("near");
                var learn = SimMods.spell(id);
                if (learn.requiresLearning()) MagicData.getPlayerMagicData(b.p).getSyncedData().learnSpell(learn, false);
                int[] count = CASTS.computeIfAbsent(b, q -> new int[3]);
                int max = SimMods.spell(id).getMaxLevel(), lv = Math.max(1, (int) Math.round(max * SimMods.SPELL_LEVEL[b.tier]));
                b.brain = x -> {
                    LivingEntity t = target(x);
                    if (t == null) return;
                    look(x.p, t.getBoundingBox().getCenter());
                    if (id.equals("wall_of_fire")) { // 火牆要換地方看才畫得出路徑：在目標腳邊左右來回指
                        Vec3 side = t.position().subtract(x.p.position()).multiply(1, 0, 1).normalize().yRot((float) Math.PI / 2);
                        look(x.p, t.position().add(side.scale(count[0] % 2 == 0 ? 3 : -3)).add(0, 0.05, 0));
                    }
                    if (id.equals("black_hole")) look(x.p, t.position().add(0, -0.05, 0)); // 開在看到的方塊上，瞄身體會穿過去開到很遠
                    var type = SimMods.spell(id);
                    MagicData m = MagicData.getPlayerMagicData(x.p);
                    if (near && gap(x, t) > 1.5) walk(x, t.position(), 0.2);
                    if (m.isCasting()) return;
                    if (SimMods.summoned(m, type)) return; // 召喚物還在時再放一次等於收回
                    count[1] = type.getManaCost(lv);
                    count[2] = (int) SimMods.max(x);
                    if (near && gap(x, t) > 2.5) return;
                    if (!m.getPlayerCooldowns().isOnCooldown(type) && m.getMana() >= type.getManaCost(lv)) {
                        if (!near && gap(x, t) < 5) walk(x, x.p.position().scale(2).subtract(t.position()), 0.2);
                        if (type.attemptInitiateCast(x.p.getMainHandItem(), lv, x.p.level(), x.p, io.redspace.ironsspellbooks.api.spells.CastSource.SPELLBOOK, true, "mainhand")) count[0]++;
                    } else if (!near && gap(x, t) < 7) walk(x, x.p.position().scale(2).subtract(t.position()), 0.2);
                };
            }
            case "ars" -> { // 符文+符文#增幅數，真的射出去、真的扣魔力
                SimCompare.arm(b, "magic");
                b.p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                SimArs.fill(b);
                b.brain = x -> {
                    LivingEntity t = target(x);
                    if (t == null) return;
                    look(x.p, t.getBoundingBox().getCenter());
                    if (gap(x, t) < 7) walk(x, x.p.position().scale(2).subtract(t.position()), 0.2);
                    if (x.arena.time % 10 == 0) SimArs.shoot(x, id);
                };
            }
            case "staff" -> {
                SimCompare.arm(b, "magic");
                b.p.setItemInHand(InteractionHand.MAIN_HAND, item(id));
            }
            case "mix" -> { // 模組/編號：SimMix 裡登記的其他模組法術、槍
                if (SimMix.ALL.isEmpty()) SimMix.load("");
                SimMix.Case c = SimMix.ALL.stream().filter(z -> (z.mod() + "/" + z.id()).equals(id)).findFirst().orElseThrow();
                b.p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                c.ready().accept(b);
                realtime = false;
                double[] next = {5};
                b.brain = x -> {
                    LivingEntity t = target(x);
                    if (t == null) return;
                    look(x.p, t.getBoundingBox().getCenter());
                    if (gap(x, t) < 7) walk(x, x.p.position().scale(2).subtract(t.position()), 0.18);
                    try { for (int n = 0; n < 10 && next[0] <= x.arena.time && t.isAlive(); n++) next[0] = Math.max(next[0], x.arena.time - 1) + Math.max(0.1, c.shot().fire(x, (Mob) t)); }
                    catch (Exception e) { throw new RuntimeException(e); }
                };
            }
            case "skill" -> { // 平常打法 + 技能好了就放；模組/* = 整套
                if (SimMix.ALL.isEmpty()) SimMix.load("");
                List<SimMix.Case> cs = SimMix.ALL.stream().filter(z -> id.endsWith("/*") ? z.mod().equals(id.substring(0, id.length() - 2)) : (z.mod() + "/" + z.id()).equals(id)).toList();
                if (cs.isEmpty()) throw new IllegalArgumentException(w);
                SimCompare.arm(b, "own");
                boolean hand = b.cls.equals("ARCHER") || b.cls.equals("PRIEST"); // 登記在弓、法杖上會擋住原本的右鍵，改放副手
                if (hand) b.p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(net.minecraft.world.item.Items.BOOK));
                SimMix.Eng.learn(hand ? b.p.getOffhandItem() : b.p.getMainHandItem(), cs.stream().map(z -> z.mod() + ":" + z.id()).toList());
                b.p.getAbilities().instabuild = true;
                java.util.function.Consumer<Bot> own = b.brain;
                double[] due = new double[cs.size()];
                java.util.Arrays.fill(due, 5);
                b.brain = x -> {
                    own.accept(x);
                    LivingEntity t = target(x);
                    if (t == null) return;
                    for (int n = 0; n < due.length; n++) if (due[n] <= x.arena.time) {
                        try { due[n] = x.arena.time + Math.max(1, cs.get(n).shot().fire(x, (Mob) t)); } catch (Exception e) { throw new RuntimeException(e); }
                        break; // 一拍最多放一招
                    }
                };
            }
            case "plus" -> { // 法師平常打法 + 這個法術好了就先放 (召喚、減益、長唸的法術要這樣才比得出貢獻)；隊友照自己的打法
                SimCompare.arm(b, "own");
                if (!b.cls.equals("MAGE")) return;
                var type = SimMods.spell(id);
                if (type.requiresLearning()) MagicData.getPlayerMagicData(b.p).getSyncedData().learnSpell(type, false);
                int lv = Math.max(1, (int) Math.round(type.getMaxLevel() * SimMods.SPELL_LEVEL[b.tier]));
                java.util.function.Consumer<Bot> own = b.brain;
                b.brain = x -> {
                    LivingEntity t = target(x);
                    MagicData m = MagicData.getPlayerMagicData(x.p);
                    if (t != null && !m.isCasting() && !m.getPlayerCooldowns().isOnCooldown(type) && m.getMana() >= type.getManaCost(lv)) {
                        look(x.p, t.getBoundingBox().getCenter());
                        SimMods.castReady(x, id, lv);
                    }
                    own.accept(x);
                };
            }
            case "bladeL", "bladeR", "bladeS" -> { // 拔刀劍：左鍵連段、右鍵連段、蓄力劍技
                SimCompare.arm(b, "melee");
                ItemStack s = blades().get(Integer.parseInt(id.split("#")[0])).copy();
                b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(s, Enchantments.SHARPNESS, SHARP[b.tier]));
                b.p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                b.shield = false;
                char mode = w.charAt(5);
                b.brain = x -> {
                    LivingEntity t = target(x);
                    if (t == null) return;
                    look(x.p, t.getBoundingBox().getCenter());
                    if (gap(x, t) > 2.6) walk(x, t.position(), x.p.getAttributeValue(Attributes.MOVEMENT_SPEED) * 2.8);
                    if (x.p.isUsingItem()) { if (x.p.getTicksUsingItem() >= (mode == 'S' ? 24 : 2)) x.p.releaseUsingItem(); return; }
                    if (gap(x, t) > 3.5 || x.arena.time % 5 != 0) return;
                    if (mode == 'L') { x.p.attack(t); x.p.swing(InteractionHand.MAIN_HAND); }
                    else x.p.gameMode.useItem(x.p, level, x.p.getMainHandItem(), InteractionHand.MAIN_HAND);
                };
            }
            default -> throw new IllegalArgumentException(w);
        }
    }

    private static void robe(Bot b, String set) {
        for (int i = 0; i < 4; i++) {
            ItemStack s = new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", set + "_" + PIECE[i])).orElseThrow(() -> new IllegalArgumentException("沒有法師套 " + set)));
            b.p.setItemSlot(SLOTS[i], enchant(s, Enchantments.PROTECTION, PROT[b.tier]));
        }
    }

    /** 弩：按住上弦，放開後再按一次射出。 */
    private static void crossbow(Bot b) {
        LivingEntity m = target(b);
        if (m == null) return;
        ItemStack s = b.p.getMainHandItem();
        double far = b.p.distanceTo(m);
        look(b.p, m.getBoundingBox().getCenter().add(0, far * far * 0.0025, 0));
        double speed = b.p.getAttributeValue(Attributes.MOVEMENT_SPEED);
        if (gap(b, m) < 7) walk(b, b.p.position().scale(2).subtract(m.position()), speed * (b.p.isUsingItem() ? 0.5 : 2.2));
        else if (far > 18) walk(b, m.position(), speed * 0.5);
        if (b.p.isUsingItem()) {
            if (b.p.getTicksUsingItem() >= CrossbowItem.getChargeDuration(s, b.p) + (b.p.getOffhandItem().isEmpty() ? 0 : 25)) b.p.releaseUsingItem();
        } else b.p.gameMode.useItem(b.p, level, s, InteractionHand.MAIN_HAND);
    }

    private static int culled;

    /** 飛超過 5 秒還沒打中的子彈清掉，不然有些模組會越積越多、越跑越慢。 */
    private static void cull() {
        int now = server.getTickCount();
        if (now - culled < 20) return;
        culled = now;
        List<net.minecraft.world.entity.Entity> old = new ArrayList<>();
        for (var e : level.getAllEntities()) if (e instanceof net.minecraft.world.entity.projectile.Projectile && e.tickCount > 100) old.add(e);
        old.forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static List<ItemStack> blades;
    private static List<ItemStack> blades() {
        if (blades != null) return blades;
        blades = new ArrayList<>();
        var seen = new java.util.HashSet<String>();
        var p = new net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(), true, level.registryAccess());
        for (var tab : BuiltInRegistries.CREATIVE_MODE_TAB) {
            try { tab.buildContents(p); } catch (Throwable t) { continue; }
            for (ItemStack s : tab.getDisplayItems()) {
                boolean blade = false;
                for (Class<?> c = s.getItem().getClass(); c != null; c = c.getSuperclass()) blade |= c.getSimpleName().equals("ItemSlashBlade");
                if (blade && seen.add(BuiltInRegistries.ITEM.getKey(s.getItem()) + s.getDescriptionId() + s.getComponentsPatch())) blades.add(s.copy());
            }
        }
        level.registryAccess().registries().filter(r -> r.key().location().getNamespace().equals("slashblade") && r.key().location().getPath().contains("blade")).forEach(r -> r.value().forEach(d -> {
            try { ItemStack s = (ItemStack) d.getClass().getMethod("getBlade").invoke(d); if (seen.add(BuiltInRegistries.ITEM.getKey(s.getItem()) + s.getDescriptionId() + s.getComponentsPatch())) blades.add(s.copy()); }
            catch (ReflectiveOperationException e) { out("刀 " + r.key().location() + " " + e); }
        }));
        return blades;
    }

    private static void dump() {
        if (net.neoforged.fml.ModList.get().isLoaded("slashblade")) for (int i = 0; i < blades().size(); i++) out(f("武器\tblade\t%d\t%s\t%s", i, blades().get(i).getDescriptionId(), BuiltInRegistries.ITEM.getKey(blades().get(i).getItem())));
        SimMix.load("");
        for (var c : SimMix.ALL) out(f("武器\tmix\t%s/%s\t%s", c.mod(), c.id(), c.cls()));
        for (Item i : BuiltInRegistries.ITEM) {
            ItemStack s = new ItemStack(i);
            double[] dmg = {0, 0};
            boolean[] magic = {false};
            s.getOrDefault(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).forEach(EquipmentSlot.MAINHAND, (at, m) -> {
                if (at.is(Attributes.ATTACK_DAMAGE)) dmg[0] += m.amount();
                if (at.is(Attributes.ATTACK_SPEED)) dmg[1] += m.amount();
                if (at.getRegisteredName().contains("spell") || at.getRegisteredName().contains("mana")) magic[0] = true;
            });
            String type = i instanceof BowItem ? "bow" : i instanceof CrossbowItem ? "crossbow" : magic[0] ? "staff" : dmg[0] > 0 ? "melee" : "";
            if (!type.isEmpty()) out(f("武器\t%s\t%s\t%.2f\t%.2f", type, BuiltInRegistries.ITEM.getKey(i), dmg[0], dmg[1]));
        }
        for (ResourceLocation g : GunCompat.allGuns()) { GunCompat.Gun x = GunCompat.gun(g); if (x != null) out(f("武器\tgun\t%s\t%.2f\t%.2f\t%s", g, x.shot(), x.dps(), x.type())); }
        for (var s : io.redspace.ironsspellbooks.api.registry.SpellRegistry.getEnabledSpells()) out(f("武器\tspell\t%s\t%d\t%d\t%s", s.getSpellResource(), s.getMaxLevel(), s.getManaCost(1), s.getSchoolType().getId()));
        for (Item i : BuiltInRegistries.ITEM) if (i instanceof net.minecraft.world.item.ArmorItem && BuiltInRegistries.ITEM.getKey(i).getNamespace().equals("irons_spellbooks")) {
            List<String> v = new ArrayList<>();
            new ItemStack(i).forEachModifier(((net.minecraft.world.item.ArmorItem) i).getEquipmentSlot(), (at, m) -> v.add(at.getRegisteredName().replaceAll(".*[:.]", "") + "=" + m.amount()));
            out(f("法袍\t%s\t%s", BuiltInRegistries.ITEM.getKey(i), v));
        }
    }
}
