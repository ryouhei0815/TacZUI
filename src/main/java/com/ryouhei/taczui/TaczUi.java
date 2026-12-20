package com.ryouhei.taczui;

import com.mojang.logging.LogUtils;
import com.ryouhei.taczui.network.TaczUiNetwork;
import com.ryouhei.taczui.network.UnmoddedClients;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

@Mod(TaczUi.MOD_ID)
public final class TaczUi {
    public static final String MOD_ID = "taczui";
    public static final Logger LOGGER = LogUtils.getLogger();

    public TaczUi() {
        TaczUiNetwork.init();
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> TaczUiCommands.register(event.getDispatcher()));
        // 参加したときと /reload の後
        MinecraftForge.EVENT_BUS.addListener((OnDatapackSyncEvent event) -> {
            if (event.getPlayer() != null) {
                TaczUiNetwork.sendCompatibility(event.getPlayer());
            } else {
                event.getPlayerList().getPlayers().forEach(TaczUiNetwork::sendCompatibility);
            }
        });
        // TaCZ 自身の同期より後に送る
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, UnmoddedClients::onDatapackSync);
        MinecraftForge.EVENT_BUS.addListener(UnmoddedClients::onServerTick);
    }

    /** 銃の性能を変えてよい人（OP。シングルではチートがオンのとき） */
    public static boolean canEdit(ServerPlayer player) {
        return player.hasPermissions(2);
    }
}
