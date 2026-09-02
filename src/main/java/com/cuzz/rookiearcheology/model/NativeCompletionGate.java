package com.cuzz.rookiearcheology.model;

/** Pure decision shared by the native event listener and cancellation/physics tests. */
public final class NativeCompletionGate {
    private NativeCompletionGate() { }
    public static boolean accepts(boolean cancelled, String expectedGeneration, String currentGeneration,
                                  boolean exhausted, String expectedMaterial, String actualMaterial, boolean matchingLiveDrop) {
        return !cancelled && !exhausted && matchingLiveDrop
                && expectedGeneration != null && expectedGeneration.equals(currentGeneration)
                && expectedMaterial != null && expectedMaterial.equals(actualMaterial);
    }
}
