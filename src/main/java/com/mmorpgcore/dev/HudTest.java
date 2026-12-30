package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.AutoTest.*;

import com.mmorpgcore.client.HudEditScreen;
import com.mmorpgcore.client.HudProbe;
import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.network.PartyPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 調整畫面位置：用真正的滑鼠事件拖動、改大小、取消、確定、還原。 */
final class HudTest {
    private HudTest() {}

    private static PartyPayload before;
    private static double[] was;

    private static HudEditScreen edit() { return (HudEditScreen) mc().screen; }

    private static void drag(double fx, double fy, double tx, double ty) {
        edit().mouseClicked(fx, fy, 0);
        for (int i = 1; i <= 5; i++) edit().mouseDragged(fx + (tx - fx) * i / 5, fy + (ty - fy) * i / 5, 0, 0, 0);
        edit().mouseReleased(tx, ty, 0);
    }

    private static void click(int button) { double[] b = edit().buttonAt(button); edit().mouseClicked(b[0], b[1], 0); }

    private static void open() {
        mc().setScreen(new RpgStatusScreen());
    }

    private static boolean near(double a, double b, double by) { return Math.abs(a - b) <= by; }

    static void steps() {
        step(5, () -> {
            before = PartyPayload.current;
            List<PartyPayload.Member> l = new ArrayList<>();
            for (int i = 0; i < 2; i++) l.add(new PartyPayload.Member(new UUID(7, i), "Mate" + i, i == 0 ? "PRIEST" : "WARRIOR", 18, 0.8F - i * 0.6F, 40, 0, 0, PartyPayload.NEAR));
            PartyPayload.current = new PartyPayload(l, "", false, 0, 0F, PartyPayload.Boss.NONE);
            HudProbe.reset();
            mc().setScreen(null);
        });
        step(10, () -> { shot("hud_1_default"); open(); });
        step(10, () -> { shot("hud_2_button"); check("O 面板有調整畫面位置", mc().screen instanceof RpgStatusScreen r && r.press("hud_edit") && mc().screen instanceof HudEditScreen, ""); });
        step(5, () -> { shot("hud_3_edit"); was = edit().box(1); drag(20, 12, mc().screen.width - 60, 40); });
        step(5, () -> {
            double[] a = edit().box(0), b = edit().box(1);
            check("拖動個人到右上，組隊留在原地", near(a[0] + a[2], mc().screen.width, 1) && near(a[1], 32, 1.5) && near(b[0], was[0], 1) && near(b[1], was[1], 1), a[0] + "," + a[1] + " / " + b[0] + "," + b[1]);
            drag(b[0] + 5, b[1] + 5, b[0] + 5, mc().screen.height + 500); // 拖出畫面也只會貼邊
            b = edit().box(1);
            check("組隊拖到底，不會跑出畫面", near(b[1] + b[3], mc().screen.height, 1), "" + b[1]);
            drag(b[0] + b[2] - 2, b[1] + b[3] - 2, b[0] + b[2] * 0.75 - 2, b[1] + b[3] * 0.75 - 2);
            double[] c = edit().box(1);
            check("拖右下角縮小，左上角不動", near(c[2] / b[2], 0.75, 0.02) && near(c[0], b[0], 1) && near(c[1], b[1], 1), "" + c[2] / b[2]);
            double[] s = edit().box(0);
            for (int i = 0; i < 6; i++) edit().mouseScrolled(s[0] + 9, s[1] + 9, 0, 1);
            double[] t = edit().box(0);
            check("滾輪放大到 130%，還在畫面內", near(t[2] / s[2], 1.3, 0.01) && t[0] + t[2] <= mc().screen.width + 1, "" + t[2] / s[2]);
        });
        step(5, () -> { shot("hud_4_moved"); click(1); });
        step(3, () -> {
            check("取消：回到面板，不會存", mc().screen instanceof RpgStatusScreen && HudProbe.isDefault(), HudProbe.state());
            mc().setScreen(new HudEditScreen(mc().screen));
        });
        step(3, () -> {
            drag(20, 12, mc().screen.width - 60, 40);
            double[] b = edit().box(1);
            drag(b[0] + 5, b[1] + 5, b[0] + 5, mc().screen.height + 500);
            b = edit().box(1);
            edit().mouseScrolled(b[0] + 9, b[1] + 9, 0, -1);
            click(2);
        });
        step(3, () -> {
            String saved = HudProbe.state();
            check("確定：有存檔", mc().screen instanceof RpgStatusScreen && !HudProbe.isDefault(), saved);
            HudProbe.reload();
            check("重開遊戲後位置還在", HudProbe.state().equals(saved), HudProbe.state());
            mc().setScreen(null);
        });
        step(10, () -> { shot("hud_5_result"); mc().setScreen(new HudEditScreen(null)); });
        step(3, () -> { click(0); click(2); });
        step(3, () -> {
            check("還原預設", HudProbe.isDefault() && mc().screen == null, HudProbe.state());
            PartyPayload.current = before;
            open();
        });
    }
}
