package net.minecraft.nbt;

public class ListTag extends java.util.ArrayList<CompoundTag> {
    public CompoundTag getCompound(int index) { return get(index); }
}
