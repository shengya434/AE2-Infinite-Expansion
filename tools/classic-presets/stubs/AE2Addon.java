package com.ae2addon;

public class AE2Addon {
    public static final AE2Addon LOGGER = new AE2Addon();
    public void warn(String message, Object arg) { throw new AssertionError(message + arg); }
}
