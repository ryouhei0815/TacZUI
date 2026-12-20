package com.ryouhei.taczui.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.TaczUi;
import com.ryouhei.taczui.network.TaczUiNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.Map;

@Mod.EventBusSubscriber(modid = TaczUi.MOD_ID, value = Dist.CLIENT)
public final class ClientEvents {
    private static final KeyMapping OPEN = new KeyMapping("key.taczui.open", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F8, "key.categories.taczui");

    private ClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        while (OPEN.consumeClick()) {
            if (mc.player == null || mc.getConnection() == null) continue;
            if (TaczUiNetwork.isInstalled(mc.getConnection().getConnection())) {
                TaczUiNetwork.CHANNEL.sendToServer(new TaczUiNetwork.RequestMessage(TaczUiNetwork.Request.OPEN));
            } else {
                mc.player.displayClientMessage(Component.translatable("taczui.message.server_missing"), true);
            }
        }
    }

    /** 前のワールドの「付けられる相手」の変更を、このMODの無いサーバーに持ち込まない。シングルでは読み込み済みのものを使う */
    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (Minecraft.getInstance().getSingleplayerServer() == null) {
            Compatibility.replace(Map.of());
        }
    }

    @Mod.EventBusSubscriber(modid = TaczUi.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    static final class ModBus {
        private ModBus() {
        }

        @SubscribeEvent
        public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
            event.register(OPEN);
        }
    }
}
