# Detekt Platform Type Rule

A detekt rule set that flags Kotlin [platform types](https://kotlinlang.org/docs/java-interop.html#null-safety-and-platform-types) leaking from Java APIs into positions where the type system cannot prove the value is safe.

## Rules in this set

### PlatformTypeUnhandled

Fires only when a platform value reaches a context that the Kotlin side has not guarded. Sites already protected by `?.`, `?:`, `!!`, `requireNotNull` / `checkNotNull`, smart casts, or assignment to a nullable target stay silent.

### PlatformTypeAudit

Intended for ad hoc surveys. Fires on every Java API call whose return type carries platform nullability, regardless of whether the Kotlin side already handles it. Use this rule when you want to check whether Java APIs leak platform values into Kotlin codebase. The output is intentionally noisy and is not appropriate for CI.

## Installation

Distribution is via [JitPack](https://jitpack.io). Add the JitPack repository and depend on a tag.

```kotlin
plugins {
    kotlin("jvm") version "2.3.21"
    id("dev.detekt") version "2.0.0-alpha.3"
}

repositories {
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    detektPlugins("com.github.ternbusty:detekt-platform-type:v0.1.0")
}

detekt {
    buildUponDefaultConfig = false
    allRules = false
    config.setFrom(file("detekt.yml"))
}
```

## Configuration

Minimum `detekt.yml` to enable `PlatformTypeUnhandled` and silence `PlatformTypeAudit`.

```yaml
custom-rules:
  active: true
  PlatformTypeUnhandled:
    active: true
  PlatformTypeAudit:
    active: false
```

## Running

Both rules require the [Kotlin Analysis API](https://kotlin.github.io/analysis-api/index_md.html). Use the full analysis task.

```bash
./gradlew detektMain
```

## What PlatformTypeUnhandled reports

The rule fires when a platform typed value `T!` reaches a position that requires non null `T`.

| Position | Example |
|---|---|
| Property initializer with explicit non null type | `val s: String = javaApi()` |
| Inferred property type | `val s = javaApi()` |
| Function call argument | `nonNullFn(javaApi())` |
| Vararg or spread argument | `varargFn(javaApi(), *arrayOf(javaApi()))` |
| Constructor, super, or this delegation | `class Foo : Bar(javaApi())` |
| Operator or infix call argument | `bag[i] = javaApi()`, `Counter(0) + javaApi()` |
| Return statement or expression body | `fun f(): String = javaApi()` |
| Custom getter | `val x: String get() = javaApi()` |
| Setter or reassignment | `obj.field = javaApi()` |
| Lambda body returning into non null function type | `val cb: () -> String = { javaApi() }` |
| Property delegate lambda | `val x: String by lazy { javaApi() }` |
| if, when, or try branch into non null target | `val x: String = if (...) javaApi() else "fb"` |
| Generic type argument mismatch | `val list: List<String> = listOf(javaApi())` |

## What PlatformTypeAudit reports

The audit rule fires whenever a Kotlin expression resolves to a Java callable whose return type carries platform nullability. It covers every syntactic form that reaches a Java boundary: direct call (`api.foo()`), dot qualified property access (`api.field`), safe qualified property access (`api?.field`), callable reference (`api::foo`), and bare reference through an implicit receiver (`with(api) { field }`, `apply { ... }`). The finding message includes the Java callable id so that consumers can aggregate results.

A typical aggregation pipeline.

```bash
./gradlew detektMain 2>&1 \
  | grep "PlatformTypeAudit" \
  | sed "s/.*from Java API '\([^']*\)'.*/\1/" \
  | sort | uniq -c | sort -rn
```

This produces a frequency ranking of the Java APIs that introduce platform values, which is the input you want when planning JSpecify or `@Nullable` / `@NonNull` annotation work.

## Suppressing a finding

To silence a single occurrence, suppress the rule id.

```kotlin
@Suppress("PlatformTypeUnhandled")
val noisy: String = legacyJavaApi()
```

## Requirements

What the consumer project must satisfy.

| Component | Constraint | Notes |
|---|---|---|
| JDK that runs detekt | 21 or newer | The rule jar is Java 21 bytecode, so earlier JDKs fail to load it. The consumer's `jvmTarget` for its own sources is unrelated and can be lower |
| detekt plugin | `2.0.0-alpha.3` exactly | Pinned because detekt 2.0 is still alpha and minor bumps may break the Rule / Analysis API surface the rule is built against |

JSR-305 nullability annotations can be ignored. Annotate Java code with JSpecify annotations. 

## Trying it out against the bundled examples

This repository ships an `examples/` module containing Kotlin and Java fixtures that the rule is run against on every CI build. After cloning, you can exercise both rules end to end without setting up a separate consumer project.

```bash
./gradlew test                 # unit tests for the rules and a coverage probe over every KtVisitor method
./gradlew :examples:detektMain # both rules fire against examples/src/main
```

`:examples:detektMain` deliberately fails the build when the rules find issues. The failure is the point of the dogfood. To inspect findings without failing, look at the report files (`examples/build/reports/detekt/main.html`) instead.

## For developers

If you intend to extend the rules or work on the codebase, see [CONTRIBUTING.md](CONTRIBUTING.md).