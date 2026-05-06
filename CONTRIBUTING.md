# Contributing

For contributors extending or auditing the rules. End users should read the [README](README.md) instead.

## Local development setup

```bash
brew install lefthook
lefthook install
```

## Testing an unreleased change in a consumer project

To exercise local edits before tagging a release, publish the artifact to your local Maven repository and pull from `mavenLocal()` on the consumer side.

```bash
./gradlew :publishToMavenLocal
```

This installs `com.ternbusty.detekt:detekt-platform-type-rule:<gradle.properties version>` (or `-Pversion=X` if you override) into `~/.m2/repository/`. The consumer adds `mavenLocal()` to its repositories ahead of `mavenCentral()` and depends on the project's actual coordinate `com.ternbusty.detekt:detekt-platform-type-rule:<version>` (not the `com.github.…` JitPack alias).

## Releasing

Push a tag to the GitHub repository.

```bash
git tag v0.1.0
git push origin v0.1.0
```

JitPack picks up the new tag the first time someone requests it. The build configuration lives in [jitpack.yml](jitpack.yml). Update [gradle.properties](gradle.properties) to match the tag before pushing so the published artifact's metadata version stays consistent across consumers using `mavenLocal()` and JitPack.

## PlatformTypeUnhandled coverage

### Architecture

The rule has a primary visitor plus a small set of specialised visitors. The primary visitor queries the Kotlin Analysis API for the surrounding context's `expectedType` at every `KtExpression`, which lets a single check cover the bulk of "non null context entry points" without per syntactic node visitors. The specialised visitors handle positions where Kotlin does not propagate `expectedType` to the relevant subexpression.

