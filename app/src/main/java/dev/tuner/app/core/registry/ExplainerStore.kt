package dev.tuner.app.core.registry

import android.content.Context
import org.json.JSONObject

object ExplainerStore {
    private val map = mutableMapOf<String, Pair<String, String>>()
    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            runCatching {
                val text = context.assets.open(ExplainerAssetLoader.ASSET_NAME)
                    .bufferedReader().use { it.readText() }
                val o = JSONObject(text)
                o.keys().forEach { k ->
                    val e = o.getJSONObject(k)
                    map[k] = e.optString("description", "") to e.optString("gameEffect", "")
                }
            }
        }
    }

    fun lookup(id: String): Pair<String, String>? = synchronized(this) { map[id] }
}
