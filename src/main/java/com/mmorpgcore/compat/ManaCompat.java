package com.mmorpgcore.compat;

import com.mmorpgcore.util.ModCompat;
import com.mojang.logging.LogUtils;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;

/** 回魔的安全入口：鐵魔法與新生魔藝各自處理，哪一個不相容只停用那一個。 */
public final class ManaCompat {
    private ManaCompat() {}

    private static final Set<String> BROKEN = new HashSet<>();

    /** share = 最大魔力的比例。 */
    public static void restore(ServerPlayer p, double share) {
        run(ModCompat.IRONS_SPELLBOOKS, () -> SpellCompat.addMana(p, share));
        run(ModCompat.ARS_NOUVEAU, () -> ArsCompat.addMana(p, share));
    }

    /** 掛上各魔法模組的補血事件。 */
    public static void init() {
        run(ModCompat.IRONS_SPELLBOOKS, () -> SpellCompat.init());
        run(ModCompat.ARS_NOUVEAU, () -> ArsCompat.init());
    }

    private static void run(String mod, Runnable action) {
        if (!ModCompat.isLoaded(mod) || BROKEN.contains(mod)) return;
        try {
            action.run();
        } catch (LinkageError e) {
            BROKEN.add(mod);
            LogUtils.getLogger().error("[MMORPG Core] 這個版本的 {} 不相容，回魔與補血加成已停用", mod, e);
        }
    }
}