| Visitor | Target | Check |
|---|---|---|
| `visitKtElement` (primary) | every `KtExpression` | If `expectedType` is non null and the expression's type contains platform, report a mismatch. Skips inner positions whose parent expression has the same `expressionType` (transparent wrappers like dot qualified selector and parenthesized, plus result bearing wrappers like block, try, if, when) so only the leaf with the actual platform type fires once |
| `visitProperty` | property without an explicit type (`val s = javaApi()`) | Fires when the inferred initializer type contains platform. Asks the user to specify an explicit nullable or non-null type, and overlaps with detekt's built-in `HasPlatformType` rule for top-level and member properties (overlap is intentional, see below) |
| `visitNamedFunction` | expression-bodied function without a declared return type (`fun f() = javaApi()`) | Mirrors `visitProperty` for `KtNamedFunction`. Skips block bodies (which infer Unit when no return type is declared) and skips functions with an explicit return type (the primary visitor's `expectedType` path catches those on the body). Overlaps with `HasPlatformType` for the top-level / member case |
| `visitBinaryExpression` (`EQ`) | property setter (`obj.prop = x`) and operator set (`arr[i] = x`) only | Resolves the target type from the LHS expression. Simple variable reassignment falls through to the primary visitor on the RHS |
| `visitBinaryExpression` (augmented) | `x += y`, `x -= y`, `x *= y`, `x /= y`, `x %= y` | Resolves the operator function and compares the RHS against the resolved parameter type. Fires only when the parameter is non null (so `String += platform` correctly stays silent because `String.plus(Any?)` accepts null) |
| `visitForExpression` | `for (s: T in iter)` with explicit loop variable type | Compares the declared loop variable type against the iterator's element type, computed via `iterationElementTypeOf`. Iterable, Sequence, and Array unwrap to typeArguments[0]. `Map<K, V>` stays as the Map type itself so its [K, V] line up with Map.Entry's component1=key / component2=value |
| `visitDestructuringDeclaration` | `val (a: T, b: U) = source` and `for ((a: T, b: U) in range)` with explicit component types | Resolves each entry's componentN function against the source class scope and uses its return type when it isn't itself a type parameter. Falls back to the source's `typeArguments[idx]` for `Pair` / `Triple` / `Map.Entry` (where componentN return is a substituted type parameter). For for-loop destructuring the source is the iteration element type from `iterationElementTypeOf` |
| `visitThrowExpression` | `throw expr` | `throw` requires `Throwable` (non null) by language design, so any platform type in the thrown expression fires |
| `visitLambdaExpression` | last statement of a lambda body | Reads the lambda's own function type and compares its return type against the last statement's type. Needed because the lambda body's last statement is a position where `expectedType` propagation is unreliable |
| `visitPropertyDelegate` | `val x: T by lazy { ... }` and similar | Resolves the property's declared type from the syntax and walks the delegate lambda's last statement, because the delegate lambda body is one of the positions where Kotlin does not surface a useful `expectedType` |

PlatformTypeUnhandled also fires via `visitProperty` on bare inferred-type variables (`val s = javaApi()`) when no explicit type is written. This overlaps with detekt's built-in `HasPlatformType` rule for top-level and member properties, but the overlap is intentional. `HasPlatformType` does not visit local variables inside function bodies, so disabling our `visitProperty` would silently drop detection on the most common occurrence of the pattern. Users who want a single source of truth can disable `HasPlatformType`.

### Test categories

Categories exercised in `PlatformTypeUnhandledSpec.kt`. Each category contains both positive cases (must fire) and negative cases (must stay silent).

| Category | Coverage |
|---|---|
| Property | explicit type, inferred type, top level, private, companion, object expression |
| Argument | non null param, nullable param, vararg, spread, constructor |
| Return | block body, expression body, nullable declaration, nested generic, inferred type, override |
| Assignment | setter, lateinit, top level var, private setter from inside |
| Lambda | non null function type, nullable function type, parameter usage |
| Control flow | if, when, try, nested if, nullable target |
| Generics | List, nested List, Map, nullable element, MutableList invariance, bounded T, star projection |
| Function types | method ref, function returning function type, higher order |
| Java entry points | static method, property syntax, array element, List, Map, Optional, wildcard, raw, SAM, JSpecify |
| Operator or infix | get, set, invoke, infix, plus chain, compareTo |
| Class members | inner, nested, sealed override, data class copy, object, enum entry |
| Extensions | extension function, extension property, generic extension on platform receiver |
| Function variants | init, secondary constructor, suspend, inline, tailrec, inline reified |
| Scope functions | with, run, let, apply, also, use, labeled return, destructuring |
| Null safety negatives | smart cast, `is`, safe cast, safe call, chained `?.`, nullable receiver, requireNotNull, checkNotNull |
| Multiple bounds | single non null bound, multiple non null bounds, leading nullable bound followed by non null |
| Edge | unresolved reference, type parameter without bound, star projection, explicit cast |

`KtVisitorCoverageSpec.kt` covers each Auto-covered B entry that is a concrete PSI node with one probe. Abstract parents (`visitExpression`, `visitQualifiedExpression`, `visitReferenceExpression`, `visitDoubleColonExpression`, `visitUnaryExpression`, `visitStringTemplateEntry`-family parents) are exercised transitively through their subclasses' probes.

### Coverage matrix

A comprehensive probe of Kotlin syntactic positions (run via the Analysis API on representative code) classified each position as covered automatically by the primary visitor, covered via a specialised visitor, or intentionally unhandled because no NPE risk exists in practice. The matrix below is backed by the `Q probe -` test class in `PlatformTypeUnhandledSpec.kt`, which fires (or asserts silent) at each listed position.

#### Covered automatically by the primary visitor (expectedType propagates)

| Position | Notes |
|---|---|
| `val x: T = expr` (top-level / member / local) | both explicit and member-initializer forms |
| `class C(x: T = default)` ctor parameter default | tested |
| `fun f(x: T = default)` function parameter default | tested |
| `fun f(): T = expr` (expression body) | |
| `fun f(): T { return expr }` (return statement, including `return@label`) | |
| `f(arg)` function and constructor arguments | regular and vararg |
| `infix` operator argument (`a infixFn b`) | |
| `x = expr` (simple variable / member self reassignment) | covers `var x: T; x = ...` and `prop = ...` from inside the class |
| `if/when/try` branches | the dedup rule fires the leaf once |
| `val x: T = expr as T` | type cast position imposes T |
| Java public field access flowing into a non-null context | when the context itself propagates `expectedType` |
| `init { x = expr }` block assignment to a non-null property | verified by probe |
| `class C(...) : Base(arg)` super constructor call | verified by probe |
| `enum class E(val s: T) { Entry(arg) }` enum entry argument | verified by probe |
| `object : Iface { override fun f(): T = expr }` anonymous object override | verified by probe |
| `data.copy(name = expr)` data class copy with named argument | verified by probe |
| `typealias S = T; val x: S = expr` typealias target | verified by probe |
| `f(*platformArray)` vararg spread | verified by probe |
| `constructor(...) : this(arg)` secondary constructor delegation | verified by probe |
| `when (val v = expr) { ... }` when-subject local | verified by probe |

#### Covered via specialised visitor (expectedType returns null at the relevant position)

| Position | Visitor | Why expectedType fails |
|---|---|---|
| `obj.prop = X` setter via external reference | `visitBinaryExpression` | `expectedType` is null on the RHS even though the desugared setter has a parameter type |
| `arr[i] = X` operator set | `visitBinaryExpression` | Same as setter. Operator desugaring does not propagate parameter type to the RHS |
| `var x: T += y` augmented assignment with non-null `+ /- /* /etc.` parameter | `visitBinaryExpression` (augmented branch) | `expectedType` is null on the RHS, so the visitor resolves through the operator function's parameter type |
| `val x: T by lazy { expr }` delegate lambda body | `visitPropertyDelegate` | `expectedType` is null on the delegate call expression and its lambda body |
| Lambda body's last statement (simple `val f: () -> T = { expr }`) | `visitLambdaExpression` | The block expression that wraps the last statement has the same `expressionType` as the inner statement, so the dedup rule skips the inner. The wrapper block has `expectedType` null in this position |
| `for (s: T in iter)` loop variable | `visitForExpression` | `expectedType` is null on the range expression. The visitor compares the declared loop variable type against the iteration element type computed from the range (Map iteration is special-cased so K and V at the destructuring level resolve correctly) |
| `val (a: T, b: U) = source` and `for ((a: T, b: U) in range)` destructuring | `visitDestructuringDeclaration` | `expectedType` is null on the source. The visitor resolves each entry's componentN return type against the source class scope and falls back to typeArguments for `Pair` / `Triple` / `Map.Entry` |
| `throw javaApi()` | `visitThrowExpression` | `expectedType` is null on the thrown expression. The visitor reports any platform type because `throw` requires `Throwable` (non-null) by language design |

#### Intentionally unhandled (no NPE risk in practice)

| Position | Reason |
|---|---|
| `"$javaApi()"` string template entry | Kotlin's template expansion calls `toString()` on the embedded value, and null is rendered as `"null"` rather than throwing |
| `==` comparison RHS | Kotlin's `==` is null-safe and never throws on either side |
| `+` operator RHS into `String` | `String.plus(Any?)` accepts null and concatenates `"null"` rather than throwing |
| `var s: String += platform` | desugars to `s = s + platform` and inherits `String.plus(Any?)`'s null-safety |

### Formal KtVisitor coverage

The probe matrix above is hand-picked. To prove formal grammar coverage, every public `visit*` method on `org.jetbrains.kotlin.psi.KtVisitor` is classified into one of four categories. The list reflects `kotlin-compiler-embeddable-2.3.21` (115 visit methods); rerun `javap -p KtVisitor.class` after a Kotlin compiler upgrade to detect new ones.

Category legend.

| Code | Meaning |
|---|---|
| A | Non-applicable: declaration, structural, or reference node that carries no value-typed expression |
| B | Auto-covered by the primary visitor (`visitKtElement` + `expectedType`); each B entry has a probe in `KtVisitorCoverageSpec.kt` |
| C | Specialised visitor required (and implemented) |
| D | Intentionally unhandled because no NPE risk exists in practice |

| Method | Cat | Notes |
|---|---|---|
| visitAnnotatedExpression | B | wraps an inner expression, primary fires on the inner |
| visitAnnotation | A | declaration-level |
| visitAnnotationEntry | A | declaration-level |
| visitAnnotationUseSiteTarget | A | declaration-level |
| visitAnonymousInitializer | B | `init { ... }` block, assignment inside fires via primary |
| visitArgument | A | wrapper around expression |
| visitArrayAccessExpression | B | `arr[i]` RHS via primary, LHS via `visitBinaryExpression(EQ)` |
| visitBackingField | A | declaration-level |
| visitBinaryExpression | C | `EQ` for setter/operator-set, augmented for `+= -= *= /= %=` |
| visitBinaryWithTypeRHSExpression | B | `x as T` flows the cast type as primary's expectedType |
| visitBlockExpression | B | last-statement value lifts via dedup rule |
| visitBlockStringTemplateEntry | D | `"${x}"` template entry. `null.toString()` returns `"null"`, no NPE |
| visitBreakExpression | A | no value |
| visitCallExpression | B | call arguments covered by primary on each arg |
| visitCallableReferenceExpression | B | `api::method` against function-type expectedType |
| visitCatchSection | A | parameter declaration only |
| visitClass | A | declaration |
| visitClassBody | A | structural |
| visitClassInitializer | A | declaration |
| visitClassLiteralExpression | B | `X::class` produces non-platform `KClass` |
| visitClassOrObject | A | declaration |
| visitCollectionLiteralExpression | B | annotation `[a, b]`; annotation args must be const so platform values cannot reach here |
| visitConstantExpression | B | literal, never platform |
| visitConstructor | A | declaration |
| visitConstructorCalleeExpression | A | type reference inside constructor invocation |
| visitConstructorDelegationCall | B | `: this(arg)`, primary fires on each arg |
| visitContextParameterList | A | declaration |
| visitContextReceiver | A | declaration |
| visitContextReceiverList | A | declaration |
| visitContinueExpression | A | no value |
| visitDeclaration | A | abstract parent |
| visitDelegatedSuperTypeEntry | B | `class W : I by delegate`, primary fires on the delegate expression |
| visitDestructuringDeclaration | C | implements both `val (a, b) = expr` and `for ((a, b) in range)` |
| visitDestructuringDeclarationEntry | C | covered via parent `visitDestructuringDeclaration` |
| visitDoWhileExpression | A | condition is Boolean only |
| visitDotQualifiedExpression | B | selector value lifts via the dedup rule |
| visitDoubleColonExpression | B | abstract parent of class-literal and callable-reference |
| visitDynamicType | A | type reference (Kotlin/JS only) |
| visitEnumEntry | A | declaration. Constructor arguments go through `visitCallExpression` |
| visitEscapeStringTemplateEntry | D | string template, see visitBlockStringTemplateEntry |
| visitExpression | B | abstract parent of every expression |
| visitExpressionWithLabel | A | abstract parent for labeled break/continue/return |
| visitFileAnnotationList | A | declaration |
| visitFinallySection | A | clause whose result is not propagated |
| visitForExpression | C | typed loop variable against iteration element type |
| visitFunctionType | A | type reference |
| visitIfExpression | B | branch values lift via dedup |
| visitImportAlias | A | structural |
| visitImportDirective | A | structural |
| visitImportList | A | structural |
| visitInitializerList | A | enum entry argument wrapper |
| visitIntersectionType | A | type reference |
| visitIsExpression | B | type-check produces Boolean and does not flow a value |
| visitKtElement | C | primary visitor |
| visitKtFile | A | structural |
| visitLabeledExpression | B | wraps inner expression, primary fires on the inner |
| visitLambdaExpression | C | last statement against function-type return |
| visitLiteralStringTemplateEntry | D | string template literal with no embedded expression |
| visitLoopExpression | A | abstract parent |
| visitModifierList | A | structural |
| visitNamedDeclaration | A | abstract parent |
| visitNamedFunction | C | fires on expression-bodied functions without a declared return type when the inferred return type contains platform |
| visitNullableType | A | type reference |
| visitObjectDeclaration | A | declaration |
| visitObjectLiteralExpression | B | anonymous object body's overrides fire via primary |
| visitPackageDirective | A | structural |
| visitParameter | A | declaration |
| visitParameterList | A | structural |
| visitParenthesizedExpression | B | dedup rule lifts inner |
| visitPostfixExpression | B | `x!!` is a non-null assertion (silent by design). Operator-call postfix fires on receiver via primary |
| visitPrefixExpression | B | operator on receiver, where primary covers the receiver `expectedType` |
| visitPrimaryConstructor | A | declaration |
| visitProperty | C | fires on properties without an explicit type when the inferred type contains platform |
| visitPropertyAccessor | A | declaration |
| visitPropertyDelegate | C | `val x: T by lazy { ... }` |
| visitQualifiedExpression | B | abstract parent of dot/safe qualified |
| visitReferenceExpression | B | abstract parent of name/operator references |
| visitReturnExpression | B | return value flows through primary against function return type |
| visitSafeQualifiedExpression | B | `a?.b` is null-safe, so primary stays silent on platform receivers |
| visitScript | A | declaration |
| visitScriptInitializer | A | structural |
| visitSecondaryConstructor | A | declaration |
| visitSelfType | A | type reference |
| visitSimpleNameExpression | B | bare reference via primary |
| visitSimpleNameStringTemplateEntry | D | `"$x"` template entry, see visitBlockStringTemplateEntry |
| visitStringInterpolationPrefix | A | prefix marker |
| visitStringTemplateEntry | D | abstract parent of template entries |
| visitStringTemplateEntryWithExpression | D | template entry holding an expression |
| visitStringTemplateExpression | B | overall `"..."` produces non-platform `String` |
| visitSuperExpression | B | super-dispatch via primary on the dot qualified parent |
| visitSuperTypeCallEntry | B | `: Base(arg)`, primary fires on each arg |
| visitSuperTypeEntry | A | `: Iface` (no call) |
| visitSuperTypeList | A | structural |
| visitSuperTypeListEntry | A | abstract parent |
| visitThisExpression | B | this-dispatch via primary on the dot qualified parent |
| visitThrowExpression | C | thrown expression must be non-null `Throwable` |
| visitTryExpression | B | block result lifts via dedup |
| visitTypeAlias | A | declaration |
| visitTypeArgumentList | A | structural |
| visitTypeConstraint | A | structural |
| visitTypeConstraintList | A | structural |
| visitTypeParameter | A | declaration |
| visitTypeParameterList | A | structural |
| visitTypeProjection | A | structural |
| visitTypeReference | A | type reference |
| visitUnaryExpression | B | abstract parent of prefix/postfix |
| visitUserType | A | type reference |
| visitValueArgumentList | A | structural |
| visitWhenConditionInRange | B | range check produces Boolean |
| visitWhenConditionIsPattern | B | type-check pattern produces Boolean |
| visitWhenConditionWithExpression | B | `==` comparison, null-safe (D-equivalent within the `when`) |
| visitWhenEntry | A | structural |
| visitWhenExpression | B | branch values lift via dedup |
| visitWhileExpression | A | condition is Boolean only |
| visitKtCommonFile | A | structural |

Counts at this Kotlin compiler version: 62 A, 37 B, 10 C, 6 D = 115 total.

### Implementation notes

`hasPlatformTypeMismatch` treats a `KaTypeParameterType` as the intersection of its upper bounds and recurses with `any` over each bound, so a mismatch produced by any bound (`<T> where T : A, T : B`) surfaces.

`MAX_TYPE_DEPTH = 16` caps recursive type walking. Deeper nesting may go undetected, but in practice 16 is enough.

`KaErrorType` short circuits to keep the rule from crashing on unresolved code.

## PlatformTypeAudit coverage

[PlatformTypeAudit.kt](src/main/kotlin/detekt/PlatformTypeAudit.kt) reports every expression whose Analysis API resolved type carries flexible (platform) nullability and whose symbol comes from Java.

### Visited PSI nodes

| Visitor | Target KtElement | Check |
|---|---|---|
| `visitCallExpression` | KtCallExpression | fires if the resolved return type contains platform nullability |
| `visitDotQualifiedExpression` | KtDotQualifiedExpression where the selector is `KtSimpleNameExpression` | property access and Java getter property syntax |
| `visitSafeQualifiedExpression` | KtSafeQualifiedExpression where the selector is `KtSimpleNameExpression` | `obj?.javaField`. The safe-call wrapper collapses platform flexibility into a definitely-nullable Kotlin type at the outer level, so the rule inspects `symbol.returnType` rather than `expression.expressionType` |
| `visitCallableReferenceExpression` | KtCallableReferenceExpression | function reference whose type contains platform nullability |
| `visitSimpleNameExpression` | KtSimpleNameExpression that is *not* the selector of a qualified expression, the callee of a call, or the name part of a callable reference | bare references through an implicit receiver (`with(javaObj) { javaField }`, `apply { ... }`, etc.) where the Java boundary is not syntactically dot-qualified |

### Java vs Kotlin discrimination

`isFromJava` accepts a symbol when both conditions hold.

1. The symbol's `callableId` package prefix is neither `kotlin/` nor `kotlinx/`.
2. `KaSymbolOrigin` is one of `JAVA_SOURCE`, `JAVA_LIBRARY`, `JAVA_SYNTHETIC_PROPERTY`.

The `kotlin/` and `kotlinx/` prefix exclusion exists to work around a quirk in detekt's Analysis API runtime, where `kotlin-stdlib.jar` is sometimes reported as `JAVA_LIBRARY` origin. Without this filter, helpers like `listOf`, `lazy`, and `arrayOf` would be misreported as Java APIs.

### Audit test categories

| Category | Coverage |
|---|---|
| AU 1 | Java method call (bare and via fixture), Kotlin property syntax over a Java getter, chained Java calls |
| AU 2 | Java public field access (read and assign-to-non-null) |
| AU 3 | Java method reference, both static (`X::staticMethod`) and instance (`obj::instanceMethod`) |
| AU 4 | negatives (Kotlin local re reference, Kotlin stdlib call, JSpecify NullMarked / Nullable Java) plus the boundary case where a Kotlin wrapper such as `listOf(api.getX())` reports only the inner Java call, not the outer Kotlin call |
| AU 5 | sites that `PlatformTypeUnhandled` treats as silent (elvis, safe call, `!!`, requireNotNull, explicit nullable target) where audit must still report |
| AU 6 | safe-qualified Java field access (`api?.publicField`) and bare references through an implicit receiver (`with(javaObj) { javaField }`, `apply { ... }`) |


### Known gaps

A Kotlin local variable that holds a platform value is reported once at its initializer site and stays silent on each later read. The `visitSimpleNameExpression` hook does fire for bare references, but its `isFromJava` filter rejects Kotlin-local symbols, so re-reads of `val s = javaApi()` do not fire again. This is intentional. The audit's purpose is to count Java API entry points, not Kotlin reuse.

Multi visitor overlap is not currently possible with the chosen visitor set, but contributors adding new visitors should keep duplicate fires in mind.

## Aggregating the audit output

The simplest aggregation is a console grep, fed into `sort` and `uniq`.

```bash
./gradlew detektMain 2>&1 \
  | grep "PlatformTypeAudit" \
  | sed "s/.*from Java API '\([^']*\)'.*/\1/" \
  | sort | uniq -c | sort -rn
```

Running that against this repository's own examples module yields a frequency-ranked list of callable IDs. The most-called ID is the API to annotate first. Running the pipeline against your own consumer codebase gives the same shape of output for prioritising annotation work there.

For machine readable output, point the detekt XML reporter at `build/reports/detekt/main.xml` and parse with `xmllint` or `jq`. The SARIF report at `build/reports/detekt/main.sarif` can be uploaded to GitHub Code Scanning directly.

## Contributing a new visitor

1. Run `PlatformTypeAudit` against the codebase you want to harden.
2. Compare the audit output against `PlatformTypeUnhandled` output. A site that audit reports but `PlatformTypeUnhandled` does not is a candidate for a new visitor.
3. If the site is genuinely risky (a non null context), add a visitor in [PlatformTypeUnhandled.kt](src/main/kotlin/detekt/PlatformTypeUnhandled.kt) following the existing patterns. Reuse `hasPlatformTypeMismatch`, `resultExpressionsOf`, and `containsPlatformType` from [TypeChecks.kt](src/main/kotlin/detekt/TypeChecks.kt).
4. Add tests to `PlatformTypeUnhandledSpec.kt`. Follow the existing naming convention (`Z description`).
5. If a new Java fixture is needed, add it under `src/test/java/fixtures/`.
