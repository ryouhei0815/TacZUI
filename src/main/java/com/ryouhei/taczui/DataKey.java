package com.ryouhei.taczui;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.Comparator;

/** 1 つのデータ。銃とアタッチメントで同じ ID が使われることもあるので、種類と組にする（例 GUN + tacz:ak47_data） */
public record DataKey(Target target, ResourceLocation id) implements Comparable<DataKey> {
    private static final Comparator<DataKey> ORDER = Comparator.comparing(DataKey::target).thenComparing(DataKey::id);

    public static DataKey gun(ResourceLocation id) {
        return new DataKey(Target.GUN, id);
    }

    public static DataKey attachment(ResourceLocation id) {
        return new DataKey(Target.ATTACHMENT, id);
    }

    public static DataKey recipe(ResourceLocation id) {
        return new DataKey(Target.RECIPE, id);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeEnum(target);
        buf.writeResourceLocation(id);
    }

    public static DataKey read(FriendlyByteBuf buf) {
        return new DataKey(buf.readEnum(Target.class), buf.readResourceLocation());
    }

    @Override
    public int compareTo(DataKey o) {
        return ORDER.compare(this, o);
    }

    @Override
    public String toString() {
        return id.toString();
    }
}
