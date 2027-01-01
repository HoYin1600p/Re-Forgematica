package org.thinkingstudio.forgematica.client;

import fi.dy.masa.litematica.InitHandler;
import fi.dy.masa.litematica.gui.GuiConfigs;
import fi.dy.masa.malilib.event.InitializationHandler;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.thinkingstudio.forgematica.ForgeKeybindings;
import org.thinkingstudio.mafglib.util.ForgeUtils;

public class ForgematicaClient
{
    public static void init()
    {
        ModContainer modContainer = ModLoadingContext.get().getActiveContainer();

        // displayTest = "IGNORE_ALL_VERSION" in META-INF/mods.toml already registers DisplayTest.
        FMLJavaModLoadingContext.get().getModEventBus().addListener((FMLClientSetupEvent event) ->
                event.enqueueWork(ForgeKeybindings::init));
        InitializationHandler.getInstance().registerInitializationHandler(new InitHandler());

        ForgeUtils.getInstance().registerModConfigScreen(modContainer, (screen) -> {
            GuiConfigs gui = new GuiConfigs();
            gui.setParent(screen);
            return gui;
        });
    }
}
