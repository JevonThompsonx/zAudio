package com.jsquared.zaudio.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** Where a piece of AI work ran, most private first. There is no paid tier. */
@Serializable
enum class AiTier { PHONE, SERVER }

/** The owner's choice of where AI may run. */
@Serializable
enum class AiPlace(@kotlinx.serialization.Transient val tiers: List<AiTier> = emptyList()) {
    AUTO(listOf(AiTier.PHONE, AiTier.SERVER)),
    PHONE_ONLY(listOf(AiTier.PHONE)),
    SERVER(listOf(AiTier.SERVER)),
}

/** The owner stopped it, or closed the screen that asked. */
class AiCancelled(message: String = "Cancelled") : CancellationException(message)

/** Something went wrong, in words for a person. */
class AiException(override val message: String) : Exception(message)

data class TierFailure(val tier: AiTier, val reason: String)

/** The answer, the tier that gave it, and why earlier tiers did not. */
data class TierResult<T : Any>(
    val value: T,
    val tier: AiTier,
    val failures: List<TierFailure>,
)

/** No tier answered. Without [failures], none was set up. */
class TiersExhausted(val failures: List<TierFailure>) :
    Exception(failures.joinToString("\n") { it.reason }) {
    val nothingSetUp: Boolean get() = failures.isEmpty()
}

/**
 * Tries [attempt] in the order of [place]. An attempt that gives null is not set
 * up and is passed over in silence; one that fails is remembered.
 */
suspend fun <T : Any> runTiers(
    place: AiPlace,
    attempt: suspend (AiTier) -> T?,
): TierResult<T> {
    val failures = mutableListOf<TierFailure>()
    for (tier in place.tiers) {
        try {
            val value = attempt(tier)
            if (value != null) return TierResult(value, tier, failures.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += TierFailure(tier, e.message ?: e.toString())
        }
    }
    throw TiersExhausted(failures.toList())
}
