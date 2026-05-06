package detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.typeParameters
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaErrorType
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.analysis.api.types.KaTypeParameterType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyDelegate
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.types.Variance

class PlatformTypeUnhandled(
    config: Config,
) : Rule(
        config,
        "Detects Platform Types returned from Java. Please specify explicit nullable or non-null types.",
    ),
    RequiresAnalysisApi {
    override fun visitKtElement(element: KtElement) {
        super.visitKtElement(element)
        if (element is KtExpression) checkExpectedTypeMismatch(element)
    }

    @OptIn(KaExperimentalApi::class)
    private fun checkExpectedTypeMismatch(expression: KtExpression) {
        // Lambda body's last statement is handled by visitLambdaExpression.
        if (isLambdaBodyLastStatement(expression)) return
        analyze(expression) {
            // Skip if the parent expression has the same expressionType. The
            // parent inherits the same expectedType from the surrounding
            // context and will fire on the same issue, so firing here would
            // duplicate. Covers selector positions (dot/safe qualified),
            // parenthesized content, and result-bearing wrappers (block, try,
            // if, when, parenthesized) without enumerating each PSI subtype.
            val parent = expression.parent as? KtExpression
            if (parent != null && parent.expressionType == expression.expressionType) return@analyze

            val expected = expression.expectedType ?: return@analyze
            if (!isNonNull(expected)) return@analyze
            val actual = expression.expressionType ?: return@analyze
            if (!containsPlatformType(actual)) return@analyze
            if (!hasPlatformTypeMismatch(expected, actual)) return@analyze
            report(
                Finding(
                    Entity.from(expression),
                    "Platform Type detected: expression '${expression.text.take(EXPR_PREVIEW_LIMIT)}' has type " +
                        "containing Platform Type but the surrounding context expects non-null. " +
                        "This may cause NullPointerException at runtime.",
                ),
            )
        }
    }

    private fun isLambdaBodyLastStatement(expression: KtExpression): Boolean {
        val block = expression.parent as? KtBlockExpression ?: return false
        if (block.statements.lastOrNull() !== expression) return false
        return block.parent is KtFunctionLiteral
    }

    // Inferred-return-type functions with an expression body
    // (`fun f() = javaApi()`). The body's inferred type becomes the
    // function's return type, and primary visitor has no `expectedType`
    // to fire on. Block-bodied functions without a declared return type
    // infer Unit (any embedded `api.getString()` is a discarded statement,
    // not a return value), so they are not interesting here and are
    // skipped via the hasBlockBody check.
    @OptIn(KaExperimentalApi::class)
    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        if (function.hasDeclaredReturnType()) return
        if (function.hasBlockBody()) return
        val body = function.bodyExpression ?: return
        analyze(body) {
            val t = body.expressionType ?: return@analyze
            if (!containsPlatformType(t)) return@analyze
            report(
                Finding(
                    Entity.from(function),
                    "Platform Type detected: function '${function.name}' has implicit Platform Type return value. " +
                        "Please specify an explicit nullable or non-null return type.",
                ),
            )
        }
    }

    // Inferred-type properties (`val s = javaApi()`). The primary visitor fires
    // on the initializer when an explicit non-null type is present. When no
    // explicit type is present, fire here so the bare-inferred-type case is
    // surfaced even though it overlaps with detekt's built-in HasPlatformType
    // rule. The overlap is intentional, because users who only enable
    // PlatformTypeUnhandled would otherwise lose detection on a common pattern
    // (most importantly local vals, which HasPlatformType does not visit).
    @OptIn(KaExperimentalApi::class)
    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        if (property.typeReference != null) return
        val initializer = property.initializer ?: return
        analyze(initializer) {
            val t = initializer.expressionType ?: return@analyze
            if (!containsPlatformType(t)) return@analyze
            val descriptor =
                if (isPlatformType(t)) {
                    "Platform Type return value of '${initializer.calleeName()}'"
                } else {
                    "an inferred type containing Platform Type ('$t')"
                }
            report(
                Finding(
                    Entity.from(property),
                    "Platform Type detected: Variable '${property.name}' has $descriptor. " +
                        "Please specify an explicit nullable or non-null type.",
                ),
            )
        }
    }

    // `for (s: T in iter)` does not propagate expectedType from the loop
    // variable's declared type to the range expression, so check the loop
    // variable's type against the iterator's element type explicitly.
    @OptIn(KaExperimentalApi::class)
    override fun visitForExpression(expression: KtForExpression) {
        super.visitForExpression(expression)
        val loopParam = expression.loopParameter ?: return
        val declaredTypeRef = loopParam.typeReference ?: return
        val rangeExpression = expression.loopRange ?: return
        analyze(rangeExpression) {
            val declaredType = declaredTypeRef.type
            if (!isNonNull(declaredType)) return@analyze
            val rangeType = rangeExpression.expressionType ?: return@analyze
            val elementType = iterationElementTypeOf(rangeType) ?: return@analyze
            if (!hasPlatformTypeMismatch(declaredType, elementType)) return@analyze
            report(
                Finding(
                    Entity.from(loopParam),
                    "Platform Type detected: for-loop variable '${loopParam.name}' is declared non-null " +
                        "but the iterator's element type is Platform Type. " +
                        "This may cause NullPointerException at runtime.",
                ),
            )
        }
    }

    // `val (a: T, b: U) = pair` does not propagate expectedType from the
    // component types to the source. The actual component types come from
    // the source's componentN() operators, so each entry is resolved against
    // its operator call to get the precise type. Falls back to
    // typeArguments[idx] approximation when call resolution is unavailable
    // (covers Pair / Triple / Map.Entry where the typeArgument order matches
    // componentN order).
    @OptIn(KaExperimentalApi::class)
    override fun visitDestructuringDeclaration(declaration: KtDestructuringDeclaration) {
        super.visitDestructuringDeclaration(declaration)
        analyze(declaration) {
            val sourceType = destructuringSourceType(declaration)
            for ((idx, entry) in declaration.entries.withIndex()) {
                val typeRef = entry.typeReference ?: continue
                val declaredType = typeRef.type
                if (!isNonNull(declaredType)) continue
                val componentType = resolveComponentType(idx, sourceType) ?: continue
                if (!hasPlatformTypeMismatch(declaredType, componentType)) continue
                report(
                    Finding(
                        Entity.from(entry),
                        "Platform Type detected: destructured component '${entry.name}' is declared " +
                            "non-null but the source produces Platform Type at that position. " +
                            "This may cause NullPointerException at runtime.",
                    ),
                )
            }
        }
    }

    // For `val (a, b) = expr` the source type is the initializer's. For
    // `for ((a, b) in range)` the loop has no initializer and the actual
    // destructured value is the iteration element of the range. Falling
    // back to the range's type lets the per-entry typeArguments lookup
    // pick up K and V from `Map<K, V>` (component1/2 on Map.Entry are
    // extension funs that the source-class scope cannot see, so the
    // fallback is what carries the per-entry mapping for Map iteration).
    @OptIn(KaExperimentalApi::class)
    private fun KaSession.destructuringSourceType(declaration: KtDestructuringDeclaration): KaType? {
        declaration.initializer?.expressionType?.let { return it }
        val parameter = declaration.parent as? KtParameter ?: return null
        val forExpression = parameter.parent as? KtForExpression ?: return null
        val rangeType = forExpression.loopRange?.expressionType ?: return null
        return iterationElementTypeOf(rangeType)
    }

    @OptIn(KaExperimentalApi::class)
    private fun KaSession.resolveComponentType(
        idx: Int,
        sourceType: KaType?,
    ): KaType? {
        val sourceClass = sourceType as? KaClassType ?: return null
        val classSymbol = sourceClass.symbol as? KaClassSymbol
        // Primary: look up componentN on the source class and read its return
        // type. Covers non-generic classes whose componentN return is a fixed
        // (possibly platform) type that typeArguments[idx] cannot express.
        if (classSymbol != null) {
            val component =
                classSymbol.declaredMemberScope
                    .callables(Name.identifier("component${idx + 1}"))
                    .filterIsInstance<KaNamedFunctionSymbol>()
                    .firstOrNull { it.valueParameters.isEmpty() }
            val rawReturn = component?.returnType
            if (rawReturn != null && rawReturn !is KaTypeParameterType) {
                return rawReturn
            }
        }
        // Fallback: typeArguments[idx] approximation. Covers Pair / Triple /
        // Map.Entry where componentN return type is the matching type
        // parameter substituted by the source's typeArguments[idx].
        return sourceClass.typeArguments.getOrNull(idx)?.type
    }

    // `throw expr` requires `Throwable` (non-null), and `expectedType` does not
    // propagate to the thrown expression. If the thrown expression carries
    // platform nullability, fire.
    @OptIn(KaExperimentalApi::class)
    override fun visitThrowExpression(expression: KtThrowExpression) {
        super.visitThrowExpression(expression)
        val thrown = expression.thrownExpression ?: return
        analyze(thrown) {
            val t = thrown.expressionType ?: return@analyze
            if (!containsPlatformType(t)) return@analyze
            report(
                Finding(
                    Entity.from(thrown),
                    "Platform Type detected: throw target has Platform Type. " +
                        "If the value is null at runtime, the throw will produce a NullPointerException " +
                        "instead of the intended exception.",
                ),
            )
        }
    }

    // For simple variable reassignment (`x = expr`) the expectedType visitor
    // already fires on the RHS, so this visitor handles only assignment
    // targets where Kotlin does not propagate expectedType, namely property
    // setter calls (`obj.prop = x`), operator set (`arr[i] = x`), and
    // augmented assignment (`x += y`, `x -= y`, etc).
    @OptIn(KaExperimentalApi::class)
    override fun visitBinaryExpression(expression: KtBinaryExpression) {
        super.visitBinaryExpression(expression)
        when (expression.operationToken) {
            KtTokens.EQ -> {
                val lhs = expression.left ?: return
                if (lhs !is KtDotQualifiedExpression && lhs !is KtArrayAccessExpression) return
                checkAssignmentToNonNullTarget(expression, lhs)
            }
            KtTokens.PLUSEQ, KtTokens.MINUSEQ, KtTokens.MULTEQ, KtTokens.DIVEQ, KtTokens.PERCEQ -> {
                checkAugmentedAssignment(expression)
            }
        }
    }

    @OptIn(KaExperimentalApi::class)
    private fun checkAssignmentToNonNullTarget(
        expression: KtBinaryExpression,
        lhs: KtExpression,
    ) {
        val rhs = expression.right ?: return
        analyze(expression) {
            val targetType = lhs.expressionType ?: return@analyze
            if (!isNonNull(targetType)) return@analyze
            val actualType = rhs.expressionType ?: return@analyze
            if (!hasPlatformTypeMismatch(targetType, actualType)) return@analyze
            report(
                Finding(
                    Entity.from(rhs),
                    "Platform Type detected: assignment to '${lhs.text}' (non-null target) " +
                        "from expression with Platform Type. This may cause NullPointerException at runtime.",
                ),
            )
        }
    }

    @OptIn(KaExperimentalApi::class)
    private fun checkAugmentedAssignment(expression: KtBinaryExpression) {
        val rhs = expression.right ?: return
        analyze(expression) {
            val resolved =
                expression
                    .resolveToCall()
                    ?.successfulFunctionCallOrNull() ?: return@analyze
            for ((argExpr, paramSig) in resolved.argumentMapping) {
                if (argExpr !== rhs) continue
                val paramType = paramSig.returnType
                if (!isNonNull(paramType)) continue
                val rhsType = rhs.expressionType ?: continue
                if (!hasPlatformTypeMismatch(paramType, rhsType)) continue
                report(
                    Finding(
                        Entity.from(rhs),
                        "Platform Type detected: augmented assignment '${expression.operationReference.text}' " +
                            "with Platform Type RHS into a non-null parameter. " +
                            "This may cause NullPointerException at runtime.",
                    ),
                )
            }
        }
    }

    // Lambda body's last statement is a position where Kotlin's expectedType
    // propagation is unreliable. The primary visitor skips this position
    // (see checkExpectedTypeMismatch) and this visitor handles it by reading
    // the lambda's own function type return position.
    @OptIn(KaExperimentalApi::class)
    override fun visitLambdaExpression(expression: KtLambdaExpression) {
        super.visitLambdaExpression(expression)
        val body = expression.bodyExpression ?: return
        val last = body.statements.lastOrNull() ?: return
        analyze(expression) {
            val funcType = expression.expressionType as? KaFunctionType ?: return@analyze
            val expectedReturn = funcType.returnType
            if (!isNonNull(expectedReturn)) return@analyze
            val t = last.expressionType ?: return@analyze
            if (!hasPlatformTypeMismatch(expectedReturn, t)) return@analyze
            report(
                Finding(
                    Entity.from(last),
                    "Platform Type detected: lambda body returns Platform Type, " +
                        "but the function type expects non-null return. " +
                        "This may cause NullPointerException at runtime.",
                ),
            )
        }
    }

    // Delegated properties (`val x: String by lazy { javaApi() }`). The
    // delegate lambda body's expectedType does not propagate from the property
    // type, so resolve via the property's declared type.
    @OptIn(KaExperimentalApi::class)
    override fun visitPropertyDelegate(delegate: KtPropertyDelegate) {
        super.visitPropertyDelegate(delegate)
        val property = delegate.parent as? KtProperty ?: return
        val declaredTypeReference = property.typeReference ?: return
        val delegateExpression = delegate.expression ?: return
        analyze(delegateExpression) {
            val declaredType = declaredTypeReference.type
            if (!isNonNull(declaredType)) return@analyze
            val resolved =
                delegateExpression
                    .resolveToCall()
                    ?.successfulFunctionCallOrNull() ?: return@analyze
            for ((argumentExpression, _) in resolved.argumentMapping) {
                if (argumentExpression !is KtLambdaExpression) continue
                val body = argumentExpression.bodyExpression ?: continue
                val last = body.statements.lastOrNull() ?: continue
                val t = last.expressionType ?: continue
                if (!hasPlatformTypeMismatch(declaredType, t)) continue
                report(
                    Finding(
                        Entity.from(last),
                        "Platform Type detected: delegate lambda for '${property.name}' produces " +
                            "Platform Type against the non-null declared type. " +
                            "This may cause NullPointerException at runtime.",
                    ),
                )
            }
        }
    }

    @OptIn(KaExperimentalApi::class)
    private fun KaSession.hasPlatformTypeMismatch(
        target: KaType,
        actual: KaType,
        contravariant: Boolean = false,
        depth: Int = 0,
    ): Boolean {
        if (depth > MAX_TYPE_DEPTH) return false
        if (target is KaErrorType || actual is KaErrorType) return false

        // Type parameters with multiple upper bounds form an intersection.
        // Recurse over every bound so a mismatch in any bound surfaces.
        if (target is KaTypeParameterType) {
            return target.symbol.upperBounds.any {
                hasPlatformTypeMismatch(it, actual, contravariant, depth + 1)
            }
        }
        if (actual is KaTypeParameterType) {
            return actual.symbol.upperBounds.any {
                hasPlatformTypeMismatch(target, it, contravariant, depth + 1)
            }
        }

        val effTarget = stripMutabilityFlex(target)
        val effActual = stripMutabilityFlex(actual)

        if (!contravariant && isNonNull(effTarget) && isPlatformType(effActual)) return true
        if (contravariant && isNonNull(effActual) && isPlatformType(effTarget)) return true

        if (effTarget is KaFunctionType && effActual is KaFunctionType) {
            if (hasPlatformTypeMismatch(
                    effTarget.returnType,
                    effActual.returnType,
                    contravariant,
                    depth + 1,
                )
            ) {
                return true
            }
            val tp = effTarget.parameterTypes
            val ap = effActual.parameterTypes
            if (tp.size == ap.size) {
                for (i in tp.indices) {
                    if (hasPlatformTypeMismatch(tp[i], ap[i], !contravariant, depth + 1)) return true
                }
            }
            val tr = effTarget.receiverType
            val ar = effActual.receiverType
            if (tr != null && ar != null) {
                if (hasPlatformTypeMismatch(tr, ar, !contravariant, depth + 1)) return true
            }
            return false
        }

        if (effTarget is KaClassType && effActual is KaClassType) {
            val ta = effTarget.typeArguments
            val aa = effActual.typeArguments
            if (ta.size == aa.size) {
                val typeParams = effTarget.symbol.typeParameters
                for (i in ta.indices) {
                    val tt = ta[i].type ?: continue
                    val at = aa[i].type ?: continue
                    val variance = typeParams.getOrNull(i)?.variance ?: Variance.INVARIANT
                    val newContra =
                        when (variance) {
                            Variance.IN_VARIANCE -> !contravariant
                            else -> contravariant
                        }
                    if (hasPlatformTypeMismatch(tt, at, newContra, depth + 1)) return true
                }
            }
        }
        return false
    }

    companion object {
        private const val MAX_TYPE_DEPTH = 16
        private const val EXPR_PREVIEW_LIMIT = 60
    }

    private fun KtExpression.calleeName(): String =
        analyze(this) {
            this@calleeName
                .resolveToCall()
                ?.successfulFunctionCallOrNull()
                ?.symbol
                ?.callableId
                ?.callableName
                ?.asString()
                ?.let { "$it()" }
        } ?: text
}
