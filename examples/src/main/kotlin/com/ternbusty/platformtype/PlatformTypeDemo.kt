package com.ternbusty.platformtype

fun main() {
    val javaClass = JavaClass()

    println("=== 1. No annotation, platform type ===")

    // [platform type] No annotation, return type is platform String!
    val str = javaClass.getString()
    println("str: ${str.length}")

    // [platform type] No annotation, still platform even though the value is actually null
    val nullableStr = javaClass.getNullableString()
    // println("nullableStr: ${nullableStr.length}") // Potential NPE

    println("\n=== 2. JSpecify annotated scalars ===")

    // [non platform type] @NonNull, resolved to String
    val nonNullStr = javaClass.getNonNullString()
    println("nonNullStr: ${nonNullStr.length}")

    // [non platform type] @Nullable, resolved to String?
    val nullableAnnotated = javaClass.getNullableAnnotatedString()
    println("nullableAnnotated: ${nullableAnnotated?.length}")

    println("\n=== 3. List with platform somewhere (rule fires) ===")

    // [platform type] No annotation, both the List container and its elements are platform
    val stringList = javaClass.getStringList()
    println("stringList size: ${stringList.size}")

    // [platform type] List<@Nullable String>!, elements explicit but the List container itself is platform
    val nullableElementsList = javaClass.getListWithNullableElements()
    println("nullableElementsList: ${nullableElementsList.firstOrNull()?.length}")

    // [platform type] List<@NonNull String>!, elements explicit but the List container itself is platform
    val nonNullElementsList = javaClass.getListWithNonNullElements()
    println("nonNullElementsList: ${nonNullElementsList.first().length}")

    // [platform type] @NonNull List<String!>, container explicit but elements remain platform per JSpecify spec
    val nonNullList = javaClass.getNonNullListWithPlatformElements()
    println("nonNullList size: ${nonNullList.size}")

    println("\n=== 4. List fully resolved (rule silent) ===")

    // [non platform type] @NonNull List<@NonNull String>
    val fullyAnnotatedList = javaClass.getFullyAnnotatedList()
    println("fullyAnnotatedList: ${fullyAnnotatedList.first().length}")

    // [non platform type] @NonNull List<@Nullable String>
    val nonNullListWithNullableElements = javaClass.getNonNullListWithNullableElements()
    println("nonNullListWithNullableElements: ${nonNullListWithNullableElements.firstOrNull()?.length}")

    println("\n=== 5. Handled platform types (Audit fires, Unhandled silent) ===")

    // [handled platform type] Declared target is nullable, so the platform value flows safely
    val safeStr: String? = javaClass.getNullableString()
    println("safeStr: ${safeStr?.length}")

    // [handled platform type] Non-null assertion converts platform to non-null
    val asserted: String = javaClass.getString()!!
    println("asserted: ${asserted.length}")

    // [handled platform type] Elvis operator supplies a non-null fallback
    val withFallback: String = javaClass.getNullableString() ?: "default"
    println("withFallback: ${withFallback.length}")

    // [handled platform type] Safe call carries platform through as nullable
    val chained: Int? = javaClass.getString()?.length
    println("chained: $chained")

    // [handled platform type] requireNotNull guards against null at runtime
    val required: String = requireNotNull(javaClass.getString())
    println("required: ${required.length}")

    println("\n=== 6. Unhandled platform types (PlatformTypeUnhandled fires) ===")

    // [unhandled platform type] Explicit non-null target receives a platform value
    val explicitStr: String = javaClass.getString()
    println("explicitStr: ${explicitStr.length}")

    // [unhandled platform type] Function argument: platform value into non-null parameter
    consumeNonNull(javaClass.getString())

    // [unhandled platform type] Return statement: platform value out of a non-null return type
    println("returned: ${produceNonNull().length}")

    // [unhandled platform type] for-loop typed loop variable iterates platform-element list
    for (s: String in javaClass.getStringList()) {
        println("loop: ${s.length}")
    }

    // [unhandled platform type] throw with a platform Throwable. At runtime a null target
    // would surface as NullPointerException instead of the intended exception
    try {
        throwPlatform(javaClass)
    } catch (e: Throwable) {
        println("caught: ${e.message}")
    }

    // [unhandled platform type] Lambda body's last statement returns a platform value
    // into a function type whose return type is non-null
    val producer: () -> String = { javaClass.getString() }
    println("producer: ${producer().length}")

    // [unhandled platform type] Typed destructuring: each component is non-null but the
    // source pair carries platform values at both positions
    val pair = javaClass.getString() to javaClass.getString()
    val (first: String, second: String) = pair
    println("destructured: ${first.length} / ${second.length}")
}

private fun consumeNonNull(s: String) {
    println("consumed: ${s.length}")
}

private fun produceNonNull(): String = JavaClass().getString()

private fun throwPlatform(javaClass: JavaClass): Nothing = throw javaClass.getException()
