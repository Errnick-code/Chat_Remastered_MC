package dev.errnick.chatremastered.client;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Locale;

import javax.imageio.ImageIO;

public final class ClipboardImageReader {

    private static final DataFlavor PNG_FLAVOR = new DataFlavor("image/png", "PNG Image");

    private ClipboardImageReader() {
    }

    public static boolean hasImage() {
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            return clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)
                    || clipboard.isDataFlavorAvailable(PNG_FLAVOR);
        } catch (Throwable t) {
            if (isMac()) {
                return macHasImage();
            }
            return false;
        }
    }

    public static byte[] readImageFromClipboardNative() {
        byte[] fromAwt = readImageFromAwt();
        if (fromAwt != null) {
            return fromAwt;
        }
        if (isMac()) {
            return readClipboardMac();
        }
        return null;
    }

    private static byte[] readImageFromAwt() {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return null;
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                if (clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                    Object data = clipboard.getData(DataFlavor.imageFlavor);
                    if (data instanceof Image image) {
                        BufferedImage buffered = toBufferedImage(image);
                        if (buffered != null) {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            if (ImageIO.write(buffered, "png", out) && out.size() > 0) {
                                return out.toByteArray();
                            }
                        }
                    }
                }
                if (clipboard.isDataFlavorAvailable(PNG_FLAVOR)) {
                    Object data = clipboard.getData(PNG_FLAVOR);
                    if (data instanceof InputStream in) {
                        byte[] bytes = in.readAllBytes();
                        if (bytes.length > 0) {
                            return bytes;
                        }
                    } else if (data instanceof byte[] bytes && bytes.length > 0) {
                        return bytes;
                    }
                }
                return null;
            } catch (Throwable t) {
                if (attempt < 2) {
                    try {
                        Thread.sleep(80L);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return null;
                    }
                    continue;
                }
                System.out.println("[Chat Remastered] Clipboard image read failed: " + t);
                return null;
            }
        }
        return null;
    }

    private static BufferedImage toBufferedImage(Image image) {
        if (image instanceof BufferedImage buffered) {
            return buffered;
        }
        int w = image.getWidth(null);
        int h = image.getHeight(null);
        if (w <= 0 || h <= 0) {
            return null;
        }
        BufferedImage result = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return result;
    }

    private static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    private static boolean macHasImage() {
        try {
            String script = "try\n  set x to the clipboard as «class PNGf»\n  return \"ok\"\non error\n  return \"no\"\nend try";
            Process proc = new ProcessBuilder("osascript", "-e", script).redirectErrorStream(true).start();
            String result = new String(proc.getInputStream().readAllBytes()).trim();
            proc.waitFor();
            return result.equals("ok");
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] readClipboardMac() {
        try {
            File tmp = File.createTempFile("chat-remastered-clip-", ".png");
            tmp.deleteOnExit();
            String script = "set filePath to \"" + tmp.getAbsolutePath() + "\"\n"
                    + "try\n"
                    + "    set theImage to the clipboard as «class PNGf»\n"
                    + "    set fileRef to open for access POSIX file filePath with write permission\n"
                    + "    write theImage to fileRef\n"
                    + "    close access fileRef\n"
                    + "on error\n"
                    + "    error \"no image\"\n"
                    + "end try";
            Process proc = new ProcessBuilder("osascript", "-e", script).redirectErrorStream(true).start();
            int exit = proc.waitFor();
            if (exit != 0 || !tmp.exists() || tmp.length() == 0L) {
                return null;
            }
            return Files.readAllBytes(tmp.toPath());
        } catch (Exception e) {
            return null;
        }
    }
}
