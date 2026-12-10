package dev.errnick.chatremastered.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;

public final class CrUi {

    private CrUi() {
    }

    public static final int BG_TOP = 0xF2171A20;
    public static final int BG_BOTTOM = 0xF20C0E12;
    public static final int BORDER = 0x1FFFFFFF;
    public static final int SEPARATOR = 0x1AFFFFFF;
    public static final int TEXT = 0xFFE7E9EF;
    public static final int TEXT_DIM = 0xFF9AA1AD;
    public static final int HOVER = 0x14FFFFFF;
    public static final int ACCENT = 0xFFB39DDB;
    public static final int DANGER = 0xFFFF6B6B;
    public static final int DANGER_HOVER = 0x1FFF6B6B;

    public static float dtSeconds() {
        float ticks = Minecraft.getInstance().getDeltaTracker().getRealtimeDeltaTicks();
        return Math.max(0.001f, Math.min(0.1f, ticks / 20f));
    }

    public static float approach(float current, float target, float dt, float speed) {
        float k = 1f - (float) Math.exp(-speed * dt);
        return current + (target - current) * k;
    }

    public static float easeOutCubic(float t) {
        float inv = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - inv * inv * inv;
    }

    public static int withAlpha(int color, float factor) {
        int alpha = (color >>> 24) & 0xFF;
        int result = Math.max(0, Math.min(255, Math.round(alpha * factor)));
        return (result << 24) | (color & 0x00FFFFFF);
    }

    public static int lerpColor(int from, int to, float t) {
        float f = Math.max(0f, Math.min(1f, t));
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * f);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * f);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * f);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int rowInset(int row, int height, int radius) {
        if (radius <= 0) {
            return 0;
        }
        if (row < radius) {
            double dy = radius - row - 0.5;
            return radius - (int) Math.round(Math.sqrt((double) radius * radius - dy * dy));
        }
        if (row >= height - radius) {
            double dy = row - (height - radius) + 0.5;
            return radius - (int) Math.round(Math.sqrt((double) radius * radius - dy * dy));
        }
        return 0;
    }

    public static void roundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int r = Math.min(radius, Math.min(w / 2, h / 2));
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        for (int i = 0; i < h; i++) {
            int inset = rowInset(i, h, r);
            if (inset * 2 >= w) {
                continue;
            }
            g.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
        }
    }

    public static void roundedRectGradient(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                           int radius, int top, int bottom) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int r = Math.min(radius, Math.min(w / 2, h / 2));
        for (int i = 0; i < h; i++) {
            int inset = rowInset(i, h, r);
            if (inset * 2 >= w) {
                continue;
            }
            int color = lerpColor(top, bottom, (i + 0.5f) / h);
            g.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
        }
    }

    public static void roundedOutline(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                      int radius, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int r = Math.min(radius, Math.min(w / 2, h / 2));
        for (int i = 0; i < h; i++) {
            int outer = rowInset(i, h, r);
            int innerY = i - 1;
            if (innerY < 0 || innerY >= h - 2) {
                g.fill(x + outer, y + i, x + w - outer, y + i + 1, color);
                continue;
            }
            int inner = rowInset(innerY, h - 2, Math.max(0, r - 1));
            int leftEnd = x + 1 + inner;
            int rightStart = x + w - 1 - inner;
            if (leftEnd > x + outer) {
                g.fill(x + outer, y + i, leftEnd, y + i + 1, color);
            }
            if (x + w - outer > rightStart) {
                g.fill(rightStart, y + i, x + w - outer, y + i + 1, color);
            }
        }
    }

    public static void shadow(GuiGraphicsExtractor g, int x, int y, int w, int h,
                              int radius, int spread, int alpha) {
        for (int i = spread; i >= 1; i--) {
            int a = Math.max(2, alpha / (i + 1));
            roundedRect(g, x - i, y + 1, w + i * 2, h + i * 2, radius + i, a << 24);
        }
    }

    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h,
                             int radius, float alpha) {
        shadow(g, x, y, w, h, radius, 3, Math.round(14 * alpha));
        roundedRect(g, x - 1, y - 1, w + 2, h + 2, radius + 1, withAlpha(BORDER, alpha));
        roundedRectGradient(g, x, y, w, h, radius, withAlpha(BG_TOP, alpha), withAlpha(BG_BOTTOM, alpha));
    }

    public static void hLine(GuiGraphicsExtractor g, int x0, int x1, int y, int color) {
        if (x1 > x0) {
            g.fill(x0, y, x1, y + 1, color);
        }
    }

    public static void icon(GuiGraphicsExtractor g, String legacy, int x, int y, int size, int tint) {
        if (legacy == null || legacy.isEmpty()) {
            return;
        }
        icon(g, CrIcon.fromLegacy(legacy), x, y, size, tint);
    }

    public static void icon(GuiGraphicsExtractor g, CrIcon icon, int x, int y, int size, int tint) {
        if (icon != null && icon.available()) {
            g.blit(RenderPipelines.GUI_TEXTURED, icon.texture(), x, y, 0f, 0f,
                    size, size, size, size, tint);
            return;
        }
        if (size <= 0) {
            return;
        }

        g.fill(x, y, x + size, y + size, 0xFF2A2440);
        g.fill(x, y, x + size, y + 1, 0xFF443B66);
        g.fill(x, y + size - 1, x + size, y + size, 0xFF443B66);
        g.fill(x, y, x + 1, y + size, 0xFF443B66);
        g.fill(x + size - 1, y, x + size, y + size, 0xFF443B66);
    }
}
