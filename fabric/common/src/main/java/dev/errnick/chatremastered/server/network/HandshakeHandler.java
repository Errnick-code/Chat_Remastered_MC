package dev.errnick.chatremastered.server.network;

import dev.errnick.chatremastered.network.ModProtocol;
import dev.errnick.chatremastered.network.packet.ClientHelloPacket;
import dev.errnick.chatremastered.network.packet.HandshakeErrorPacket;
import dev.errnick.chatremastered.network.packet.PhotoDeniedPacket;
import dev.errnick.chatremastered.network.packet.ServerConfigPacket;
import dev.errnick.chatremastered.network.packet.ServerHelloPacket;
import dev.errnick.chatremastered.server.ChatRemasteredState;
import dev.errnick.chatremastered.server.config.ServerConfig;
import dev.errnick.chatremastered.server.config.ServerConfigLoader;
import dev.errnick.chatremastered.server.moderation.ModerationActions;
import dev.errnick.chatremastered.tcp.ImageTcpServer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public final class HandshakeHandler {

    public static String ensureToken(ServerPlayer player) {
        String token = ChatRemasteredState.playerTokens.get(player.getUUID());
        if (token == null) {
            token = UUID.randomUUID().toString();
            ChatRemasteredState.playerTokens.put(player.getUUID(), token);
            if (!ChatRemasteredState.isPhotoBanned(player.getUUID())) {
                ImageTcpServer.addToken(token);
            }
        }
        return token;
    }

    public static void sendInitial(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, ServerHelloPacket.TYPE)) {
            return;
        }
        boolean first = ChatRemasteredState.modPlayers.add(player.getUUID());
        String uploadToken = ensureToken(player);
        ServerConfig config = ServerConfigLoader.loadOrCreate(player.level().getServer().getServerDirectory());
        ServerPlayNetworking.send(player, new ServerHelloPacket(ModProtocol.MOD_PROTOCOL_VERSION));
        sendConfig(player, config, uploadToken);
        sendNotices(player);
        if (first) {
            System.out.println("[Chat Remastered] Image endpoint sent to " + player.getName().getString()
                    + ": " + (config.imageHost().isBlank() ? "<auto>" : config.imageHost())
                    + ":" + config.imagePublicPort() + " (local bind " + config.imagePort() + ")");
        }
    }

    private static void sendConfig(ServerPlayer player, ServerConfig config, String uploadToken) {
        ServerPlayNetworking.send(
                player,
                new ServerConfigPacket(config.resolution(), config.imagePublicPort(), uploadToken,
                        config.photoCooldownSeconds(), config.gifEnabled(), config.gifMaxDim(),
                        config.maxPhotosPerMessage(), config.imageHost())
        );
    }

    private static void sendNotices(ServerPlayer player) {
        if (ChatRemasteredState.isPhotoBanned(player.getUUID())) {
            ServerPlayNetworking.send(player, new PhotoDeniedPacket("banned"));
        } else if (ModerationActions.isEffectivelyMuted(player.getUUID())) {
            ServerPlayNetworking.send(player, new PhotoDeniedPacket("muted"));
        }
    }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(ClientHelloPacket.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            var server = context.server();
            String clientVersion = payload.clientProtocolVersion();

            boolean versionMismatch = !clientVersion.equals(ModProtocol.MOD_PROTOCOL_VERSION);
            if (versionMismatch) {
                ServerPlayNetworking.send(
                        player,
                        new HandshakeErrorPacket(
                                "§eВерсия мода отличается: сервер v" + ModProtocol.MOD_PROTOCOL_VERSION
                                        + ", клиент v" + clientVersion
                                        + ". Часть функций может работать нестабильно."
                        )
                );
                System.out.println("[Chat Remastered] " + player.getName().getString()
                        + " has mismatched mod version (continuing anyway): client v" + clientVersion
                        + ", server v" + ModProtocol.MOD_PROTOCOL_VERSION);
            }

            boolean firstHello = ChatRemasteredState.modPlayers.add(player.getUUID());
            String uploadToken = ensureToken(player);
            ServerConfig config = ServerConfigLoader.loadOrCreate(server.getServerDirectory());
            sendConfig(player, config, uploadToken);
            sendNotices(player);
            if (firstHello) {
                System.out.println("[Chat Remastered] Handshake complete with " + player.getName().getString()
                        + " (protocol v" + clientVersion + ")");
            }
        });
    }

    private HandshakeHandler() {
    }
}
