package fixtures;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.NonNull;

public class RawJavaApi {

    public String publicField = "x";

    // Plain platform String.
    public String getString() {
        return "x";
    }

    // Platform Throwable.
    public Throwable getException() {
        return new RuntimeException();
    }

    // Outer @NonNull, inner unannotated, package not @NullMarked.
    // Per JSpecify spec, inner String should be unspecified (platform).
    public @NonNull List<String> getNonNullListWithUnannotatedElements() {
        return new ArrayList<>();
    }

    // Outer unannotated, inner @Nullable. Used to verify outer-platform / inner-explicit detection.
    public List<@org.jspecify.annotations.Nullable String> getListWithNullableElements() {
        return new ArrayList<>();
    }

    // Outer unannotated, inner @NonNull. Used to verify outer-platform / inner-explicit detection.
    public List<@NonNull String> getListWithNonNullElements() {
        return new ArrayList<>();
    }

    // @Nullable List<List<@Nullable String>>. The outer is fully resolved to nullable, but
    // the middle List has no annotation so it should be platform.
    public @org.jspecify.annotations.Nullable List<List<@org.jspecify.annotations.Nullable String>>
            getNullableListOfPlatformListOfNullable() {
        return null;
    }

    // @NonNull List<@NonNull String> should be silent (no platform anywhere).
    public @NonNull List<@NonNull String> getFullyAnnotatedListNoPlatform() {
        return new ArrayList<>();
    }

    public List<String> getList() {
        return new ArrayList<>();
    }

    public Map<String, Integer> getMap() {
        return new HashMap<>();
    }

    public Optional<String> getOptional() {
        return Optional.empty();
    }

    public List<? extends Number> getWildcardOut() {
        return new ArrayList<>();
    }

    public Comparator<? super String> getWildcardIn() {
        return Comparator.naturalOrder();
    }

    @SuppressWarnings("rawtypes")
    public List getRawList() {
        return new ArrayList();
    }

    public void take(List<String> list) {
    }

    public <T> List<T> identity(List<T> in) {
        return in;
    }

    public interface JavaFunc<T, R> {
        R apply(T t);
    }
}
