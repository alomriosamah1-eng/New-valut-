package com.khaznati.app.feature.media

import com.khaznati.app.data.local.db.MediaSort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class MediaQuery(
    val typeFilter: Int = -1,
    val search: String = "",
    val sort: MediaSort = MediaSort.DATE_DESC,
)

/**
 * Shares the grid's active filter/search/sort with the viewer so paging follows
 * exactly the visible order. Singleton scoped to the process; cleared on lock.
 */
@Singleton
class MediaQueryState @Inject constructor() {
    private val _query = MutableStateFlow(MediaQuery())
    val query: StateFlow<MediaQuery> = _query.asStateFlow()

    fun update(query: MediaQuery) {
        _query.value = query
    }
}
