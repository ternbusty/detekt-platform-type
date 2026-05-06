package detekt

import dev.detekt.api.Config
import dev.detekt.api.Finding
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class PlatformTypeAuditSpec(
    private val env: KotlinEnvironmentContainer,
) {
    private val subject = PlatformTypeAudit(Config.empty)

    private fun lint(
        @Suppress("UNUSED_PARAMETER") code: String,
    ): List<Finding> = subject.lintWithContext(env, code.trimIndent())

    // ====================================================================
    // AU-1: Java method calls returning flex
    // ====================================================================

    @Test
    fun `AU-1 - System getProperty bare call is reported`() {
        val code = """
            fun call() {
                System.getProperty("k")
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-1 - Thread currentThread name property syntax is reported`() {
        val code = """
            fun call() {
                Thread.currentThread().name
            }
        """
        // currentThread() returns Thread! (flex) -> 1 finding
        // .name accesses Java getter getName() returning String! -> 1 finding
        assertThat(lint(code)).hasSize(2)
    }

    @Test
    fun `AU-1 - Java fixture method call is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                api.getList()
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-1 - Java fixture method via Kotlin property syntax is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                api.list
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-1 - chained Java calls each report`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                api.getList().size
            }
        """
        // api.getList() -> List<String!>! flex -> 1 finding
        // .size returns Int (Kotlin extension) non-platform -> 0 finding
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // AU-2: Java field direct access
    // ====================================================================

    @Test
    fun `AU-2 - Java public field access is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                api.publicField
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-2 - Java field assigned to non-null target is reported once`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val s: String = api.publicField
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // AU-3: Java method reference
    // ====================================================================

    @Test
    fun `AU-3 - Java static method reference is reported`() {
        val code = """
            fun call() {
                val ref = Thread::currentThread
                println(ref)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-3 - Java instance method reference on fixture is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                val ref = api::getList
                println(ref)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // AU-4: negatives - Kotlin re-references and JSpecify-annotated Java
    // ====================================================================

    @Test
    fun `AU-4 - Kotlin local re-reference does not duplicate finding`() {
        val code = """
            fun call() {
                val x = System.getProperty("k")
                println(x)
            }
        """
        // Only the System.getProperty call site reports. The `x` re-reference stays silent.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-4 - Kotlin function call returning Kotlin type is silent`() {
        val code = """
            fun produce(): String = "x"
            fun call() {
                produce()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `AU-4 - JSpecify NullMarked Java non-null return is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                api.nonNull()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `AU-4 - JSpecify NullMarked Java property syntax is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                api.strings
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `AU-4 - JSpecify Nullable return is silent`() {
        val code = """
            import fixtures.jspecify.JSpecifyAnnotatedApi
            fun call(api: JSpecifyAnnotatedApi) {
                api.maybeNull()
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `AU-4 - Kotlin stdlib call is silent`() {
        val code = """
            fun call() {
                listOf("x", "y", "z")
            }
        """
        assertThat(lint(code)).isEmpty()
    }

    @Test
    fun `AU-4 - Kotlin listOf wrapping platform value reports inner Java call only`() {
        val code = """
            fun call() {
                val xs = listOf(System.getProperty("k"))
                println(xs)
            }
        """
        // Inner System.getProperty fires (Java origin, flex return).
        // Outer listOf is Kotlin origin, must be silent even though its inferred
        // type contains flex from the inner call.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-4 - Kotlin listOf wrapping platform with explicit declared type only fires inner Java call`() {
        val code = """
            fun call() {
                val list: List<String> = listOf(System.getProperty("k"))
                println(list)
            }
        """
        // Outer listOf is Kotlin origin even with explicit declared type.
        // Only inner System.getProperty (Java) should fire.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-4 - nested Kotlin listOf wrapping platform only fires inner Java call`() {
        val code = """
            fun call() {
                val nested: List<List<String>> = listOf(listOf(System.getProperty("k")))
                println(nested)
            }
        """
        // Two outer listOf calls (Kotlin origin) silent, inner getProperty fires.
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // AU-5: audit fires on safe-pattern positions where filtered is silent
    // ====================================================================

    @Test
    fun `AU-5 - elvis on platform call still reports the call`() {
        val code = """
            fun call() {
                val s: String = System.getProperty("k") ?: "fallback"
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-5 - safe call on platform still reports the call`() {
        val code = """
            fun call() {
                val len = System.getProperty("k")?.length
                println(len)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-5 - not-null assertion on platform still reports the call`() {
        val code = """
            fun call() {
                val s: String = System.getProperty("k")!!
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-5 - requireNotNull on platform still reports the call`() {
        val code = """
            fun call() {
                val s: String = requireNotNull(System.getProperty("k"))
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-5 - explicit nullable target on platform still reports the call`() {
        val code = """
            fun call() {
                val s: String? = System.getProperty("k")
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    // ====================================================================
    // AU-6: Java boundaries reached via syntactic forms previously unvisited
    // (safe-qualified property access, bare references through implicit
    // receiver in scope-function blocks).
    // ====================================================================

    @Test
    fun `AU-6 - safe-qualified Java field access is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi?) {
                val v = api?.publicField
                println(v)
            }
        """
        // api?.publicField reaches the Java field through Kotlin's safe-call;
        // the Java field is the platform boundary and should be reported.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-6 - safe-qualified Java method call inner is reported (existing)`() {
        // Sanity: obj?.javaMethod() already fires via visitCallExpression on
        // the inner KtCallExpression. No behavioural change is expected.
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi?) {
                val s = api?.getString()
                println(s)
            }
        """
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-6 - bare reference to Java field via implicit receiver is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                with(api) {
                    val v = publicField
                    println(v)
                }
            }
        """
        // `publicField` resolves via the with-block implicit receiver to
        // RawJavaApi.publicField (Java field). The bare reference is the only
        // Java boundary in the snippet and must be reported.
        assertThat(lint(code)).hasSize(1)
    }

    @Test
    fun `AU-6 - bare reference inside apply block to Java field is reported`() {
        val code = """
            import fixtures.RawJavaApi
            fun call(api: RawJavaApi) {
                api.apply {
                    println(publicField)
                }
            }
        """
        assertThat(lint(code)).hasSize(1)
    }
}
