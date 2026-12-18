package com.citigen.reader.data.repository

/**
 * Text-generation models exposed by vengateshk18/TinyModels.
 *
 * Only `.litertlm` checkpoints that can generate text are listed; embedding,
 * vision and audio models from the same ecosystem are intentionally excluded.
 */
data class AiModelCatalogEntry(
    val id: String,
    val label: String,
    val description: String,
    val fileName: String,
    val sizeBytes: Long,
    /** Hugging Face LFS OID: the SHA-256 of the complete checkpoint file. */
    val expectedSha256: String,
    val downloadUrl: String,
    val pageUrl: String,
)

object AiModelCatalog {
    private const val HF = "https://huggingface.co"

    val entries = listOf(
        AiModelCatalogEntry(
            id = "qwen3_0_6b",
            label = "Qwen3 0.6B (small)",
            description = "Fastest tiny text model. ~613 MB, INT8.",
            fileName = "Qwen3-0.6B.litertlm",
            sizeBytes = 613_442_992L,
            expectedSha256 = "323f1da016bb96c111634f6345cd628273f6e022f9ba2e1ad31eaa58c7197fa5",
            downloadUrl = "$HF/gbpeck/Qwen3-0.6B-litertlm-jinja/resolve/main/Qwen3-0.6B.litertlm?download=true",
            pageUrl = "$HF/gbpeck/Qwen3-0.6B-litertlm-jinja",
        ),
        AiModelCatalogEntry(
            id = "deepseek_r1_qwen_1_5b",
            label = "DeepSeek R1 Distill Qwen 1.5B (medium)",
            description = "Stronger reasoning. ~1.83 GB, INT8.",
            fileName = "DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm",
            sizeBytes = 1_833_451_520L,
            expectedSha256 = "69b35f01759eed765641ab4af589bbe98131fd2825662a086d9037409b8c1295",
            downloadUrl = "$HF/litert-community/DeepSeek-R1-Distill-Qwen-1.5B/resolve/main/" +
                "DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm?download=true",
            pageUrl = "$HF/litert-community/DeepSeek-R1-Distill-Qwen-1.5B",
        ),
        AiModelCatalogEntry(
            id = "qwen3_5_2b",
            label = "Qwen3.5 2B (high)",
            description = "Largest TinyModels recommendation. ~1.90 GB, INT8.",
            fileName = "qwen35_2b.litertlm",
            sizeBytes = 1_901_762_208L,
            expectedSha256 = "9c9b59bb8b473d23ba9e7081ad48bdcbb87ee4ccc062fab7d7044a3af4f1747c",
            downloadUrl = "$HF/paulsp94/Qwen3.5-2B-LiteRT-LM/resolve/main/qwen35_2b.litertlm?download=true",
            pageUrl = "$HF/paulsp94/Qwen3.5-2B-LiteRT-LM",
        ),
    )

    fun findById(id: String): AiModelCatalogEntry? = entries.firstOrNull { it.id == id }
}
