package com.ae2addon;

public class AE2Addon {
    public static final AE2Addon LOGGER = new AE2Addon();
    public void warn(String format, String value) { throw new AssertionError(value); }
}
