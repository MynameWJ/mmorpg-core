package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.item.ChefMark;
import com.mmorpgcore.logic.LifeService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgRules;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** 煮飯的各種取餐方式：真的放方塊、真的右鍵，看拿到的料理有沒有廚師標記。 */
final class SimCook {
    private SimCook() {}

    private static Item it(String id) { return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)); }
    private static Block bl(String id) { return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)); }
    private static ChefMark mark() { return new ChefMark("Chef", 50); }
    private static ItemStack made(String id, int n) { ItemStack s = new ItemStack(it(id), n); s.set(ChefMark.TYPE, mark()); return s; }

    private static void chef(Bot b, int lv) {
        var d = RpgService.data(b.p);
        d.setFocus("CHEF");
        for (String j : RpgRules.JOBS) d.setLifeXp(j, 0);
        d.setLifeXp("CHEF", RpgSetting.get().jobThreshold(lv));
        AttributeUpdater.reapply(b.p);
    }

    private static void click(Bot b, BlockPos pos, ItemStack hand) {
        b.p.setItemInHand(InteractionHand.MAIN_HAND, hand);
        b.p.gameMode.useItemOn(b.p, level, b.p.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.4, 0), Direction.UP, pos, false));
    }

    /** 身上加地上，這個料理有標記與沒標記各幾個。 */
    private static int[] count(Bot b, BlockPos pos, Item item) {
        int[] n = new int[2];
        for (int i = 0; i < b.p.getInventory().getContainerSize(); i++) add(n, b.p.getInventory().getItem(i), item);
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) add(n, e.getItem(), item);
        return n;
    }

    private static void add(int[] n, ItemStack s, Item item) { if (s.is(item)) n[s.has(ChefMark.TYPE) ? 0 : 1] += s.getCount(); }

    private static int haste(Bot b) { return b.p.hasEffect(MobEffects.DIG_SPEED) ? 1 : 0; }

    /** 一個情境：第 5 刻做 start、第 25 刻做 then、結束時判定。 */
    private static void run(String name, int lv, int limit, BiConsumer<Bot, BlockPos> start, BiConsumer<Bot, BlockPos> then, Function<Object[], String> end) {
        Arena a = arena(name);
        a.endless = true;
        a.limit = limit;
        BlockPos[] at = new BlockPos[1];
        String[] err = new String[1];
        a.setup = x -> {
            Bot b = bot(x, "WARRIOR", 60);
            b.brain = null;
            b.p.getInventory().clearContent();
            chef(b, lv);
            b.p.getFoodData().setFoodLevel(6);
            at[0] = b.p.blockPosition().offset(2, 0, 0);
            level.setBlock(at[0], Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(at[0].below(), Blocks.STONE.defaultBlockState(), 3);
        };
        a.tick = x -> {
            try {
                if (x.time == 5) start.accept(x.bots.get(0), at[0]);
                if (x.time == 25) then.accept(x.bots.get(0), at[0]);
            } catch (Throwable e) { if (err[0] == null) err[0] = e.toString(); }
        };
        a.end = x -> {
            String r;
            try { r = err[0] != null ? "FAIL 例外 " + err[0] : end.apply(new Object[] {x.bots.get(0), at[0]}); } catch (Throwable e) { r = "FAIL 例外 " + e; }
            out("煮飯 " + (r.startsWith("FAIL") ? "FAIL " : "PASS ") + name + "  " + r.replace("FAIL ", ""));
        };
    }

    private static String need(boolean ok, String s) { return (ok ? "" : "FAIL ") + s; }

    private static Object call(Object o, String m, Object... args) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) for (var k : c.getDeclaredMethods()) if (k.getName().equals(m) && k.getParameterCount() == args.length) {
            try { k.setAccessible(true); return k.invoke(o, args); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e.getCause() == null ? e : e.getCause()); }
        }
        throw new IllegalStateException("沒有方法 " + m);
    }

    static void register() {
        BATCHES.add(SimCook::more);
        BATCHES.add(() -> {
            // 農夫樂事
            for (int lv : new int[] {50, 0}) run("農夫鍋：拿碗直接舀 廚師" + lv, lv, 40, (b, p) -> {
                level.setBlock(p, bl("farmersdelight:cooking_pot").defaultBlockState(), 3);
                ((net.neoforged.neoforge.items.ItemStackHandler) call(level.getBlockEntity(p), "getInventory")).setStackInSlot(6, new ItemStack(it("farmersdelight:beef_stew"), 3));
                try {
                    var c = level.getBlockEntity(p).getClass().getDeclaredField("mealContainerStack");
                    c.setAccessible(true);
                    c.set(level.getBlockEntity(p), new ItemStack(Items.BOWL));
                } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
            }, (b, p) -> click(b, p, new ItemStack(Items.BOWL, 2)), o -> {
                int[] n = count((Bot) o[0], (BlockPos) o[1], it("farmersdelight:beef_stew"));
                return need(lv > 0 ? n[0] == 1 && n[1] == 0 : n[0] == 0 && n[1] == 1, "舀 1 碗：有標記 " + n[0] + "、沒標記 " + n[1]);
            });
            String[][] feasts = {{"farmersdelight:roast_chicken_block", "farmersdelight:roast_chicken"}, {"farmersdelight:stuffed_pumpkin_block", "farmersdelight:stuffed_pumpkin"},
                    {"farmersdelight:honey_glazed_ham_block", "farmersdelight:honey_glazed_ham"}, {"farmersdelight:shepherds_pie_block", "farmersdelight:shepherds_pie"}};
            for (String[] f : feasts) run("大餐盛一份 " + f[1], 0, 40, (b, p) -> click(b, p.below(), made(f[0], 1)), (b, p) -> click(b, p, new ItemStack(Items.BOWL, 2)), o -> {
                int[] n = count((Bot) o[0], (BlockPos) o[1], it(f[1]));
                return need(n[0] == 1 && n[1] == 0, "廚師做的大餐盛出來：有標記 " + n[0] + "、沒標記 " + n[1] + "，方塊 " + level.getBlockState((BlockPos) o[1]));
            });
            run("派切片", 0, 40, (b, p) -> click(b, p.below(), made("farmersdelight:apple_pie", 1)), (b, p) -> click(b, p, new ItemStack(it("farmersdelight:iron_knife"))), o -> {
                int[] n = count((Bot) o[0], (BlockPos) o[1], it("farmersdelight:apple_pie_slice"));
                return need(n[0] == 1 && n[1] == 0, "有標記 " + n[0] + "、沒標記 " + n[1]);
            });
            run("派直接吃一口", 0, 40, (b, p) -> click(b, p.below(), made("farmersdelight:apple_pie", 1)), (b, p) -> click(b, p, ItemStack.EMPTY), o -> need(haste((Bot) o[0]) == 1, "藥效 " + haste((Bot) o[0])));
            run("派吃最後一口", 0, 40, (b, p) -> {
                click(b, p.below(), made("farmersdelight:apple_pie", 1));
                var st = level.getBlockState(p);
                for (var pr : st.getProperties()) if (pr.getName().equals("bites")) level.setBlock(p, st.setValue((net.minecraft.world.level.block.state.properties.IntegerProperty) pr, 3), 3);
            }, (b, p) -> click(b, p, ItemStack.EMPTY), o -> need(haste((Bot) o[0]) == 1, "藥效 " + haste((Bot) o[0]) + "，剩下 " + level.getBlockState((BlockPos) o[1])));
            run("平底鍋煎蛋", 50, 1000, (b, p) -> {
                level.setBlock(p.below(), Blocks.MAGMA_BLOCK.defaultBlockState(), 3);
                level.setBlock(p, bl("farmersdelight:skillet").defaultBlockState(), 3);
            }, (b, p) -> click(b, p, new ItemStack(Items.EGG, 1)), o -> {
                int[] n = count((Bot) o[0], (BlockPos) o[1], it("farmersdelight:fried_egg"));
                return need(n[0] + n[1] == 1 && n[0] == (LifeService.chefDishes(level).contains(it("farmersdelight:fried_egg")) ? 1 : 0), "有標記 " + n[0] + "、沒標記 " + n[1] + "，算料理=" + LifeService.chefDishes(level).contains(it("farmersdelight:fried_egg")));
            });
        });
        BATCHES.add(() -> { // 每一種放在地上的料理：吃一口有藥效、打掉重撿標記還在
            for (Item i : LifeService.chefDishes(level)) if (i instanceof BlockItem) {
                String id = BuiltInRegistries.ITEM.getKey(i).toString();
                run("放下再打掉 " + id, 0, 40, (b, p) -> { b.p.setShiftKeyDown(true); click(b, p.below(), made(id, 1)); b.p.setShiftKeyDown(false); }, (b, p) -> {
                    b.p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    if (level.getBlockState(p).isAir()) throw new IllegalStateException("放不下去");
                    b.p.gameMode.destroyBlock(p);
                }, o -> { int[] n = count((Bot) o[0], (BlockPos) o[1], i); return need(n[1] == 0, "有標記 " + n[0] + "、沒標記 " + n[1]); });
            }
        });
        BATCHES.add(() -> {
            for (Item i : LifeService.chefDishes(level)) if (i instanceof BlockItem) {
                String id = BuiltInRegistries.ITEM.getKey(i).toString();
                run("放下吃一口 " + id, 0, 50, (b, p) -> { b.p.setShiftKeyDown(true); click(b, p.below(), made(id, 1)); b.p.setShiftKeyDown(false); }, (b, p) -> {
                    if (level.getBlockState(p).isAir()) throw new IllegalStateException("放不下去");
                    food = b.p.getFoodData().getFoodLevel();
                    click(b, p, ItemStack.EMPTY);
                }, o -> {
                    Bot b = (Bot) o[0];
                    int[] n = count(b, (BlockPos) o[1], i);
                    boolean ate = b.p.getFoodData().getFoodLevel() > 6;
                    return need(n[1] == 0 && (!ate || haste(b) == 1), (ate ? "有吃到" : "沒吃到") + "，藥效 " + haste(b) + "，拿回：有標記 " + n[0] + "、沒標記 " + n[1]);
                });
            }
        });
    }

    private static void more() {
        // 佔多格的料理：點旁邊那格吃也要有藥效
        for (Item i : LifeService.chefDishes(level)) if (i instanceof BlockItem bi && bi.getBlock().getClass().getSimpleName().matches("FoodBite(OneByTwo|ThreeByThree)Block")) {
            String id = BuiltInRegistries.ITEM.getKey(i).toString();
            run("吃旁邊那格 " + id, 0, 50, (b, p) -> {
                for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 0, 1))) { level.setBlock(q, Blocks.AIR.defaultBlockState(), 3); level.setBlock(q.below(), Blocks.STONE.defaultBlockState(), 3); }
                b.p.teleportTo(p.getX() - 2.5, p.getY(), p.getZ() + 0.5);
                b.p.setShiftKeyDown(true); click(b, p.below(), made(id, 1)); b.p.setShiftKeyDown(false);
            }, (b, p) -> {
                BlockPos side = null;
                for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 0, 1))) if (!q.equals(p) && level.getBlockState(q).is(bi.getBlock())) side = q.immutable();
                if (side == null) throw new IllegalStateException("沒有第二格");
                click(b, side, ItemStack.EMPTY);
            }, o -> need(haste((Bot) o[0]) == 1, "吃完飽食 " + ((Bot) o[0]).p.getFoodData().getFoodLevel() + "，藥效 " + haste((Bot) o[0])));
        }
        // 疊放：同一位廚師的可以疊，沒標記的疊上去就整疊不算
        for (boolean same : new boolean[] {true, false}) run("疊放 " + (same ? "同一位廚師" : "疊沒標記的"), 0, 60, (b, p) -> {
            put(b, p, made("kaleidoscope_cookery:candied_apple_skewer", 1));
        }, (b, p) -> click(b, p, same ? made("kaleidoscope_cookery:candied_apple_skewer", 1) : new ItemStack(it("kaleidoscope_cookery:candied_apple_skewer"))), o -> {
            ChefMark m = com.mmorpgcore.data.PlacedDishes.of(level).get((BlockPos) o[1]);
            return need(!level.getBlockState((BlockPos) o[1]).isAir() && same == (m != null), "方塊 " + level.getBlockState((BlockPos) o[1]) + "，標記 " + m);
        });
        // 沒標記的料理拿回來，不能平白多出標記
        run("拿回沒標記的茶", 50, 40, (b, p) -> put(b, p, new ItemStack(it("kaleidoscope_cookery:oolong"))), (b, p) -> click(b, p, ItemStack.EMPTY), o -> {
            int[] n = count((Bot) o[0], (BlockPos) o[1], it("kaleidoscope_cookery:oolong"));
            return need(n[0] == 0 && n[1] == 1, "有標記 " + n[0] + "、沒標記 " + n[1]);
        });
        // 身上原本就有沒標記的，拿回有標記的一杯，只能多一個標記
        run("拿回一杯不影響身上的", 0, 40, (b, p) -> { put(b, p, made("kaleidoscope_cookery:oolong", 1)); b.p.getInventory().setItem(20, new ItemStack(it("kaleidoscope_cookery:oolong"), 4)); }, (b, p) -> click(b, p, ItemStack.EMPTY), o -> {
            int[] n = count((Bot) o[0], (BlockPos) o[1], it("kaleidoscope_cookery:oolong"));
            return need(n[0] == 1 && n[1] == 4, "有標記 " + n[0] + "、沒標記 " + n[1]);
        });
    }

    private static void put(Bot b, BlockPos p, ItemStack s) { b.p.setShiftKeyDown(true); click(b, p.below(), s); b.p.setShiftKeyDown(false); }

    private static int food;
}
