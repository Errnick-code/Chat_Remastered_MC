package dev.errnick.chatremastered.server.network;

import dev.errnick.chatremastered.network.ModProtocol;
import dev.errnick.chatremastered.network.packet.ClientHelloPacket;
import dev.errnick.chatremastered.network.packet.HandshakeErrorPacket;
import dev.errnick.chatremastered.network.packet.PhotoDeniedPacket;
import dev.errnick.chatremastered.network.packet.ServerConfigPacket;
import dev.errnick.chatremastered.server.ChatRemasteredState;
import dev.errnick.chatremastered.server.config.ServerConfig;
import dev.errnick.chatremastered.server.config.ServerConfigLoader;
import dev.errnick.chatremastered.server.moderation.ModerationActions;
import dev.errnick.chatremastered.tcp.ImageTcpServer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public final class HandshakeHandler {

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
            String uploadToken = ChatRemasteredState.playerTokens.get(player.getUUID());
            if (uploadToken == null) {
                uploadToken = UUID.randomUUID().toString();
                ChatRemasteredState.playerTokens.put(player.getUUID(), uploadToken);
                if (!ChatRemasteredState.isPhotoBanned(player.getUUID())) {
                    ImageTcpServer.addToken(uploadToken);
                }
            }

            ServerConfig config = ServerConfigLoader.loadOrCreate(server.getServerDirectory());
            ServerPlayNetworking.send(
                    player,
                    new ServerConfigPacket(config.resolution(), config.imagePublicPort(), uploadToken,
                            config.photoCooldownSeconds(), config.gifEnabled(), config.gifMaxDim(),
                            config.maxPhotosPerMessage(), config.imageHost())
            );
            if (firstHello) {
                System.out.println("[Chat Remastered] Image endpoint sent to " + player.getName().getString()
                        + ": " + (config.imageHost().isBlank() ? "<auto>" : config.imageHost())
                        + ":" + config.imagePublicPort() + " (local bind " + config.imagePort() + ")");
            }

            if (ChatRemasteredState.isPhotoBanned(player.getUUID())) {
                ServerPlayNetworking.send(player, new PhotoDeniedPacket("banned"));
            } else if (ModerationActions.isEffectivelyMuted(player.getUUID())) {
                ServerPlayNetworking.send(player, new PhotoDeniedPacket("muted"));
            }
            if (firstHello) {
                System.out.println("[Chat Remastered] Handshake complete with " + player.getName().getString()
                        + " (protocol v" + clientVersion + ")");
            }
        });
    }

    private HandshakeHandler() {
    }
}
