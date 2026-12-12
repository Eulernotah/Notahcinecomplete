package com.notahtv.online.data

import com.notahtv.online.data.model.CategoryItem
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.data.model.SeriesItem
import com.notahtv.online.data.model.VodStreamItem
import java.util.concurrent.ConcurrentHashMap

/**
 * Cache em memória thread-safe para tornar a navegação entre categorias, Filmes, Séries e
 * hubs de streaming (Netflix, Max, Globoplay, Prime, Disney+) instantânea sem risco de
 * ConcurrentModificationException em carregamentos paralelos.
 */
object CatalogCache {
    @Volatile
    var liveCategories: List<CategoryItem>? = null
    val liveByCategory = ConcurrentHashMap<String, List<LiveStreamItem>>()

    @Volatile
    var vodCategories: List<CategoryItem>? = null
    val vodByCategory = ConcurrentHashMap<String, List<VodStreamItem>>()

    @Volatile
    var seriesCategories: List<CategoryItem>? = null
    val seriesByCategory = ConcurrentHashMap<String, List<SeriesItem>>()

    fun clear() {
        liveCategories = null
        liveByCategory.clear()
        vodCategories = null
        vodByCategory.clear()
        seriesCategories = null
        seriesByCategory.clear()
    }
}
