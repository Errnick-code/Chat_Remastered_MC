package dev.errnick.chatremastered;

import com.mojang.blaze3d.platform.NativeImage;
import dev.errnick.chatremastered.client.ClientImageUtils;
import dev.errnick.chatremastered.client.ScreenshotMetadataWriter;
import dev.errnick.chatremastered.client.ui.CrIcon;
import dev.errnick.chatremastered.client.ui.CrMenuRenderer;
import dev.errnick.chatremastered.client.ui.CrUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.Util;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ScreenshotsPanel {

    private static final int PANEL_W = 260;
    private static final int PADDING = 8;
    private static final int HEADER_H = 20;
    private static final int CLOSE_SIZE = 14;
    private static final int GAP = 8;
    private static final int CAPTION_H = 12;
    private static final int CARD_PAD = 3;
    private static final int CAPTION_GAP = 2;
    private static final int CAPTION_LINE_H = 9;
    private static final int CARD_BG = 0xFF1B1E25;
    private static final int CARD_BG_HOVER = 0xFF242936;
    private static final int CARD_BORDER = 0x1AFFFFFF;
    private static final int SCROLLBAR_W = 4;

    private static final int FOLDER_BAR_H = 20;
    private static final int FOLDER_BTN_SIZE = 20;
    private static final int FOLDER_BTN_GAP = 4;

    private static final ExecutorService IO_POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Chat Remastered-ScreenshotsPanel");
        t.setDaemon(true);
        return t;
    });

    private static final ResourceLocation SCREENSHOTS_TEX =
            ResourceLocation.fromNamespaceAndPath("chat-remastered", "textures/gui/screenshots.png");
    private static final ResourceLocation SCREENSHOTS_ACTIVE_TEX =
            ResourceLocation.fromNamespaceAndPath("chat-remastered", "textures/gui/screenshots_active.png");
    private static final ResourceLocation FOLDER_TEX =
            ResourceLocation.fromNamespaceAndPath("chat-remastered", "textures/gui/folder.png");
    private static final ResourceLocation FOLDER_ACTIVE_TEX =
            ResourceLocation.fromNamespaceAndPath("chat-remastered", "textures/gui/folder_active.png");
    private static final ResourceLocation ADD_TEX =
            ResourceLocation.fromNamespaceAndPath("chat-remastered", "textures/gui/add.png");
    private static final ResourceLocation ADD_ACTIVE_TEX =
            ResourceLocation.fromNamespaceAndPath("chat-remastered", "textures/gui/add_active.png");

    private static final class Entry {
        final File file;
        final long lastModified;
        volatile String caption;
        volatile boolean metaLoaded = false;
        volatile boolean metaLoading = false;

        volatile ResourceLocation textureId = null;
        volatile int texW, texH;
        volatile boolean loading = false;
        volatile boolean loadFailed = false;

        Entry(File file) {
            this.file = file;
            this.lastModified = file.lastModified();
        }
    }

    private boolean open = false;
    private float openAnim = 0f;
    private List<Entry> entries = new ArrayList<>();
    private boolean scanned = false;
    private boolean scanning = false;

    private int activeFolderIndex = 0;

    private int scrollY = 0;
    private boolean draggingScrollbar = false;
    private boolean draggingContent = false;
    private double dragLastY = 0.0;

    private int folderBarScrollX = 0;
    private boolean draggingFolderBar = false;
    private double dragLastX = 0.0;

    private AtomicBoolean scanCancel = new AtomicBoolean(false);
    private volatile boolean folderDialogOpen = false;
    private volatile java.util.List<Entry> cr$visibleEntries = java.util.Collections.emptyList();
    private final java.util.concurrent.atomic.AtomicBoolean cr$loaderStarted = new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile int cr$loadGen = 0;

    public boolean isOpen() {
        return open || openAnim > 0.001f;
    }

    public boolean isMouseOver(int screenW, int screenH, double mx, double my) {
        if (!isOpen()) return false;
        int px = panelX(screenW, screenH);
        return mx >= px && mx < px + PANEL_W && my >= 0 && my < screenH;
    }

    public void open() {
        if (open) return;
        open = true;
        scrollY = 0;
        activeFolderIndex = Mth.clamp(ChatRemasteredConfig.getLastScreenshotFolderIndex(), 0, ChatRemasteredConfig.getScreenshotFolders().size());
        if (!scanned && !scanning) {
            scan();
        }
    }

    public void close() {
        open = false;
        draggingScrollbar = false;
        draggingContent = false;
        draggingFolderBar = false;
    }

    public void toggle() {
        if (open) close(); else open();
    }

    private File screenshotsDir() {
        if (activeFolderIndex == 0) {
            return Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("screenshots").toFile();
        }
        List<String> folders = ChatRemasteredConfig.getScreenshotFolders();
        int i = activeFolderIndex - 1;
        if (i < 0 || i >= folders.size()) {
            return Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("screenshots").toFile();
        }
        return new File(folders.get(i));
    }

    private String currentFolderTitle() {
        if (activeFolderIndex == 0) {
            return ChatRemasteredConfig.tr("chat-remastered.screenshots_title");
        }
        return screenshotsDir().getName();
    }

    private void switchFolder(int index) {
        if (index == activeFolderIndex) {
            return;
        }
        activeFolderIndex = index;
        ChatRemasteredConfig.setLastScreenshotFolderIndex(index);
        scrollY = 0;
        scanned = false;
        releaseAll();
        entries = new ArrayList<>();
        if (!scanning) {
            scan();
        }
    }

    private void scan() {
        scanning = true;
        scanCancel.set(true);
        AtomicBoolean myCancel = new AtomicBoolean(false);
        scanCancel = myCancel;
        IO_POOL.submit(() -> {
            List<Entry> found = new ArrayList<>();
            File dir = screenshotsDir();
            File[] files = dir.isDirectory() ? dir.listFiles() : null;
            if (files != null) {
                for (File f : files) {
                    if (myCancel.get()) return;
                    String name = f.getName().toLowerCase(java.util.Locale.ROOT);
                    if (f.isFile() && name.endsWith(".png")) {
                        found.add(new Entry(f));
                    }
                }
            }
            found.sort(Comparator.comparingLong((Entry e) -> e.lastModified).reversed());
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (myCancel.get()) return;
                cr$loadGen++;
                entries = found;
                scanned = true;
                scanning = false;
            });
        });
    }

    public void releaseAll() {
        cr$loadGen++;
        cr$visibleEntries = java.util.Collections.emptyList();
        Minecraft mc = Minecraft.getInstance();
        for (Entry e : entries) {
            if (e.textureId != null) {
                try {
                    mc.getTextureManager().release(e.textureId);
                } catch (Exception ignored) {
                }
                e.textureId = null;
                e.loading = false;
            }
        }
    }

    public void tick() {
        float target = open ? 1f : 0f;
        openAnim = CrUi.approach(openAnim, target, CrUi.dtSeconds(), 18f);
        if (Math.abs(openAnim - target) < 0.001f) {
            openAnim = target;
        }
    }

    private int panelX(int screenW, int screenH) {
        float eased = Mth.clamp(openAnim, 0f, 1f);
        eased = eased * eased * (3f - 2f * eased);
        boolean onLeft = ChatRemasteredConfig.getScreenshotsPanelOnLeft();
        if (onLeft) {
            return Math.round(-PANEL_W + PANEL_W * eased);
        } else {
            return Math.round(screenW - PANEL_W * eased);
        }
    }

    private int thumbW(int panelWidth) {
        return (panelWidth - PADDING * 2 - GAP) / 2;
    }

    private int cr$photoMaxHeight(int colW) {
        return Math.max(1, Math.round(colW * 1.5f));
    }

    private int[] cr$fitSize(Entry e, int colW) {
        int iw = e.texW > 0 ? e.texW : 16;
        int ih = e.texH > 0 ? e.texH : 9;
        int maxW = Math.max(1, colW - CARD_PAD * 2);
        int maxH = cr$photoMaxHeight(maxW);
        float s = Math.min((float) maxW / iw, (float) maxH / ih);
        return new int[]{Math.max(1, Math.round(iw * s)), Math.max(1, Math.round(ih * s))};
    }

    private int[] cr$rowHeights(java.util.List<Entry> list) {
        int tw = thumbW(PANEL_W);
        int rows = (list.size() + 1) / 2;
        int[] hs = new int[rows];
        for (int r = 0; r < rows; r++) {
            int h = 0;
            for (int c = 0; c < 2; c++) {
                int i = r * 2 + c;
                if (i >= list.size()) break;
                h = Math.max(h, cr$fitSize(list.get(i), tw)[1]);
            }
            hs[r] = h + CARD_PAD * 2 + CAPTION_GAP + CAPTION_LINE_H;
        }
        return hs;
    }

    private int cr$contentHeight(int[] rowHs) {
        int h = 0;
        for (int i = 0; i < rowHs.length; i++) {
            if (i > 0) h += GAP;
            h += rowHs[i];
        }
        return h;
    }

    private int cr$rowTopOffset(int[] rowHs, int row) {
        int y = 0;
        for (int i = 0; i < row && i < rowHs.length; i++) {
            y += rowHs[i] + GAP;
        }
        return y;
    }

    public void render(GuiGraphics graphics, int screenW, int screenH, int mouseX, int mouseY) {
        tick();
        if (!isOpen()) return;

        cr$pollDrag(screenW, screenH, mouseX, mouseY);

        int px = panelX(screenW, screenH);
        int pw = PANEL_W;

        graphics.fillGradient(px, 0, px + pw, screenH, 0xF216181E, 0xF20A0B0E);
        boolean onLeft = ChatRemasteredConfig.getScreenshotsPanelOnLeft();
        int edgeX = onLeft ? px + pw - 1 : px;
        graphics.fill(edgeX, 0, edgeX + 1, screenH, 0x1AFFFFFF);

        graphics.fill(px, HEADER_H - 1, px + pw, HEADER_H, 0x1AFFFFFF);

        Minecraft mc = Minecraft.getInstance();

        String title = currentFolderTitle();
        int titleY = (HEADER_H - mc.font.lineHeight) / 2;
        int maxTitleW = pw - PADDING - CLOSE_SIZE - 8;
        if (mc.font.width(title) > maxTitleW) {
            title = mc.font.plainSubstrByWidth(title, maxTitleW - mc.font.width("…")) + "…";
        }
        graphics.drawString(mc.font, title, px + PADDING, titleY, 0xFFE8EAF0, true);

        int closeX = px + pw - CLOSE_SIZE - 4;
        int closeY = (HEADER_H - CLOSE_SIZE) / 2;
        boolean hoverClose = mouseX >= closeX && mouseX < closeX + CLOSE_SIZE
                && mouseY >= closeY && mouseY < closeY + CLOSE_SIZE;
        if (hoverClose) {
            graphics.fill(closeX - 2, closeY - 2, closeX + CLOSE_SIZE + 2, closeY + CLOSE_SIZE + 2, 0x1FFFFFFF);
        }
        int closeColor = hoverClose ? 0xFFFFFFFF : 0x99FFFFFF;
        if (CrIcon.CLOSE.available()) {
            CrUi.icon(graphics, "\u2715", closeX + (CLOSE_SIZE - 12) / 2, closeY + (CLOSE_SIZE - 12) / 2, 12, closeColor);
        } else {
            graphics.drawCenteredString(mc.font, "\u2715", closeX + CLOSE_SIZE / 2, closeY + (CLOSE_SIZE - mc.font.lineHeight) / 2, closeColor);
        }
        if (hoverClose) {
            graphics.setComponentTooltipForNextFrame(mc.font,
                    java.util.List.of(Component.translatable("chat-remastered.panel_close")), mouseX, mouseY);
        }

        int listTop = HEADER_H + PADDING;
        int listBottom = screenH - PADDING - FOLDER_BAR_H - GAP;
        int listLeft = px + PADDING;
        int listRight = px + pw - PADDING;
        int listW = listRight - listLeft;
        int tw = thumbW(pw);
        java.util.List<Entry> list = entries;
        int[] rowHs = cr$rowHeights(list);
        int contentH = cr$contentHeight(rowHs);

        if (!scanned && scanning) {
            graphics.drawString(mc.font, ChatRemasteredConfig.tr("chat-remastered.screenshots_loading"),
                    listLeft, listTop, 0xFFAAAAAA, false);
        } else if (scanned && list.isEmpty()) {
            graphics.drawString(mc.font, ChatRemasteredConfig.tr("chat-remastered.screenshots_empty"),
                    listLeft, listTop, 0xFFAAAAAA, false);
        } else {
            int viewH = listBottom - listTop;
            int maxScroll = Math.max(0, contentH - viewH);
            scrollY = Mth.clamp(scrollY, 0, maxScroll);

            boolean needsScrollbar = contentH > viewH;
            graphics.enableScissor(listLeft, listTop, listRight + 1, listBottom + 1);

            java.util.List<Entry> visibleNow = new java.util.ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                int row = i / 2;
                int col = i % 2;
                int tileY = listTop + cr$rowTopOffset(rowHs, row) - scrollY;
                if (tileY + rowHs[row] < listTop || tileY > listBottom) {
                    continue;
                }
                int tileX = listLeft + col * (tw + GAP);
                visibleNow.add(list.get(i));
                renderTile(graphics, mc, list.get(i), tileX, tileY, tw, mouseX, mouseY);
            }
            cr$visibleEntries = visibleNow;
            cr$ensureLoader();

            graphics.disableScissor();

            if (needsScrollbar) {
                int trackX = listRight + 2;
                int trackTop = listTop;
                int trackH = viewH;
                graphics.fill(trackX, trackTop, trackX + SCROLLBAR_W, trackTop + trackH, 0x10FFFFFF);
                int thumbH = Math.max(16, (int) ((long) viewH * viewH / contentH));
                int thumbY = trackTop + (int) ((long) (viewH - thumbH) * scrollY / Math.max(1, maxScroll));
                CrUi.roundedRect(graphics, trackX, thumbY, SCROLLBAR_W - 1, thumbH, (SCROLLBAR_W - 1) / 2, 0x3DFFFFFF);
            }
        }

        int footerTop = listBottom + GAP / 2;
        graphics.fill(px, footerTop, px + pw, screenH, 0xF20A0B0E);
        graphics.fill(px, footerTop, px + pw, footerTop + 1, CrUi.SEPARATOR);

        cr$renderFolderBar(graphics, mc, px, pw, screenW, screenH, mouseX, mouseY);

        cr$renderContextMenu(graphics, screenW, screenH, mouseX, mouseY);
        cr$renderConfirmModal(graphics, screenW, screenH, mouseX, mouseY);
    }

    private int cr$folderCount() {
        return 1 + ChatRemasteredConfig.getScreenshotFolders().size();
    }

    private int cr$folderBarContentW() {
        int count = cr$folderCount();

        return count * FOLDER_BTN_SIZE + count * FOLDER_BTN_GAP;
    }

    private void cr$renderFolderBar(GuiGraphics graphics, Minecraft mc, int px, int pw, int screenW, int screenH, int mouseX, int mouseY) {
        int barTop = screenH - PADDING - FOLDER_BAR_H;
        int barLeft = px + PADDING;
        int barRight = px + pw - PADDING;
        int barW = barRight - barLeft;

        CrUi.roundedRect(graphics, barLeft, barTop, barW, FOLDER_BAR_H, 5, 0xFF121419);

        int contentW = cr$folderBarContentW();
        int maxScrollX = Math.max(0, contentW - barW);
        folderBarScrollX = Mth.clamp(folderBarScrollX, 0, maxScrollX);

        graphics.enableScissor(barLeft, barTop, barRight, barTop + FOLDER_BAR_H);

        int x = barLeft - folderBarScrollX;
        List<String> folders = ChatRemasteredConfig.getScreenshotFolders();
        int count = cr$folderCount();

        for (int i = 0; i < count; i++) {
            boolean active = i == activeFolderIndex;
            boolean hover = mouseX >= x && mouseX < x + FOLDER_BTN_SIZE
                    && mouseY >= barTop && mouseY < barTop + FOLDER_BTN_SIZE;
            if (hover) {
                java.util.List<Component> tip = new ArrayList<>();
                if (i == 0) {
                    tip.add(Component.translatable("chat-remastered.panel_folder_default"));
                    tip.add(Component.translatable("chat-remastered.panel_folder_default.desc")
                            .withStyle(net.minecraft.ChatFormatting.GRAY));
                } else {
                    List<String> foldersCfg = ChatRemasteredConfig.getScreenshotFolders();
                    int fi = i - 1;
                    String name = (fi >= 0 && fi < foldersCfg.size()) ? new File(foldersCfg.get(fi)).getName() : "?";
                    tip.add(Component.literal(name));
                    tip.add(Component.translatable("chat-remastered.panel_folder_custom.desc")
                            .withStyle(net.minecraft.ChatFormatting.GRAY));
                }
                graphics.setComponentTooltipForNextFrame(mc.font, tip, mouseX, mouseY);
            }
            ResourceLocation tex = i == 0
                    ? (active || hover ? SCREENSHOTS_ACTIVE_TEX : SCREENSHOTS_TEX)
                    : (active || hover ? FOLDER_ACTIVE_TEX : FOLDER_TEX);
            if (x + FOLDER_BTN_SIZE >= barLeft && x <= barRight) {
                if (active || hover) {
                    graphics.fill(x, barTop, x + FOLDER_BTN_SIZE, barTop + FOLDER_BTN_SIZE,
                            active ? 0x22FFFFFF : 0x12FFFFFF);
                }
                if (active) {
                    graphics.fill(x + 5, barTop + FOLDER_BTN_SIZE - 2, x + FOLDER_BTN_SIZE - 5,
                            barTop + FOLDER_BTN_SIZE, CrUi.ACCENT);
                }
                graphics.blit(RenderPipelines.GUI_TEXTURED, tex, x, barTop, 0f, 0f, FOLDER_BTN_SIZE, FOLDER_BTN_SIZE, FOLDER_BTN_SIZE, FOLDER_BTN_SIZE);
            }
            x += FOLDER_BTN_SIZE + FOLDER_BTN_GAP;
        }

        boolean hoverAdd = mouseX >= x && mouseX < x + FOLDER_BTN_SIZE
                && mouseY >= barTop && mouseY < barTop + FOLDER_BTN_SIZE;
        if (hoverAdd) {
            graphics.setComponentTooltipForNextFrame(mc.font,
                    java.util.List.of(
                            Component.translatable("chat-remastered.panel_add_folder"),
                            Component.translatable("chat-remastered.panel_add_folder.desc")
                                    .withStyle(net.minecraft.ChatFormatting.GRAY)),
                    mouseX, mouseY);
        }
        if (x + FOLDER_BTN_SIZE >= barLeft && x <= barRight) {
            if (hoverAdd) {
                graphics.fill(x, barTop, x + FOLDER_BTN_SIZE, barTop + FOLDER_BTN_SIZE, 0x12FFFFFF);
            }
            ResourceLocation addTex = hoverAdd ? ADD_ACTIVE_TEX : ADD_TEX;
            graphics.blit(RenderPipelines.GUI_TEXTURED, addTex, x, barTop, 0f, 0f, FOLDER_BTN_SIZE, FOLDER_BTN_SIZE, FOLDER_BTN_SIZE, FOLDER_BTN_SIZE);
        }

        graphics.disableScissor();
    }

    private void renderTile(GuiGraphics graphics, Minecraft mc, Entry e, int x, int y, int w, int mouseX, int mouseY) {
        int cardH = CARD_PAD * 2 + cr$fitSize(e, w)[1] + CAPTION_GAP + CAPTION_LINE_H;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + cardH;

        if (hover) {
            CrUi.roundedRect(graphics, x, y, w, cardH, 4, CrUi.ACCENT);
            CrUi.roundedRect(graphics, x + 1, y + 1, w - 2, cardH - 2, 3, CARD_BG_HOVER);
        } else {
            CrUi.roundedRect(graphics, x, y, w, cardH, 4, CARD_BG);
        }

        int innerW = Math.max(1, w - CARD_PAD * 2);
        int[] fs = cr$fitSize(e, w);
        int fitW = fs[0];
        int fitH = fs[1];
        int imgX = x + CARD_PAD + (innerW - fitW) / 2;
        int imgY = y + CARD_PAD;

        if (e.textureId != null) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(imgX, imgY);
            graphics.pose().scale((float) fitW / Math.max(1, e.texW), (float) fitH / Math.max(1, e.texH));
            graphics.blit(RenderPipelines.GUI_TEXTURED, e.textureId, 0, 0, 0f, 0f, e.texW, e.texH, e.texW, e.texH, -1);
            graphics.pose().popMatrix();
        } else {
            graphics.fill(imgX, imgY, imgX + fitW, imgY + fitH, 0xFF14161A);
            if (e.loadFailed) {
                String q = "?";
                graphics.drawString(mc.font, q, imgX + (fitW - mc.font.width(q)) / 2, imgY + (fitH - mc.font.lineHeight) / 2, 0xFF888888, false);
            } else {
                CrUi.icon(graphics, "\ud83d\uddbc", imgX + (fitW - 12) / 2, imgY + (fitH - 12) / 2, 12, 0xFF666666);
            }
        }

        String caption = e.caption != null ? e.caption : "";
        if (mc.font.width(caption) > innerW) {
            caption = mc.font.plainSubstrByWidth(caption, innerW - mc.font.width("…")) + "…";
        }
        graphics.drawString(mc.font, caption, x + CARD_PAD, imgY + fitH + CAPTION_GAP, hover ? CrUi.TEXT : CrUi.TEXT_DIM, false);
    }

    private void cr$ensureLoader() {
        if (!cr$loaderStarted.compareAndSet(false, true)) return;
        Thread t = new Thread(this::cr$loaderLoop, "Chat Remastered-ScreenshotLoader");
        t.setDaemon(true);
        t.start();
    }

    private void cr$loaderLoop() {
        while (true) {
            Entry next = null;
            for (Entry e : cr$visibleEntries) {
                if (e.textureId == null && !e.loading && !e.loadFailed) { next = e; break; }
                if (e.textureId != null && !e.metaLoaded && !e.metaLoading) { next = e; break; }
            }
            if (next == null) {
                try { Thread.sleep(30L); } catch (InterruptedException ie) { return; }
                continue;
            }
            try {
                if (next.textureId == null) cr$loadThumb(next);
                if (!next.metaLoaded && !next.metaLoading) cr$loadMeta(next);
            } catch (Throwable ignored) {
            }
        }
    }

    private void cr$loadThumb(Entry e) {
        e.loading = true;
        int gen = cr$loadGen;
        try {
            if (gen != cr$loadGen || !cr$visibleEntries.contains(e)) { e.loading = false; return; }
            byte[] bytes = Files.readAllBytes(e.file.toPath());
            BufferedImage src = ClientImageUtils.readPng(bytes);
            if (src == null) { e.loading = false; e.loadFailed = true; return; }
            int maxDim = 256;
            double scale = Math.min(1.0, Math.min((double) maxDim / src.getWidth(), (double) maxDim / src.getHeight()));
            BufferedImage scaled = ClientImageUtils.scaleImage(src, scale, BufferedImage.TYPE_INT_ARGB);
            byte[] pngBytes = ClientImageUtils.toPng(scaled);
            int sw = scaled.getWidth();
            int sh = scaled.getHeight();
            Minecraft.getInstance().execute(() -> {
                if (gen != cr$loadGen || !entries.contains(e)) { e.loading = false; return; }
                try {
                    NativeImage nativeImage = NativeImage.read(pngBytes);
                    ResourceLocation texId = ResourceLocation.fromNamespaceAndPath(
                            "chat-remastered", "screenshots_panel_" + Integer.toHexString(System.identityHashCode(e)) + "_" + System.nanoTime());
                    Minecraft.getInstance().getTextureManager().register(texId,
                            new SmoothDynamicTexture(() -> "chat-remastered-screenshots-panel", nativeImage));
                    e.textureId = texId;
                    e.texW = sw;
                    e.texH = sh;
                    e.loading = false;
                } catch (Exception ex) {
                    e.loading = false;
                    e.loadFailed = true;
                }
            });
        } catch (Exception ex) {
            e.loading = false;
            e.loadFailed = true;
        }
    }

    private void cr$loadMeta(Entry e) {
        e.metaLoading = true;
        String caption;
        try {
            byte[] bytes = Files.readAllBytes(e.file.toPath());
            Map<String, String> fields = ScreenshotMetadataWriter.readMetadata(bytes);
            String created = fields.get("Created");
            if (created != null && !created.isBlank()) {
                caption = ChatRemasteredConfig.formatDateTimeFromIso(created, e.lastModified);
            } else {
                caption = ChatRemasteredConfig.formatDateTime(e.lastModified);
            }
        } catch (Exception ex) {
            caption = ChatRemasteredConfig.formatDateTime(e.lastModified);
        }
        e.caption = caption;
        e.metaLoaded = true;
        e.metaLoading = false;
    }

    public boolean mouseClicked(int screenW, int screenH, double mx, double my, int button) {
        if (!isOpen()) {
            return false;
        }

        if (confirmDeleteEntry != null || confirmDeleteFolderIndex != -1) {
            return cr$handleConfirmClick(screenW, screenH, mx, my, button);
        }

        if (ctxMenuEntry != null || ctxMenuFolderIndex != -1) {
            return cr$handleContextMenuClick(mx, my, button);
        }

        if (button != 0 && button != 1) {
            return true;
        }

        int px = panelX(screenW, screenH);
        int pw = PANEL_W;

        boolean insidePanel = mx >= px && mx < px + pw && my >= 0 && my < screenH;

        if (button == 0) {
            int closeX = px + pw - CLOSE_SIZE - 4;
            int closeY = (HEADER_H - CLOSE_SIZE) / 2;
            if (mx >= closeX && mx < closeX + CLOSE_SIZE && my >= closeY && my < closeY + CLOSE_SIZE) {
                close();
                return true;
            }
        }

        if (!insidePanel) {
            close();
            return false;
        }

        if (cr$handleFolderBarClick(px, pw, screenH, mx, my, button)) {
            return true;
        }

        int listTop = HEADER_H + PADDING;
        int listBottom = screenH - PADDING - FOLDER_BAR_H - GAP;
        int listLeft = px + PADDING;
        int listRight = px + pw - PADDING;
        int tw = thumbW(pw);
        java.util.List<Entry> list = entries;
        int[] rowHs = cr$rowHeights(list);
        int contentH = cr$contentHeight(rowHs);
        int viewH = listBottom - listTop;
        int maxScroll = Math.max(0, contentH - viewH);

        if (button == 0 && maxScroll > 0) {
            int trackX = listRight + 2;
            if (mx >= trackX - 2 && mx < trackX + SCROLLBAR_W + 2 && my >= listTop && my < listBottom) {
                draggingScrollbar = true;
                dragLastY = my;
                return true;
            }
        }

        if (my >= listTop && my < listBottom && mx >= listLeft && mx < listRight) {
            for (int i = 0; i < list.size(); i++) {
                int row = i / 2;
                int col = i % 2;
                int tileY = listTop + cr$rowTopOffset(rowHs, row) - scrollY;
                int tileX = listLeft + col * (tw + GAP);
                if (my >= tileY && my < tileY + rowHs[row]) {
                    if (mx >= tileX && mx < tileX + tw) {
                        Entry entry = list.get(i);
                        if (button == 0) {
                            onTileClicked(entry);
                        } else {
                            cr$openContextMenu(entry, mx, my);
                        }
                        return true;
                    }
                }
            }
            if (button == 0) {
                draggingContent = true;
                dragLastY = my;
            }
        }

        return true;
    }

    private boolean cr$handleFolderBarClick(int px, int pw, int screenH, double mx, double my, int button) {
        int barTop = screenH - PADDING - FOLDER_BAR_H;
        int barLeft = px + PADDING;
        int barRight = px + pw - PADDING;
        if (my < barTop || my >= barTop + FOLDER_BAR_H || mx < barLeft || mx >= barRight) {
            return false;
        }

        int count = cr$folderCount();
        int x = barLeft - folderBarScrollX;
        for (int i = 0; i < count; i++) {
            if (mx >= x && mx < x + FOLDER_BTN_SIZE) {
                if (button == 0) {
                    switchFolder(i);
                } else if (button == 1) {
                    cr$openFolderContextMenu(i, mx, my);
                }
                return true;
            }
            x += FOLDER_BTN_SIZE + FOLDER_BTN_GAP;
        }

        if (mx >= x && mx < x + FOLDER_BTN_SIZE) {
            if (button == 0) {
                cr$openAddFolderDialog();
            }
            return true;
        }

        if (button == 0) {
            int barW = barRight - barLeft;
            int contentW = cr$folderBarContentW();
            if (contentW > barW) {
                draggingFolderBar = true;
                dragLastX = mx;
            }
        }
        return true;
    }

    private void cr$openAddFolderDialog() {
        if (folderDialogOpen) {
            return;
        }
        folderDialogOpen = true;
        Minecraft mc = Minecraft.getInstance();

        Thread t = new Thread(() -> {
            String path = null;
            try {
                path = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(
                        ChatRemasteredConfig.tr("chat-remastered.select_screenshots_folder"),
                        "", null, null, false);
            } catch (Exception ignored) {
            }
            String finalPath = path;
            mc.execute(() -> {
                folderDialogOpen = false;
                if (finalPath != null && !finalPath.isBlank()) {
                    File picked = new File(finalPath);
                    File folder = picked.isDirectory() ? picked : picked.getParentFile();
                    String folderPath = folder != null ? folder.getAbsolutePath() : null;
                    if (folderPath != null) {
                        boolean added = ChatRemasteredConfig.addScreenshotFolder(folderPath);
                        if (added) {
                            int newIndex = ChatRemasteredConfig.getScreenshotFolders().size();
                            switchFolder(newIndex);
                        }
                    }
                }
            });
        });
        t.setDaemon(true);
        t.setName("Chat Remastered-SelectFolder");
        t.start();
    }

    private void onTileClicked(Entry e) {

        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> ChatRemasteredClient.stageImage(e.file));
    }

    private Entry ctxMenuEntry = null;
    private int ctxMenuFolderIndex = -1;
    private int ctxMenuX, ctxMenuY;
    private long ctxMenuOpenTime = 0L;
    private float[] ctxMenuItemAnim = new float[0];

    private void cr$openContextMenu(Entry e, double mx, double my) {
        ctxMenuEntry = e;
        ctxMenuFolderIndex = -1;
        ctxMenuX = (int) mx;
        ctxMenuY = (int) my;
        ctxMenuOpenTime = Util.getMillis();
        ctxMenuItemAnim = new float[cr$contextMenuHasDelete() ? 2 : 1];
    }

    private void cr$openFolderContextMenu(int index, double mx, double my) {
        ctxMenuEntry = null;
        ctxMenuFolderIndex = index;
        ctxMenuX = (int) mx;
        ctxMenuY = (int) my;
        ctxMenuOpenTime = Util.getMillis();
        ctxMenuItemAnim = new float[cr$contextMenuHasDelete() ? 2 : 1];
    }

    private boolean cr$contextMenuHasDelete() {
        if (ctxMenuEntry != null) return true;
        return ctxMenuFolderIndex > 0;
    }

    private String[] cr$contextMenuLabels() {
        String openLabel = ChatRemasteredConfig.tr("chat-remastered.ctx_open_folder");
        if (!cr$contextMenuHasDelete()) {
            return new String[] { openLabel };
        }
        String delLabel = ctxMenuEntry != null
                ? ChatRemasteredConfig.tr("chat-remastered.ctx_delete_screenshot")
                : ChatRemasteredConfig.tr("chat-remastered.ctx_remove_folder");
        return new String[] { openLabel, delLabel };
    }

    private String[] cr$contextMenuIcons() {
        return cr$contextMenuHasDelete() ? new String[] { "\ud83d\udcc1", "\ud83d\uddd1" } : new String[] { "\ud83d\udcc1" };
    }

    private int[] cr$contextMenuColors() {
        return cr$contextMenuHasDelete()
                ? new int[] { CrUi.TEXT, CrUi.DANGER }
                : new int[] { CrUi.TEXT };
    }

    private int cr$contextMenuWidth() {
        return CrMenuRenderer.width(Minecraft.getInstance().font, cr$contextMenuLabels());
    }

    private boolean cr$handleContextMenuClick(double mx, double my, int button) {
        boolean hasDelete = cr$contextMenuHasDelete();
        int menuW = cr$contextMenuWidth();
        int itemCount = hasDelete ? 2 : 1;
        int menuH = CrMenuRenderer.height(itemCount);
        boolean inside = mx >= ctxMenuX && mx < ctxMenuX + menuW && my >= ctxMenuY && my < ctxMenuY + menuH;

        if (button == 0 && inside) {
            int idx = -1;
            for (int i = 0; i < itemCount; i++) {
                int iy = CrMenuRenderer.itemY(ctxMenuY, i);
                if (my >= iy && my < iy + CrMenuRenderer.ITEM_H) {
                    idx = i;
                    break;
                }
            }
            if (ctxMenuEntry != null) {
                Entry target = ctxMenuEntry;
                if (idx == 0) {
                    cr$openFolder(target);
                } else if (idx == 1) {
                    confirmDeleteEntry = target;
                }
            } else if (ctxMenuFolderIndex != -1) {
                int index = ctxMenuFolderIndex;
                if (idx == 0) {
                    cr$openFolderInExplorer(index);
                } else if (idx == 1 && hasDelete) {
                    confirmDeleteFolderIndex = index;
                }
            }
        }
        ctxMenuEntry = null;
        ctxMenuFolderIndex = -1;
        return true;
    }

    private void cr$openFolder(Entry e) {
        if (e == null) return;
        Minecraft mc = Minecraft.getInstance();
        File parent = e.file.getParentFile();
        if (parent == null) return;
        Thread t = new Thread(() -> {
            try {
                Util.getPlatform().openPath(parent.toPath());
            } catch (Exception ignored) {
            }
        });
        t.setDaemon(true);
        t.setName("Chat Remastered-OpenFolder");
        t.start();
    }

    private void cr$openFolderInExplorer(int index) {
        int savedIndex = activeFolderIndex;
        activeFolderIndex = index;
        File dir = screenshotsDir();
        activeFolderIndex = savedIndex;
        if (dir == null) return;
        Thread t = new Thread(() -> {
            try {
                Util.getPlatform().openPath(dir.toPath());
            } catch (Exception ignored) {
            }
        });
        t.setDaemon(true);
        t.setName("Chat Remastered-OpenFolder");
        t.start();
    }

    private void cr$renderContextMenu(GuiGraphics graphics, int screenW, int screenH, int mouseX, int mouseY) {
        if (ctxMenuEntry == null && ctxMenuFolderIndex == -1) return;
        Minecraft mc = Minecraft.getInstance();
        String[] labels = cr$contextMenuLabels();
        String[] icons = cr$contextMenuIcons();
        int[] colors = cr$contextMenuColors();
        int menuW = CrMenuRenderer.width(mc.font, labels);
        int menuH = CrMenuRenderer.height(labels.length);
        ctxMenuX = Math.min(ctxMenuX, screenW - menuW - 2);
        ctxMenuY = Math.min(ctxMenuY, screenH - menuH - 2);
        if (ctxMenuItemAnim.length != labels.length) {
            ctxMenuItemAnim = new float[labels.length];
        }
        CrMenuRenderer.render(graphics, mc.font, mouseX, mouseY, ctxMenuX, ctxMenuY, menuW,
                ctxMenuOpenTime, labels, icons, colors, ctxMenuItemAnim);
    }

    private Entry confirmDeleteEntry = null;
    private int confirmDeleteFolderIndex = -1;
    private static final int CONFIRM_W = 200;
    private static final int CONFIRM_H = 76;
    private static final int CONFIRM_BTN_H = 18;
    private static final int CONFIRM_PAD = 4;

    private boolean cr$handleConfirmClick(int screenW, int screenH, double mx, double my, int button) {
        if (button != 0) {
            return true;
        }
        int cx = (screenW - CONFIRM_W) / 2;
        int cy = (screenH - CONFIRM_H) / 2;
        int btnW = (CONFIRM_W - CONFIRM_PAD * 3) / 2;
        int btnY = cy + CONFIRM_H - CONFIRM_BTN_H - CONFIRM_PAD;
        int yesX = cx + CONFIRM_PAD;
        int noX = cx + CONFIRM_PAD * 2 + btnW;

        if (my >= btnY && my < btnY + CONFIRM_BTN_H) {
            if (mx >= yesX && mx < yesX + btnW) {
                if (confirmDeleteEntry != null) {
                    cr$deleteConfirmed();
                } else {
                    cr$deleteFolderConfirmed();
                }
                return true;
            }
            if (mx >= noX && mx < noX + btnW) {
                confirmDeleteEntry = null;
                confirmDeleteFolderIndex = -1;
                return true;
            }
        }

        boolean insideModal = mx >= cx && mx < cx + CONFIRM_W && my >= cy && my < cy + CONFIRM_H;
        if (!insideModal) {
            confirmDeleteEntry = null;
            confirmDeleteFolderIndex = -1;
        }
        return true;
    }

    private void cr$deleteConfirmed() {
        Entry e = confirmDeleteEntry;
        confirmDeleteEntry = null;
        if (e == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (e.textureId != null) {
            try {
                mc.getTextureManager().release(e.textureId);
            } catch (Exception ignored) {
            }
        }
        entries = new ArrayList<>(entries);
        entries.remove(e);
        Thread t = new Thread(() -> {
            try {
                Files.deleteIfExists(e.file.toPath());
            } catch (Exception ignored) {
            }
        });
        t.setDaemon(true);
        t.setName("Chat Remastered-DeleteScreenshot");
        t.start();
    }

    private void cr$deleteFolderConfirmed() {
        int index = confirmDeleteFolderIndex;
        confirmDeleteFolderIndex = -1;
        if (index <= 0) return;
        List<String> folders = ChatRemasteredConfig.getScreenshotFolders();
        int i = index - 1;
        if (i < 0 || i >= folders.size()) return;
        String path = folders.get(i);
        ChatRemasteredConfig.removeScreenshotFolder(path);
        if (activeFolderIndex == index) {
            switchFolder(0);
        } else if (activeFolderIndex > index) {
            activeFolderIndex--;
            ChatRemasteredConfig.setLastScreenshotFolderIndex(activeFolderIndex);
        }
    }

    private void cr$renderConfirmModal(GuiGraphics graphics, int screenW, int screenH, int mouseX, int mouseY) {
        if (confirmDeleteEntry == null && confirmDeleteFolderIndex == -1) return;
        Minecraft mc = Minecraft.getInstance();

        graphics.fill(0, 0, screenW, screenH, 0x99000000);

        int cx = (screenW - CONFIRM_W) / 2;
        int cy = (screenH - CONFIRM_H) / 2;
        CrUi.panel(graphics, cx, cy, CONFIRM_W, CONFIRM_H, 8, 1f);

        boolean isFolder = confirmDeleteEntry == null;
        String title = isFolder
                ? ChatRemasteredConfig.tr("chat-remastered.remove_folder_confirm_title")
                : ChatRemasteredConfig.tr("chat-remastered.delete_screenshot_confirm_title");
        graphics.drawCenteredString(mc.font, title, cx + CONFIRM_W / 2, cy + CONFIRM_PAD + 2, CrUi.TEXT);

        String text = isFolder
                ? ChatRemasteredConfig.tr("chat-remastered.remove_folder_confirm_text")
                : ChatRemasteredConfig.tr("chat-remastered.delete_screenshot_confirm_text");
        int textY = cy + CONFIRM_PAD + mc.font.lineHeight + 6;
        List<FormattedCharSequence> lines = mc.font.split(Component.literal(text), CONFIRM_W - CONFIRM_PAD * 2);
        for (FormattedCharSequence line : lines) {
            graphics.drawCenteredString(mc.font, line, cx + CONFIRM_W / 2, textY, CrUi.TEXT_DIM);
            textY += mc.font.lineHeight + 1;
        }

        int btnW = (CONFIRM_W - CONFIRM_PAD * 3) / 2;
        int btnY = cy + CONFIRM_H - CONFIRM_BTN_H - CONFIRM_PAD;
        int yesX = cx + CONFIRM_PAD;
        int noX = cx + CONFIRM_PAD * 2 + btnW;

        boolean hoverYes = mouseX >= yesX && mouseX < yesX + btnW && mouseY >= btnY && mouseY < btnY + CONFIRM_BTN_H;
        boolean hoverNo = mouseX >= noX && mouseX < noX + btnW && mouseY >= btnY && mouseY < btnY + CONFIRM_BTN_H;

        CrUi.roundedRect(graphics, yesX, btnY, btnW, CONFIRM_BTN_H, 4,
                hoverYes ? 0xFFC94A4A : 0xFF9A3434);
        CrUi.roundedRect(graphics, noX, btnY, btnW, CONFIRM_BTN_H, 4,
                hoverNo ? 0xFF3B4048 : 0xFF272B31);

        String yesLabel = ChatRemasteredConfig.tr("chat-remastered.delete_screenshot_confirm_yes");
        String noLabel = ChatRemasteredConfig.tr("chat-remastered.delete_screenshot_confirm_no");
        graphics.drawCenteredString(mc.font, yesLabel, yesX + btnW / 2, btnY + (CONFIRM_BTN_H - mc.font.lineHeight) / 2, 0xFFFFFFFF);
        graphics.drawCenteredString(mc.font, noLabel, noX + btnW / 2, btnY + (CONFIRM_BTN_H - mc.font.lineHeight) / 2, CrUi.TEXT);
    }

    private void cr$pollDrag(int screenW, int screenH, int mouseX, int mouseY) {
        if (!draggingScrollbar && !draggingContent && !draggingFolderBar) {
            return;
        }
        boolean pressed;
        try {
            long handle = Minecraft.getInstance().getWindow().getWindow();
            pressed = GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        } catch (Exception ex) {
            pressed = false;
        }
        if (!pressed) {
            draggingScrollbar = false;
            draggingContent = false;
            draggingFolderBar = false;
            return;
        }
        if (draggingFolderBar) {
            double dx = mouseX - dragLastX;
            folderBarScrollX -= (int) Math.round(dx);
            if (folderBarScrollX < 0) folderBarScrollX = 0;
            dragLastX = mouseX;
            return;
        }
        double dy = mouseY - dragLastY;
        if (draggingScrollbar) {
            int pw = PANEL_W;
            int listTop = HEADER_H + PADDING;
            int listBottom = screenH - PADDING - FOLDER_BAR_H - GAP;
            java.util.List<Entry> list = entries;
            int[] rowHs = cr$rowHeights(list);
            int contentH = cr$contentHeight(rowHs);
            int viewH = listBottom - listTop;
            int maxScroll = Math.max(0, contentH - viewH);
            if (maxScroll > 0 && viewH > 0) {
                double ratio = (double) contentH / viewH;
                scrollY = Mth.clamp((int) Math.round(scrollY + dy * ratio), 0, maxScroll);
            }
        } else {
            scrollY -= (int) Math.round(dy);
            if (scrollY < 0) scrollY = 0;
        }
        dragLastY = mouseY;
    }

    public boolean mouseScrolled(int screenW, int screenH, double mx, double my, double scrollDelta) {
        if (!isOpen()) return false;
        if (confirmDeleteEntry != null || ctxMenuEntry != null || confirmDeleteFolderIndex != -1 || ctxMenuFolderIndex != -1) {
            return true;
        }
        int px = panelX(screenW, screenH);
        int pw = PANEL_W;
        if (mx < px || mx >= px + pw) {
            return true;
        }
        int barTop = screenH - PADDING - FOLDER_BAR_H;
        if (my >= barTop && my < barTop + FOLDER_BAR_H) {
            int step = 20;
            folderBarScrollX -= (int) Math.round(scrollDelta * step);
            if (folderBarScrollX < 0) folderBarScrollX = 0;
            return true;
        }
        int step = 30;
        scrollY -= (int) Math.round(scrollDelta * step);
        if (scrollY < 0) scrollY = 0;
        return true;
    }
}
