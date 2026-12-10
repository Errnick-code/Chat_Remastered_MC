package dev.errnick.chatremastered.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

public final class CrMenuRenderer {

    public static final int ITEM_H = 18;
    public static final int PAD = 5;
    public static final int GAP = 1;
    public static final int RADIUS = 6;
    public static final int ICON_SIZE = 12;
    public static final int ICON_COL = 17;
    public static final long ANIM_MS = 90L;

    private CrMenuRenderer() {
    }

    public static int width(Font font, String[] labels) {
        int max = 0;
        for (String label : labels) {
            if (label != null) {
                max = Math.max(max, font.width(label));
            }
        }
        return max + ICON_COL + PAD * 2;
    }

    public static int height(int itemCount) {
        if (itemCount <= 0) {
            return PAD * 2;
        }
        return PAD * 2 + itemCount * ITEM_H + (itemCount - 1) * GAP;
    }

    public static int itemY(int menuY, int index) {
        return menuY + PAD + index * (ITEM_H + GAP);
    }

    public static boolean isDanger(int[] colors, int index) {
        return colors != null && index < colors.length
                && (colors[index] & 0x00FFFFFF) == 0x00FF4444;
    }

    public static void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY,
                              int menuX, int menuY, int menuW, long openTime,
                              String[] labels, String[] icons, int[] colors, float[] anim) {
        if (labels == null || labels.length == 0) {
            return;
        }
        int count = labels.length;
        long now = Util.getMillis();
        float t = Mth.clamp((now - openTime) / (float) ANIM_MS, 0f, 1f);
        float ease = CrUi.easeOutCubic(t);
        float alpha = Math.min(1f, t * 2.4f);
        int slide = Math.round((1f - ease) * 2f);

        int x = menuX;
        int y = menuY + slide;
        int h = height(count);
        CrUi.panel(g, x, y, menuW, h, RADIUS, alpha);

        int firstDanger = -1;
        for (int i = 0; i < count; i++) {
            if (isDanger(colors, i)) {
                firstDanger = i;
                break;
            }
        }
        if (firstDanger > 0) {
            CrUi.hLine(g, x + PAD + 2, x + menuW - PAD - 2,
                    itemY(y, firstDanger) - 2, CrUi.withAlpha(CrUi.SEPARATOR, alpha));
        }

        float dt = CrUi.dtSeconds();
        for (int i = 0; i < count; i++) {
            String label = labels[i];
            if (label == null) {
                continue;
            }
            int iy = itemY(y, i);
            boolean danger = isDanger(colors, i);
            boolean hovered = mouseX >= x && mouseX < x + menuW
                    && mouseY >= iy && mouseY < iy + ITEM_H;

            float current = (anim != null && i < anim.length) ? anim[i] : 0f;
            current = CrUi.approach(current, hovered ? 1f : 0f, dt, 20f);
            if (anim != null && i < anim.length) {
                anim[i] = current;
            }

            if (current > 0.01f) {
                int hoverColor = danger ? CrUi.DANGER_HOVER : CrUi.HOVER;
                CrUi.roundedRect(g, x + 3, iy, menuW - 6, ITEM_H, 4,
                        CrUi.withAlpha(hoverColor, current * alpha));
                int barColor = danger ? CrUi.DANGER : CrUi.ACCENT;
                CrUi.roundedRect(g, x + 3, iy + 4, 2, ITEM_H - 8, 1,
                        CrUi.withAlpha(barColor, current * alpha));
            }

            String icon = (icons != null && i < icons.length) ? icons[i] : "";
            int iconColor = danger ? CrUi.DANGER : CrUi.TEXT_DIM;
            if (hovered) {
                iconColor = danger ? CrUi.DANGER : 0xFFFFFFFF;
            }
            CrUi.icon(g, icon, x + PAD, iy + (ITEM_H - ICON_SIZE) / 2, ICON_SIZE,
                    CrUi.withAlpha(iconColor, alpha));

            int textColor = danger ? CrUi.DANGER : (hovered ? 0xFFFFFFFF : CrUi.TEXT);
            int textX = x + PAD + ICON_COL;
            int textY = iy + (ITEM_H - font.lineHeight) / 2 + 1;
            g.text(font, label, textX, textY, CrUi.withAlpha(textColor, alpha), true);
        }
    }
}
