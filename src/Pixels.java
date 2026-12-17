package dev.linuxpocket;

final class Pixels {
    static { System.loadLibrary("policy"); }
    static native boolean expand(byte[] input,int[] output,int count);
}
