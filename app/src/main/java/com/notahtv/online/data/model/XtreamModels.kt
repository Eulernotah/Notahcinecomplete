package com.notahtv.online.data.model

import com.google.gson.annotations.SerializedName

data class XtreamAuthResponse(
    @SerializedName("user_info")
    val userInfo: UserInfo? = null,
    @SerializedName("server_info")
    val serverInfo: ServerInfo? = null
)

data class UserInfo(
    @SerializedName("username")
    val username: String? = null,
    @SerializedName("status")
    val status: String? = null,
    @SerializedName("auth")
    val auth: Int = 0,
    @SerializedName("exp_date")
    val expDate: String? = null,
    @SerializedName("active_cons")
    val activeCons: String? = null,
    @SerializedName("max_connections")
    val maxConnections: String? = null
)

data class ServerInfo(
    @SerializedName("url")
    val url: String? = null,
    @SerializedName("port")
    val port: String? = null,
    @SerializedName("server_protocol")
    val serverProtocol: String? = null
)

data class CategoryItem(
    @SerializedName("category_id")
    val categoryId: String = "",
    @SerializedName("category_name")
    val categoryName: String = ""
)

data class LiveStreamItem(
    @SerializedName("stream_id")
    val streamId: Int = 0,
    @SerializedName("name")
    val name: String = "",
    @SerializedName("stream_icon")
    val streamIcon: String? = null,
    @SerializedName("category_id")
    val categoryId: String? = null,
    @SerializedName("epg_channel_id")
    val epgChannelId: String? = null,
    @SerializedName("added")
    val added: String? = null
)

data class ShortEpgResponse(
    @SerializedName("epg_listings")
    val epgListings: List<EpgListing>? = null
)

data class EpgListing(
    @SerializedName("id")
    val id: String? = null,
    @SerializedName("title")
    val title: String? = null,
    @SerializedName("description")
    val description: String? = null,
    @SerializedName("start")
    val start: String? = null,
    @SerializedName("end")
    val end: String? = null,
    @SerializedName("start_timestamp")
    val startTimestamp: String? = null,
    @SerializedName("stop_timestamp")
    val stopTimestamp: String? = null
)

data class VodStreamItem(
    @SerializedName("stream_id")
    val streamId: Int = 0,
    @SerializedName("name")
    val name: String = "",
    @SerializedName("stream_icon")
    val streamIcon: String? = null,
    @SerializedName("category_id")
    val categoryId: String? = null,
    @SerializedName("container_extension")
    val containerExtension: String? = "mp4",
    @SerializedName("rating")
    val rating: String? = null,
    @SerializedName("added")
    val added: String? = null
)

data class SeriesItem(
    @SerializedName("series_id")
    val seriesId: Int = 0,
    @SerializedName("name")
    val name: String = "",
    @SerializedName("cover")
    val cover: String? = null,
    @SerializedName("category_id")
    val categoryId: String? = null,
    @SerializedName("plot")
    val plot: String? = null,
    @SerializedName("rating")
    val rating: String? = null,
    @SerializedName("last_modified")
    val lastModified: String? = null
)

data class SeriesInfoResponse(
    @SerializedName("info")
    val info: SeriesInfoMeta? = null,
    @SerializedName("episodes")
    val episodes: Map<String, List<EpisodeItem>>? = null
)

data class SeriesInfoMeta(
    @SerializedName("name")
    val name: String? = null,
    @SerializedName("cover")
    val cover: String? = null,
    @SerializedName("plot")
    val plot: String? = null,
    @SerializedName("genre")
    val genre: String? = null
)

data class EpisodeItem(
    @SerializedName("id")
    val id: String = "",
    @SerializedName("episode_num")
    val episodeNum: Int = 0,
    @SerializedName("title")
    val title: String = "",
    @SerializedName("container_extension")
    val containerExtension: String? = "mp4",
    @SerializedName("season")
    val season: Int = 1
)
