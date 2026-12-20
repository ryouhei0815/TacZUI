package com.ryouhei.taczui.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** 専用テクスチャの入力欄。使えない値が入っている間は枠も赤くなる。枠はバニラと同じく、外側に 1 ドットはみ出す */
final class UiField extends EditBox {
    private static final int PADDING = 4;
    private boolean error;

    UiField(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
        // 枠は自分で描く
        setBordered(false);
        setTextColor(Ui.TEXT);
    }

    @Override
    public void setTextColor(int color) {
        super.setTextColor(color);
        error = color == Ui.ERROR;
    }

    @Override
    public int getInnerWidth() {
        return width - PADDING * 2;
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x = getX();
        int y = getY();
        Ui.enableBlend();
        Ui.field(g, x - 1, y - 1, x + width + 1, y + height + 1, isFocused(), error);
        // 枠なしの EditBox は左上の角から文字を描くので、その間だけ内側にずらす
        setX(x + PADDING);
        setY(y + (height - 8) / 2);
        super.renderWidget(g, mouseX, mouseY, partialTick);
        setX(x);
        setY(y);
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        super.onClick(mouseX - PADDING, mouseY);
    }
}
