package net.minecraft.nbt;

public class CompoundTag extends java.util.HashMap<String, Object> {
    public int getInt(String key) { return (int) get(key); }
    public String getString(String key) { return (String) get(key); }
    public ListTag getList(String key, int type) { return (ListTag) get(key); }
    public void putInt(String key, int value) { put(key, value); }
    public void putString(String key, String value) { put(key, value); }
}
