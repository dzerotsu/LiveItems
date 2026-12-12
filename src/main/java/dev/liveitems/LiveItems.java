package dev.liveitems;

import org.slf4j.Logger;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;

import dev.liveitems.anim.Animator;
import dev.liveitems.dev.DevShots;
import dev.liveitems.gui.LiveMenu;
import dev.liveitems.pack.PackLoader;
import dev.liveitems.pack.Packs;
import dev.liveitems.render.LiveRenderTypes;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

/** Client-only: servers neither need nor see this mod. */
@Mod(value = LiveItems.ID, dist = Dist.CLIENT)
public final class LiveItems {
    public static final String ID = "liveitems";
    public static final Logger LOG = LogUtils.getLogger();
    private static final KeyMapping.Category KEYS = new KeyMapping.Category(Identifier.fromNamespaceAndPath(ID, "main"));
    private static final KeyMapping MENU = new KeyMapping("key.liveitems.menu", InputConstants.KEY_H, KEYS);

    public LiveItems(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, LiveConfig.SPEC);
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        Packs.setUp();
        modBus.addListener((AddClientReloadListenersEvent e) -> e.addListener(Identifier.fromNamespaceAndPath(ID, "models"), new PackLoader(true)));
        modBus.addListener(LiveRenderTypes::register);
        modBus.addListener((RegisterKeyMappingsEvent e) -> {
            e.registerCategory(KEYS);
            e.register(MENU);
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            Animator.tick();
            Minecraft mc = Minecraft.getInstance();
            if (!(mc.gui.screen() instanceof LiveMenu) || !mc.mouseHandler.isLeftPressed()) {
                PackLoader.tick(() -> {
                    if (mc.gui.screen() instanceof LiveMenu menu) menu.save(); // profiles are read from disk again
                });
            }
            while (MENU.consumeClick()) if (mc.player != null && mc.gui.screen() == null) mc.gui.setScreen(new LiveMenu());
        });
        NeoForge.EVENT_BUS.addListener((InputEvent.InteractionKeyMappingTriggered e) -> {
            if (e.isUseItem()) Animator.localUse(e.getHand());
        });
        if (!FMLEnvironment.isProduction() && (Boolean.getBoolean("liveitems.shots") || Boolean.getBoolean("liveitems.play"))) DevShots.install();
    }
}
