package vn.edu.uit.nearby.android

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

internal const val DEMO_LATITUDE = 10.8700
internal const val DEMO_LONGITUDE = 106.8000

internal interface ListingsApi {
    @GET("categories")
    suspend fun categories(): List<Category>

    @GET("feed")
    suspend fun feed(
        @Query("lat") latitude: Double = DEMO_LATITUDE,
        @Query("lon") longitude: Double = DEMO_LONGITUDE,
        @Query("rangeLevel") range: String = "NEAR",
        @Query("cursor") cursor: String? = null,
    ): ListingPage

    @GET("search")
    suspend fun search(
        @Query("lat") latitude: Double = DEMO_LATITUDE,
        @Query("lon") longitude: Double = DEMO_LONGITUDE,
        @Query("q") query: String? = null,
        @Query("categoryId") category: Int? = null,
        @Query("sort") sort: String = "NEWEST",
        @Query("radiusKm") radius: Int = 2,
        @Query("cursor") cursor: String? = null,
    ): ListingPage

    @GET("listings/{id}")
    suspend fun listing(
        @Path("id") id: String,
        @Query("lat") latitude: Double = DEMO_LATITUDE,
        @Query("lon") longitude: Double = DEMO_LONGITUDE,
    ): ListingDetail

    @GET("users/{id}")
    suspend fun seller(@Path("id") id: String): PublicSeller

    companion object {
        fun connect(baseUrl: String): ListingsApi =
            Retrofit.Builder()
                .baseUrl(baseUrl.trimEnd('/') + "/")
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(ListingsApi::class.java)
    }
}

internal data class Category(val id: Int, val name: String)
internal data class ListingPage(val items: List<ListingCard>, val nextCursor: String?, val hasMore: Boolean)
internal data class ListingCard(
    val id: String,
    val title: String,
    val priceVnd: Long,
    val free: Boolean,
    val status: String,
    val coverThumbnailUrl: String?,
    val distanceMeters: Long?,
    val localityName: String?,
    val postedAt: String,
    val sellerTier: String,
)

internal data class ListingDetail(
    val id: String,
    val title: String,
    val description: String?,
    val status: String,
    val categoryId: Int,
    val condition: String,
    val priceVnd: Long,
    val free: Boolean,
    val acceptOffers: Boolean,
    val meetingSpot: String?,
    val images: List<ListingPhoto>,
    val distanceMeters: Long?,
    val localityName: String?,
    val seller: SellerSummary,
    val views: Int,
    val favorites: Int,
    val postedAt: String,
)

internal data class ListingPhoto(val id: String, val largeUrl: String, val thumbnailUrl: String)
internal data class SellerSummary(val id: String, val tier: String, val score: Double?)
internal data class PublicSeller(val displayName: String, val avatarUrl: String?, val phoneVerified: Boolean)
