package dev.errnick.chatremastered.client;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Locale;

import javax.imageio.ImageIO;

public final class ClipboardImageReader {

    private static final int CF_BITMAP = 2;
    private static final int CF_DIB = 8;
    private static final int CF_DIBV5 = 17;
    private static final int BI_RGB = 0;
    private static final int BI_BITFIELDS = 3;
    private static final int DIB_RGB_COLORS = 0;

    private static int pngFormatCache = -1;

    private ClipboardImageReader() {
    }

    public static boolean hasImage() {
        if (isWindows()) {
            Boolean nativeHas = win32HasImage();
            if (nativeHas != null) {
                return nativeHas;
            }
        }
        try {
            return java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor);
        } catch (Throwable t) {
            if (isMac()) {
                return macHasImage();
            }
            return false;
        }
    }

    public static byte[] readImageFromClipboardNative() {
        if (isWindows()) {
            byte[] fromWin32 = readClipboardWin32();
            if (fromWin32 != null) {
                return fromWin32;
            }
        }
        byte[] fromAwt = readImageFromAwt();
        if (fromAwt != null) {
            return fromAwt;
        }
        if (isMac()) {
            return readClipboardMac();
        }
        return null;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    private static byte[] readImageFromAwt() {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return null;
        }
        java.awt.datatransfer.DataFlavor pngFlavor;
        try {
            pngFlavor = new java.awt.datatransfer.DataFlavor("image/png", "PNG Image");
        } catch (Exception e) {
            pngFlavor = null;
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                java.awt.datatransfer.Clipboard clipboard = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();
                if (clipboard.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)) {
                    Object data = clipboard.getData(java.awt.datatransfer.DataFlavor.imageFlavor);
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
                if (pngFlavor != null && clipboard.isDataFlavorAvailable(pngFlavor)) {
                    Object data = clipboard.getData(pngFlavor);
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

    private static Boolean win32HasImage() {
        Win32 win32 = win32();
        if (win32 == null) {
            return null;
        }
        try {
            return win32.isAvailable(CF_DIB) || win32.isAvailable(CF_DIBV5) || win32.isAvailable(CF_BITMAP)
                    || (win32.pngFormat() != 0 && win32.isAvailable(win32.pngFormat()));
        } catch (Throwable t) {
            System.out.println("[Chat Remastered] Win32 clipboard check failed: " + t);
            return null;
        }
    }

    private static byte[] readClipboardWin32() {
        Win32 win32 = win32();
        if (win32 == null) {
            return null;
        }
        boolean opened = false;
        try {
            for (int attempt = 0; attempt < 5 && !opened; attempt++) {
                opened = win32.openClipboard(MemorySegment.NULL);
                if (!opened) {
                    Thread.sleep(30L);
                }
            }
            if (!opened) {
                return null;
            }
            try {
                if (win32.isAvailable(CF_DIBV5) || win32.isAvailable(CF_DIB)) {
                    int format = win32.isAvailable(CF_DIBV5) ? CF_DIBV5 : CF_DIB;
                    MemorySegment handle = win32.getClipboardData(format);
                    if (handle != null && !handle.equals(MemorySegment.NULL)) {
                        MemorySegment locked = win32.globalLock(handle);
                        if (locked != null && !locked.equals(MemorySegment.NULL)) {
                            try {
                                long size = win32.globalSize(handle);
                                if (size >= 40) {
                                    MemorySegment dib = locked.reinterpret(size, Arena.global(), null);
                                    return dibToPng(dib.asByteBuffer());
                                }
                            } finally {
                                win32.globalUnlock(handle);
                            }
                        }
                    }
                    return null;
                }
                if (win32.isAvailable(CF_BITMAP)) {
                    MemorySegment handle = win32.getClipboardData(CF_BITMAP);
                    if (handle != null && !handle.equals(MemorySegment.NULL)) {
                        byte[] fromBitmap = bitmapHandleToPng(win32, handle);
                        if (fromBitmap != null) {
                            return fromBitmap;
                        }
                    }
                }
                int pngFormat = win32.pngFormat();
                if (pngFormat != 0 && win32.isAvailable(pngFormat)) {
                    MemorySegment handle = win32.getClipboardData(pngFormat);
                    if (handle != null && !handle.equals(MemorySegment.NULL)) {
                        MemorySegment locked = win32.globalLock(handle);
                        if (locked != null && !locked.equals(MemorySegment.NULL)) {
                            try {
                                long size = win32.globalSize(handle);
                                if (size > 0) {
                                    MemorySegment data = locked.reinterpret(size, Arena.global(), null);
                                    byte[] bytes = data.toArray(ValueLayout.JAVA_BYTE);
                                    if (bytes.length > 0) {
                                        return bytes;
                                    }
                                }
                            } finally {
                                win32.globalUnlock(handle);
                            }
                        }
                    }
                }
                return null;
            } finally {
                win32.closeClipboard();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Throwable t) {
            System.out.println("[Chat Remastered] Win32 clipboard read failed: " + t);
            return null;
        }
    }

    private static byte[] bitmapHandleToPng(Win32 win32, MemorySegment handle) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment bitmapInfo = arena.allocate(1024);
            MemorySegment dc = win32.getDC(MemorySegment.NULL);
            if (dc == null || dc.equals(MemorySegment.NULL)) {
                return null;
            }
            try {
                bitmapInfo.set(ValueLayout.JAVA_INT, 0, 40);
                int lines = win32.getDIBits(dc, handle, 0, 0, MemorySegment.NULL, bitmapInfo);
                if (lines == 0) {
                    return null;
                }
                int width = bitmapInfo.get(ValueLayout.JAVA_INT, 4);
                int rawHeight = bitmapInfo.get(ValueLayout.JAVA_INT, 8);
                int height = Math.abs(rawHeight);
                int bpp = bitmapInfo.get(ValueLayout.JAVA_SHORT, 14);
                int compression = bitmapInfo.get(ValueLayout.JAVA_INT, 16);
                int usedColors = bitmapInfo.get(ValueLayout.JAVA_INT, 32);
                if (width <= 0 || height <= 0 || (bpp != 24 && bpp != 32)) {
                    return null;
                }
                int colorCount = compression == BI_RGB && bpp <= 8 ? (usedColors != 0 ? usedColors : (1 << bpp)) : 0;
                long pixelOffset = 40L + (long) colorCount * 4L + (compression == BI_BITFIELDS ? 12L : 0L);
                long rowStride = ((long) width * bpp + 31L) / 32L * 4L;
                long pixelBytes = rowStride * height;
                MemorySegment pixels = arena.allocate(pixelBytes);
                int filled = win32.getDIBits(dc, handle, 0, height, pixels, bitmapInfo);
                if (filled == 0) {
                    return null;
                }
                ByteBuffer buffer = ByteBuffer.allocate((int) (pixelOffset + pixelBytes));
                byte[] headerBytes = bitmapInfo.asByteBuffer().array();
                buffer.put(headerBytes, 0, (int) Math.min(headerBytes.length, pixelOffset));
                buffer.position((int) pixelOffset);
                for (long i = 0; i < pixelBytes; i++) {
                    buffer.put(pixels.get(ValueLayout.JAVA_BYTE, i));
                }
                buffer.flip();
                return dibToPng(buffer);
            } finally {
                win32.releaseDC(MemorySegment.NULL, dc);
            }
        }
    }

    private static byte[] dibToPng(ByteBuffer buffer) {
        try {
            buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int headerSize = buffer.getInt(0);
            if (headerSize < 40) {
                return null;
            }
            int width = buffer.getInt(4);
            int rawHeight = buffer.getInt(8);
            int planes = buffer.getShort(12);
            int bpp = buffer.getShort(14);
            int compression = buffer.getInt(16);
            if (compression == 4 || compression == 5) {
                int remaining = buffer.remaining() - headerSize;
                if (remaining <= 0) {
                    return null;
                }
                byte[] encoded = new byte[remaining];
                buffer.position(headerSize);
                buffer.get(encoded);
                return encoded.length > 0 ? encoded : null;
            }
            if (width <= 0 || rawHeight == 0 || planes != 1 || (bpp != 24 && bpp != 32)) {
                System.out.println("[Chat Remastered] Win32 DIB unsupported: size=" + width + "x" + rawHeight
                        + " bpp=" + bpp + " planes=" + planes + " compression=" + compression + " header=" + headerSize);
                return null;
            }
            boolean topDown = rawHeight < 0;
            int height = Math.abs(rawHeight);
            int redMask;
            int greenMask;
            int blueMask;
            int alphaMask;
            if (compression == BI_BITFIELDS && buffer.remaining() >= 40 + 16) {
                redMask = buffer.getInt(40);
                greenMask = buffer.getInt(44);
                blueMask = buffer.getInt(48);
                alphaMask = buffer.getInt(52);
            } else if (bpp == 32) {
                redMask = 0x00FF0000;
                greenMask = 0x0000FF00;
                blueMask = 0x000000FF;
                alphaMask = 0xFF000000;
            } else {
                redMask = 0x00FF0000;
                greenMask = 0x0000FF00;
                blueMask = 0x000000FF;
                alphaMask = 0;
            }
            long rowStride = ((long) width * bpp + 31L) / 32L * 4L;
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            boolean alphaSeen = false;
            for (int y = 0; y < height; y++) {
                int srcY = topDown ? y : (height - 1 - y);
                long rowOffset = headerSize + (long) srcY * rowStride;
                for (int x = 0; x < width; x++) {
                    long offset = rowOffset + (long) x * (bpp / 8);
                    if (offset + (bpp / 8) > buffer.limit()) {
                        return null;
                    }
                    int pixel;
                    if (bpp == 32) {
                        pixel = buffer.getInt((int) offset);
                    } else {
                        pixel = (buffer.get((int) offset) & 0xFF)
                                | ((buffer.get((int) offset + 1) & 0xFF) << 8)
                                | ((buffer.get((int) offset + 2) & 0xFF) << 16);
                    }
                    int r = extractChannel(pixel, redMask);
                    int g = extractChannel(pixel, greenMask);
                    int b = extractChannel(pixel, blueMask);
                    int a = alphaMask != 0 ? extractChannel(pixel, alphaMask) : 255;
                    if (a != 0) {
                        alphaSeen = true;
                    }
                    image.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
                }
            }
            if (!alphaSeen && bpp == 32) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        image.setRGB(x, y, image.getRGB(x, y) | 0xFF000000);
                    }
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", out) || out.size() == 0) {
                return null;
            }
            return out.toByteArray();
        } catch (Throwable t) {
            System.out.println("[Chat Remastered] Win32 DIB decode failed: " + t);
            return null;
        }
    }

    private static int extractChannel(int pixel, int mask) {
        if (mask == 0) {
            return 255;
        }
        int shift = Integer.numberOfTrailingZeros(mask);
        int bits = Integer.bitCount(mask);
        int value = (pixel & mask) >>> shift;
        int max = (1 << bits) - 1;
        if (max <= 0) {
            return 255;
        }
        return (value * 255 + max / 2) / max;
    }

    private static Win32 win32() {
        return Win32Holder.INSTANCE;
    }

    private static final class Win32Holder {
        static final Win32 INSTANCE = create();

        private static Win32 create() {
            try {
                Linker linker = Linker.nativeLinker();
                SymbolLookup user32 = SymbolLookup.libraryLookup("user32", Arena.global());
                SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
                SymbolLookup gdi32 = SymbolLookup.libraryLookup("gdi32", Arena.global());
                MethodHandle openClipboard = linker.downcallHandle(
                        user32.find("OpenClipboard").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
                MethodHandle closeClipboard = linker.downcallHandle(
                        user32.find("CloseClipboard").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT));
                MethodHandle isAvailable = linker.downcallHandle(
                        user32.find("IsClipboardFormatAvailable").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
                MethodHandle getClipboardData = linker.downcallHandle(
                        user32.find("GetClipboardData").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
                MethodHandle globalLock = linker.downcallHandle(
                        kernel32.find("GlobalLock").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                MethodHandle globalUnlock = linker.downcallHandle(
                        kernel32.find("GlobalUnlock").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
                MethodHandle globalSize = linker.downcallHandle(
                        kernel32.find("GlobalSize").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
                MethodHandle getDC = linker.downcallHandle(
                        user32.find("GetDC").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                MethodHandle releaseDC = linker.downcallHandle(
                        user32.find("ReleaseDC").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                MethodHandle getDIBits = linker.downcallHandle(
                        gdi32.find("GetDIBits").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
                MethodHandle registerClipboardFormat = linker.downcallHandle(
                        user32.find("RegisterClipboardFormatW").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
                return new Win32(openClipboard, closeClipboard, isAvailable, getClipboardData,
                        globalLock, globalUnlock, globalSize, getDC, releaseDC, getDIBits, registerClipboardFormat);
            } catch (Throwable t) {
                System.out.println("[Chat Remastered] Win32 clipboard unavailable: " + t);
                return null;
            }
        }
    }

    private record Win32(
            MethodHandle openClipboardHandle,
            MethodHandle closeClipboardHandle,
            MethodHandle isAvailableHandle,
            MethodHandle getClipboardDataHandle,
            MethodHandle globalLockHandle,
            MethodHandle globalUnlockHandle,
            MethodHandle globalSizeHandle,
            MethodHandle getDCHandle,
            MethodHandle releaseDCHandle,
            MethodHandle getDIBitsHandle,
            MethodHandle registerClipboardFormatHandle
    ) {
        int pngFormat() throws Throwable {
            if (pngFormatCache < 0) {
                try (Arena arena = Arena.ofConfined()) {
                    MemorySegment name = arena.allocateFrom("PNG");
                    pngFormatCache = (Integer) registerClipboardFormatHandle.invokeWithArguments(name);
                }
            }
            return pngFormatCache;
        }

        boolean openClipboard(MemorySegment hwnd) throws Throwable {
            return (Integer) openClipboardHandle.invokeWithArguments(hwnd) != 0;
        }

        void closeClipboard() throws Throwable {
            closeClipboardHandle.invokeWithArguments();
        }

        boolean isAvailable(int format) throws Throwable {
            return (Integer) isAvailableHandle.invokeWithArguments(format) != 0;
        }

        MemorySegment getClipboardData(int format) throws Throwable {
            return (MemorySegment) getClipboardDataHandle.invokeWithArguments(format);
        }

        MemorySegment globalLock(MemorySegment handle) throws Throwable {
            return (MemorySegment) globalLockHandle.invokeWithArguments(handle);
        }

        void globalUnlock(MemorySegment handle) throws Throwable {
            globalUnlockHandle.invokeWithArguments(handle);
        }

        long globalSize(MemorySegment handle) throws Throwable {
            return (Long) globalSizeHandle.invokeWithArguments(handle);
        }

        MemorySegment getDC(MemorySegment hwnd) throws Throwable {
            return (MemorySegment) getDCHandle.invokeWithArguments(hwnd);
        }

        void releaseDC(MemorySegment hwnd, MemorySegment dc) throws Throwable {
            releaseDCHandle.invokeWithArguments(hwnd, dc);
        }

        int getDIBits(MemorySegment dc, MemorySegment bitmap, int startScan, int scanLines, MemorySegment bits, MemorySegment bitmapInfo) throws Throwable {
            return (Integer) getDIBitsHandle.invokeWithArguments(dc, bitmap, startScan, scanLines, bits, bitmapInfo, DIB_RGB_COLORS);
        }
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
