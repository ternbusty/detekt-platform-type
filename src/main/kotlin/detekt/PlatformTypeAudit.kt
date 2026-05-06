package detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.successfulVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolOrigin
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression

class PlatformTypeAudit(
    config: Config,
) : Rule(
        config,
        "Detects every Kotlin entry point that introduces a Platform Type from Java. " +
            "Use this rule to surface Java APIs that lack nullability annotations.",
    ),
    RequiresAnalysisApi {
    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        reportIfPlatformIntroduction(expression)
    }

    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)
        val selector = expression.selectorExpression
        if (selector !is KtSimpleNameExpression) return
        reportIfPlatformIntroduction(expression)
    }

    override fun visitSafeQualifiedExpression(expression: KtSafeQualifiedExpression) {
        super.visitSafeQualifiedExpression(expression)
        val selector = expression.selectorExpression
        if (selector !is KtSimpleNameExpression) return
        reportIfPlatformIntroduction(expression)
    }

    override fun visitCallableReferenceExpression(expression: KtCallableReferenceExpression) {
        super.visitCallableReferenceExpression(expression)
        reportIfPlatformIntroduction(expression)
    }

    // Bare references resolve to Java callables when they are reached through
    // an implicit receiver (`with(javaObj) { javaField }`, `apply { ... }`,
    // and similar scope-function blocks). The qualified-expression visitors
    // already cover the same name when written as `obj.field`, so skip here
    // when this name is the selector of a qualified expression, the callee
    // of a call, or the name part of a callable reference.
    override fun visitSimpleNameExpression(expression: KtSimpleNameExpression) {
        super.visitSimpleNameExpression(expression)
        val parent = expression.parent
        if (parent is KtQualifiedExpression && parent.selectorExpression === expression) return
        if (parent is KtCallExpression && parent.calleeExpression === expression) return
        if (parent is KtCallableReferenceExpression) return
        reportIfPlatformIntroduction(expression)
    }

    @OptIn(KaExperimentalApi::class)
    private fun reportIfPlatformIntroduction(expression: KtExpression) {
        analyze(expression) {
            val resolved = expression.resolveToCall()
            val symbol: KaCallableSymbol =
                resolved?.successfulFunctionCallOrNull()?.symbol
                    ?: resolved?.successfulVariableAccessCall()?.symbol
                    ?: return@analyze
            if (!symbol.isFromJava()) return@analyze
            // Inspect the Java callable's return type rather than the outer
            // expression's type. A safe-call wrapper (`obj?.javaField`) collapses
            // the platform flexibility into a definitely-nullable Kotlin type at
            // the outer level, but the Java boundary itself still produces a
            // platform value, which is what audit must surface.
            if (!containsPlatformType(symbol.returnType)) return@analyze
            val callableId = symbol.callableId?.toString() ?: expression.text
            report(
                Finding(
                    Entity.from(expression),
                    "Platform type detected from Java API '$callableId'. " +
                        "Consider annotating the Java side with @Nullable / @NonNull / JSpecify.",
                ),
            )
        }
    }

    private fun KaCallableSymbol.isFromJava(): Boolean {
        val cid = callableId?.toString() ?: return false
        if (cid.startsWith("kotlin/") || cid.startsWith("kotlinx/")) return false
        return when (origin) {
            KaSymbolOrigin.JAVA_SOURCE,
            KaSymbolOrigin.JAVA_LIBRARY,
            KaSymbolOrigin.JAVA_SYNTHETIC_PROPERTY,
            -> true
            else -> false
        }
    }
}
