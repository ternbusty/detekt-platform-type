package com.ternbusty.platformtype;

/**
 * Minimal reproduction Java API.
 *
 * The method carries no nullability annotation, so Kotlin sees its return
 * type as String! (a platform type). The implementation intentionally
 * delegates to System.getProperty, which may return null, exposing the
 * null-safety hole that Kotlin's platform types create.
 */
public class MinimalJavaApi {
    public String find() {
        return System.getProperty("x");
    }
}
