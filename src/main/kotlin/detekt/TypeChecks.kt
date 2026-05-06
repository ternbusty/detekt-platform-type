package detekt

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaFlexibleType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.name.StandardClassIds
import java.lang.reflect.Method
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

@OptIn(KaExperimentalApi::class)
internal fun KaSession.isPlatformType(type: KaType): Boolean = type is KaFlexibleType && type.hasFlexibleNullability

internal fun KaSession.isNonNull(type: KaType): Boolean = type !is KaFlexibleType && !type.isMarkedNullable

// Element type produced by iterating `rangeType`. For Map<K, V>, the iterator
// yields Map.Entry<K, V>. The Map type itself is returned because its
// typeArguments [K, V] line up with Map.Entry's component1=key and
// component2=value, so downstream destructuring resolution stays correct
// without explicit Map.Entry construction. For Iterable<E>, Sequence<E>, and
// Array<E>, the first type argument is the element. Returns null when the
// type is not a class type (e.g. type parameter without resolved bound).
internal fun KaSession.iterationElementTypeOf(rangeType: KaType): KaType? {
    val unwrapped = if (rangeType is KaFlexibleType) rangeType.upperBound else rangeType
    val classType = unwrapped as? KaClassType ?: return null
    if (isMapLikeClassType(classType)) return classType
    return classType.typeArguments.firstOrNull()?.type
}

private fun KaSession.isMapLikeClassType(classType: KaClassType): Boolean {
    val symbol = classType.symbol as? KaClassSymbol ?: return false
    if (symbol.classId == StandardClassIds.Map) return true
    return symbol.superTypes.any { superType ->
        (superType as? KaClassType)?.symbol?.classId == StandardClassIds.Map
    }
}

// Top-level mutability-only flex (e.g. ft<MutableList<X>, List<X>> from a
// non-null annotated Java collection) is structurally equivalent to its
// upperBound for shape-comparison purposes. Both bounds carry the same
// inner type arguments, and the immutable form lines up with the target
// side written in Kotlin source. Genuine platform flex
// (hasFlexibleNullability=true) is preserved so isPlatformType continues
// to identify it.
internal fun KaSession.stripMutabilityFlex(type: KaType): KaType =
    if (type is KaFlexibleType && !type.hasFlexibleNullability) {
        type.upperBound
    } else {
        type
    }

// Reflection-based walk so future additions to the KaType hierarchy are
// covered without code change here. The Kotlin Analysis API 2.0 does not
// expose a public KaTypeVisitor or generic "inner types" accessor, so we
// discover children by invoking each KaType subclass's KaType-returning
// getters and unwrapping KaTypeArgument-style wrappers via reflection.
internal fun KaSession.containsPlatformType(type: KaType): Boolean {
    val visited = Collections.newSetFromMap(IdentityHashMap<KaType, Boolean>())
    val stack = ArrayDeque<KaType>()
    stack.addLast(type)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        if (!visited.add(current)) continue
        if (isPlatformType(current)) return true
        for (child in childKaTypesOf(current)) {
            stack.addLast(child)
        }
    }
    return false
}

private val childAccessorsByClass = ConcurrentHashMap<Class<*>, Array<Method>>()

private fun childAccessors(cls: Class<*>): Array<Method> =
    childAccessorsByClass.getOrPut(cls) {
        cls.methods
            .asSequence()
            .filter { it.parameterCount == 0 && it.declaringClass != Any::class.java }
            .filter { canProduceKaType(it.returnType) }
            .onEach { runCatching { it.isAccessible = true } }
            .toList()
            .toTypedArray()
    }

private fun canProduceKaType(returnType: Class<*>): Boolean =
    KaType::class.java.isAssignableFrom(returnType) ||
        Collection::class.java.isAssignableFrom(returnType) ||
        returnType.isArray

private fun childKaTypesOf(type: KaType): List<KaType> {
    val result = mutableListOf<KaType>()
    for (method in childAccessors(type.javaClass)) {
        val raw = runCatching { method.invoke(type) }.getOrNull() ?: continue
        when (raw) {
            is KaType -> result.add(raw)
            is Collection<*> -> for (item in raw) collectKaType(item, result)
            is Array<*> -> for (item in raw) collectKaType(item, result)
        }
    }
    return result
}

private fun collectKaType(
    item: Any?,
    into: MutableList<KaType>,
) {
    if (item == null) return
    if (item is KaType) {
        into.add(item)
        return
    }
    val nested =
        runCatching {
            item.javaClass.getMethod("getType").invoke(item)
        }.getOrNull() as? KaType
    if (nested != null) into.add(nested)
}
