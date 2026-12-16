package net.minecraft.world.level.block;

import net.minecraft.resources.ResourceLocation;

public record Block(ResourceLocation id) {
    public Block getName() { return this; }
    public String getString() { return id.toString(); }
}
