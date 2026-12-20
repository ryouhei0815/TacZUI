package com.ryouhei.taczui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** このMODを入れていないプレイヤーにはメッセージの翻訳が無いので、サーバー側の翻訳を添えて送る */
final class ServerText {
    private static final Map<String, JsonObject> LANGUAGES = new ConcurrentHashMap<>();

    private ServerText() {
    }

    static Component forSource(CommandSourceStack source, Component message) {
        ServerPlayer player = source.getPlayer();
        return player == null ? message : withFallback(message, player.getLanguage());
    }

    static Component withFallback(Component message, String language) {
        if (!(message.getContents() instanceof TranslatableContents text)) return message;
        // 言語の名前はクライアントが送ってくるので、用意してあるものだけを使う
        JsonObject translations = LANGUAGES.computeIfAbsent("ja_jp".equals(language) ? "ja_jp" : "en_us", ServerText::read);
        if (!translations.has(text.getKey())) return message;
        MutableComponent copy = Component.translatableWithFallback(text.getKey(), translations.get(text.getKey()).getAsString(), text.getArgs())
                .withStyle(message.getStyle());
        message.getSiblings().forEach(copy::append);
        return copy;
    }

    private static JsonObject read(String language) {
        try (InputStream in = ServerText.class.getResourceAsStream("/assets/" + TaczUi.MOD_ID + "/lang/" + language + ".json")) {
            if (in != null) return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | JsonParseException e) {
            TaczUi.LOGGER.warn("Could not read the language file {}", language, e);
        }
        return new JsonObject();
    }
}
