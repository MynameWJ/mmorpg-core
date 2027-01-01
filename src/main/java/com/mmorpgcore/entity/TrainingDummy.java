package com.mmorpgcore.entity;

import com.mmorpgcore.client.DummyScreen;
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.item.ModItems;
import com.mmorpgcore.logic.Achievements;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.DummyPayload;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** 訓練假人：不會動也不會死，等級與裝備可以調。算傷害的方式和一般怪相同，但不給經驗、熟練度，也不算進隊伍傷害。 */
public final class TrainingDummy extends net.minecraft.world.entity.monster.Monster { // 有些飾品只對怪物有效，不算怪物的話打起來跟真的怪不一樣
    public static final String[] ARMOR = {"無", "皮革", "鐵", "鑽石", "獄髓"};
    private static final Item[][] SETS = {{Items.AIR, Items.AIR, Items.AIR, Items.AIR},
            {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS},
            {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS},
            {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS},
            {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS}};
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** 可以調的等級，跟玩家與怪物的等級上限無關。 */
    public static final int MIN_LEVEL = 1, MAX_LEVEL = 125;
    /** 停手這麼久 (tick) 就當成新的一輪。 */
    private static final int BREAK = 100;

    private static final EntityDataAccessor<Integer> LEVEL = SynchedEntityData.defineId(TrainingDummy.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> INFO = SynchedEntityData.defineId(TrainingDummy.class, EntityDataSerializers.STRING);

    private static final EntityDataAccessor<Boolean> BOSS = SynchedEntityData.defineId(TrainingDummy.class, EntityDataSerializers.BOOLEAN);

    /** 一個人的一輪攻擊。 */
    private static final class Run {
        long first, last;
        int hits;
        double total, max, one;
    }

    private final Map<UUID, Run> runs = new HashMap<>();
    private long lastHit;

    public TrainingDummy(EntityType<? extends TrainingDummy> type, Level level) {
        super(type, level);
        setNoAi(true);
        setPersistenceRequired();
        for (EquipmentSlot s : SLOTS) setDropChance(s, 0F);
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 1024).add(Attributes.KNOCKBACK_RESISTANCE, 1).add(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE, 1);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(LEVEL, 1);
        b.define(INFO, "");
        b.define(BOSS, false);
    }

    // ------------------------------------------------------------------ 等級與裝備
    public int dummyLevel() { return entityData.get(LEVEL); }
    public String info() { return entityData.get(INFO); }

    public void setDummyLevel(int level) {
        int lv = Mth.clamp(level, MIN_LEVEL, MAX_LEVEL);
        MobLevelData d = getData(ModAttachments.MOB_DATA);
        d.setLevel(lv);
        d.markInitialized();
        entityData.set(LEVEL, lv);
        reset();
    }

    /** 當成 Boss：其他模組飾品的傷害照打 Boss 的規則打折。預設是一般怪。 */
    public boolean boss() { return entityData.get(BOSS); }
    public void setBoss(boolean boss) {
        entityData.set(BOSS, boss);
        reset();
    }

    /** 目前穿哪一套 (看胸甲)。 */
    public int armor() {
        Item chest = getItemBySlot(EquipmentSlot.CHEST).getItem();
        for (int i = 1; i < SETS.length; i++) if (SETS[i][1] == chest) return i;
        return 0;
    }

    public void setArmor(int set) {
        for (int i = 0; i < 4; i++) setItemSlot(SLOTS[i], new ItemStack(SETS[Mth.clamp(set, 0, SETS.length - 1)][i]));
        reset();
    }

    public void reset() {
        runs.clear();
        entityData.set(INFO, "");
    }

    /** 收回成道具。 */
    public void pickUp(Player player) {
        ItemStack item = new ItemStack(ModItems.TRAINING_DUMMY.get());
        if (isRemoved()) return;
        discard();
        if (!player.hasInfiniteMaterials() && !player.getInventory().add(item)) player.drop(item, false);
    }

