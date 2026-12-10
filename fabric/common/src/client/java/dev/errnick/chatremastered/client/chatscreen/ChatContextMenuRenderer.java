package dev.errnick.chatremastered.client.chatscreen;

import dev.errnick.chatremastered.client.ui.CrMenuRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class ChatContextMenuRenderer {

    public static final int MENU_ITEM_H = CrMenuRenderer.ITEM_H;
    public static final int MENU_PAD = CrMenuRenderer.PAD;
    public static final int MENU_ANIM_MS = (int) CrMenuRenderer.ANIM_MS;

    private ChatContextMenuRenderer() {
    }

    public static void render(GuiGraphicsExtractor graphics, Minecraft mc, int mouseX, int mouseY,
                              int menuX, int menuY, int menuComputedW, long menuOpenTime,
                              String[] menuLabels, String[] menuIcons, int[] menuColors,
                              float[] menuItemAnim) {
        CrMenuRenderer.render(graphics, mc.font, mouseX, mouseY,
                menuX, menuY, menuComputedW, menuOpenTime,
                menuLabels, menuIcons, menuColors, menuItemAnim);
    }

    public static void fillClipped(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1,
                                   int color, int clipTop, int clipBot) {
        y0 = Math.max(y0, clipTop);
        y1 = Math.min(y1, clipBot);
        if (y0 >= y1 || x0 >= x1) {
            return;
        }
        g.fill(x0, y0, x1, y1, color);
    }
}
