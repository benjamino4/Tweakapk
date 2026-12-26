package dev.tuner.app.core.registry

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ExplainerEntry(
    val description: String,
    val gameEffect: String,
    val valueType: ValueType? = null,
    val defaultValue: String? = null,
    val min: Float? = null,
    val max: Float? = null,
    val enumValues: List<String> = emptyList(),
    val tier: KeyTier? = null,
) {
    fun safeRange(): ClosedFloatingPointRange<Float>? {
        val lo = min ?: return null
        val hi = max ?: return null
        return if (lo < hi) lo..hi else null
    }
}

/**
 * Loads bundled assets/registry_explainers.json into an immutable lookup map.
 */
class ExplainerAssetLoader(
    private val context: Context,
    private val json: Json,
) {
    @Volatile
    private var cache: Map<String, ExplainerEntry>? = null

    fun load(): Map<String, ExplainerEntry> {
        cache?.let { return it }
        val loaded = runCatching {
            val raw = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            json.decodeFromString<Map<String, ExplainerEntry>>(raw)
        }.getOrDefault(emptyMap())
        cache = loaded
        return loaded
    }

    companion object {
        const val ASSET_NAME = "registry_explainers.json"
    }
}