    public void handle(ServerPlayer player, DummyPayload p) {
        switch (p.action()) {
            case DummyPayload.LEVEL -> setDummyLevel(p.value());
            case DummyPayload.ARMOR -> setArmor(p.value());
            case DummyPayload.BOSS -> setBoss(p.value() != 0);
            case DummyPayload.RESET -> reset();
            case DummyPayload.PICK_UP -> pickUp(player);
            default -> { }
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || hasUse(player.getItemInHand(hand))) return InteractionResult.PASS;
        if (player.isShiftKeyDown() && player.getItemInHand(hand).isEmpty()) {
            if (!level().isClientSide) pickUp(player);
        } else if (level().isClientSide) {
            DummyScreen.open(this); // 只有客戶端會執行到
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    private static final Map<Class<?>, Boolean> USE = new java.util.concurrent.ConcurrentHashMap<>();

    /** 手上的東西自己有右鍵動作 (拔刀劍、弓、法杖…)：讓它正常發動，不要被面板攔下來。空手與一般刀劍照樣開面板。 */
    private static boolean hasUse(ItemStack stack) {
        return !stack.isEmpty() && USE.computeIfAbsent(stack.getItem().getClass(), c -> {
            try { return c.getMethod("use", Level.class, Player.class, InteractionHand.class).getDeclaringClass() != Item.class; }
            catch (NoSuchMethodException | LinkageError e) { return false; }
        });
    }

    // ------------------------------------------------------------------ 傷害統計
    /** 所有減免都算完、實際造成的傷害。 */
    public void record(Entity attacker, double amount) {
        if (!(amount > 0) || attacker == null) return;
        long now = lastHit = level().getGameTime();
        Run r = runs.get(attacker.getUUID());
        if (r == null || now - r.last > BREAK) {
            runs.put(attacker.getUUID(), r = new Run());
            r.first = now;
        }
        // 同一瞬間的算同一下：TaC 的子彈會拆成一般與穿甲兩段，霰彈有很多顆
        boolean same = r.hits > 0 && r.last == now;
        if (!same) r.hits++;
        r.one = same ? r.one + amount : amount;
        r.last = now;
        r.total += amount;
        r.max = Math.max(r.max, r.one);
        String text = String.format(Locale.ROOT, "單下 %.1f　每秒 %.1f", r.one, dps(attacker.getUUID()));
        entityData.set(INFO, text);
        if (attacker instanceof ServerPlayer p) {
            Achievements.hit(p, r.one);
            if (r.total >= 1000) Achievements.award(p, "dummy");
            RpgService.actionBar(p, String.format(Locale.ROOT, "§e%s§7　最高 %.1f　共 %.0f (%d 下)", text, r.max, r.total, r.hits));
        }
    }

    /** 每秒傷害：最後一下之後也要等一個攻擊間隔才算完整；不到 1 秒當 1 秒，免得霰彈一槍就顯示幾百。 */
    public double dps(UUID attacker) {
        Run r = runs.get(attacker);
        if (r == null) return 0;
        double ticks = r.hits > 1 ? (r.last - r.first) * (double) r.hits / (r.hits - 1) : 0;
        return r.total * 20 / Math.max(20, ticks);
    }

    public double total(UUID attacker) { return runs.containsKey(attacker) ? runs.get(attacker).total : 0; }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && !info().isEmpty() && level().getGameTime() - lastHit > 300) reset(); // 停手 15 秒後收起
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL) || source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD)) { // /kill、掉進虛空。其他模組的真實傷害照樣當作被打
            if (!level().isClientSide) discard();
            return true;
        }
        return super.hurt(source, amount);
    }

    /** 客戶端：被打時搖一搖，不要整隻閃紅光。 */
    private int wobbleAt = -100;

    @Override
    public void handleDamageEvent(DamageSource source) {
        super.handleDamageEvent(source);
        hurtTime = 0;
        wobbleAt = tickCount;
    }

    /** 目前歪幾度。 */
    public float wobble(float partial) {
        float t = tickCount + partial - wobbleAt;
        return t >= 12 ? 0 : Mth.sin(t * 1.3F) * 9 * (1 - t / 12);
    }

    /** 永遠滿血：傷害流程照走，只是不扣血。 */
    @Override
    public void setHealth(float health) { super.setHealth(getMaxHealth()); }

    @Override
    public void die(DamageSource source) { }

    @Override
    public boolean isPreventingPlayerRest(Player player) { return false; } // 放在床邊照樣能睡

    // ------------------------------------------------------------------ 不會動
    @Override
    public void knockback(double strength, double x, double z) { }
    @Override
    public void push(double x, double y, double z) { }
    @Override
    public boolean isPushable() { return false; }
    @Override
    protected void doPush(Entity e) { }
    @Override
    public boolean canBeLeashed() { return false; }
    @Override
    public boolean removeWhenFarAway(double distance) { return false; }
    @Override
    protected boolean shouldDespawnInPeaceful() { return false; }
    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.ARMOR_STAND_HIT; }
    @Override
    public ItemStack getPickResult() { return new ItemStack(ModItems.TRAINING_DUMMY.get()); }
    @Override
    public Component getDisplayName() { return Component.literal("§7[§eLv." + dummyLevel() + (boss() ? " §cBoss" : "") + "§7] §f").append(super.getDisplayName()); }
    @Override
    public boolean shouldShowName() { return true; }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("DummyBoss", boss());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(BOSS, tag.getBoolean("DummyBoss"));
        if (hasData(ModAttachments.MOB_DATA)) entityData.set(LEVEL, getData(ModAttachments.MOB_DATA).getLevel());
    }

}
