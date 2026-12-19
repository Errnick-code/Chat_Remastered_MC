package dev.errnick.chatremastered.client;

import dev.errnick.chatremastered.ChatRemasteredConfig;
import dev.errnick.chatremastered.ChatRemasteredStore;
import dev.errnick.chatremastered.ImageCache;
import dev.errnick.chatremastered.ImageDiskCache;
import dev.errnick.chatremastered.TcpImageClient;
import dev.errnick.chatremastered.network.ModProtocol;
import dev.errnick.chatremastered.network.packet.ClientHelloPacket;
import dev.errnick.chatremastered.network.packet.EntityChatPacket;
import dev.errnick.chatremastered.network.packet.EntityMobChatPacket;
import dev.errnick.chatremastered.network.packet.BlockChatPacket;
import dev.errnick.chatremastered.network.packet.HandshakeErrorPacket;
import dev.errnick.chatremastered.network.packet.ImageChatPacket;
import dev.errnick.chatremastered.network.packet.ImageDeletedPacket;
import dev.errnick.chatremastered.network.packet.ImageErrorPacket;
import dev.errnick.chatremastered.network.packet.ItemChatPacket;
import dev.errnick.chatremastered.network.packet.PhotoDeniedPacket;
import dev.errnick.chatremastered.network.packet.PhotoUnbannedPacket;
import dev.errnick.chatremastered.network.packet.ReplyChatPacket;
import dev.errnick.chatremastered.network.packet.ServerConfigPacket;
import dev.errnick.chatremastered.network.packet.ServerHelloPacket;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;

import java.net.InetSocketAddress;

public final class NetworkPacketHandlers {

    private NetworkPacketHandlers() {
    }

    public static void register() {
        registerConnectionEvents();
        registerHandshakePackets();
        registerImagePackets();
        registerModerationPackets();
        registerChatPackets();
    }

    private static final int HANDSHAKE_NO_CHANNEL_ATTEMPTS = 6;
    private static final int HANDSHAKE_RETRY_MAX_ATTEMPTS = 20;
    private static final long HANDSHAKE_RETRY_DELAY_MS = 1000L;

    private static boolean handshakeVersionWarned = false;

    private static volatile Object lastJoinHandler = null;
    private static volatile long lastHelloSentMs = 0L;
    private static volatile Thread watchdogThread = null;

    private static void registerConnectionEvents() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (handler == lastJoinHandler) {
                return;
            }
            lastJoinHandler = handler;
            if (ChatRemasteredConfig.isHandshakeComplete()) {
                ChatRemasteredConfig.beginRehandshake();
            } else {
                ChatRemasteredConfig.resetSession();
            }
            handshakeVersionWarned = false;
            Minecraft mc = Minecraft.getInstance();
            String host;
            if (mc.isLocalServer()) {
                host = "127.0.0.1";
            } else {
                var addr = handler.getConnection().getRemoteAddress();
                if (addr instanceof InetSocketAddress inet) {
                    String ip = inet.getAddress() != null ? inet.getAddress().getHostAddress() : inet.getHostString();
                    host = (ip == null || ip.isBlank()) ? "127.0.0.1" : ip;
                } else {
                    String raw = addr != null ? addr.toString() : "";
                    int slash = raw.lastIndexOf('/');
                    String afterSlash = slash >= 0 ? raw.substring(slash + 1) : raw;
                    int colon = afterSlash.indexOf(':');
                    String parsed = (colon >= 0 ? afterSlash.substring(0, colon) : afterSlash).trim();
                    host = parsed.isBlank() ? "127.0.0.1" : parsed;
                }
            }
            ChatRemasteredConfig.setServerHost(host);
            System.out.println("[Chat Remastered] Server host resolved: " + ChatRemasteredConfig.getServerHost());

            int generation = ChatRemasteredConfig.getSessionGeneration();
            Thread hello = new Thread(() -> {
                try {
                    Thread.sleep(400L);
                } catch (InterruptedException e) {
                    return;
                }
                mc.execute(() -> sendHello(generation));
            });
            hello.setDaemon(true);
            hello.start();

