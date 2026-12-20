package com.ryouhei.taczui.mixin;

import com.google.gson.JsonElement;
import com.ryouhei.taczui.GunOverrides;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.crafting.conditions.ICondition;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** 作業台のレシピが読み込まれる直前に、保存した変更を書き込む */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin {
    @Shadow(remap = false)
    @Final
    private ICondition.IContext context;

    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V",
            at = @At("HEAD"))
    private void taczui$patchRecipes(Map<ResourceLocation, JsonElement> objects, ResourceManager resourceManager,
                                     ProfilerFiller profiler, CallbackInfo ci) {
        // 入っていないMODの材料を使うなど、条件を満たさず読み込まれないレシピは対象にしない
        GunOverrides.onRecipesLoading(objects, json -> CraftingHelper.processConditions(json, "conditions", context));
    }
}
