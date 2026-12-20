package com.ryouhei.taczui.mixin;

import com.ryouhei.taczui.Compatibility;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 銃に元は無い種類の部品を付けられるようにしたとき、その種類の枠も開ける */
@Mixin(value = AbstractGunItem.class, remap = false)
public abstract class AbstractGunItemMixin {
    @Inject(method = "allowAttachmentType", at = @At("RETURN"), cancellable = true)
    private void taczui$openSlot(ItemStack gun, AttachmentType type, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() && Compatibility.opensSlot(((IGun) this).getGunId(gun), type)) {
            cir.setReturnValue(true);
        }
    }
}
