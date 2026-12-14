package vn.edu.uit.nearby.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun DetailScreen(
    state: DetailState,
    categories: List<Category>,
    onBack: () -> Unit,
    onRetry: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại danh sách")
            }
            Text("Chi tiết tin", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        when (state) {
            DetailState.Closed -> Unit
            is DetailState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingPanel() }
            is DetailState.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MessagePanel(state.message, "Thử lại") { onRetry(state.id) }
            }
            is DetailState.Loaded -> key(state.listing.id) {
                ListingContent(state.listing, state.seller, categories.firstOrNull { it.id == state.listing.categoryId })
            }
        }
    }
}

@Composable
private fun ListingContent(listing: ListingDetail, seller: PublicSeller?, category: Category?) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "photo") {
            Gallery(listing)
        }
        item(key = "product") {
            DetailCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        priceText(listing.priceVnd, listing.free),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = Forest,
                    )
                    postedText(listing.postedAt)?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                }
                Text(listing.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (category != null) Pill(category.name)
                Pill("Tình trạng · ${conditionText(listing.condition)}")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${listing.views} lượt xem", color = Muted, style = MaterialTheme.typography.bodySmall)
                    Text("${listing.favorites} lượt lưu", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (listing.distanceMeters != null || !listing.meetingSpot.isNullOrBlank()) {
            item(key = "meeting") {
                Row(
                    modifier = Modifier.fillMaxWidth().background(Sage, RoundedCornerShape(17.dp)).padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(34.dp).background(Leaf, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.LocationOn, contentDescription = null, tint = Forest)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(listing.localityName ?: "Vị trí khu vực", fontWeight = FontWeight.Bold, color = Forest)
                        distanceText(listing.distanceMeters)?.let {
                            Text("Cách khu vực tìm kiếm khoảng $it", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        listing.meetingSpot?.takeIf { it.isNotBlank() }?.let {
                            Text("Gợi ý gặp · $it", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item(key = "description") {
            DetailCard {
                Text("Mô tả", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(listing.description?.takeIf { it.isNotBlank() } ?: "Người bán chưa thêm mô tả.", color = Muted)
                if (listing.acceptOffers) Pill("Có thể đề nghị giá")
            }
        }
        item(key = "seller") {
            DetailCard {
                Text("Người bán", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(42.dp).background(Leaf, CircleShape), contentAlignment = Alignment.Center) {
                        if (!seller?.avatarUrl.isNullOrBlank()) {
                            ListingImage(seller?.avatarUrl, null, Modifier.fillMaxSize().clip(CircleShape))
                        } else {
                            Text(seller?.displayName?.trim()?.take(1)?.uppercase().orEmpty().ifBlank { "N" }, color = Forest)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(seller?.displayName ?: "Thành viên Nearby", fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (seller?.phoneVerified == true) "Đã xác minh số điện thoại" else tierText(listing.seller.tier),
                            color = Muted, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    listing.seller.score?.let { Pill("${it.toInt()}/100") }
                }
            }
        }
    }
}

@Composable
private fun Gallery(listing: ListingDetail) {
    val photos = listing.images
    val pager = rememberPagerState { photos.size }
    Box(Modifier.fillMaxWidth().aspectRatio(1.22f).clip(RoundedCornerShape(20.dp))) {
        if (photos.isEmpty()) {
            ListingImage(null, null, Modifier.fillMaxSize())
        } else {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { photos[it].id }) { index ->
                val photo = photos[index]
                ListingImage(photo.largeUrl.ifBlank { photo.thumbnailUrl }, "Ảnh ${index + 1} của ${listing.title}", Modifier.fillMaxSize())
            }
        }
        StatusPill(listing.status, Modifier.align(Alignment.TopStart).padding(11.dp))
        if (photos.isNotEmpty()) {
            Pill(
                "${pager.currentPage + 1} / ${photos.size}", Modifier.align(Alignment.TopEnd).padding(11.dp),
                background = Color(0xDB203024), contentColor = Color.White,
            )
        }
        distanceText(listing.distanceMeters)?.let {
            Pill(
                "Gần bạn · $it", Modifier.align(Alignment.BottomStart).padding(11.dp),
                background = Color.White, contentColor = Forest,
            )
        }
    }
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(17.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) { content() }
    }
}
