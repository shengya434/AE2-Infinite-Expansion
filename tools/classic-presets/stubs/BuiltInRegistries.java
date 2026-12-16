package net.minecraft.core.registries;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import java.util.HashMap;
import java.util.Map;

public class BuiltInRegistries {
    public static final BuiltInRegistries BLOCK = new BuiltInRegistries();
    private final Map<ResourceLocation, Block> blocks = new HashMap<>();
    public ResourceLocation getKey(Block block) { return block.id(); }
    public boolean containsKey(ResourceLocation key) { return true; }
    public Block get(ResourceLocation key) { return blocks.computeIfAbsent(key, Block::new); }
}
