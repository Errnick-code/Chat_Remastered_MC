package dev.errnick.chatremastered;

import dev.errnick.chatremastered.client.ClientCompat;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class ChatRemasteredConfigScreen {

    private ChatRemasteredConfigScreen() {
    }

    public static Screen build(Screen parent) {
        ConfigBuilder builder = ConfigBuilder.create()
                .setParentScreen(parent)
                .setTitle(Component.translatable("chat-remastered.config_title"));

        builder.setSavingRunnable(ChatRemasteredConfig::saveConfig);

        ConfigEntryBuilder entryBuilder = builder.entryBuilder();

        ConfigCategory chat = builder.getOrCreateCategory(Component.translatable("chat-remastered.section_chat"));

        chat.addEntry(entryBuilder
                .startIntSlider(Component.translatable("chat-remastered.closed_chat_lines_slider_label"),
                        ChatRemasteredConfig.getClosedChatLines(), 8, 20)
                .setDefaultValue(10)
                .setTextGetter(v -> Component.translatable("chat-remastered.closed_chat_lines_slider", v))
                .setTooltip(Component.translatable("chat-remastered.closed_chat_lines_slider_tooltip"))
                .setSaveConsumer(v -> {
                    ChatRemasteredConfig.setClosedChatLines(v);
                    var mc = net.minecraft.client.Minecraft.getInstance();
                    if (mc != null) {
                        ClientCompat.chat(mc).rescaleChat();
                    }
                })
                .build());

        chat.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.fullscreen_chat_label"),
                        ChatRemasteredConfig.getFullscreenChat())
                .setDefaultValue(false)
                .setYesNoTextSupplier(v -> v
                        ? Component.translatable("chat-remastered.chat_height_fullscreen")
                        : Component.translatable("chat-remastered.chat_height_vanilla"))
                .setTooltip(Component.translatable("chat-remastered.fullscreen_chat_tooltip"))
                .setSaveConsumer(v -> {
                    ChatRemasteredConfig.setFullscreenChat(v);
                    var mc = net.minecraft.client.Minecraft.getInstance();
                    if (mc != null) {
                        ClientCompat.chat(mc).rescaleChat();
                    }
                })
                .build());

        chat.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.chat_history_limit_label"),
                        ChatRemasteredConfig.getChatHistoryLimitEnabled())
                .setDefaultValue(false)
                .setTooltip(Component.translatable("chat-remastered.chat_history_limit_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setChatHistoryLimitEnabled)
                .build());

        chat.addEntry(entryBuilder
                .startIntSlider(Component.translatable("chat-remastered.chat_history_lines_label"),
                        ChatRemasteredConfig.getChatHistoryLines(), 200, 30000)
                .setDefaultValue(2000)
                .setTextGetter(v -> Component.translatable("chat-remastered.chat_history_lines_slider", v))
                .setTooltip(Component.translatable("chat-remastered.chat_history_lines_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setChatHistoryLines)
                .build());

        chat.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.chat_selection_label"),
                        ChatRemasteredConfig.getChatSelectionEnabled())
                .setDefaultValue(false)
                .setTooltip(Component.translatable("chat-remastered.chat_selection_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setChatSelectionEnabled)
                .build());

        chat.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.ping_label"),
                        ChatRemasteredConfig.getPingEnabled())
                .setDefaultValue(true)
                .setTooltip(Component.translatable("chat-remastered.ping_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setPingEnabled)
                .build());

        chat.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.ping_no_at_label"),
                        ChatRemasteredConfig.getPingWithoutAt())
                .setDefaultValue(true)
                .setTooltip(Component.translatable("chat-remastered.ping_no_at_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setPingWithoutAt)
                .build());

        chat.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.group_identical_label"),
                        ChatRemasteredConfig.getGroupIdenticalMessages())
                .setDefaultValue(false)
                .setTooltip(Component.translatable("chat-remastered.group_identical_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setGroupIdenticalMessages)
                .build());

        chat.addEntry(entryBuilder
                .startColorField(Component.translatable("chat-remastered.link_color_normal_label"),
                        ChatRemasteredConfig.getLinkColorNormal())
                .setDefaultValue(0x55AAFF)
                .setTooltip(Component.translatable("chat-remastered.link_color_normal_tooltip"))
                .setSaveConsumer(v -> ChatRemasteredConfig.setLinkColorNormal(v))
                .build());

        chat.addEntry(entryBuilder
                .startColorField(Component.translatable("chat-remastered.link_color_pressed_label"),
                        ChatRemasteredConfig.getLinkColorPressed())
                .setDefaultValue(0xB36BFF)
                .setTooltip(Component.translatable("chat-remastered.link_color_pressed_tooltip"))
                .setSaveConsumer(v -> ChatRemasteredConfig.setLinkColorPressed(v))
                .build());

        chat.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.link_open_label"),
                        ChatRemasteredConfig.getLinkOpenEnabled())
                .setDefaultValue(true)
                .setTooltip(Component.translatable("chat-remastered.link_open_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setLinkOpenEnabled)
                .build());

        ConfigCategory photo = builder.getOrCreateCategory(Component.translatable("chat-remastered.section_photo"));

        photo.addEntry(entryBuilder
                .startIntSlider(Component.translatable("chat-remastered.preview_scale_slider_label"),
                        Math.round(ChatRemasteredConfig.getPreviewScale() * 100), 50, 200)
                .setDefaultValue(100)
                .setTextGetter(v -> Component.translatable("chat-remastered.preview_scale_slider", (Math.round(v / 5.0) * 5) + "%"))
                .setTooltip(Component.translatable("chat-remastered.preview_scale_slider_tooltip"))
                .setSaveConsumer(v -> ChatRemasteredConfig.setPreviewScale(v / 100.0f))
                .build());

        photo.addEntry(entryBuilder
                .startIntSlider(Component.translatable("chat-remastered.input_scale_slider_label"),
                        Math.round(ChatRemasteredConfig.getInputPreviewScale() * 100), 50, 200)
                .setDefaultValue(100)
                .setTextGetter(v -> Component.translatable("chat-remastered.input_scale_slider", (Math.round(v / 5.0) * 5) + "%"))
                .setTooltip(Component.translatable("chat-remastered.input_scale_slider_tooltip"))
                .setSaveConsumer(v -> ChatRemasteredConfig.setInputPreviewScale(v / 100.0f))
                .build());

        photo.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.group_photos_row_mode_label"),
                        ChatRemasteredConfig.getGroupPhotosRowMode())
                .setDefaultValue(false)
                .setYesNoTextSupplier(v -> v
                        ? Component.translatable("chat-remastered.group_photos_row_mode_row")
                        : Component.translatable("chat-remastered.group_photos_row_mode_strip"))
                .setTooltip(Component.translatable("chat-remastered.group_photos_row_mode_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setGroupPhotosRowMode)
                .build());

        photo.addEntry(entryBuilder
                .startSelector(Component.translatable("chat-remastered.remove_anim_label"),
                        new Integer[]{0, 1, 2}, ChatRemasteredConfig.getRemoveAnimMode())
                .setDefaultValue(0)
                .setNameProvider(v -> switch (v) {
                    case 1 -> Component.translatable("chat-remastered.remove_anim_shatter_small");
                    case 2 -> Component.translatable("chat-remastered.remove_anim_shatter_large");
                    default -> Component.translatable("chat-remastered.remove_anim_fly");
                })
                .setTooltip(Component.translatable("chat-remastered.remove_anim_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setRemoveAnimMode)
                .build());

        photo.addEntry(entryBuilder
                .startBooleanToggle(Component.translatable("chat-remastered.screenshots_panel_side_label"),
                        ChatRemasteredConfig.getScreenshotsPanelOnLeft())
                .setDefaultValue(false)
                .setYesNoTextSupplier(v -> v
                        ? Component.translatable("chat-remastered.screenshots_panel_side_left")
                        : Component.translatable("chat-remastered.screenshots_panel_side_right"))
                .setTooltip(Component.translatable("chat-remastered.screenshots_panel_side_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setScreenshotsPanelOnLeft)
                .build());

        photo.addEntry(entryBuilder
                .startSelector(Component.translatable("chat-remastered.date_format_label"),
                        new Integer[]{0, 1, 2, 3, 4}, ChatRemasteredConfig.getDateFormatMode())
                .setDefaultValue(0)
                .setNameProvider(v -> Component.literal(ChatRemasteredConfig.DATE_FORMATS[v]))
                .setTooltip(Component.translatable("chat-remastered.date_format_tooltip"))
                .setSaveConsumer(ChatRemasteredConfig::setDateFormatMode)
                .build());

        return builder.build();
    }
}
