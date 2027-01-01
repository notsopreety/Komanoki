package eu.kanade.tachiyomi.source.builtin

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/** A built-in source that can list titles by genre. The genres come from the site, so they are fetched, not written down. */
interface GenreSource {
    suspend fun genres(): List<Tag>

    class Tag(val name: String, val key: String)
}

class GenreBox(name: String, val key: String) : Filter.CheckBox(name)

class GenreGroup(tags: List<GenreSource.Tag>) : Filter.Group<GenreBox>("Genres", tags.map { GenreBox(it.name, it.key) })

/** Keys of the ticked genres. */
fun FilterList.genreKeys(): List<String> = filterIsInstance<GenreGroup>().flatMap { it.state }.filter { it.state }.map { it.key }
