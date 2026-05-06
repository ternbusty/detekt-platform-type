package detekt

import com.intellij.psi.impl.DebugUtil
import com.intellij.psi.util.PsiTreeUtil
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.utils.KotlinAnalysisApiEngine
import dev.detekt.test.utils.KotlinEnvironmentContainer
import dev.detekt.test.utils.compileContentForTest
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class PsiVsFirSpec(
    private val env: KotlinEnvironmentContainer,
) {
    @Test
    fun `dump - PSI tree only`() {
        val code =
            """
            fun example() {
                val s: String = System.getProperty("x")
            }
            """.trimIndent()
        val ktFile = compileContentForTest(code)
        println("=== PSI (syntax only) ===")
        println(DebugUtil.psiToString(ktFile, false, false))
    }

    @Test
    fun `dump - raw FIR tree via reflection`() {
        val code =
            """
            fun example() {
                val s: String = System.getProperty("x")
            }
            """.trimIndent()

        KotlinAnalysisApiEngine().use { engine ->
            val ktFile =
                engine.compile(
                    code = code,
                    jvmClasspathRoots = env.jvmClasspathRoots,
                    allowCompilationErrors = true,
                )

            analyze(ktFile) {
                val session: Any = this

                // KaSession.useSiteModule is exposed via getter
                val useSiteModule =
                    session::class.java.methods
                        .first { it.name == "getUseSiteModule" }
                        .invoke(session)

                val project = ktFile.project

                // LowLevelFirApiFacadeKt.getResolutionFacade(KaModule, Project): LLResolutionFacade
                val facadeKt =
                    Class.forName(
                        "org.jetbrains.kotlin.analysis.low.level.api.fir.api.LowLevelFirApiFacadeKt",
                    )
                val facade =
                    facadeKt.methods
                        .first { it.name == "getResolutionFacade" }
                        .invoke(null, useSiteModule, project)

                // LLResolutionFacade has internal-mangled getOrBuildFirFile$low_level_api_fir(KtFile): FirFile
                val firFile =
                    facade::class.java.methods
                        .first { it.name.startsWith("getOrBuildFirFile") }
                        .invoke(facade, ktFile)

                // Advance the function body to BODY_RESOLVE so the lazy body is expanded.
                val phaseClass = Class.forName("org.jetbrains.kotlin.fir.declarations.FirResolvePhase")
                val bodyResolvePhase = phaseClass.enumConstants.first { (it as Enum<*>).name == "BODY_RESOLVE" }
                val resolveToSymbolStatic =
                    Class
                        .forName(
                            "org.jetbrains.kotlin.analysis.low.level.api.fir.api.LowLevelFirApiFacadeKt",
                        ).methods
                        .first { it.name == "resolveToFirSymbol" && it.parameterCount == 3 }
                ktFile.declarations.forEach { decl ->
                    runCatching { resolveToSymbolStatic.invoke(null, decl, facade, bodyResolvePhase) }
                }

                // FirRenderer is a public class, so we can import and instantiate it
                // directly. The cast to FirElement is also a public type.
                val firElement = firFile as org.jetbrains.kotlin.fir.FirElement
                val rendered =
                    org.jetbrains.kotlin.fir.renderer
                        .FirRenderer()
                        .renderElementAsString(firElement)

                println("=== raw FIR tree (renderer output) ===")
                println(rendered)

                // Walk FIR manually + render each expression's resolved type via ConeTypeRenderer
                println()
                println("=== expression resolved types via ConeTypeRenderer ===")
                val firCallClass = Class.forName("org.jetbrains.kotlin.fir.expressions.FirFunctionCall")
                val firPropertyClass = Class.forName("org.jetbrains.kotlin.fir.declarations.FirProperty")

                fun renderConeType(coneType: Any?): String {
                    if (coneType == null) return "<null>"
                    val sb = StringBuilder()
                    val renderer =
                        org.jetbrains.kotlin.fir.renderer
                            .ConeTypeRendererForDebugging(sb)
                    renderer.render(coneType as org.jetbrains.kotlin.fir.types.ConeKotlinType)
                    return sb.toString()
                }

                fun walk(node: Any) {
                    when {
                        firCallClass.isInstance(node) -> {
                            val coneType =
                                node::class.java.methods
                                    .firstOrNull { it.name == "getConeTypeOrNull" }
                                    ?.invoke(node)
                            val text = (node as? org.jetbrains.kotlin.fir.FirElement)?.source?.toString() ?: "?"
                            println(
                                "  FirFunctionCall '$text'  coneTypeOrNull = ${renderConeType(
                                    coneType,
                                )}  (class=${coneType?.javaClass?.simpleName})",
                            )
                        }
                        firPropertyClass.isInstance(node) -> {
                            val name =
                                node::class.java.methods
                                    .firstOrNull { it.name == "getName" }
                                    ?.invoke(node)
                            val initializer =
                                node::class.java.methods
                                    .firstOrNull { it.name == "getInitializer" }
                                    ?.invoke(node)
                            val initConeType =
                                initializer?.let {
                                    it::class.java.methods
                                        .firstOrNull { m ->
                                            m.name == "getConeTypeOrNull"
                                        }?.invoke(it)
                                }
                            println(
                                "  FirProperty '$name'  initializer.coneTypeOrNull = ${renderConeType(
                                    initConeType,
                                )}  (class=${initConeType?.javaClass?.simpleName})",
                            )
                        }
                    }
                }

                // Naive recursion. Building a real FirElement.acceptChildren visitor
                // by reflection is fiddly, so navigate the FIR tree manually instead;
                // start from FirFile.declarations.
                val declarations =
                    firFile::class.java.methods
                        .first { it.name == "getDeclarations" }
                        .invoke(firFile) as List<*>

                fun deepWalk(node: Any?) {
                    if (node == null) return
                    walk(node)
                    // body
                    if (node::class.java.methods.any { it.name == "getBody" }) {
                        val body =
                            node::class.java.methods
                                .first { it.name == "getBody" }
                                .invoke(node)
                        if (body != null) deepWalk(body)
                    }
                    // statements
                    if (node::class.java.methods.any { it.name == "getStatements" }) {
                        val stmts =
                            node::class.java.methods
                                .first { it.name == "getStatements" }
                                .invoke(node) as? List<*>
                        stmts?.forEach { deepWalk(it) }
                    }
                    // initializer
                    if (node::class.java.methods.any { it.name == "getInitializer" }) {
                        val init =
                            node::class.java.methods
                                .first { it.name == "getInitializer" }
                                .invoke(node)
                        if (init != null) deepWalk(init)
                    }
                    // explicitReceiver / dispatchReceiver
                    listOf("getExplicitReceiver", "getDispatchReceiver", "getExtensionReceiver").forEach { mname ->
                        if (node::class.java.methods.any { it.name == mname }) {
                            val r =
                                node::class.java.methods
                                    .first { it.name == mname }
                                    .invoke(node)
                            if (r != null) deepWalk(r)
                        }
                    }
                }
                declarations.forEach { deepWalk(it) }
            }
        }
    }

    @Test
    fun `dump - FIR-derived info via Analysis API`() {
        val code =
            """
            fun example() {
                val s: String = System.getProperty("x")
            }
            """.trimIndent()

        KotlinAnalysisApiEngine().use { engine ->
            val ktFile =
                engine.compile(
                    code = code,
                    jvmClasspathRoots = env.jvmClasspathRoots,
                    allowCompilationErrors = true,
                )

            println("=== FIR-derived semantic info (via Analysis API) ===")

            for (property in PsiTreeUtil.findChildrenOfType(ktFile, KtProperty::class.java)) {
                println("KtProperty '${property.name}'")
                analyze(property) {
                    property.typeReference?.let { ref ->
                        println("  declared typeRef text='${ref.text}'  resolved=${ref.type}")
                    }
                    property.initializer?.let { init ->
                        println("  initializer text='${init.text}'  type=${init.expressionType}")
                    }
                }
            }

            for (call in PsiTreeUtil.findChildrenOfType(ktFile, KtCallExpression::class.java)) {
                println("KtCallExpression '${call.text}'")
                analyze(call) {
                    println("  expressionType = ${call.expressionType}")
                    val resolved = call.resolveToCall()?.successfulFunctionCallOrNull()
                    if (resolved != null) {
                        val sym = resolved.symbol
                        println("  resolved symbol callableId = ${sym.callableId}")
                        println("  symbol returnType = ${sym.returnType}")
                    }
                }
            }
        }
    }
}
