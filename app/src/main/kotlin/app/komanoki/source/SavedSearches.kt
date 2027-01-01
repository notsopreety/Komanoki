package app.komanoki.source

import app.komanoki.data.SavedSearch
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

fun Query.save(source: Long, name: String) = SavedSearch(
    source, name, sort.name, text, status?.name, genres.associate { it.key to it.title }, native?.let { stateOf(it) },
)

/** [fresh] must be an unused set of the source's filters: native ones keep their state inside. */
fun SavedSearch.query(fresh: Filters) = Query(
    Sort.entries.find { it.name == sort } ?: Sort.Popular, text, genres.map { Genre(it.key, it.value) }.toSet(), Status.entries.find { it.name == status },
    native?.let { state -> fresh.native?.also { restore(it, state) } },
)

private fun stateOf(filters: List<*>): JsonArray = JsonArray(
    filters.map { f ->
        when (f) {
            is Filter.Select<*> -> JsonPrimitive(f.state)
            is Filter.TriState -> JsonPrimitive(f.state)
            is Filter.CheckBox -> JsonPrimitive(f.state)
            is Filter.Text -> JsonPrimitive(f.state)
            is Filter.Sort -> f.state?.let { JsonArray(listOf(JsonPrimitive(it.index), JsonPrimitive(it.ascending))) } ?: JsonNull
            is Filter.Group<*> -> stateOf(f.state)
            else -> JsonNull
        }
    },
)

/** A source may have changed its filters since; whatever no longer fits keeps its default. */
private fun restore(filters: List<*>, state: List<JsonElement>) {
    filters.zip(state) { f, s ->
        val one = s as? JsonPrimitive
        when (f) {
            is Filter.Select<*> -> one?.intOrNull?.takeIf { it in f.values.indices }?.let { f.state = it }
            is Filter.TriState -> one?.intOrNull?.takeIf { it in 0..2 }?.let { f.state = it }
            is Filter.CheckBox -> one?.booleanOrNull?.let { f.state = it }
            is Filter.Text -> one?.contentOrNull?.let { f.state = it }
            is Filter.Sort -> (s as? JsonArray)?.let { a ->
                val i = (a.getOrNull(0) as? JsonPrimitive)?.intOrNull
                if (i != null && i in f.values.indices) f.state = Filter.Sort.Selection(i, (a.getOrNull(1) as? JsonPrimitive)?.booleanOrNull ?: false)
            }
            is Filter.Group<*> -> (s as? JsonArray)?.let { restore(f.state, it) }
            else -> Unit
        }
    }
}
