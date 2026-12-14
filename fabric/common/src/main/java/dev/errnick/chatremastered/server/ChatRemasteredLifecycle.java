package dev.errnick.chatremastered.server;

import dev.errnick.chatremastered.server.tgbridge.TgBridgeCompat;
import dev.errnick.chatremastered.network.ModProtocol;
import dev.errnick.chatremastered.network.packet.PhotoUnbannedPacket;
import dev.errnick.chatremastered.network.packet.ServerHelloPacket;
import dev.errnick.chatremastered.server.config.ServerConfig;
import dev.errnick.chatremastered.server.config.ServerConfigLoader;
import dev.errnick.chatremastered.server.moderation.BanHammerCompat;
import dev.errnick.chatremastered.tcp.ImageTcpServer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;

import java.net.URI;
import java.util.Iterator;
import java.util.UUID;

public final class ChatRemasteredLifecycle {

    public static void register() {
        registerServerStarted();
        registerServerStopping();
        registerBanHammerUnmutePoll();
        registerJoin();
        registerDisconnect();
    }

    private static void registerServerStarted() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ChatRemasteredState.currentServer = server;
            ServerConfig config = ServerConfigLoader.loadOrCreate(server.getServerDirectory());
            ChatRemasteredState.cachedConfig = config;
            ChatRemasteredState.banList.load(server.getServerDirectory());
            ChatRemasteredState.muteList.load(server.getServerDirectory());

            BanHammerCompat.registerPunishmentListener(uuid -> {
                ChatRemasteredState.bhMutedByUs.add(uuid);
                server.execute(() -> {
                    ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                    if (player != null) {
                        ServerPlayNetworking.send(player,
                                new dev.errnick.chatremastered.network.packet.PhotoDeniedPacket("muted_silent"));
                    }
                });
            });

            if (server.isDedicatedServer()) {
                ImageTcpServer.initCacheDir(server.getServerDirectory().toFile());
            }
            ImageTcpServer.setMaxUploadBytes(8L * 1024 * 1024);
            if (ImageTcpServer.startIfNeeded(config.imagePort())) {
                System.out.println("[Chat Remastered] TCP server started at boot on port " + config.imagePort());
            } else {
                System.out.println("[Chat Remastered] TCP server NOT started: port " + config.imagePort()
                        + " is busy. Change imagePort in config/chat-remastered-server.json5"
                        + " (it must not be the Minecraft server port).");
            }
            System.out.println("[Chat Remastered] Clients will use image endpoint "
                    + (config.imageHost().isBlank() ? "<server address>" : config.imageHost())
                    + ":" + config.imagePublicPort());

            TgBridgeCompat.init(server);
        });
    }

    private static void registerServerStopping() {
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ChatRemasteredState.currentServer = null;
            ChatRemasteredState.pendingBroadcasts.clear();
            ChatRemasteredState.externalPendingBroadcasts.clear();
            ChatRemasteredState.groupStubSent.clear();
            ImageTcpServer.stop();
            TgBridgeCompat.reset();
        });
    }

    private static void registerBanHammerUnmutePoll() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 100 != 0) {
                return;
            }
            if (!BanHammerCompat.isPresent()) {
                return;
            }

            Iterator<UUID> iterator = ChatRemasteredState.bhMutedByUs.iterator();
            while (iterator.hasNext()) {
                UUID uuid = iterator.next();
                if (BanHammerCompat.isMuted(uuid)) {
                    continue;
                }
                iterator.remove();
                boolean wasInOurList = ChatRemasteredState.muteList.remove(uuid);
                if (wasInOurList) {
                    ChatRemasteredState.muteList.save(server);
                }
                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                if (player == null) {
                    continue;
                }
                if (!ChatRemasteredState.isPhotoBanned(uuid)) {
                    String newToken = UUID.randomUUID().toString();
                    ChatRemasteredState.playerTokens.put(uuid, newToken);
                    ImageTcpServer.addToken(newToken);
                    ServerPlayNetworking.send(player, new PhotoUnbannedPacket(newToken));
                    System.out.println("[Chat Remastered] BanHammer unmute detected for " + player.getName().getString()
                            + " — sent PhotoUnbannedPacket");
                }
            }
        });
    }

    private static void registerJoin() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            server.execute(() -> dev.errnick.chatremastered.server.groups.GroupNetwork.sendState(handler.getPlayer()));
            ServerPlayer player = handler.getPlayer();

            Thread thread = new Thread(() -> {
                for (int attempt = 0; attempt < 24; attempt++) {
                    try {
                        Thread.sleep(500L);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (ChatRemasteredState.hasModInstalled(player.getUUID())) {
                        return;
                    }
                    server.execute(() -> {
                        ServerPlayer online = server.getPlayerList().getPlayer(player.getUUID());
                        if (online != null && !ChatRemasteredState.hasModInstalled(online.getUUID())
                                && ServerPlayNetworking.canSend(online, ServerHelloPacket.TYPE)) {
                            ServerPlayNetworking.send(online, new ServerHelloPacket(ModProtocol.MOD_PROTOCOL_VERSION));
                        }
                    });
                }
                if (!ChatRemasteredState.hasModInstalled(player.getUUID())) {
                    server.execute(() -> {
                        ServerPlayer online = server.getPlayerList().getPlayer(player.getUUID());
                        if (online != null) {
                            sendDownloadHint(online);
                        }
                    });
                }
            });
            thread.setDaemon(true);
            thread.start();
        });
    }

    private static void sendDownloadHint(ServerPlayer player) {
        String modrinthUrl = "https://modrinth.com/mod/chat-remastered";
        String locale = player.clientInformation().language();
        Component msg = Component.empty()
                .append(Component.literal("[").withStyle(s -> s.withColor(0x555555)))
                .append(Component.literal("Chat Remastered").withStyle(s -> s.withColor(0x00b0f0).withBold(true)))
                .append(Component.literal("] ").withStyle(s -> s.withColor(0x555555)))
                .append(Component.literal(ServerMessages.text(locale)).withStyle(s -> s.withColor(0xaaaaaa)))
                .append(Component.literal(" ⬇ " + ServerMessages.button(locale)).withStyle(s -> s
                        .withColor(0x1bd96a)
                        .withBold(true)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(modrinthUrl)))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(modrinthUrl).withStyle(s2 -> s2.withColor(0x888888))))));
        player.sendSystemMessage(msg);
    }

    private static void registerDisconnect() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, sender) -> {
            UUID uuid = handler.getPlayer().getUUID();
            ChatRemasteredState.modPlayers.remove(uuid);
            String token = ChatRemasteredState.playerTokens.remove(uuid);
            if (token != null) {
                ImageTcpServer.removeToken(token);
            }
        });
    }

    private ChatRemasteredLifecycle() {
    }
}
