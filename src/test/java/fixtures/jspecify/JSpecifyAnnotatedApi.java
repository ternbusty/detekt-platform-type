package fixtures.jspecify;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

public class JSpecifyAnnotatedApi {

    public List<String> getStrings() {
        return new ArrayList<>();
    }

    public List<@Nullable String> getMaybeNulls() {
        return new ArrayList<>();
    }

    public @Nullable String maybeNull() {
        return null;
    }

    public String nonNull() {
        return "x";
    }
}
