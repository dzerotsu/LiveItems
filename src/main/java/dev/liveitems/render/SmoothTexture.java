package dev.liveitems.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;

import net.minecraft.client.renderer.texture.DynamicTexture;

/** A picture without visible pixels. Only the graphics card keeps it, the copy in memory is freed. */
public final class SmoothTexture extends DynamicTexture {
    public SmoothTexture(String name, NativeImage image) {
        super(() -> "LiveItems " + name, image);
        sampler = RenderSystem.getSamplerCache().getSampler(AddressMode.REPEAT, AddressMode.REPEAT, FilterMode.LINEAR, FilterMode.LINEAR, false);
        image.close();
    }
}