package com.zirakusa.gatewayhub.assistant.local

/**
 * Vision in the «Modelo» chat: a model reads images only with its projector, an `mmproj-…gguf` the person puts in the
 * shared folder next to it (for example SmolVLM-500M-Instruct-Q8_0.gguf and mmproj-SmolVLM-500M-Instruct-Q8_0.gguf from
 * ggml-org). Pure rules: which files are projectors and which one belongs to a model (same name once «mmproj-» and the
 * quantisation are taken off). Cohere's audio encoder is not one.
 */
internal object VisionFiles {
    private const val MIN_BYTES = 1_000_000L
    private const val MAX_BYTES = 4_000_000_000L
    /** Images larger than this are not sent to the model (the phone would run out of memory decoding them). */
    const val MAX_IMAGE_BYTES = 8_000_000

    fun isProjector(name: String, size: Long) = name.lowercase().let {
        it.startsWith("mmproj") && it.endsWith(".gguf") && !com.zirakusa.gatewayhub.assistant.CohereFiles.isEncoder(name)
    } && size in MIN_BYTES..MAX_BYTES

    /** «mmproj-SmolVLM-500M-Instruct-Q8_0.gguf» and «SmolVLM-500M-Instruct-Q4_K_M.gguf» → «smolvlm-500m-instruct». */
    fun family(name: String) = name.lowercase().removeSuffix(".gguf").removePrefix("mmproj").trimStart('-', '_', '.')
        .replace(Regex("[-_.](?:ud[-_])?(?:bf16|f16|f32|i?q\\d[a-z0-9_]*)$"), "")

    /** The projector for [model] among [projectors]; null when none has its name. */
    fun pick(model: String, projectors: List<FolderVoice>): FolderVoice? {
        val f = family(model)
        if (f.isBlank()) return null
        return projectors.filter { isProjector(it.name, it.size) && family(it.name) == f }
            .minByOrNull { if ("f16" in it.name.lowercase()) 0 else 1 }
    }
}
