package vn.edu.uit.nearby.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import retrofit2.HttpException

internal data class FeedQuery(
    val text: String = "",
    val categoryId: Int? = null,
    val nearest: Boolean = false,
    val radiusKm: Int = 2,
)

internal data class FeedState(
    val items: List<ListingCard> = emptyList(),
    val nextCursor: String? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

internal sealed interface DetailState {
    data object Closed : DetailState
    data class Loading(val id: String) : DetailState
    data class Failed(val id: String, val message: String) : DetailState
    data class Loaded(val listing: ListingDetail, val seller: PublicSeller? = null) : DetailState
}

internal class ListingsViewModel : ViewModel() {
    private val api = BuildConfig.API_BASE_URL.takeIf { it.isNotBlank() }?.let { ListingsApi.connect(it) }
    private var feedRequest: Job? = null
    private var detailRequest: Job? = null

    var query by mutableStateOf(FeedQuery())
        private set

    var feed by mutableStateOf(FeedState())
        private set

    var categories by mutableStateOf(emptyList<Category>())
        private set

    var detail by mutableStateOf<DetailState>(DetailState.Closed)
        private set

    init {
        refresh()
    }

    fun updateQuery(next: FeedQuery) {
        if (query == next) return
        val typed = query.text != next.text
        query = next
        refresh(if (typed) 300 else 0)
    }

    fun refresh(delayMillis: Long = 0) {
        feedRequest?.cancel()
        feed = FeedState()
        loadFeed(query, null, delayMillis)
    }

    fun loadMore() {
        val cursor = feed.nextCursor ?: return
        if (feed.loading) return
        loadFeed(query, cursor)
    }

    private fun loadFeed(filters: FeedQuery, cursor: String?, delayMillis: Long = 0) {
        feed = feed.copy(loading = true, error = null)
        feedRequest = viewModelScope.launch {
            try {
                delay(delayMillis)
                val backend = api ?: throw IllegalStateException("Chưa cấu hình địa chỉ backend.")
                val keyword = filters.text.trim().ifEmpty { null }
                val page = if (keyword == null && filters.categoryId == null && !filters.nearest) {
                    backend.feed(range = if (filters.radiusKm == 2) "NEAR" else "MEDIUM", cursor = cursor)
                } else {
                    backend.search(
                        query = keyword,
                        category = filters.categoryId,
                        sort = if (filters.nearest) "NEAREST" else "NEWEST",
                        radius = filters.radiusKm,
                        cursor = cursor,
                    )
                }
                feed = FeedState(
                    items = (feed.items + page.items).distinctBy(ListingCard::id),
                    nextCursor = page.nextCursor.takeIf { page.hasMore },
                    loading = false,
                )
                if (categories.isEmpty()) {
                    try {
                        categories = backend.categories()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: IOException) {
                        // The listing remains usable and categories can be retried with a refresh.
                    } catch (_: HttpException) {
                        // The listing remains usable and categories can be retried with a refresh.
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                feed = feed.copy(loading = false, error = messageFor(error))
            }
        }
    }

    fun openListing(id: String) {
        detailRequest?.cancel()
        detail = DetailState.Loading(id)
        detailRequest = viewModelScope.launch {
            try {
                val backend = api ?: throw IllegalStateException("Chưa cấu hình địa chỉ backend.")
                val listing = backend.listing(id)
                detail = DetailState.Loaded(listing)
                val seller = try {
                    backend.seller(listing.seller.id)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: IOException) {
                    null
                } catch (_: HttpException) {
                    null
                }
                detail = DetailState.Loaded(listing, seller)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                detail = DetailState.Failed(id, messageFor(error))
            }
        }
    }

    fun closeListing() {
        detailRequest?.cancel()
        detail = DetailState.Closed
    }

    private fun messageFor(error: Exception): String = when {
        api == null -> "Chưa cấu hình địa chỉ backend."
        error is IOException -> "Không kết nối được Nearby. Kiểm tra backend và thử lại."
        error is HttpException && error.code() == 404 -> "Tin này không còn hiển thị."
        error is HttpException && error.code() == 429 -> "Bạn thao tác hơi nhanh. Hãy thử lại sau."
        else -> "Nearby chưa tải được dữ liệu. Hãy thử lại."
    }
}
