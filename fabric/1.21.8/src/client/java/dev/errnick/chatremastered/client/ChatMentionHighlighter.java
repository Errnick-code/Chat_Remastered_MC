package dev.errnick.chatremastered.client;

import dev.errnick.chatremastered.ChatRemasteredConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ChatMentionHighlighter {

    public static final int GOLD = 0xFFAA00;

    private ChatMentionHighlighter() {
    }

    public record Result(Component component, boolean mentioned) {
    }

    private record Segment(Style style, String text) {
    }

    public static Result apply(Component message) {
        if (!ChatRemasteredConfig.getPingEnabled() || message == null) {
            return new Result(message, false);
        }
        List<String> names = pingNames();
        if (names.isEmpty()) {
            return new Result(message, false);
        }

        List<Segment> segments = new ArrayList<>();
        message.visit((style, text) -> {
            if (text != null && !text.isEmpty()) {
                segments.add(new Segment(style, text));
            }
            return Optional.empty();
        }, Style.EMPTY);
        if (segments.isEmpty()) {
            return new Result(message, false);
        }

        StringBuilder full = new StringBuilder();
        for (Segment segment : segments) {
            full.append(segment.text());
        }
        String plain = full.toString();
        if (plain.isEmpty()) {
            return new Result(message, false);
        }

        boolean requireAt = !ChatRemasteredConfig.getPingWithoutAt();
        int bodyStart = bodyStart(message, plain, names);
        boolean[] hit = markMentions(plain, names, bodyStart, requireAt);
        boolean any = false;
        for (boolean value : hit) {
            if (value) {
                any = true;
                break;
            }
        }
        if (!any) {
            return new Result(message, false);
        }

        MutableComponent rebuilt = Component.empty();
        int offset = 0;
        for (Segment segment : segments) {
            int length = segment.text().length();
            int start = 0;
            while (start < length) {
                boolean marked = hit[offset + start];
                int end = start + 1;
                while (end < length && hit[offset + end] == marked) {
                    end++;
                }
                Style style = marked ? segment.style().withColor(GOLD) : segment.style();
                rebuilt.append(Component.literal(segment.text().substring(start, end)).withStyle(style));
                start = end;
            }
            offset += length;
        }
        return new Result(rebuilt, true);
    }

    public static boolean shouldPing(Component message) {
        if (!ChatRemasteredConfig.getPingEnabled() || message == null) {
            return false;
        }
        List<String> names = pingNames();
        if (names.isEmpty()) {
            return false;
        }
        String plain = message.getString();
        if (plain.isEmpty()) {
            return false;
        }
        boolean requireAt = !ChatRemasteredConfig.getPingWithoutAt();
        int bodyStart = bodyStart(message, plain, names);
        for (boolean value : markMentions(plain, names, bodyStart, requireAt)) {
            if (value) {
                return true;
            }
        }
        return false;
    }

    public static List<String> pingNames() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            String own = mc.player.getGameProfile().getName();
            if (own != null && !own.isBlank()) {
                return List.of(own);
            }
        }
        return List.of();
    }

    private static int bodyStart(Component message, String plain, List<String> names) {
        if (!isOwnMessage(message, plain, names)) {
            return 0;
        }
        Component sender = senderOf(message);
        if (sender != null) {
            String senderText = clean(sender.getString());
            if (!senderText.isEmpty()) {
                int index = plain.indexOf(senderText);
                if (index >= 0) {
                    return index + senderText.length();
                }
            }
        }
        int end = headEnd(plain.stripLeading());
        return end >= 0 ? end + 1 : 0;
    }

    private static boolean isOwnMessage(Component message, String plain, List<String> names) {
        Component sender = senderOf(message);
        if (sender != null && matchesAny(clean(sender.getString()), names)) {
            return true;
        }
        String lead = plain.stripLeading();
        int end = headEnd(lead);
        return end >= 0 && matchesAny(lead.substring(0, end), names);
    }

    private static int headEnd(String lead) {
        int limit = Math.min(lead.length(), 64);
        for (int i = 1; i < limit; i++) {
            char ch = lead.charAt(i);
            if (ch == '>' || ch == '»' || ch == '›') {
                return i;
            }
        }
        int colon = lead.indexOf(':');
        return colon > 0 && colon <= 32 ? colon : -1;
    }

    private static Component senderOf(Component message) {
        Component current = message;
        while (current != null) {
            if (current.getContents() instanceof TranslatableContents tc
                    && "chat.type.text".equals(tc.getKey())) {
                Object[] args = tc.getArgs();
                if (args.length >= 1 && args[0] instanceof Component sender) {
                    return sender;
                }
            }
            List<Component> siblings = current.getSiblings();
            current = siblings.isEmpty() ? null : siblings.get(0);
        }
        return null;
    }

    private static boolean matchesAny(String text, List<String> names) {
        for (String name : names) {
            if (findWord(text, name) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean[] markMentions(String plain, List<String> names, int fromIndex, boolean requireAt) {
        boolean[] hit = new boolean[plain.length()];
        for (String name : names) {
            Matcher matcher = wordPattern(name).matcher(plain);
            while (matcher.find()) {
                if (matcher.start() < fromIndex) {
                    continue;
                }
                if (requireAt && (matcher.start() == 0 || plain.charAt(matcher.start() - 1) != '@')) {
                    continue;
                }
                for (int i = matcher.start(); i < matcher.end(); i++) {
                    hit[i] = true;
                }
                if (matcher.start() > 0 && plain.charAt(matcher.start() - 1) == '@') {
                    hit[matcher.start() - 1] = true;
                }
            }
        }
        return hit;
    }

    private static String findWord(String text, String candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return null;
        }
        Matcher matcher = wordPattern(candidate).matcher(text);
        if (matcher.find()) {
            return text.substring(matcher.start(), matcher.end());
        }
        return null;
    }

    private static Pattern wordPattern(String name) {
        return Pattern.compile(
                "(?<![\\p{L}\\p{N}_])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}_])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static String clean(String text) {
        return text == null ? "" : text.replace('\u00A0', ' ').replaceAll("§.", "").trim();
    }
}
