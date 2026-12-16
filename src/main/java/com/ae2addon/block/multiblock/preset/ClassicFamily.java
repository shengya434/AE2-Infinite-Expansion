package com.ae2addon.block.multiblock.preset;

public enum ClassicFamily {
    INTEGRATED_CPU("集成型 CPU"),
    QIANJI("千机"),
    INFINITE_DRIVE("无限驱动器");

    private final String displayName;

    ClassicFamily(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
