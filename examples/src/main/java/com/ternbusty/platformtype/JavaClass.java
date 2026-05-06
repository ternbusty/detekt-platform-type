package com.ternbusty.platformtype;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

public class JavaClass {
    // ========== Simple String tests ==========

    // No annotation, return type is platform String!
    public String getString() {
        return "Hello from Java";
    }

    // No annotation, return type is platform String! even though the body returns null
    public String getNullableString() {
        return null;
    }

    // JSpecify @NonNull, return type is non-null String
    public @NonNull String getNonNullString() {
        return "Non Null";
    }

    // JSpecify @Nullable, return type is nullable String?
    public @Nullable String getNullableAnnotatedString() {
        return null;
    }

    // ========== List with Platform Type elements tests ==========

    // No annotation, the List container itself is platform, and elements are also platform
    public List<String> getStringList() {
        return Arrays.asList("one", "two", null);
    }

    // Outer @NonNull, inner unannotated; List container is non-null but elements are platform
    public @NonNull List<String> getNonNullListWithPlatformElements() {
        return Arrays.asList("one", "two");
    }

    // Inner @Nullable only, outer unannotated. Elements are nullable but the List container itself is platform
    public List<@Nullable String> getListWithNullableElements() {
        return Arrays.asList("one", null, "three");
    }

    // Inner @NonNull only, outer unannotated. Elements are non-null but the List container itself is platform
    public List<@NonNull String> getListWithNonNullElements() {
        return Arrays.asList("one", "two", "three");
    }

    // Outer @NonNull and inner @NonNull, fully resolved to non-null List of non-null String
    public @NonNull List<@NonNull String> getFullyAnnotatedList() {
        return Arrays.asList("one", "two", "three");
    }

    // Outer @NonNull and inner @Nullable, non-null List of nullable String
    public @NonNull List<@Nullable String> getNonNullListWithNullableElements() {
        return Arrays.asList("one", null, "three");
    }

    // ========== Function-type tests ==========

    // Java Supplier, Kotlin sees as `() -> String!`
    public Supplier<String> getStringSupplier() {
        return () -> "Hello";
    }

    // Java Comparator, Kotlin sees Comparator<in T>
    public Comparator<String> getStringComparator() {
        return Comparator.naturalOrder();
    }

    // No annotation, return type is platform Throwable!, used to demonstrate
    // throw-with-platform-target detection.
    public Throwable getException() {
        return new RuntimeException("from Java");
    }
}
