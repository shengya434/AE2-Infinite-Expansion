package net.minecraft.resources;

public record ResourceLocation(String id) {
    public static ResourceLocation tryParse(String id) { return new ResourceLocation(id); }
    public String toString() { return id; }
}
