package com.gtnewhorizons.emojiful.mixins;

import net.minecraft.client.gui.FontRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizons.emojiful.EmojifulConfig;
import com.gtnewhorizons.emojiful.render.EmojiRenderer;

/**
 * Handles every piece of text the game draws through a font renderer, which covers the chat, the emoji menu and the
 * tooltips of other mods (the Waila hud and the NEI item tooltips both end up in {@code drawStringWithShadow}).
 */
@Mixin(value = FontRenderer.class, priority = 2000)
public abstract class MixinFontRenderer {

    private static boolean emojiful$rendering;

    @Shadow
    protected abstract int renderString(String text, int x, int y, int color, boolean dropShadow);

    @Shadow
    public abstract int drawString(String text, int x, int y, int color, boolean dropShadow);

    @Inject(method = "getStringWidth", at = @At("HEAD"), cancellable = true)
    private void emojiful$getStringWidth(String text, CallbackInfoReturnable<Integer> cir) {
        if (!EmojifulConfig.renderEmoji() || !EmojiRenderer.hasEmoji(text)) {
            return;
        }
        // Measuring happens before drawing in tooltips, so this is the moment to fetch the images.
        EmojiRenderer.request(text);
        cir.setReturnValue(EmojiRenderer.getStringWidth((FontRenderer) (Object) this, text));
    }

    @Inject(method = "drawString(Ljava/lang/String;IIIZ)I", at = @At("HEAD"), cancellable = true)
    private void emojiful$drawString(String text, int x, int y, int color, boolean dropShadow,
            CallbackInfoReturnable<Integer> cir) {
        if (emojiful$rendering || !EmojifulConfig.renderEmoji() || !EmojiRenderer.hasEmoji(text)) {
            return;
        }
        emojiful$rendering = true;
        try {
            cir.setReturnValue(EmojiRenderer.drawString((FontRenderer) (Object) this, text, x, y, color, dropShadow));
        } finally {
            emojiful$rendering = false;
        }
    }

    @Inject(method = "renderString", at = @At("HEAD"), cancellable = true)
    private void emojiful$renderString(String text, int x, int y, int color, boolean dropShadow,
            CallbackInfoReturnable<Integer> cir) {
        if (emojiful$rendering || !EmojifulConfig.renderEmoji() || !EmojiRenderer.hasEmoji(text)) {
            return;
        }
        emojiful$rendering = true;
        try {
            cir.setReturnValue(EmojiRenderer.drawString((FontRenderer) (Object) this, text, x, y, color, dropShadow));
        } finally {
            emojiful$rendering = false;
        }
    }
}
