package com.ryouhei.taczui.mixin;

import com.google.gson.JsonElement;
import com.ryouhei.taczui.GunDataHolder;
import com.ryouhei.taczui.GunOverrides;
import com.ryouhei.taczui.Target;
import com.tacz.guns.resource.manager.CommonDataManager;
import com.tacz.guns.resource.network.DataType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * 銃とアタッチメントのデータの JSON が読み込まれる直前に、保存した変更を書き込む。
 * TaCZ はこの JSON をそのまま計算とクライアントへの同期に使うので、ここで変えれば全部に反映される。
 */
@Mixin(value = CommonDataManager.class, remap = false)
public abstract class CommonDataManagerMixin implements GunDataHolder {
    @Shadow
    @Final
    private DataType type;

    @Shadow
    protected Map<ResourceLocation, String> networkCache;

    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V",
            at = @At("HEAD"))
    private void taczui$patchGunData(Map<ResourceLocation, JsonElement> objects, ResourceManager resourceManager,
                                     ProfilerFiller profiler, CallbackInfo ci) {
        Target target = Target.of(type);
        if (target != null) {
            GunOverrides.onDataLoading(target, this, objects);
        }
    }

    @Override
    public Map<ResourceLocation, String> taczui$getNetworkCache() {
        return networkCache;
    }

    @Override
    public void taczui$setNetworkCache(Map<ResourceLocation, String> cache) {
        networkCache = cache;
    }

    @Override
    public Object taczui$parse(JsonElement json) {
        return ((JsonDataManagerInvoker) this).taczui$parseJson(json);
    }
}
