package com.gtnewhorizons.emojiful;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiSleepMP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.GuiOpenEvent;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.factory.ClientGUI;
import com.gtnewhorizons.emojiful.api.Emoji;
import com.gtnewhorizons.emojiful.client.EmojiMenuScreen;
import com.gtnewhorizons.emojiful.client.EmojiPackScreen;
import com.gtnewhorizons.emojiful.client.EmojifulChatGui;
import com.gtnewhorizons.emojiful.client.EmojifulSleepGui;
import com.gtnewhorizons.emojiful.mixins.MixinGuiChat;
import com.gtnewhorizons.emojiful.util.EmojiPacks;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ClientHandler {

    public static final KeyBinding OPEN_PACKS = new KeyBinding(
            "key.emojiful.packs",
            Keyboard.KEY_RSHIFT,
            "key.categories.emojiful");

    private static final int REOPEN_NONE = 0;
    private static final int REOPEN_MENU = 1;
    private static final int REOPEN_PACKS = 2;

    private static boolean openMenuNextTick;
    private static boolean fetchingPacks;
    private static int reopenNextTick = REOPEN_NONE;

    public static void registerKeyBindings() {
        ClientRegistry.registerKeyBinding(OPEN_PACKS);
    }

    public static void openEmojiMenu() {
        openMenuNextTick = true;
    }

    /**
     * Rebuilds a screen with the current gui size, called when the window was resized while it was open.
     */
    public static void reopenEmojiMenu() {
        reopenNextTick = REOPEN_MENU;
    }

    public static void reopenPackBrowser() {
        reopenNextTick = REOPEN_PACKS;
    }

    /**
     * Reads the pack index in the background, then opens the browser with the result.
     */
    public static void openPackBrowser() {
        if (fetchingPacks) {
            return;
        }
        if (!EmojiPacks.hasIndex()) {
            openPackBrowser(EmojiPacks.bundled(), null);
            return;
        }
        fetchingPacks = true;
        Thread thread = new Thread(() -> {
            List<EmojiPacks.Pack> packs = new ArrayList<>(EmojiPacks.bundled());
            String error = null;
            try {
                packs.addAll(EmojiPacks.fetchIndex());
            } catch (Exception e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
                Constants.LOG.warn("Could not read the emoji pack index: " + error);
            }
            final List<EmojiPacks.Pack> result = packs;
            final String message = error;
            Minecraft.getMinecraft().func_152344_a(() -> {
                fetchingPacks = false;
                openPackBrowser(result, message);
            });
        }, "Emojiful Pack Index");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Opens the browser and keeps a broken screen from taking the running game down with it.
     */
    private static void openPackBrowser(List<EmojiPacks.Pack> packs, String error) {
        try {
            ClientGUI.open(new EmojiPackScreen(packs, error));
        } catch (Exception e) {
            Constants.LOG.error("Could not open the emoji pack browser", e);
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // Animated emojis upload a few of their frames every tick instead of all at once.
        Emoji.pumpFrameUploads();
        while (OPEN_PACKS.isPressed()) {
            if (Minecraft.getMinecraft().currentScreen == null) {
                openPackBrowser();
            }
        }
        if (reopenNextTick != REOPEN_NONE) {
            int target = reopenNextTick;
            reopenNextTick = REOPEN_NONE;
            if (target == REOPEN_MENU) {
                ClientGUI.open(new EmojiMenuScreen());
            } else {
                openPackBrowser();
            }
            return;
        }
        if (!openMenuNextTick) {
            return;
        }
        openMenuNextTick = false;
        ClientGUI.open(new EmojiMenuScreen());
    }

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent event) {
        if (event.gui instanceof GuiSleepMP && !(event.gui instanceof EmojifulSleepGui)) {
            event.gui = new EmojifulSleepGui();
        } else if (event.gui instanceof GuiChat && !(event.gui instanceof EmojifulChatGui)) {
            String defaultInput = ((MixinGuiChat) event.gui).emojiful$getDefaultInputFieldText();
            event.gui = new EmojifulChatGui(defaultInput == null ? "" : defaultInput);
        }
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        ClientEmojiHandler.clearServerEmojis();
    }
}
