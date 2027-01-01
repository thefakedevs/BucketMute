package ru.lavafrai.svocraft.voice.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import ru.lavafrai.svocraft.voice.RadioSelector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RadioWheel {
    private static final int OUTER = 56, INNER = 24;
    private static final Map<Integer, List<Span>> cache = new HashMap<>();
    private record Span(int x, int y, int width, int color) {}

    private RadioWheel() {}

    static void backdrop(GuiGraphics gui, float tick) {
        var mc = Minecraft.getInstance();
        gui.flush();
        mc.gameRenderer.processBlurEffect(tick);
        mc.getMainRenderTarget().bindWrite(false);
        gui.fill(0, 0, gui.guiWidth(), gui.guiHeight(), 0x48080810);
    }

    @SuppressWarnings("deprecation") // Batch the pixel spans in one GUI draw instead of flushing each pixel.
    static void render(GuiGraphics gui, RadioSelector control) {
        var channels = control.channels();
        int n = channels.size();
        if (n < 2) return;
        int target = control.target();
        int active = target < 0 ? channels.indexOf(control.selected()) : target;
        var spans = cache.computeIfAbsent(n * 256 + active, key -> ring(n, active));
        var title = VoiceHud.title(channels.get(active));
        var mc = Minecraft.getInstance();
        var window = mc.getWindow();
        // Keep the wheel close to half the viewport height. One dot always occupies a whole
        // number of framebuffer pixels, even when the GUI uses another scale.
        int unit = Math.max(1, Math.round(Math.min(window.getHeight(), window.getWidth()) / 199f));
        int line = Math.max(1, Math.round(unit * .62f));
        int text = Math.max(1, Math.min(Math.round(unit * .8f),
                (INNER * 2 - 6) * unit / (mc.font.width(title) + 6)));
        var pose = gui.pose();
        pose.pushPose();
        float pixel = (float) (1 / window.getGuiScale());
        pose.scale(pixel, pixel, 1);
        pose.translate(window.getWidth() / 2, window.getHeight() / 2, 0);
        pose.pushPose();
        pose.scale(unit, unit, 1);
        gui.drawManaged(() -> {
            for (Span s : spans) gui.fill(s.x, s.y, s.x + s.width, s.y + 1, s.color);
        });
        for (int i = 0; i < n; ++i) {
            double a = Math.PI + 2 * Math.PI * i / n;
            int x = (int) Math.round(40 * Math.cos(a));
            int y = (int) Math.round(40 * Math.sin(a));
            gui.blitSprite(VoiceHud.sprite(channels.get(i)), x - 8, y - 8, 16, 16);
        }
        pose.popPose();
        pose.pushPose();
        pose.scale(line, line, 1);
        gui.drawManaged(() -> arrow(gui, control.angle(), Math.round(28f * unit / line)));
        pose.popPose();
        pose.scale(text, text, 1);
        VoiceHud.caption(gui, title, 0, -10);
        pose.popPose();
    }

    private static int sector(int n, int x, int y) {
        double dx = x + .5, dy = y + .5;
        double r2 = dx * dx + dy * dy;
        if (r2 < INNER * INNER || r2 > OUTER * OUTER) return -1;
        if (n == 2) return Math.abs(dx) < 1 ? -1 : dx < 0 ? 0 : 1;
        double index = (Math.atan2(dy, dx) - Math.PI) * n / (2 * Math.PI);
        int nearest = (int) Math.round(index);
        return (.5 - Math.abs(index - nearest)) * Math.sqrt(r2) * 2 * Math.PI / n < 1
                ? -1 : Math.floorMod(nearest, n);
    }

    private static int pixel(int n, int active, int x, int y) {
        int i = sector(n, x, y);
        if (i < 0) return 0;
        boolean on = i == active;
        for (int b = 1; b <= 3; b++) {
            boolean lit = sector(n, x - b, y) != i || sector(n, x, y - b) != i;
            if (!lit && sector(n, x + b, y) == i && sector(n, x, y + b) == i) continue;
            if (b == 1) return 0xFF101014;
            if (b == 2) return on ? 0xFFF7F7F7 : 0xFF6D6F75;
            return lit ? (on ? 0xFFD8D8DC : 0xFF41454C) : (on ? 0xFF56565D : 0xFF27272C);
        }
        return on ? 0xF0808086 : 0xD118191E;
    }

    private static List<Span> ring(int n, int active) {
        var result = new ArrayList<Span>();
        for (int y = -OUTER; y < OUTER; y++) {
            int start = -OUTER, last = 0;
            for (int x = -OUTER; x <= OUTER; x++) {
                int color = pixel(n, active, x, y);
                if (color == last) continue;
                if (last != 0) result.add(new Span(start, y, x - start, last));
                start = x;
                last = color;
            }
        }
        return result;
    }

    private static void arrow(GuiGraphics gui, double angle, int length) {
        if (Double.isFinite(angle)) {
            double dx = Math.cos(angle), dy = Math.sin(angle);
            for (int r = 1; r >= 0; --r) {
                int color = r == 1 ? 0xFF141418 : 0xFFFFFFFF;
                for (int i = 0; i <= length; i++) {
                    int px = (int) Math.round(i * dx), py = (int) Math.round(i * dy);
                    gui.fill(px - r, py - r, px + r + 1, py + r + 1, color);
                }
                // Rasterize the rotated triangle on the destination grid to avoid pinholes on diagonals.
                int tipX = (int) Math.round(length * dx), tipY = (int) Math.round(length * dy);
                for (int py = tipY - 7; py <= tipY + 7; ++py) {
                    for (int px = tipX - 7; px <= tipX + 7; ++px) {
                        double back = (tipX - px) * dx + (tipY - py) * dy;
                        double side = (tipX - px) * dy - (tipY - py) * dx;
                        if (back < 0 || back > 6.5 || Math.abs(side) > back * .5 + .3) continue;
                        gui.fill(px - r, py - r, px + r + 1, py + r + 1, color);
                    }
                }
            }
        }
        gui.fill(-2, -2, 3, 3, 0xFF16161B);
        gui.fill(-1, -1, 2, 2, 0xFFFFFFFF);
    }
}
