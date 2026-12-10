package dev.errnick.chatremastered.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ChatSenderNames {

    private static final Pattern NAME = Pattern.compile("^[\\p{L}\\p{N}_.*\\-]{2,32}$");
    private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^}]*\\}");
    private static final Pattern HEAD = Pattern.compile("\\[[^\\]]*\\s*head\\]", Pattern.CASE_INSENSITIVE);

    private ChatSenderNames() {
    }

    public static String resolve(Component content, String fallbackText) {
        Minecraft mc = Minecraft.getInstance();
        String plain = clean(fallbackText != null ? fallbackText : (content != null ? content.getString() : ""));
        Component sender = content;

        if (content != null && content.getContents() instanceof TranslatableContents tc
                && "chat.type.text".equals(tc.getKey())) {
            Object[] args = tc.getArgs();
            if (args.length >= 1 && args[0] instanceof Component nick) {
                sender = nick;
                plain = clean(nick.getString());
            }
        }

        if (plain.isEmpty()) {
            return null;
        }

        String styled = fromStyle(sender, plain);
        if (styled != null) {
            return styled;
        }

        String online = fromOnlinePlayers(plain, mc.getConnection());
        if (online != null) {
            return online;
        }

        if (plain.startsWith("<")) {
            int end = plain.indexOf('>');
            if (end > 1) {
                String inside = clean(plain.substring(1, end));
                if (NAME.matcher(inside).matches()) {
                    return inside;
                }
            }
        }

        return lastToken(plain);
    }

    private static String fromStyle(Component sender, String plain) {
        if (sender == null) {
            return null;
        }
        List<String> candidates = new ArrayList<>();
        sender.visit((style, text) -> {
            collectStyleCandidate(style, candidates);
            return Optional.empty();
        }, Style.EMPTY);
        for (String candidate : candidates) {
            String found = findWord(plain, candidate);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static void collectStyleCandidate(Style style, List<String> out) {
        String insertion = style.getInsertion();
        if (insertion != null) {
            addCandidate(out, insertion);
        }

        ClickEvent click = style.getClickEvent();
        if (click instanceof ClickEvent.SuggestCommand suggest) {
            addCommandCandidate(out, suggest.command());
        } else if (click instanceof ClickEvent.RunCommand run) {
            addCommandCandidate(out, run.command());
        } else if (click instanceof ClickEvent.CopyToClipboard copy) {
            addCandidate(out, copy.value());
        }

        HoverEvent hover = style.getHoverEvent();
        if (hover instanceof HoverEvent.ShowEntity showEntity) {
            showEntity.entity().name.ifPresent(name -> addCandidate(out, name.getString()));
        } else if (hover instanceof HoverEvent.ShowText showText) {
            addCandidate(out, showText.value().getString());
        }
    }

    private static void addCommandCandidate(List<String> out, String command) {
        if (command == null) {
            return;
        }
        String value = command.trim();
        if (value.startsWith("/")) {
            value = value.substring(1);
        }
        String[] parts = value.split("\\s+");
        if (parts.length >= 2) {
            addCandidate(out, parts[parts.length - 1]);
        }
    }

    private static void addCandidate(List<String> out, String value) {
        if (value == null) {
            return;
        }
        String name = clean(value);
        if (name.startsWith("@")) {
            name = name.substring(1);
        }
        if (NAME.matcher(name).matches()) {
            out.add(name);
        }
    }

    private static String fromOnlinePlayers(String plain, ClientPacketListener connection) {
        if (connection == null) {
            return null;
        }
        Set<String> candidates = new LinkedHashSet<>();
        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            String profile = info.getProfile().name();
            if (profile != null && !profile.isBlank()) {
                candidates.add(profile);
            }
            Component tab = info.getTabListDisplayName();
            if (tab != null) {
                tab.visit((style, text) -> {
                    List<String> styled = new ArrayList<>();
                    collectStyleCandidate(style, styled);
                    candidates.addAll(styled);
                    return Optional.empty();
                }, Style.EMPTY);
                Set<String> tokens = tokens(clean(tab.getString()));
                if (tokens.size() == 1) {
                    candidates.add(tokens.iterator().next());
                }
            }
        }

        String best = null;
        for (String candidate : candidates) {
            if (!NAME.matcher(candidate).matches()) {
                continue;
            }
            String found = findWord(plain, candidate);
            if (found != null && (best == null || found.length() > best.length())) {
                best = found;
            }
        }
        return best;
    }

    private static Set<String> tokens(String text) {
        Set<String> result = new LinkedHashSet<>();
        String stripped = BRACKETS.matcher(text).replaceAll(" ");
        for (String part : stripped.split("\\s+")) {
            if (NAME.matcher(part).matches()) {
                result.add(part);
            }
        }
        return result;
    }

    private static String findWord(String text, String candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return null;
        }
        Pattern pattern = Pattern.compile(
                "(?<![\\p{L}\\p{N}_])" + Pattern.quote(candidate) + "(?![\\p{L}\\p{N}_])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return text.substring(matcher.start(), matcher.end());
        }
        return null;
    }

    private static String lastToken(String plain) {
        String text = plain;
        int angle = text.indexOf('>');
        if (text.startsWith("<") && angle > 1) {
            text = text.substring(1, angle);
        }
        text = BRACKETS.matcher(text).replaceAll(" ");
        int cut = text.length();
        for (char separator : new char[]{'»', '›', ':'}) {
            int index = text.indexOf(separator);
            if (index >= 0 && index < cut) {
                cut = index;
            }
        }
        text = text.substring(0, cut);
        String last = null;
        for (String part : text.split("[\\s|]+")) {
            String token = part.replaceAll("[^\\p{L}\\p{N}_.*\\-]", "");
            if (NAME.matcher(token).matches()) {
                last = token;
            }
        }
        return last;
    }

    private static String clean(String text) {
        if (text == null) {
            return "";
        }
        String value = text.replace('\u00A0', ' ').replaceAll("§.", "");
        value = HEAD.matcher(value).replaceAll("");
        return value.trim();
    }
}
