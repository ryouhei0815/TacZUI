package com.ryouhei.taczui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.ryouhei.taczui.network.TaczUiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Path;

/** /taczui（OP のみ）：gui / reload / export / reset / preset */
public final class TaczUiCommands {
    private TaczUiCommands() {
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("taczui").requires(s -> s.hasPermission(2))
                .executes(c -> open(c.getSource()))
                .then(Commands.literal("gui").executes(c -> open(c.getSource())))
                .then(Commands.literal("reload").executes(c -> run(c.getSource(), server ->
                        Component.translatable("taczui.message.reloaded", GunOverrides.reloadFile(server)))))
                .then(Commands.literal("export").executes(c -> run(c.getSource(), server -> export())))
                .then(Commands.literal("reset")
                        .then(Commands.literal("all").executes(c -> run(c.getSource(), server ->
                                Component.translatable("taczui.message.reset_all", GunOverrides.resetAll(server)))))
                        .then(resetOne("gun", Target.GUN))
                        .then(resetOne("attachment", Target.ATTACHMENT))
                        .then(resetOne("recipe", Target.RECIPE)))
                .then(Commands.literal("preset")
                        .then(preset("load", (server, name) -> Component.translatable("taczui.preset.loaded", name, GunOverrides.loadPreset(server, name))))
                        .then(preset("save", (server, name) -> {
                            GunOverrides.savePreset(name);
                            return Component.translatable("taczui.preset.saved", name);
                        }))
                        .then(preset("delete", (server, name) -> {
                            GunOverrides.deletePreset(name);
                            return Component.translatable("taczui.preset.deleted", name);
                        }))));
    }

    private interface PresetAction {
        Component run(MinecraftServer server, String name) throws IOException, GunDataException;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> preset(String name, PresetAction action) {
        return Commands.literal(name).then(Commands.argument("name", StringArgumentType.greedyString())
                .suggests((c, b) -> {
                    try {
                        return SharedSuggestionProvider.suggest(GunOverrides.presets().stream().map(GunOverrides.Preset::name), b);
                    } catch (IOException e) {
                        return b.buildFuture();
                    }
                })
                .executes(c -> run(c.getSource(), server -> action.run(server, StringArgumentType.getString(c, "name")))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> resetOne(String name, Target target) {
        return Commands.literal(name).then(Commands.argument("data", ResourceLocationArgument.id())
                .suggests((c, b) -> SharedSuggestionProvider.suggestResource(
                        GunOverrides.changedIds().stream().filter(k -> k.target() == target).map(DataKey::id), b))
                .executes(c -> reset(c.getSource(), new DataKey(target, ResourceLocationArgument.getId(c, "data")))));
    }

    private static int open(CommandSourceStack source) throws CommandSyntaxException {
        if (!TaczUiNetwork.openScreen(source.getPlayerOrException())) {
            fail(source, Component.translatable("taczui.message.client_missing"));
            return 0;
        }
        return 1;
    }

    private static int reset(CommandSourceStack source, DataKey id) {
        if (!GunOverrides.has(id)) {
            fail(source, Component.translatable("taczui.message.unknown_gun", id.toString()));
            return 0;
        }
        return run(source, server -> {
            GunOverrides.set(server, id, new JsonObject());
            return Component.translatable("taczui.message.reset", id.toString());
        });
    }

    /** 変更分をデータパックに書き出し、結果のメッセージを返す */
    public static Component export() throws IOException {
        Path file = GunOverrides.exportDatapack();
        if (file == null) {
            return Component.translatable("taczui.message.nothing_to_export").withStyle(ChatFormatting.YELLOW);
        }
        String path = GunOverrides.exportDir().getFileName() + "/" + file.getFileName();
        return Component.translatable("taczui.message.exported", Component.literal(path).withStyle(s -> s.withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, path))));
    }

    private static void fail(CommandSourceStack source, Component message) {
        source.sendFailure(ServerText.forSource(source, message));
    }

    private interface Action {
        Component run(MinecraftServer server) throws IOException, GunDataException;
    }

    private static int run(CommandSourceStack source, Action action) {
        try {
            Component message = ServerText.forSource(source, action.run(source.getServer()));
            source.sendSuccess(() -> message, true);
            return 1;
        } catch (GunDataException e) {
            fail(source, e.component());
        } catch (IOException | JsonParseException e) {
            TaczUi.LOGGER.error("Gun data command failed", e);
            fail(source, Component.translatable("taczui.message.file_error", String.valueOf(e.getMessage())));
        }
        return 0;
    }
}
