package dev.errnick.chatremastered.mixin;

import dev.errnick.chatremastered.client.ChatMentionHighlighter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatComponent.class)
public class ChatPingMixin {

    @ModifyVariable(method = "addMessage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Component cr$highlightMention(Component message) {
        return ChatMentionHighlighter.apply(message).component();
    }

    @Inject(method = "addMessage", at = @At("TAIL"))
    private void cr$playPing(Component message, MessageSignature signature, GuiMessageSource source,
                             GuiMessageTag tag, CallbackInfo ci) {
        if (source != GuiMessageSource.PLAYER) return;
        if (!ChatMentionHighlighter.shouldPing(message)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        SimpleSoundInstance sound = new SimpleSoundInstance(
                SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.AMBIENT, 1000.0f, 0.4f,
                RandomSource.create(), mc.player.getX(), mc.player.getY(), mc.player.getZ());
        mc.getSoundManager().play(sound);
    }
}
