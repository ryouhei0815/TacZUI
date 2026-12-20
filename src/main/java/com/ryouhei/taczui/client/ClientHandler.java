package com.ryouhei.taczui.client;

import com.google.gson.JsonParser;
import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.GunOverrides;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.mixin.CommonNetworkCacheInvoker;
import com.ryouhei.taczui.network.GunEntry;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.network.CommonNetworkCache;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

/** サーバーから届いたパケットの処理 */
public final class ClientHandler {
    private ClientHandler() {
    }

    public static void openScreen(List<GunEntry> entries) {
        Minecraft.getInstance().setScreen(new GunListScreen(entries));
    }

    public static void showDetail(DataKey dataId, String base, String patch) {
        if (Minecraft.getInstance().screen instanceof EditorSession.View view) {
            view.session().putDetail(dataId, JsonParser.parseString(base).getAsJsonObject(), JsonParser.parseString(patch).getAsJsonObject());
            view.onDetail(dataId);
        }
    }

    public static void showStatus(Component text) {
        if (Minecraft.getInstance().screen instanceof EditorSession.View view) {
            view.session().showStatus(text);
        } else {
            Minecraft.getInstance().gui.getChat().addMessage(text);
        }
    }

    public static void showPresets(List<GunOverrides.Preset> presets) {
        if (Minecraft.getInstance().screen instanceof EditorSession.View view) {
            view.onPresets(presets);
        }
    }

    public static void applyCompatibility(Map<ResourceLocation, Compatibility.Change> changes) {
        // シングルや LAN の主催者はサーバーと同じものを見ている。届くのは少し前の内容なので、書き戻すと続けて変えた分が消える
        if (Minecraft.getInstance().getSingleplayerServer() == null) {
            Compatibility.replace(changes);
        }
        if (Minecraft.getInstance().player != null) {
            GunOverrides.refreshHeldGun(Minecraft.getInstance().player);
        }
        if (Minecraft.getInstance().screen instanceof EditorSession.View view) {
            view.onCompatibility();
        }
    }

    /** クライアント側の計算（連射、反動、構える速さなど）とツールチップに新しい値を使わせる */
    public static void applyData(DataKey key, String json) {
        // シングルでは TaCZ がサーバー側のデータをそのまま見るので、もう変わっている
        if (CommonAssetsManager.getInstance() == null) {
            CommonNetworkCache cache = CommonNetworkCache.INSTANCE;
            if (key.target() == Target.GUN) {
                replace(cache, cache.gunData, key, json);
                cache.gunIndex.replaceAll((id, index) ->
                        key.id().equals(index.getPojo().getData()) ? CommonGunIndex.getInstance(index.getPojo()) : index);
            } else {
                replace(cache, cache.attachmentData, key, json);
            }
        }
        if (Minecraft.getInstance().player != null) {
            GunOverrides.refreshHeldGun(Minecraft.getInstance().player);
        }
    }

    /** TaCZ の受信処理に読ませてから、中身だけを今使われているオブジェクトに写す */
    private static <T> void replace(CommonNetworkCache cache, Map<ResourceLocation, T> map, DataKey key, String json) {
        T old = map.get(key.id());
        ((CommonNetworkCacheInvoker) (Object) cache).taczui$fromNetwork(key.target().dataType, Map.of(key.id(), json));
        T updated = map.get(key.id());
        if (old != null && updated != null && old != updated) {
            key.target().copyData(updated, old);
            map.put(key.id(), old);
        }
    }
}
