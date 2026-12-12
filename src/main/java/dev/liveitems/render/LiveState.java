package dev.liveitems.render;

import dev.liveitems.pack.LiveDef;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;

/** Added to ItemStackRenderState by a mixin: the game forgets the item and its owner before it draws. */
public interface LiveState {
    record Request(LiveDef def, ItemDisplayContext context, LivingEntity holder) {}

    void liveitems$request(Request request);
}