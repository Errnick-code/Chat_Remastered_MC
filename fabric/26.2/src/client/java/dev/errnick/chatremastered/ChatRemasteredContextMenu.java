package dev.errnick.chatremastered;

import dev.errnick.chatremastered.client.ui.CrMenuRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public class ChatRemasteredContextMenu extends Screen {

    public static final class MenuItem {
        private final String label;
        private final String icon;
        private final Runnable action;

        public MenuItem(String label, String icon, Runnable action) {
            this.label = label;
            this.icon = icon;
            this.action = action;
        }

        public MenuItem(String label, Runnable action) {
            this(label, "", action);
        }

        public String getLabel() {
            return label;
        }

        public String getIcon() {
            return icon;
        }

        public Runnable getAction() {
            return action;
        }
    }

    private final List<MenuItem> items;
    private final int anchorX;
    private final int anchorY;
    private final Screen parent;

    private int menuX;
    private int menuY;
    private int menuW;
    private int menuH;
    private long openTime;
    private final float[] itemAnim;
    private final String[] labels;
    private final String[] icons;
    private final int[] colors;

    public ChatRemasteredContextMenu(List<MenuItem> items, int anchorX, int anchorY, Screen parent) {
        super(Component.empty());
        this.items = items;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.parent = parent;
        this.itemAnim = new float[items.size()];
        this.labels = new String[items.size()];
        this.icons = new String[items.size()];
        this.colors = new int[items.size()];
        for (int i = 0; i < items.size(); i++) {
            MenuItem item = items.get(i);
            labels[i] = item.getLabel();
            icons[i] = item.getIcon();
            colors[i] = 0;
        }
    }

    public static ChatRemasteredContextMenu forImage(String imageId, int ax, int ay, Screen parent) {
        return new ChatRemasteredContextMenu(
                List.of(
                        new MenuItem(ChatRemasteredConfig.tr("chat-remastered.ctx_save_as"), "💾", () ->
                                ChatRemasteredClient.saveImageAs(imageId)),
                        new MenuItem(ChatRemasteredConfig.tr("chat-remastered.ctx_copy_id"), "📋", () -> {
                            Minecraft mc = Minecraft.getInstance();
                            mc.keyboardHandler.setClipboard(imageId);
                            mc.gui.hud.getChat().addClientSystemMessage(
                                    Component.literal("§8[Chat Remastered] §7" + ChatRemasteredConfig.tr("chat-remastered.id_copied", imageId, imageId))
                            );
                        })
                ), ax, ay, parent
        );
    }

    public static ChatRemasteredContextMenu forMessage(String text, int ax, int ay, Screen parent) {
        return new ChatRemasteredContextMenu(
                List.of(
                        new MenuItem(ChatRemasteredConfig.tr("chat-remastered.ctx_copy_message"), "📋", () ->
                                Minecraft.getInstance().keyboardHandler.setClipboard(text))
                ), ax, ay, parent
        );
    }

    @Override
    protected void init() {
        openTime = net.minecraft.util.Util.getMillis();
        menuW = CrMenuRenderer.width(font, labels);
        menuH = CrMenuRenderer.height(items.size());
        menuX = Math.min(anchorX, width - menuW - 8);
        menuY = Math.min(anchorY, height - menuH - 8);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        CrMenuRenderer.render(graphics, font, mouseX, mouseY,
                menuX, menuY, menuW, openTime, labels, icons, colors, itemAnim);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        int mouseX = (int) event.x();
        int mouseY = (int) event.y();
        boolean inside = mouseX >= menuX && mouseX <= menuX + menuW
                && mouseY >= menuY && mouseY <= menuY + menuH;
        if (!inside) {
            minecraft.gui.setScreen(parent);
            return true;
        }
        for (int i = 0; i < items.size(); i++) {
            int iy = CrMenuRenderer.itemY(menuY, i);
            if (mouseX >= menuX + 1 && mouseX < menuX + menuW - 1
                    && mouseY >= iy && mouseY < iy + CrMenuRenderer.ITEM_H) {
                items.get(i).getAction().run();
                minecraft.gui.setScreen(parent);
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            minecraft.gui.setScreen(parent);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
