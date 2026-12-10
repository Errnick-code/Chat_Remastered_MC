package dev.errnick.chatremastered.client.ui;

import net.minecraft.resources.ResourceLocation;

public enum CrIcon {
    REPLY("reply", "\u21a9"),
    COPY("copy", "\ud83d\udccb"),
    LINK("link", "\ud83d\udd17"),
    SCREEN("link_ip", "\ud83d\udda5"),
    PLAY("play", "\u25b6"),
    CODE("code", "\u29c9"),
    SAVE("save", "\ud83d\udcbe"),
    TRASH("trash", "\ud83d\uddd1"),
    SHIELD("op_delete", "\ud83d\udee1"),
    FOLDER("folder", "\ud83d\udcc1"),
    OPEN("open", "\ud83d\udcc2"),
    IMAGE("image", "\ud83d\uddbc"),
    PLUS("plus", "\u2795"),
    CLOSE("close", "\u2715"),
    SIMPLE_CLOSE("simple_close", "\u2716");

    private final String id;
    private final String legacy;
    private Boolean available;

    CrIcon(String id, String legacy) {
        this.id = id;
        this.legacy = legacy;
    }

    public String id() {
        return id;
    }

    public ResourceLocation texture() {
        return ResourceLocation.fromNamespaceAndPath("chat-remastered", "textures/gui/icons/" + id + ".png");
    }

    public synchronized boolean available() {
        if (available == null) {
            available = CrIcon.class.getResourceAsStream(
                    "/assets/chat-remastered/textures/gui/icons/" + id + ".png") != null;
        }
        return available;
    }

    public static CrIcon fromLegacy(String symbol) {
        if (symbol == null || symbol.isEmpty()) {
            return null;
        }
        for (CrIcon icon : values()) {
            if (icon.legacy.equals(symbol)) {
                return icon;
            }
        }
        return null;
    }
}
