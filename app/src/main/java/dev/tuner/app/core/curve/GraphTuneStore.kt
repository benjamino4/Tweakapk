package dev.tuner.app.core.curve

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.graphTuneDataStore by preferencesDataStore(name = "tuner_graph_tune_prefs")

@Serializable
data class GraphTuneBundle(
    val swipeState: GraphTuneState? = null,
    val dragState: GraphTuneState? = null,
    val previousSwipePoints: List<CurvePoint>? = null,
    val previousDragPoints: List<CurvePoint>? = null,
)

/**
 * Persists registered SWIPE/DRAG [GraphTuneState] and A/B previous point lists in Jetpack DataStore
 * so tuned curves survive app restarts alongside active profile JSON.
 */
interface GraphTuneStore {
    suspend fun load(): GraphTuneBundle
    suspend fun save(bundle: GraphTuneBundle)
}

class DataStoreGraphTuneStore(
    private val context: Context,
    private val json: Json,
) : GraphTuneStore {
    private val keySwipe = stringPreferencesKey("swipe_tune_state_json")
    private val keyDrag = stringPreferencesKey("drag_tune_state_json")
    private val keyPrevSwipe = stringPreferencesKey("prev_swipe_points_json")
    private val keyPrevDrag = stringPreferencesKey("prev_drag_points_json")

    override suspend fun load(): GraphTuneBundle {
        val prefs = context.graphTuneDataStore.data.first()
        val swipe = prefs[keySwipe]?.let {
            runCatching { json.decodeFromString<GraphTuneState>(it) }.getOrNull()
        }
        val drag = prefs[keyDrag]?.let {
            runCatching { json.decodeFromString<GraphTuneState>(it) }.getOrNull()
        }
        val prevSwipe = prefs[keyPrevSwipe]?.let {
            runCatching { json.decodeFromString<List<CurvePoint>>(it) }.getOrNull()
        }
        val prevDrag = prefs[keyPrevDrag]?.let {
            runCatching { json.decodeFromString<List<CurvePoint>>(it) }.getOrNull()
        }
        return GraphTuneBundle(
            swipeState = swipe,
            dragState = drag,
            previousSwipePoints = prevSwipe,
            previousDragPoints = prevDrag,
        )
    }

    override suspend fun save(bundle: GraphTuneBundle) {
        context.graphTuneDataStore.edit { prefs ->
            bundle.swipeState?.let {
                prefs[keySwipe] = json.encodeToString(GraphTuneState.serializer(), it)
            }
            bundle.dragState?.let {
                prefs[keyDrag] = json.encodeToString(GraphTuneState.serializer(), it)
            }
            bundle.previousSwipePoints?.let {
                prefs[keyPrevSwipe] = json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(CurvePoint.serializer()),
                    it,
                )
            }
            bundle.previousDragPoints?.let {
                prefs[keyPrevDrag] = json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(CurvePoint.serializer()),
                    it,
                )
            }
        }
    }
}
