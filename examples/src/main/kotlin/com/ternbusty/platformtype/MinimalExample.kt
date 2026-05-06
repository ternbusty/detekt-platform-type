package com.ternbusty.platformtype

// Calls an unannotated Java method `MinimalJavaApi.find()` and binds the
// returned platform type to a non-null `String`. PlatformTypeUnhandled
// flags this. At runtime `System.getProperty("x")` may return null, so
// `s.length` can throw NullPointerException, the canonical example.
fun minimalExample() {
    val s = MinimalJavaApi().find()
    println(s.length)
}