            startHandshakeWatchdog(generation);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (handler != lastJoinHandler) {
                return;
            }
            lastJoinHandler = null;
            int generationAtDisconnect = ChatRemasteredConfig.getSessionGeneration();
            client.execute(() -> {
                boolean stillInWorld = client.player != null && client.getConnection() != null;
                if (!stillInWorld && generationAtDisconnect == ChatRemasteredConfig.getSessionGeneration()) {
                    ChatRemasteredConfig.resetSession();
                    ImageCache.clear();
                    ChatRemasteredStore.clear();
                }
            });
        });
    }

    private static void sendHello(int generation) {
        sendHello(generation, false);
    }

    private static void sendHello(int generation, boolean force) {
        if (generation != ChatRemasteredConfig.getSessionGeneration()
                || (!force && ChatRemasteredConfig.isHandshakeComplete())
                || ChatRemasteredConfig.isHandshakeIncompatible()
                || ChatRemasteredConfig.isHandshakeFailed()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) {
            return;
        }
        boolean canSend = false;
        try {
            canSend = ClientPlayNetworking.canSend(ClientHelloPacket.TYPE);
        } catch (Throwable ignored) {
        }
        try {
            if (canSend) {
                ClientPlayNetworking.send(new ClientHelloPacket(ModProtocol.MOD_PROTOCOL_VERSION));
            } else {
                mc.getConnection().send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                        new ClientHelloPacket(ModProtocol.MOD_PROTOCOL_VERSION)));
            }
            lastHelloSentMs = System.currentTimeMillis();
        } catch (Throwable e) {
            System.out.println("[Chat Remastered] ClientHello send failed: " + e.getMessage());
        }
    }

    private static void failHandshake(int generation, String messageKey) {
        if (generation != ChatRemasteredConfig.getSessionGeneration()
                || ChatRemasteredConfig.isHandshakeComplete()
                || ChatRemasteredConfig.isHandshakeIncompatible()) {
            return;
        }
        ChatRemasteredConfig.setHandshakeFailed(true);
        System.out.println("[Chat Remastered] Handshake failed: " + messageKey);
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (generation != ChatRemasteredConfig.getSessionGeneration() || mc.getConnection() == null) {
                return;
            }
            ClientCompat.chat(mc).addClientSystemMessage(Component.literal(
                    "§8[Chat Remastered] §c✘ " + ChatRemasteredConfig.tr(messageKey)));
        });
    }

    public static void ensureWatchdogRunning() {
        Thread current = watchdogThread;
        if (current == null || !current.isAlive()) {
            startHandshakeWatchdog(ChatRemasteredConfig.getSessionGeneration());
        }
    }

    private static void startHandshakeWatchdog(int generation) {
        Thread thread = new Thread(() -> {
            boolean everCouldSend = false;
            int attempt = 0;
            while (generation == ChatRemasteredConfig.getSessionGeneration()) {
                try {
                    Thread.sleep(HANDSHAKE_RETRY_DELAY_MS);
                } catch (InterruptedException e) {
                    return;
                }
                try {
                if (generation != ChatRemasteredConfig.getSessionGeneration()) {
                    return;
                }
                Minecraft mc = Minecraft.getInstance();
                if (mc == null || mc.getConnection() == null) {
                    continue;
                }
                if (ChatRemasteredConfig.isHandshakeComplete()
                        || ChatRemasteredConfig.isHandshakeIncompatible()
                        || ChatRemasteredConfig.isHandshakeFailed()) {
                    attempt = 0;
                    everCouldSend = false;
                    continue;
                }
                attempt++;
                if (ClientPlayNetworking.canSend(ClientHelloPacket.TYPE)) {
                    everCouldSend = true;
                }
                if (attempt == HANDSHAKE_NO_CHANNEL_ATTEMPTS && !everCouldSend && lastHelloSentMs == 0L) {
                    failHandshake(generation, "chat-remastered.handshake_failed_no_mod");
                    attempt = 0;
                    continue;
                }
                if (attempt > HANDSHAKE_RETRY_MAX_ATTEMPTS) {
                    failHandshake(generation, everCouldSend
                            ? "chat-remastered.handshake_failed_no_answer"
                            : "chat-remastered.handshake_failed_no_mod");
                    attempt = 0;
                    continue;
                }
                mc.execute(() -> sendHello(generation));
                } catch (Throwable t) {
                    System.out.println("[Chat Remastered] Watchdog iteration failed: " + t);
                }
            }
        });
        thread.setDaemon(true);
        watchdogThread = thread;
        thread.start();
    }

    private static void registerHandshakePackets() {
        ClientPlayNetworking.registerGlobalReceiver(ServerHelloPacket.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    String serverVersion = payload.serverProtocolVersion();
                    ChatRemasteredConfig.setServerHasModVersion(serverVersion);
                    ChatRemasteredConfig.setHandshakeFailed(false);
                    if (System.currentTimeMillis() - lastHelloSentMs > 3000L) {
                        sendHello(ChatRemasteredConfig.getSessionGeneration(), true);
                    }
                    if (!handshakeVersionWarned && !serverVersion.equals(ModProtocol.MOD_PROTOCOL_VERSION)) {
                        handshakeVersionWarned = true;
                        ChatComponent chat = ClientCompat.chat(Minecraft.getInstance());

                        boolean serverNewer = NickFormatting.compareModVersions(serverVersion, ModProtocol.MOD_PROTOCOL_VERSION) > 0;
                        if (serverNewer) {
                            chat.addClientSystemMessage(Component.literal(
                                    "§8[Chat Remastered] §e⚠ На сервере установлена более новая версия мода (v" + serverVersion
                                            + "), у вас v" + ModProtocol.getModVersion() + ". Рекомендуется обновить мод."));
                        } else {
                            chat.addClientSystemMessage(Component.literal(
                                    "§8[Chat Remastered] §e⚠ Протокол сервера устарел (v" + serverVersion
                                            + "), у вас v" + ModProtocol.getModVersion()
                                            + ". Часть функций может работать нестабильно, пока сервер не обновит мод."));
                        }
                    }
                }));

        ClientPlayNetworking.registerGlobalReceiver(ServerConfigPacket.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    boolean announceConnect = !ChatRemasteredConfig.isHandshakeComplete();
                    ChatRemasteredConfig.setHandshakeComplete(true);
                    ChatRemasteredConfig.setHandshakeFailed(false);
                    String res = payload.resolution();
                    if (res.equals("360") || res.equals("480") || res.equals("720") || res.equals("HD") || res.equals("2K")) {
                        ChatRemasteredConfig.setResolution(res);
                    }
                    String publicHost = payload.imageHost();
                    if (publicHost != null && !publicHost.isBlank()) {
                        ChatRemasteredConfig.setServerHost(publicHost);
                    }
                    ChatRemasteredConfig.setImagePort(payload.imagePublicPort());
                    if (announceConnect) {
                        System.out.println("[Chat Remastered] Image endpoint: "
                                + ChatRemasteredConfig.getServerHost() + ":" + ChatRemasteredConfig.getImagePort());
                    }
                    ChatRemasteredConfig.setUploadToken(payload.uploadToken());
                    ChatRemasteredConfig.setCooldownSeconds(Math.max(payload.photoCooldownSeconds(), 0));
                    ChatRemasteredConfig.setGifEnabled(payload.gifEnabled());

                    ChatRemasteredConfig.setGifMaxDimServer(payload.gifMaxDim());
                    ChatRemasteredConfig.setMaxPhotosPerMessage(payload.maxPhotosPerMessage());
                    if (!announceConnect) {
                        return;
                    }
                    Thread thread = new Thread(() -> pingTcpServer(context.client(), true));
                    thread.setDaemon(true);
                    thread.start();
                }));

        ClientPlayNetworking.registerGlobalReceiver(HandshakeErrorPacket.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    ChatRemasteredConfig.setHandshakeIncompatible(true);
                    ClientCompat.chat(Minecraft.getInstance()).addClientSystemMessage(
                            Component.literal("§8[§bChat Remastered§8] §c❌ " + payload.reason()));
                }));
    }

    private static void pingTcpServer(Minecraft mc, boolean announce) {
        boolean ok = TcpImageClient.ping();
        ChatRemasteredConfig.setServerReachable(ok);
        if (!announce) {
            return;
        }
        mc.execute(() -> {
            if (ok) {
                ClientCompat.chat(mc).addClientSystemMessage(Component.literal("§8[Chat Remastered] §a✔ " + ChatRemasteredConfig.tr(
                        "chat-remastered.connected", (Object) ("§7" + ChatRemasteredConfig.getResolution() + "§a"))));
            } else {

                ClientCompat.chat(mc).addClientSystemMessage(Component.literal("§8[Chat Remastered] §c✘ " + ChatRemasteredConfig.tr(
                        "chat-remastered.no_tcp_connect")));
            }
        });
    }

    private static void registerImagePackets() {
        ClientPlayNetworking.registerGlobalReceiver(ImageDeletedPacket.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    ImageCache.markDeleted(payload.imageId(), payload.byAdmin());
                    if (ClientCompat.screen(context.client()) instanceof dev.errnick.chatremastered.ImageViewerScreen viewer) {
                        viewer.cr$onImageDeletedExternally(payload.imageId());
                    }
                }));

        ClientPlayNetworking.registerGlobalReceiver(ImageErrorPacket.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    String imageId = payload.imageId();
                    String reason = payload.reason();

                    boolean hasLocalData = ImageCache.getFullData(imageId) != null
                            || ImageDiskCache.exists(imageId);
                    if (!hasLocalData) {
                        ImageCache.markError(imageId);

                    }

                    if (hasLocalData && ChatRemasteredStore.shouldSuppressImageErrorPacket(imageId)) {
                        return;
                    }
                    String msg;
                    switch (reason) {
                        case "timeout" -> msg = hasLocalData
                                ? "§eФото отправлено локально, но сервер не подтвердил получение файла. Другие игроки могут не увидеть его."
                                : "§cФото не удалось загрузить: сервер не получил файл вовремя.";
                        case "decode_error" -> msg = "§cФото не удалось обработать: ошибка декодирования.";
                        case "too_many_photos" -> msg = "§cСервер отклонил группу фото: превышен лимит фото за раз.";
                        default -> msg = hasLocalData
                                ? "§eСервер прислал неизвестный ответ (возможно, версии мода расходятся)."
                                : "§cСервер прислал неизвестный ответ (возможно, версии мода расходятся).";
                    }
                    ClientCompat.chat(Minecraft.getInstance()).addClientSystemMessage(Component.literal("§8[Chat Remastered] " + msg));
                }));
    }

    private static void registerModerationPackets() {
        ClientPlayNetworking.registerGlobalReceiver(PhotoUnbannedPacket.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    ChatRemasteredConfig.setBanned(false);
                    ChatRemasteredConfig.setMuted(false);
                    ChatRemasteredConfig.setUploadToken(payload.newUploadToken());
                    ClientCompat.chat(Minecraft.getInstance()).addClientSystemMessage(
                            Component.literal("§8[Chat Remastered] §a✔ " + ChatRemasteredConfig.tr("chat-remastered.unmuted")));
                }));

        ClientPlayNetworking.registerGlobalReceiver(PhotoDeniedPacket.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    switch (payload.reason()) {
                        case "banned" -> {
                            ChatRemasteredConfig.setBanned(true);
                            ClientCompat.chat(Minecraft.getInstance()).addClientSystemMessage(
                                    Component.literal("§c[Chat Remastered] " + ChatRemasteredConfig.tr("chat-remastered.banned")));
                        }
                        case "muted" -> {
                            ChatRemasteredConfig.setMuted(true);
                            ClientCompat.chat(Minecraft.getInstance()).addClientSystemMessage(
                                    Component.literal("§c[Chat Remastered] " + ChatRemasteredConfig.tr("chat-remastered.muted")));
                        }

                        case "muted_silent" -> ChatRemasteredConfig.setMuted(true);

                        default -> ClientCompat.chat(Minecraft.getInstance()).addClientSystemMessage(
                                Component.literal("§8[Chat Remastered] §e⚠ Сервер прислал неизвестный ответ — недоступно в этой версии мода."));
                    }
                }));
    }

    private static final int GROUP_ATTACH_MAX_ATTEMPTS = 20;
    private static final long GROUP_ATTACH_RETRY_DELAY_MS = 150L;

    private static void attachGroupedPhotoWithRetry(String groupId, String imageId, int width, int height, int attempt) {
        boolean attached = ChatRemasteredStore.attachToGroup(groupId, imageId);
        if (attached) {
            ChatMessageRenderer.registerAndDownloadGroupedImage(imageId, width, height);
            return;
        }
        if (attempt >= GROUP_ATTACH_MAX_ATTEMPTS) {

            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                ChatMessageRenderer.addImageToChat(mc, imageId, "", "", width, height, Component.empty());
            }
            return;
        }
        new Thread(() -> {
            try {
                Thread.sleep(GROUP_ATTACH_RETRY_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            Minecraft.getInstance().execute(() ->
                    attachGroupedPhotoWithRetry(groupId, imageId, width, height, attempt + 1));
        }).start();
    }

    private static void registerChatPackets() {
        ClientPlayNetworking.registerGlobalReceiver(ImageChatPacket.TYPE, (payload, context) -> {

            boolean alreadyShown = ChatRemasteredStore.getMessageList().stream()
                    .anyMatch(m -> m.getImageId().equals(payload.imageId()));
            if (!alreadyShown) {
                ChatRemasteredStore.markSuppressPhotoMessage(payload.sender(), payload.caption());
            }
            boolean isGroupedFollower = !payload.groupId().isEmpty() && payload.groupIndex() > 0;
            context.client().execute(() -> {
                boolean alreadyShown2 = ChatRemasteredStore.getMessageList().stream()
                        .anyMatch(m -> m.getImageId().equals(payload.imageId()));
                if (alreadyShown2) {
                    return;
                }
                if (isGroupedFollower) {

                    attachGroupedPhotoWithRetry(payload.groupId(), payload.imageId(), payload.width(), payload.height(), 0);
                    return;
                }
                if (!payload.replyToSender().isEmpty() || !payload.replyToImageId().isEmpty()) {

                    ChatMessageRenderer.addImageReplyToChat(context.client(), payload.imageId(), payload.sender(),
                            payload.caption(), payload.width(), payload.height(), payload.senderComponent(),
                            payload.replyToSender(), payload.replyToText(), payload.replyToImageId(), payload.groupId(),
                            payload.groupLabel(), payload.bodyRgb());
                } else {
                    ChatMessageRenderer.addImageToChat(context.client(), payload.imageId(), payload.sender(),
                            payload.caption(), payload.width(), payload.height(), payload.senderComponent(),
                            false, payload.groupId(), payload.groupLabel(), payload.bodyRgb());
                }
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(ReplyChatPacket.TYPE, (payload, context) ->
                context.client().execute(() -> ChatMessageRenderer.addReplyToChat(context.client(), payload.sender(),
                        payload.text(), payload.senderComponent(), payload.replyToSender(), payload.replyToText(),
                        payload.replyToImageId(), payload.groupLabel(), payload.bodyRgb())));

        ClientPlayNetworking.registerGlobalReceiver(EntityChatPacket.TYPE, (payload, context) ->
                context.client().execute(() -> EntityChatRenderer.addEntityToChat(context.client(), payload.sender(),
                        payload.senderComponent(), payload.targetPlayerName(), payload.behavior(), payload.caption(),
                        payload.groupLabel(), payload.bodyRgb())));

        ClientPlayNetworking.registerGlobalReceiver(EntityMobChatPacket.TYPE, (payload, context) ->
                context.client().execute(() -> EntityChatRenderer.addEntityMobToChat(context.client(), payload.sender(),
                        payload.senderComponent(), payload.entityNamespace(), payload.entityPath(), payload.entityNbt(),
                        payload.behavior(), payload.size(), payload.offsetX(), payload.offsetY(), payload.caption(),
                        payload.groupLabel(), payload.bodyRgb())));

        ClientPlayNetworking.registerGlobalReceiver(ItemChatPacket.TYPE, (payload, context) ->
                context.client().execute(() -> EntityChatRenderer.addItemToChat(context.client(), payload.sender(),
                        payload.senderComponent(), payload.itemNamespace(), payload.itemPath(), payload.itemNbt(),
                        payload.caption(), payload.groupLabel(), payload.bodyRgb())));

        ClientPlayNetworking.registerGlobalReceiver(BlockChatPacket.TYPE, (payload, context) ->
                context.client().execute(() -> EntityChatRenderer.addBlockToChat(context.client(), payload.sender(),
                        payload.senderComponent(), payload.blockNamespace(), payload.blockPath(), payload.blockState(),
                        payload.caption(), payload.groupLabel(), payload.bodyRgb())));
    }
}
