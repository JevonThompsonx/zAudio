package com.jsquared.zaudio.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

interface PhoneTextModel {
    suspend fun ask(system: String, user: String, most: Int = 220, writes: Boolean = false): String?
}

class AiReader(
    val route: AiPlace = AiPlace.AUTO,
    val phone: PhoneTextModel? = null,
    val server: AiServer? = null,
    val routeNow: () -> AiPlace = { route },
    /** Read for every question, as the owner can set up another server in the meantime. */
    val serverNow: () -> AiServer? = { server },
) {
    val place: AiPlace get() = route

    val mayUseServer: Boolean
        get() = serverNow() != null && routeNow().tiers.contains(AiTier.SERVER)

    suspend fun <T : Any> read(
        prompt: AiPrompt,
        understand: (String) -> T?,
        writes: Boolean = false,
    ): TierResult<T> {
        return runTiers(routeNow()) { tier ->
            currentCoroutineContext().ensureActive()
            when (tier) {
                AiTier.PHONE -> {
                    val p = phone ?: return@runTiers null
                    val answer = p.ask(prompt.system, prompt.user, prompt.most, writes) ?: return@runTiers null
                    understand(answer) ?: throw AiException(AI_NO_SENSE)
                }
                AiTier.SERVER -> {
                    if (!mayUseServer) return@runTiers null
                    val s = serverNow() ?: return@runTiers null
                    val answer = s.chat(prompt.system, prompt.user)
                    understand(answer) ?: throw AiException(AI_NO_SENSE)
                }
            }
        }
    }
}