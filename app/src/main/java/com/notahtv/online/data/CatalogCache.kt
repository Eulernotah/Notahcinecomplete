package com.notahtv.online.data

import com.notahtv.online.data.model.CategoryItem
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.data.model.SeriesItem
import com.notahtv.online.data.model.VodStreamItem

/**
 * Cache em memória para tornar a navegação entre categorias, Filmes, Séries e
 * hubs de streaming (Netflix, Max, Globoplay, Prime, Disney+) instantânea.
 */
object CatalogCache {
    var liveCategories: List<CategoryItem>? = null
    val liveByCategory = HashMap<String, List<LiveStreamItem>>()

    var vodCategories: List<CategoryItem>? = null
    val vodByCategory = HashMap<String, List<VodStreamItem>>()

    var seriesCategories: List<CategoryItem>? = null
    val seriesByCategory = HashMap<String, List<SeriesItem>>()

    fun clear() {
        liveCategories = null
        liveByCategory.clear()
        vodCategories = null
        vodByCategory.clear()
        seriesCategories = null
        seriesByCategory.clear()
    }
}
