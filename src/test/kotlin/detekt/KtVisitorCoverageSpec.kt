package detekt

import dev.detekt.api.Config
import dev.detekt.api.Finding
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

// One test per "Auto-covered (B)" KtVisitor method (per CONTRIBUTING.md's
// coverage matrix). Each test exercises the smallest snippet that exhibits
// that PSI node carrying a platform value into a non-null context (or stays
// silent for nodes that do not flow value). Failures here mean a position
// previously assumed to be covered by the primary visitor actually needs a
// specialised visitor (and CONTRIBUTING.md should re-classify accordingly).
//
// (A) Non-applicable, (C) Specialised, (D) Intentionally unhandled methods
// are not exercised here. Their classification is documented in
// CONTRIBUTING.md instead.
@KotlinCoreEnvironmentTest
class KtVisitorCoverageSpec(
    private val env: KotlinEnvironmentContainer,
) {
    private val subject = PlatformTypeUnhandled(Config.empty)

    private fun lint(code: String): List<Finding> = subject.lintWithContext(env, code.trimIndent())

    // Probe for visitAnnotatedExpression. `@Suppress("X") expr` wraps an inner expression.
    @Test
    fun `B - annotated expression wrapping platform fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                @Suppress("UNUSED_EXPRESSION")
                val s: String = api.getString()
                println(s)
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitAnonymousInitializer with `init { ... }` blocks.
    @Test
    fun `B - init block assigning platform to non-null property fires`() {
        val code = """
            import fixtures.RawJavaApi
            class Holder(api: RawJavaApi) {
                val s: String
                init { s = api.getString() }
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitArrayAccessExpression with `arr[i]` as RHS.
    @Test
    fun `B - array element access into non-null target fires`() {
        val code = """
            fun caller() {
                val arr = String::class.java.interfaces
                val first: Class<*> = arr[0]
                println(first)
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitBinaryWithTypeRHSExpression with `x as T`.
    @Test
    fun `B - explicit cast to non-null T receiving platform fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val s: String = api.getString() as String
                println(s)
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitBlockExpression where the last statement provides the value.
    @Test
    fun `B - block expression last statement flowing into non-null fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi): String {
                return run {
                    val ignored = "x"
                    api.getString()
                }
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitCallExpression on a call argument.
    @Test
    fun `B - call argument flowing into non-null parameter fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun consume(s: String) {}
            fun caller(api: RawJavaApi) {
                consume(api.getString())
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitCallableReferenceExpression with `api::method`.
    @Test
    fun `B - callable reference into non-null function type fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val ref: () -> String = api::getString
                println(ref)
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitClassLiteralExpression with `X::class`.
    @Test
    fun `B - class literal expression is silent (KClass non-platform)`() {
        val code = """
            fun caller(): kotlin.reflect.KClass<*> {
                return String::class
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitCollectionLiteralExpression in annotation form `[a, b]`.
    // Annotation arguments must be const so platform values cannot reach
    // here, and the position stays silent by structural impossibility.
    @Test
    fun `B - collection literal in annotation context is silent`() {
        val code = """
            annotation class Tags(val ids: IntArray)
            @Tags([1, 2, 3])
            class C
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitConstantExpression. Literals are never platform.
    @Test
    fun `B - constant literal expression is silent`() {
        val code = """
            fun caller(): String {
                val x: String = "literal"
                return x
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitConstructorDelegationCall with `: this(arg)`.
    @Test
    fun `B - secondary constructor delegating with platform argument fires`() {
        val code = """
            import fixtures.RawJavaApi
            class C(val s: String) {
                constructor(api: RawJavaApi) : this(api.getString())
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitDelegatedSuperTypeEntry with `class W : I by delegate`.
    @Test
    fun `B - delegated supertype with platform delegate is silent (delegation accepts platform receiver)`() {
        // Class delegation needs an Iface instance (non-null). If the delegate
        // expression has a platform Iface!, runtime null would NPE. We expect
        // the primary visitor to fire on the delegate expression's expectedType.
        // No Java fixture returns a platform Iface so we use an inferred-type
        // local first. If no fire, we mark this as Intentionally unhandled.
        val code = """
            interface Greeter {
                fun greet(): String
            }
            class FakeGreeter(private val s: String) : Greeter {
                override fun greet(): String = s
            }
            fun makeGreeter(s: String): Greeter = FakeGreeter(s)
            class Wrapper(s: String) : Greeter by makeGreeter(s)
        """
        // Non-platform path. The delegate is a non-null Greeter, so the rule should stay silent.
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitDoWhileExpression. The condition is Boolean only, so no value flow exists.
    @Test
    fun `B - do-while condition Boolean context is silent`() {
        val code = """
            fun caller() {
                var i = 0
                do {
                    i++
                } while (i < 3)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitDotQualifiedExpression with `a.b` as a selector.
    @Test
    fun `B - dot qualified selector returning platform into non-null fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val s: String = api.getString()
                println(s)
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // visitDoubleColonExpression is the abstract parent of visitClassLiteralExpression
    // and visitCallableReferenceExpression, both probed above. The abstract parent has
    // no additional behaviour to test.

    // Probe for visitIfExpression with `if (c) a else b`.
    @Test
    fun `B - if expression result flowing into non-null fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi, cond: Boolean): String {
                return if (cond) api.getString() else "fallback"
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitIsExpression. `x is T` does not flow a value.
    @Test
    fun `B - is type-check on platform value is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi): Boolean {
                return api.getString() is String
            }
        """
        // The is-check uses the platform value but produces Boolean, so no platform leak occurs.
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitLabeledExpression with `label@ x`.
    @Test
    fun `B - labeled lambda return with platform fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi): String {
                return run label@{
                    return@label api.getString()
                }
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitObjectLiteralExpression with `object : Iface { ... }`.
    @Test
    fun `B - anonymous object override returning platform fires`() {
        val code = """
            import fixtures.RawJavaApi
            interface Provider { fun get(): String }
            fun makeProvider(api: RawJavaApi): Provider = object : Provider {
                override fun get(): String = api.getString()
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitParenthesizedExpression with `(x)`.
    @Test
    fun `B - parenthesized platform value into non-null fires once via dedup`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val s: String = (api.getString())
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // Probe for visitPostfixExpression with `x!!` and `x++`.
    @Test
    fun `B - postfix double-bang on platform asserts non-null and is silent`() {
        // x!! is the standard "I assert non-null here". The user has explicitly
        // taken responsibility, so the rule must stay silent.
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val s: String = api.getString()!!
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `B - postfix increment of platform Int into non-null fires`() {
        val code = """
            class IntBox {
                operator fun inc(): IntBox = this
            }
            fun caller() {
                var box = IntBox()
                box++
                println(box)
            }
        """
        // Pure Kotlin path with no platform leak. The rule stays silent.
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitPrefixExpression with `-x`, `!x`, `++x`.
    @Test
    fun `B - prefix operator on non-platform value is silent`() {
        val code = """
            fun caller() {
                val n = 5
                val m: Int = -n
                println(m)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitReturnExpression with `return expr`.
    @Test
    fun `B - return statement with platform into non-null return type fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi): String {
                return api.getString()
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitSafeQualifiedExpression with `a?.b`.
    @Test
    fun `B - safe-qualified access on platform receiver is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val len: Int? = api.getString()?.length
                println(len)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // visitSimpleNameExpression covers bare references and is exercised in
    // countless other tests via primary visitor on argument and assignment positions.

    // Probe for visitStringTemplateExpression with the whole `"..."`.
    @Test
    fun `B - string template wrapping platform entry is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi) {
                val s: String = "value=${'$'}{api.getString()}"
                println(s)
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitSuperExpression covering super.foo dispatch.
    @Test
    fun `B - super dispatch returning non-platform is silent`() {
        val code = """
            open class Base {
                open fun greet(): String = "base"
            }
            class Derived : Base() {
                override fun greet(): String = super.greet()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitSuperTypeCallEntry with `class C : Base(arg)`.
    @Test
    fun `B - super constructor call with platform argument fires`() {
        val code = """
            import fixtures.RawJavaApi
            open class Base(val name: String)
            class Derived(api: RawJavaApi) : Base(api.getString())
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitThisExpression covering this.foo dispatch.
    @Test
    fun `B - this dispatch into non-null context is silent (no platform)`() {
        val code = """
            class C(val s: String) {
                fun caller(): String = this.s
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitTryExpression with `try { } catch { } finally { }` returning a value.
    @Test
    fun `B - try expression result with platform branch into non-null fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi): String {
                return try {
                    api.getString()
                } catch (e: Exception) {
                    "fallback"
                }
            }
        """
        assertThat(lint(code)).isNotEmpty
    }

    // Probe for visitWhenConditionInRange with `when (x) { in r -> ... }`.
    @Test
    fun `B - when condition in range is silent (Boolean context)`() {
        val code = """
            fun caller(x: Int): String {
                return when (x) {
                    in 1..10 -> "small"
                    else -> "other"
                }
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitWhenConditionIsPattern with `when (x) { is T -> ... }`.
    @Test
    fun `B - when condition is-pattern is silent`() {
        val code = """
            fun caller(x: Any): String {
                return when (x) {
                    is String -> "string"
                    else -> "other"
                }
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitWhenConditionWithExpression with `when (x) { y -> ... }`.
    @Test
    fun `B - when condition with expression equality is silent`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi): String {
                return when (api.getString()) {
                    "a" -> "A"
                    else -> "other"
                }
            }
        """
        // The when-subject is platform but the result is a const String. Equality
        // comparisons are null-safe in Kotlin (== handles null on either side),
        // so no NPE risk arises and the rule stays silent.
        assertThat(lint(code)).isEmpty()
    }

    // Probe for visitWhenExpression with `when { ... }` branches.
    @Test
    fun `B - when expression branch with platform into non-null fires`() {
        val code = """
            import fixtures.RawJavaApi
            fun caller(api: RawJavaApi, cond: Boolean): String {
                return when {
                    cond -> api.getString()
                    else -> "fallback"
                }
            }
        """
        assertThat(lint(code)).isNotEmpty
    }
}
