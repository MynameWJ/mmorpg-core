package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.logic.BossBoard;
import com.mmorpgcore.logic.CombatXp;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** 組隊、友傷與多人擊殺經驗的事件。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class PartyEventHandlers {
    private PartyEventHandlers() {}

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) { PartyService.tick(event.getServer()); }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PartyService.sync(p);
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) { BossBoard.clear(); }

    /** 按 Tab 的玩家列表前面加上等級與主職，職業顏色和 O 面板相同。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onTabName(PlayerEvent.TabListNameFormat event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !com.mmorpgcore.config.RpgSetting.get().tabLevel()) return;
        var name = event.getDisplayName() != null ? event.getDisplayName()
                : net.minecraft.world.scores.PlayerTeam.formatNameForTeam(p.getTeam(), p.getName());
        var data = RpgService.data(p);
        var text = net.minecraft.network.chat.Component.literal("§6Lv." + data.getLevel() + "§r ");
        String cls = data.getPlayerClass();
        if (!com.mmorpgcore.util.RpgRules.NONE.equals(cls)) {
            text.append(net.minecraft.network.chat.Component.translatableWithFallback("mmorpgcore.word." + com.mmorpgcore.config.RpgSetting.get().className(cls), com.mmorpgcore.config.RpgSetting.get().className(cls)).append(" ").withColor(com.mmorpgcore.util.RpgRules.classColor(cls)));
        }
        event.setDisplayName(text.append(name));
    }

    /** 友傷關閉時隊友 (和他的女僕、寵物) 打不到彼此：近戰、箭、子彈、法術、爆炸都算。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTeamHit(LivingIncomingDamageEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (attacker != null && PartyService.protects(attacker, event.getEntity())) event.setCanceled(true);
    }

    /** 爆炸 (火箭筒、榴彈、TNT、法術) 直接略過隊友，連炸飛都不會。 */
    @SubscribeEvent
    public static void onExplode(ExplosionEvent.Detonate event) {
        Entity owner = event.getExplosion().getIndirectSourceEntity();
        if (owner != null) event.getAffectedEntities().removeIf(e -> PartyService.protects(owner, e));
    }

    /** 記錄每個人打了多少，超過剩餘血量的部分不算。這時還沒扣血。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent.Pre event) {
        Entity attacker = event.getSource().getEntity();
        if (event.getEntity() instanceof Player || attacker == event.getEntity() || !counts(attacker)) return;
        CombatXp.record(event.getEntity(), attacker, Math.min(event.getNewDamage(), event.getEntity().getHealth()));
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide() || !counts(event.getSource().getEntity())) return;
        CombatXp.distribute(event.getEntity(), event.getSource().getEntity());
    }

    private static boolean counts(Entity e) {
        return e instanceof ServerPlayer p ? RpgService.isRealPlayer(p) : e != null && MaidService.data(e) != null;
    }
}
