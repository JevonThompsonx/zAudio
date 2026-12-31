package com.jsquared.zaudio.localai

/** One file of a model, pinned to an exact revision and checked by hash. */
data class ModelFile(
    val name: String,
    val url: String,
    val bytes: Long,
    val sha256: String,
)

/**
 * A model that runs on this phone. The app names it by [id]; [credit] is shown
 * because some licences require attribution.
 */
data class LocalModel(
    val id: String,
    val credit: String,
    val files: List<ModelFile>,
    /** Phones with less memory than this are warned before downloading. */
    val minRamGb: Int = 4,
    /** How much text goes in and comes out together. */
    val contextTokens: Int = 1024,
    /** Whether its own sentences can be trusted. A model that cannot only sorts wishes. */
    val writes: Boolean = false,
) {
    val totalBytes: Long get() = files.sumOf { it.bytes }
}

/**
 * The on-device catalogue. Every file is an ungated public download pinned to
 * a commit, so the size and SHA-256 below always describe the same bytes.
 */
object LocalModels {
    private const val HF = "https://huggingface.co"

    private fun files(
        base: String,
        vararg entries: Triple<String, Long, String>,
    ) = entries.map { (name, bytes, sha) -> ModelFile(name, "$base/$name", bytes, sha) }

    val qwenSmall =
        LocalModel(
            id = "qwen3.5-0.8b",
            credit = "Qwen 3.5 0.8B · Apache 2.0",
            minRamGb = 6,
            files =
                files(
                    "$HF/litert-community/Qwen3.5-0.8B/resolve/29e0c6c28418dfc282f9672fbb772c77dfac2db0",
                    Triple(
                        "Qwen3.5-0.8B_mixed48_h1024.litertlm",
                        486_539_264L,
                        "61c65dbcaa86461184df1b60a82941c5d3e65fb535411d1b2192ccf222e98b35",
                    ),
                ),
        )

    val gemmaE2b =
        LocalModel(
            id = "gemma-4-e2b",
            credit = "Gemma 4 E2B · Apache 2.0",
            minRamGb = 8,
            // The model takes up to 32k; 2048 is what its makers measured with.
            contextTokens = 2048,
            writes = true,
            files =
                files(
                    "$HF/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b",
                    Triple(
                        "gemma-4-E2B-it.litertlm",
                        2_481_831_936L,
                        "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
                    ),
                ),
        )

    /** The recommended one first. */
    val all = listOf(qwenSmall, gemmaE2b)

    /**
     * Only the processor types whose libraries are in the build. Release keeps
     * arm64 only; debug keeps x86_64 for the emulator.
     */
    fun forAbis(
        abis: Array<String>,
        debuggable: Boolean,
    ): List<LocalModel> {
        val allowed = if (debuggable) setOf("arm64-v8a", "x86_64") else setOf("arm64-v8a")
        return if (abis.any { it in allowed }) all else emptyList()
    }

    fun byId(id: String): LocalModel? = all.firstOrNull { it.id == id }
}
