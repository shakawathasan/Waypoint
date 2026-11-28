package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class PhotonResponse(
    val features: List<PhotonFeature> = emptyList()
)

@JsonClass(generateAdapter = true)
data class PhotonFeature(
    val geometry: PhotonGeometry = PhotonGeometry(),
    val properties: PhotonProperties = PhotonProperties()
)

@JsonClass(generateAdapter = true)
data class PhotonGeometry(
    val coordinates: List<Double> = emptyList() // [lon, lat]
)

@JsonClass(generateAdapter = true)
data class PhotonProperties(
    val name: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val county: String? = null,
    val postcode: String? = null,
    val osm_value: String? = null,
    val extent: List<Double>? = null // [minLon, maxLat, maxLon, minLat]
)

data class PlaceSearchResult(
    val title: String,
    val subtitle: String,
    val centerLat: Double,
    val centerLng: Double,
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double
)

interface PhotonApiService {
    @GET("api/")
    suspend fun searchPlaces(
        @Query("q") query: String,
        @Query("limit") limit: Int = 10,
        @Query("lang") lang: String = "en"
    ): PhotonResponse
}

class GeocodingRepository {
    private val service: PhotonApiService by lazy {
        val client = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", "WaypointAndroidApp/1.0")
                    .build()
                chain.proceed(req)
            }
            .build()

        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        Retrofit.Builder()
            .baseUrl("https://photon.komoot.io/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(PhotonApiService::class.java)
    }

    suspend fun searchPlaces(query: String): Result<List<PlaceSearchResult>> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return Result.success(emptyList())
        return try {
            val response = service.searchPlaces(trimmed)
            val results = response.features.mapNotNull { feature ->
                val coords = feature.geometry.coordinates
                if (coords.size < 2) return@mapNotNull null
                val lon = coords[0]
                val lat = coords[1]
                val props = feature.properties
                val title = props.name ?: props.city ?: props.county ?: trimmed
                val subtitleParts = listOfNotNull(props.city, props.state, props.country)
                    .distinct()
                    .filter { it != title }
                val extent = props.extent
                val west: Double
                val north: Double
                val east: Double
                val south: Double
                if (extent != null && extent.size == 4) {
                    west = extent[0].coerceIn(-179.9, 179.9)
                    north = extent[1].coerceIn(-85.0, 85.0)
                    east = extent[2].coerceIn(-179.9, 179.9)
                    south = extent[3].coerceIn(-85.0, 85.0)
                } else {
                    // Default ~8km bounding box around center
                    val delta = 0.04
                    north = (lat + delta).coerceIn(-85.0, 85.0)
                    south = (lat - delta).coerceIn(-85.0, 85.0)
                    east = (lon + delta).coerceIn(-179.9, 179.9)
                    west = (lon - delta).coerceIn(-179.9, 179.9)
                }
                PlaceSearchResult(
                    title = title,
                    subtitle = subtitleParts.joinToString(", ").ifBlank { props.osm_value ?: "Location" },
                    centerLat = lat,
                    centerLng = lon,
                    north = maxOf(north, south),
                    south = minOf(north, south),
                    east = maxOf(east, west),
                    west = minOf(east, west)
                )
            }
            Result.success(results)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
