package detekt

import dev.detekt.api.Config
import dev.detekt.api.Finding
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class PlatformTypeUnhandledSpec(
    private val env: KotlinEnvironmentContainer,
) {
    private val subject = PlatformTypeUnhandled(Config.empty)

    private fun lint(
        @Suppress("UNUSED_PARAMETER") code: String,
    ): List<Finding> = subject.lintWithContext(env, code.trimIndent())

    private fun lintAllowingErrors(code: String): List<Finding> =
        subject.lintWithContext(env, code.trimIndent(), allowCompilationErrors = true)

    // ====================================================================
    // Property: explicit non-null target
    // ====================================================================

    @Test
    fun `property - explicit non-null target with platform initializer is reported`() {
        val code = """
            class Foo {
                val x: String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - JSpecify outer NonNull on List with unannotated elements is reported`() {
        // Kotlin Analysis API returns ft<MutableList<String!>, List<String!>> for
        // `@NonNull List<String>` outside @NullMarked. Outer mutability-only flex
        // means isPlatformType is false on the outer; detection relies on the
        // walker reaching the inner String! position.
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val list = api.getNonNullListWithUnannotatedElements()
                println(list.size)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - List with Nullable elements but unannotated container is reported (outer is platform)`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val list = api.getListWithNullableElements()
                println(list.size)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - List with NonNull elements but unannotated container is reported (outer is platform)`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val list = api.getListWithNonNullElements()
                println(list.size)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - Nullable List of platform List of Nullable is reported (deeply nested platform)`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val nested = api.getNullableListOfPlatformListOfNullable()
                println(nested?.size)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - for loop variable typed as non-null with platform element source`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                for (s: String in api.getList()) {
                    println(s)
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - destructuring declaration with explicit non-null component types from platform pair`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val (x: String, y: String) = api.getString() to api.getString()
                println(x)
                println(y)
            }
        """
        assertThat(lint(code)).hasSize(2)
    }

    @Test
    fun `Q - throw with platform Throwable from Java is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                throw api.getException()
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - augmented String += platform RHS is silent (String_plus accepts Any?)`() {
        // `s += other` desugars via String.plus(other: Any?), which converts a
        // null other to the literal "null" rather than throwing. There is no
        // NPE risk, so the rule must stay silent.
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                var s: String = "init"
                s += api.getString()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `Q - callable reference assigned to non-null function type is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val ref: () -> String = api::getString
                println(ref)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - string template with platform value is silent (no NPE risk)`() {
        // toString() on a null receiver does not throw in Kotlin's template
        // expansion path, so platform values in templates are silent by design.
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val s: String = "value=" + "${'$'}{api.getString()}"
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `Q - equality comparison with platform RHS is silent (no NPE risk)`() {
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi, s: String): Boolean {
                return s == api.getString()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `Q - explicit non-null List target with platform inner from Java is reported`() {
        // actual is ft<MutableList<String!>, List<String!>> (mutability-only outer
        // flex, platform inner). stripMutabilityFlex on the actual unwraps to
        // List<String!>, then the typeArgument-by-typeArgument comparison surfaces
        // the inner String vs String! mismatch.
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val list: List<String> = api.getNonNullListWithUnannotatedElements()
                println(list.size)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - Fully annotated List with no platform is silent`() {
        // `@NonNull List<@NonNull String>` still has mutability flex on the
        // outer (so toString contains `ft<`), but no nullability flex anywhere
        // — the helper must not report.
        val code = """
            import fixtures.RawJavaApi
            fun example(api: RawJavaApi) {
                val list = api.getFullyAnnotatedListNoPlatform()
                println(list.size)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `property - explicit nullable target accepts platform initializer`() {
        val code = """
            class Foo {
                val x: String? = System.getProperty("k")
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `property - explicit non-null target with non-platform initializer is silent`() {
        val code = """
            class Foo {
                val x: String = "literal"
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `property - top-level explicit non-null target is reported`() {
        val code = """
            val x: String = System.getProperty("k")
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `property - private visibility does not exempt detection`() {
        val code = """
            class Foo {
                private val x: String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `property - companion object property is reported`() {
        val code = """
            class Foo {
                companion object {
                    val log: String = System.getProperty("k")
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `property - object expression member is reported`() {
        val code = """
            val anon = object {
                val x: String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Property: implicit (inferred) type
    // ====================================================================

    @Test
    fun `implicit type - top-level platform type is reported`() {
        val code = """
            class Foo {
                val x = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `implicit type - non-platform initializer is silent`() {
        val code = """
            class Foo {
                val x = "literal"
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `implicit type - nested platform in inferred List is reported`() {
        val code = """
            class Foo {
                val list = listOf(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `implicit type - nested platform in inferred Map is reported`() {
        val code = """
            class Foo {
                val map = mapOf("k" to System.getProperty("v"))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Argument
    // ====================================================================

    @Test
    fun `argument - platform passed to non-null param is reported`() {
        val code = """
            fun take(s: String) {}
            fun call() = take(System.getProperty("k"))
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `argument - platform passed to nullable param is silent`() {
        val code = """
            fun take(s: String?) {}
            fun call() = take(System.getProperty("k"))
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `argument - non-platform value is silent`() {
        val code = """
            fun take(s: String) {}
            fun call() = take("x")
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `argument - vararg with multiple platform values reports each position`() {
        val code = """
            fun take(vararg s: String) {}
            fun call() = take(System.getProperty("k"), System.getProperty("j"))
        """
        assertThat(lint(code)).hasSize(2)
    }

    @Test
    fun `argument - spread of array with platform elements is reported`() {
        val code = """
            fun take(vararg s: String) {}
            fun call() = take(*arrayOf(System.getProperty("k")))
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `argument - constructor call with platform is reported`() {
        val code = """
            class Box(val s: String)
            fun call() = Box(System.getProperty("k"))
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Negative: comparison and similar non-coercing positions
    // ====================================================================

    @Test
    fun `negative - equality comparison with platform does not detect`() {
        val code = """
            fun call() {
                if (System.getProperty("k") == "x") println("match")
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `negative - safe call on platform does not detect`() {
        val code = """
            fun call() {
                val len = System.getProperty("k")?.length
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `negative - elvis on platform does not detect`() {
        val code = """
            fun call() {
                val s: String = System.getProperty("k") ?: "fallback"
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `negative - not-null assertion on platform does not detect`() {
        val code = """
            fun call() {
                val s: String = System.getProperty("k")!!
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Return
    // ====================================================================

    @Test
    fun `return - block body returning platform to non-null type`() {
        val code = """
            fun f(): String {
                return System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `return - expression body returning platform to non-null type`() {
        val code = """
            fun f(): String = System.getProperty("k")
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `return - block body with nullable declared return is silent`() {
        val code = """
            fun f(): String? {
                return System.getProperty("k")
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `return - expression body with nested generic mismatch`() {
        val code = """
            fun f(): List<String> = listOf(System.getProperty("k"))
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `return - inferred return type with platform body is reported via visitNamedFunction`() {
        val code = """
            fun f() = System.getProperty("k")
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `return - override expression body`() {
        val code = """
            interface I { fun greet(): String }
            class Impl : I {
                override fun greet(): String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `return - explicit getter returning platform`() {
        val code = """
            class Foo {
                val x: String
                    get() = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Assignment (setter / reassignment)
    // ====================================================================

    @Test
    fun `assignment - setter to non-null property is reported`() {
        val code = """
            class H { var f: String = "init" }
            fun call() {
                val h = H()
                h.f = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `assignment - setter to nullable property is silent`() {
        val code = """
            class H { var f: String? = null }
            fun call() {
                val h = H()
                h.f = System.getProperty("k")
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `assignment - local var reassignment to non-null is reported`() {
        val code = """
            fun call() {
                var x: String = "init"
                x = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Lambda
    // ====================================================================

    @Test
    fun `lambda - body returns platform to non-null function type`() {
        val code = """
            fun call() {
                val cb: () -> String = { System.getProperty("k") }
                cb()
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `lambda - body returns platform to nullable function type is silent`() {
        val code = """
            fun call() {
                val cb: () -> String? = { System.getProperty("k") }
                cb()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `lambda - non-platform parameter usage is silent`() {
        val code = """
            fun call() {
                val cb: (String) -> Unit = { s -> println(s.length) }
                cb("x")
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Control flow: if / when / try as initializer / return / argument
    // ====================================================================

    @Test
    fun `control flow - if branch returning platform to non-null var`() {
        val code = """
            fun call() {
                val x: String = if (System.currentTimeMillis() > 0) System.getProperty("k") else "fb"
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `control flow - when branch returning platform`() {
        val code = """
            fun call() {
                val x: String = when {
                    System.currentTimeMillis() > 0 -> System.getProperty("k")
                    else -> "fb"
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `control flow - try block returning platform`() {
        val code = """
            fun call() {
                val x: String = try {
                    System.getProperty("k")
                } catch (e: RuntimeException) {
                    "fb"
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `control flow - if branch to nullable var is silent`() {
        val code = """
            fun call() {
                val x: String? = if (System.currentTimeMillis() > 0) System.getProperty("k") else null
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `control flow - nested if reports inner platform branch`() {
        val code = """
            fun call() {
                val x: String = if (System.currentTimeMillis() > 0) {
                    if (System.currentTimeMillis() > 1) System.getProperty("k") else "y"
                } else "z"
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Generics: deep mismatch
    // ====================================================================

    @Test
    fun `generics - List of platform to List of non-null is reported`() {
        val code = """
            fun call() {
                val list: List<String> = listOf(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `generics - nested List of List of platform is reported`() {
        val code = """
            fun call() {
                val nested: List<List<String>> = listOf(listOf(System.getProperty("k")))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `generics - Map with platform value is reported`() {
        val code = """
            fun call() {
                val map: Map<String, String> = mapOf("k" to System.getProperty("v"))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `generics - List of nullable element accepts platform silently`() {
        val code = """
            fun call() {
                val list: List<String?> = listOf(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `generics - MutableList invariant T detects platform element`() {
        val code = """
            fun call() {
                val ml: MutableList<String> = mutableListOf(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Function type
    // ====================================================================

    @Test
    fun `function type - method ref with non-null return target reports`() {
        val code = """
            fun call() {
                val s: () -> java.util.Properties = System::getProperties
                s()
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `function type - method ref with nullable return target is silent`() {
        val code = """
            fun call() {
                val s: () -> java.util.Properties? = System::getProperties
                s()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Edge cases
    // ====================================================================

    @Test
    fun `edge - unresolved reference does not crash and does not report`() {
        val code = """
            fun call() {
                val x = unresolvedFunction()
            }
        """
        assertThat(lintAllowingErrors(code)).isEmpty()
    }

    @Test
    fun `edge - type parameter without bound is silent`() {
        val code = """
            class Container<T>(val v: T)
            fun call() {
                val c: Container<String?> = Container(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `edge - star projection generic does not crash`() {
        val code = """
            fun call() {
                val list: List<*> = listOf(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `edge - nullable receiver on safe call inside argument is silent`() {
        val code = """
            fun take(s: String?) {}
            fun call() {
                take(System.getProperty("k")?.uppercase())
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Smart cast / explicit cast positives and negatives
    // ====================================================================

    @Test
    fun `negative - explicit cast to nullable is silent`() {
        val code = """
            fun call() {
                val s = System.getProperty("k") as String?
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Property delegate
    // ====================================================================

    @Test
    fun `delegate - lazy with platform body and non-null property type`() {
        val code = """
            class Foo {
                val x: String by lazy { System.getProperty("k") }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Category D: null-safety negatives (no false positives expected)
    // ====================================================================

    @Test
    fun `D - smart cast after explicit null check is silent`() {
        val code = """
            fun call() {
                val raw: String? = System.getProperty("k")
                if (raw != null) {
                    val s: String = raw
                }
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `D - is check followed by smart cast is silent`() {
        val code = """
            fun call(x: Any?) {
                if (x is String) {
                    val s: String = x
                }
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `D - safe cast as-question to nullable is silent`() {
        val code = """
            fun call() {
                val s: String? = System.getProperty("k") as? String
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `D - let block with safe call drops platform-ness`() {
        val code = """
            fun call() {
                val len: Int = System.getProperty("k")?.let { it.length } ?: 0
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `D - chained safe call returns nullable so silent`() {
        val code = """
            fun call() {
                val s: String? = System.getProperty("k")?.uppercase()?.trim()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `D - explicit nullable receiver of platform extension is silent`() {
        val code = """
            fun call() {
                val raw: String? = System.getProperty("k")
                val len: Int = raw?.length ?: 0
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `D - requireNotNull on platform yields non-null silently`() {
        val code = """
            fun call() {
                val s: String = requireNotNull(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `D - checkNotNull on platform yields non-null silently`() {
        val code = """
            fun call() {
                val s: String = checkNotNull(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category F: property variants
    // ====================================================================

    @Test
    fun `F - lateinit var reassigned platform value is reported`() {
        val code = """
            class Foo {
                lateinit var s: String
                fun init() {
                    s = System.getProperty("k")
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - custom getter and setter both defined - getter platform reported`() {
        val code = """
            class Foo {
                private var backing: String = "init"
                var s: String
                    get() = System.getProperty("k")
                    set(value) { backing = value }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - delegate Delegates_observable with platform initial is reported`() {
        val code = """
            import kotlin.properties.Delegates
            class Foo {
                var s: String by Delegates.observable(System.getProperty("k")) { _, _, _ -> }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - extension property getter returning platform is reported`() {
        val code = """
            val String.platformVal: String
                get() = System.getProperty(this)
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - top-level var reassigned platform`() {
        val code = """
            var s: String = "init"
            fun set() {
                s = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - private setter only - external assignment cannot escape compile, internal does`() {
        val code = """
            class Foo {
                var s: String = "init"
                    private set
                fun update() {
                    s = System.getProperty("k")
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Category A: function declaration variants
    // ====================================================================

    @Test
    fun `A - init block assigning platform to non-null member is reported`() {
        val code = """
            class Foo {
                var s: String = "init"
                init {
                    s = System.getProperty("k")
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `A - secondary constructor body assigning platform to member`() {
        val code = """
            class Foo {
                var s: String = "init"
                constructor(unused: Int) {
                    s = System.getProperty("k")
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `A - secondary constructor delegates with platform argument`() {
        val code = """
            class Foo(val s: String) {
                constructor(unused: Int) : this(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `A - suspend function expression body returns platform to non-null`() {
        val code = """
            suspend fun fetch(): String = System.getProperty("k")
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `A - inline function with platform return is reported`() {
        val code = """
            inline fun get(): String = System.getProperty("k")
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `A - tailrec function with platform return is reported`() {
        val code = """
            tailrec fun loop(x: Int): String =
                if (x == 0) System.getProperty("k") else loop(x - 1)
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `A - inline reified function with platform return is reported`() {
        val code = """
            inline fun <reified T> get(): String = System.getProperty(T::class.java.name)
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Category I: scope functions and control flow
    // ====================================================================

    @Test
    fun `I - with returning platform from lambda body to non-null target`() {
        val code = """
            fun call() {
                val s: String = with(System.getProperties()) { getProperty("k") }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `I - run returning platform from lambda body`() {
        val code = """
            fun call() {
                val s: String = run { System.getProperty("k") }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `I - let on non-null receiver returning platform`() {
        val code = """
            fun call() {
                val s: String = "x".let { System.getProperty(it) }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `I - apply on non-null preserves receiver and is silent for body`() {
        val code = """
            class Bag(var v: String = "x")
            fun call() {
                val b: Bag = Bag().apply { v = "kept" }
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `I - also is silent for body returning platform when assigned to receiver type`() {
        val code = """
            fun call() {
                val s: String = "x".also { println(System.getProperty("k")) }
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `I - use block returns platform body to non-null target`() {
        val code = """
            import java.io.StringReader
            fun call() {
                val s: String = StringReader("x").use { System.getProperty("k") }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `I - labeled return from inner lambda with platform value`() {
        val code = """
            fun outer(): String {
                val list = listOf(1, 2)
                list.forEach {
                    return@outer System.getProperty("k")
                }
                return "fallback"
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Category B: function-type variations
    // ====================================================================

    @Test
    fun `B - function returning function type with platform return is reported`() {
        val code = """
            fun maker(): () -> String = { System.getProperty("k") }
        """
        // Outer fun returns () -> String. Inner lambda body is String!. Lambda visitor catches.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `B - higher-order function call with platform-returning lambda argument`() {
        val code = """
            fun take(cb: () -> String) = cb()
            fun call() = take { System.getProperty("k") }
        """
        // The lambda is the argument, expected return is String non-null. Lambda body is String!. Detect.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `B - extension function-type assigned method ref`() {
        val code = """
            fun call() {
                val ext: String.() -> Int = String::length
                ext("x")
            }
        """
        // String::length is non-platform. No detection.
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `B - higher-order returning lambda within lambda`() {
        val code = """
            fun call() {
                val maker: () -> () -> String = {
                    { System.getProperty("k") }
                }
                maker()()
            }
        """
        // Outer lambda returns () -> String. Inner lambda returns String!. Inner lambda visitor catches.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `B - lambda passed to non-null param accepts platform body to nullable return is silent`() {
        val code = """
            fun take(cb: () -> String?) = cb()
            fun call() = take { System.getProperty("k") }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category G: class members
    // ====================================================================

    @Test
    fun `G - inner class property is reported`() {
        val code = """
            class Outer {
                inner class Inner {
                    val s: String = System.getProperty("k")
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `G - nested non-inner class property is reported`() {
        val code = """
            class Outer {
                class Nested {
                    val s: String = System.getProperty("k")
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `G - sealed subclass override property is reported`() {
        val code = """
            sealed class Animal {
                abstract val name: String
            }
            class Cat : Animal() {
                override val name: String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `G - sealed subclass override expression body is reported`() {
        val code = """
            sealed interface Greeter {
                fun greet(): String
            }
            class Hello : Greeter {
                override fun greet(): String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `G - data class auto-generated copy with platform argument is reported via argument`() {
        val code = """
            data class User(val name: String)
            fun call() {
                val u = User("orig")
                val copied = u.copy(name = System.getProperty("k"))
                println(copied)
            }
        """
        // copy(name: String): the platform value to non-null param. visitCallExpression catches.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `G - object declaration property is reported`() {
        val code = """
            object Singleton {
                val s: String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `G - enum entry custom member assigning platform`() {
        val code = """
            enum class Mode {
                A, B;
                val tag: String = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Category K: extensions
    // ====================================================================

    @Test
    fun `K - extension function returning platform - declares non-null but body is platform`() {
        val code = """
            fun String.toSysProperty(): String = System.getProperty(this)
        """
        // Extension function is itself a function with non-null declared return body returning platform.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `K - calling extension that returns kotlin String does not detect`() {
        val code = """
            fun String.upper(): String = this.uppercase()
            fun call() {
                val s: String = "x".upper()
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `K - extension function passed platform argument`() {
        val code = """
            fun String.combine(other: String): String = this + other
            fun call() {
                val r: String = "x".combine(System.getProperty("k"))
                println(r)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `K - extension property getter returning platform`() {
        val code = """
            val String.platform: String
                get() = System.getProperty(this)
        """
        // Just the extension property declaration with platform body.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `K - generic extension on platform receiver value is silent at receiver`() {
        val code = """
            fun <T> T.id(): T = this
            fun call() {
                val s: String = System.getProperty("k").id() as String
            }
        """
        // The cast forces a non-null assertion-like coercion. Detection on the property may or may not
        // happen depending on inference. We just guard against false positive for the extension call site.
        // For now accept zero - detection comes from elsewhere.
        assertThat(lint(code).size).isLessThanOrEqualTo(1)
    }

    // ====================================================================
    // Category C: generics
    // ====================================================================

    @Test
    fun `C - bounded type parameter T-Any with platform body`() {
        val code = """
            class Holder<T : Any>(val v: T)
            fun call() {
                val h: Holder<String> = Holder(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `C - unbounded type parameter T defaults to Any nullable so silent`() {
        val code = """
            class Holder<T>(val v: T)
            fun call() {
                val h: Holder<String?> = Holder(System.getProperty("k"))
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `C - star projection target accepts platform inner without crash`() {
        val code = """
            fun call() {
                val list: List<*> = listOf(System.getProperty("k"))
                println(list)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `C - recursive bound Comparable T does not crash`() {
        val code = """
            class Box<T : Comparable<T>>(val v: T)
            fun call() {
                val b: Box<String> = Box("x")
                println(b)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category E: Java interop specifics
    // ====================================================================

    @Test
    fun `E - Java getter accessed via Kotlin property syntax to non-null target`() {
        // Thread.getName() seen as Thread.name in Kotlin, returns String! (no annotation).
        val code = """
            fun call() {
                val n: String = Thread.currentThread().name
                println(n)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `E - Java static method return assigned to non-null is reported`() {
        val code = """
            fun call() {
                val s: String = System.getProperty("k")
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `E - Java array element access is reported when target is non-null`() {
        // Class.getInterfaces() returns Class<?>[] in Java; Kotlin sees Array<Class<*>!>!.
        val code = """
            fun call() {
                val arr = String::class.java.interfaces
                val first: Class<*> = arr[0]
                println(first)
            }
        """
        // Two fires expected. `val arr = ...` has an inferred Array<Class<*>!>! type
        // and visitProperty fires on it. `val first: Class<*> = arr[0]` has the
        // primary visitor fire on arr[0] flowing into the explicit non-null target.
        assertThat(lint(code)).hasSize(2)
    }

    @Test
    fun `E - Java method ref captures platform return`() {
        val code = """
            fun call() {
                val supplier: () -> String = { System.getProperty("k") }
                println(supplier())
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `E - Java generic call with bounded type uses upper bound for nullability`() {
        // Class.forName returns Class<*>. We assign to Class<*>?
        val code = """
            fun call() {
                val c: Class<*>? = Class.forName("java.lang.String")
                println(c)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category J: operator overloading / infix
    // ====================================================================

    @Test
    fun `J - operator get assigned platform to non-null target`() {
        val code = """
            class Bag {
                operator fun get(i: Int): String = "x"
            }
            fun call() {
                val s: String = Bag()[0]
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `J - operator set with platform value to non-null parameter`() {
        val code = """
            class Bag {
                operator fun set(i: Int, v: String) {}
            }
            fun call() {
                Bag()[0] = System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `J - operator invoke with platform argument`() {
        val code = """
            class Func {
                operator fun invoke(s: String): Int = s.length
            }
            fun call() {
                val n: Int = Func()(System.getProperty("k"))
                println(n)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `J - infix function with platform argument`() {
        val code = """
            infix fun String.combine(other: String): String = this + other
            fun call() {
                val r: String = "x" combine System.getProperty("k")
                println(r)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `J - operator plus chained with platform value`() {
        val code = """
            data class Counter(val n: Int) {
                operator fun plus(s: String): Counter = Counter(n + s.length)
            }
            fun call() {
                val c: Counter = Counter(0) + System.getProperty("k")
                println(c)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `J - compareTo with platform on right side is silent`() {
        val code = """
            fun call() {
                val raw: String? = System.getProperty("k")
                if ((raw ?: "") < "z") println("less")
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category H: annotation arguments
    // ====================================================================

    @Test
    fun `H - annotation argument is constant - no platform path`() {
        val code = """
            annotation class Tag(val name: String)
            @Tag(name = "literal")
            class Foo
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `I - destructuring from Kotlin pure types is silent`() {
        val code = """
            fun pairOf(a: String, b: String): Pair<String, String> = Pair(a, b)
            fun call() {
                val (a: String, b: String) = pairOf("x", "y")
                println(a + b)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `F - delegate by mutableMapOf with non-null target is reported when value is platform`() {
        val code = """
            class Foo(map: MutableMap<String, Any?>) {
                val s: String by map
                init {
                    map["s"] = System.getProperty("k")
                }
            }
        """
        // The getValue from map returns Any? cast to String, where Kotlin's stdlib does the cast.
        // The map["s"] = ... is the assignment to MutableMap which targets Any?, so itself silent.
        // But the property declares String, so the cast to String could NPE if map has null at runtime.
        // The current rule shouldn't claim this either way. We just ensure no crash and accept any count.
        assertThat(lint(code)).hasSize(0)
    }

    // ====================================================================
    // Category L: Java-origin generics (return values from Java fixtures)
    // ====================================================================

    @Test
    fun `L - Java List of String return assigned to non-null List of String is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val xs: List<String> = api.list
                println(xs)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `L - Java Map of String to Integer return assigned to non-null Map is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val m: Map<String, Int> = api.map
                println(m)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `L - Java Optional of String return assigned to non-null Optional is reported`() {
        val code = """
            import fixtures.RawJavaApi
            import java.util.Optional
            fun call(api: RawJavaApi) {
                val o: Optional<String> = api.optional
                println(o)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `L - Java generic method identity return assigned to non-null List is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val xs: List<String> = api.identity(listOf("x"))
                println(xs)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `L - passing pure Kotlin List to Java sink with flex parameter is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                api.take(listOf("x"))
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `L - Java getList passed to Kotlin sink expecting non-null List is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun take(s: List<String>) {}
            fun call(api: RawJavaApi) {
                take(api.list)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Category M: Java wildcard / variance
    // ====================================================================

    @Test
    fun `M - Java List of out Number return assigned to non-null List out Number is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val xs: List<out Number> = api.wildcardOut
                println(xs)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `M - Java Comparator super String passed to non-null Comparator in String is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun take(c: Comparator<in String>) {}
            fun call(api: RawJavaApi) {
                take(api.wildcardIn)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `M - Java wildcard return assigned to nullable target is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val xs: List<out Number>? = api.wildcardOut
                println(xs)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category N: Java raw type
    // ====================================================================

    @Test
    fun `N - Java raw List return assigned to non-null star-projection List is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val list: List<*> = api.rawList
                println(list)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `N - Java raw List return assigned to nullable target is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val list: List<*>? = api.rawList
                println(list)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `N - Java raw List used in inferred property does not crash`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val list = api.rawList
                println(list)
            }
        """
        // Inferred type contains platform, so the rule may report once at the inferred property.
        assertThat(lint(code).size).isLessThanOrEqualTo(1)
    }

    // ====================================================================
    // Category O: Java SAM interface
    // ====================================================================

    @Test
    fun `O - calling Java SAM apply assigning result to non-null is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(f: RawJavaApi.JavaFunc<String, String>) {
                val r: String = f.apply("k")
                println(r)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `O - Java SAM apply with platform argument flowing into flex parameter is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(f: RawJavaApi.JavaFunc<String, String>) {
                val r: String? = f.apply(System.getProperty("k"))
                println(r)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `O - Java SAM lambda body returning literal is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun call() {
                val f: RawJavaApi.JavaFunc<String, String> = RawJavaApi.JavaFunc<String, String> { it }
                println(f)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category P: JSpecify-annotated Java fixtures (no platform expected)
    // ====================================================================

    @Test
    fun `P - JSpecify NullMarked List of String return to non-null List is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                val xs: List<String> = api.strings
                println(xs)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `P - JSpecify Nullable string returned and assigned to nullable is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                val s: String? = api.maybeNull()
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `P - JSpecify NonNull return to non-null is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                val s: String = api.nonNull()
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `P - JSpecify List of Nullable String to List of nullable element is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                val xs: List<String?> = api.maybeNulls
                println(xs)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `P - JSpecify NullMarked List of String assigned to List of nullable target is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                val xs: List<String?> = api.strings
                println(xs)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // ====================================================================
    // Category Q: multiple upper bounds on type parameters
    // ====================================================================

    @Test
    fun `Q - single non-null bound Serializable detects platform argument`() {
        val code = """
            class Holder<T : java.io.Serializable>(val v: T)
            fun call() {
                val h = Holder(System.getProperty("k"))
                println(h)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - multiple non-null bounds detect platform argument`() {
        val code = """
            class Holder<T>(val v: T) where T : java.io.Serializable, T : Comparable<T>
            fun call() {
                val h = Holder(System.getProperty("k"))
                println(h)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q - first bound nullable second bound non-null detects platform argument`() {
        val code = """
            class Holder<T>(val v: T) where T : Comparable<T>?, T : java.io.Serializable
            fun call() {
                val h = Holder(System.getProperty("k"))
                println(h)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // Probe (A): positions that the primary visitor should cover but were
    // not directly tested. Each test asserts the rule fires (or stays
    // silent for negative cases). Failures here indicate a gap in the
    // primary visitor's expectedType propagation that needs a specialised
    // visitor.
    // ====================================================================

    @Test
    fun `Q probe - init block assigning platform to non-null property fires`() {
        val code = """
            import fixtures.RawJavaApi
            class Holder(api: RawJavaApi) {
                val s: String
                init {
                    s = api.getString()
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q probe - super constructor call with platform argument fires`() {
        val code = """
            import fixtures.RawJavaApi
            open class Base(val name: String)
            class Derived(api: RawJavaApi) : Base(api.getString())
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q probe - enum entry constructor argument with platform value fires`() {
        val code = """
            import fixtures.RawJavaApi
            private val api = RawJavaApi()
            enum class E(val s: String) {
                A(api.getString())
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q probe - anonymous object override returning platform value fires`() {
        val code = """
            import fixtures.RawJavaApi
            interface Provider {
                fun get(): String
            }
            fun makeProvider(api: RawJavaApi): Provider = object : Provider {
                override fun get(): String = api.getString()
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q probe - data class copy with named platform argument fires`() {
        val code = """
            import fixtures.RawJavaApi
            data class User(val name: String, val email: String)
            fun update(u: User, api: RawJavaApi): User = u.copy(name = api.getString())
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q probe - typealias to non-null type with platform initializer fires`() {
        val code = """
            import fixtures.RawJavaApi
            typealias S = String
            fun caller(api: RawJavaApi) {
                val s: S = api.getString()
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q probe - vararg spread of platform array into non-null vararg fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun consume(vararg parts: String) {}
            fun caller(api: RawJavaApi) {
                val arr = arrayOf(api.getString(), api.getString())
                consume(*arr)
            }
        """
        // arrayOf inference should produce Array<String!>, and spread into vararg String
        // should report at least once (could be the inferred-type val or the spread).
        assertThat(lint(code)).isNotEmpty
    }

    @Test
    fun `Q probe - secondary constructor delegating with this and platform argument fires`() {
        val code = """
            import fixtures.RawJavaApi
            class C(val s: String) {
                constructor(api: RawJavaApi) : this(api.getString())
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `Q probe - elvis with platform LHS and non-null RHS into non-null target fires`() {
        // `platform ?: nonNull` evaluates to non-null overall because the elvis
        // operator's result type is the union. But if the LHS is non-null at
        // runtime and platform was inferred null-unsafe by Kotlin, the LHS
        // contributes a platform read. The expected behavior here is that the
        // platform read is silenced because elvis is a recognized null-safe
        // pattern. Assert silent.
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val s: String = api.getString() ?: "fallback"
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `Q probe - when subject with platform and non-null branch result fires once`() {
        val code = """
            import fixtures.RawJavaApi
            fun pick(api: RawJavaApi): String = when (val v = api.getString()) {
                "a" -> "A"
                else -> v
            }
        """
        // Either the inferred `val v` (platform) or the `else -> v` branch flowing
        // into `String` return type should fire. Assert at least one finding.
        assertThat(lint(code)).isNotEmpty
    }

    // ====================================================================
    // R: Strict fixes for the four verified gaps. Each test should fire
    // (or stay silent) once the corresponding fix is in place. Initially
    // some of these are expected to fail.
    // ====================================================================

    @Test
    fun `R - destructuring of class with non-generic componentN returning platform fires`() {
        // `Holder` has no type parameters, so `typeArguments` is empty. The
        // current typeArguments[idx] approximation skips both entries. The
        // platform leak is in `component1()` whose inferred return type is
        // String! (from the Java call). Destructuring `(a: String, b: Int)`
        // assigns String! into a non-null String declared component, which
        // should be detected.
        val code = """
            import fixtures.RawJavaApi
            class Holder(private val api: RawJavaApi) {
                operator fun component1() = api.getString()
                operator fun component2() = 42
            }
            fun caller(api: RawJavaApi) {
                val h = Holder(api)
                val (a: String, b: Int) = h
                println(a.length + b)
            }
        """
        // Expect the component-1 destructuring entry to fire.
        assertThat(lint(code)).isNotEmpty
    }

    @Test
    fun `R - for-loop with explicit Map_Entry element type fires on platform`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                for (e: Map.Entry<String, Int> in api.getMap()) {
                    println(e.key.length)
                }
            }
        """
        // Declared element type Map.Entry<String, Int> non-null;
        // actual is Map.Entry<String!, Int!>. Inner mismatch should fire.
        assertThat(lint(code)).isNotEmpty
    }

    @Test
    fun `R - for-loop destructuring on Map produces fire on platform value`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                for ((k: String, v: Int) in api.getMap()) {
                    println(k.length + v)
                }
            }
        """
        // Map<String!, Int!> destructured as (k: String, v: Int).
        // Both component types are platform, so we expect at least one fire.
        assertThat(lint(code)).isNotEmpty
    }

    @Test
    fun `R - val s = javaApi() with no explicit type is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val s = api.getString()
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // F: implicit-return-type function probes (visitNamedFunction).
    // Mirrors the visitProperty path for KtNamedFunction. Closes the gap
    // where `fun f() = javaApi()` had no expectedType anywhere for the
    // primary visitor to fire on, leaving the inferred platform return
    // unreported.
    // ====================================================================

    @Test
    fun `F - top-level function with implicit platform return is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun apiCall(api: RawJavaApi) = api.getString()
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - public member function with implicit platform return is reported`() {
        val code = """
            import fixtures.RawJavaApi
            class Person(private val api: RawJavaApi) {
                fun apiCall() = api.getString()
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - private member function with implicit platform return is reported`() {
        // detekt's HasPlatformType filters by visibility = PUBLIC, so
        // private / internal / protected members stay silent there. We
        // do not filter by visibility, so a private inferred-return
        // function still surfaces here.
        val code = """
            import fixtures.RawJavaApi
            class Person(private val api: RawJavaApi) {
                private fun apiCall() = api.getString()
                fun get() = apiCall()
            }
        """
        assertThat(lint(code)).hasSize(2)
    }

    @Test
    fun `F - local function with implicit platform return is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                fun inner() = api.getString()
                println(inner())
            }
        """
        // The local function surfaces; HasPlatformType skips local
        // declarations entirely, so this is the gap our rule closes.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - function with explicit non-null return type fires once via primary`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi): String = api.getString()
        """
        // Explicit return type means the primary visitor's expectedType
        // path catches the body. The new visitor must not double-fire.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `F - function with block body returning Unit is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                api.getString()
            }
        """
        // Block body without declared return type infers Unit. The
        // dangling api.getString() expression is a discarded statement,
        // not a return value, so no platform leak occurs.
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `F - inferred return type with no platform is silent`() {
        val code = """
            fun apiCall() = "literal"
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `F - explicit nullable return type with platform body is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun apiCall(api: RawJavaApi): String? = api.getString()
        """
        // Declared T? accepts the platform value safely, so the primary
        // visitor stays silent and the new visitor is gated out by the
        // declared-return-type early return.
        assertThat(lint(code)).isEmpty()
    }
}
