package vn.edu.uit.nearby.android

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun FeedScreen(
    state: FeedState,
    query: FeedQuery,
    categories: List<Category>,
    gridState: LazyGridState,
    onQuery: (FeedQuery) -> Unit,
    onOpen: (String) -> Unit,
    onRefresh: () -> Unit,
    onMore: () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
            FeedHeader(query, categories, onQuery)
        }
        items(state.items, key = ListingCard::id) { listing ->
            FeedCard(listing) { onOpen(listing.id) }
        }
        item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    state.loading -> LoadingPanel()
                    state.error != null -> MessagePanel(
                        state.error,
                        if (state.nextCursor != null) "Tải lại từ đầu" else "Thử lại",
                        onRefresh,
                    )
                    state.items.isEmpty() -> MessagePanel("Chưa tìm thấy tin phù hợp trong bán kính này.")
                    state.nextCursor != null -> FilledTonalButton(onClick = onMore) { Text("Tải thêm tin gần đây") }
                    else -> Text("Bạn đã xem hết tin trong khu vực", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun FeedHeader(query: FeedQuery, categories: List<Category>, onQuery: (FeedQuery) -> Unit) {
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(Modifier.size(42.dp).background(Leaf, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.LocationOn, contentDescription = null, tint = Forest)
            }
            Column(Modifier.weight(1f)) {
                Text("Nearby", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Chợ đồ cũ quanh bạn", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            Pill("Dùng thử")
        }

        OutlinedTextField(
            value = query.text,
            onValueChange = { onQuery(query.copy(text = it.take(100))) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Tìm món đồ gần bạn") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.text.isNotEmpty()) {
                    IconButton(onClick = { onQuery(query.copy(text = "")) }) {
                        Icon(Icons.Default.Close, contentDescription = "Xóa từ khóa")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            singleLine = true,
            shape = CircleShape,
        )

        Row(
            modifier = Modifier.fillMaxWidth().background(Sage, RoundedCornerShape(16.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(Icons.Default.LocationOn, contentDescription = null, tint = Forest)
            Column(Modifier.weight(1f)) {
                Text("Khu vực demo", color = Forest, fontWeight = FontWeight.SemiBold)
                Text("Tìm trong bán kính ${query.radiusKm} km", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            FilterChip(
                selected = query.radiusKm == 4,
                onClick = { onQuery(query.copy(radiusKm = if (query.radiusKm == 2) 4 else 2)) },
                label = { Text(if (query.radiusKm == 2) "Mở rộng" else "Thu hẹp") },
            )
        }

        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CategoryChip("Tất cả", query.categoryId == null) { onQuery(query.copy(categoryId = null)) }
            categories.forEach { category ->
                CategoryChip(category.name, query.categoryId == category.id) {
                    onQuery(query.copy(categoryId = category.id))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tin quanh đây", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            CategoryChip(if (query.nearest) "Gần nhất" else "Mới nhất", query.nearest) {
                onQuery(query.copy(nearest = !query.nearest))
            }
        }
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Leaf, selectedLabelColor = Ink),
    )
}

@Composable
private fun FeedCard(listing: ListingCard, onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.12f)) {
            ListingImage(listing.coverThumbnailUrl, null, Modifier.fillMaxSize())
            StatusPill(listing.status, Modifier.align(Alignment.TopStart).padding(8.dp))
            distanceText(listing.distanceMeters)?.let {
                Pill(
                    it, Modifier.align(Alignment.BottomStart).padding(8.dp),
                    background = Color(0xDB203024), contentColor = Color.White,
                )
            }
        }
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(priceText(listing.priceVnd, listing.free), fontWeight = FontWeight.Bold, color = Forest)
            Text(
                listing.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2,
            )
            Text(
                listing.localityName ?: postedText(listing.postedAt) ?: "",
                color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Pill(tierText(listing.sellerTier))
        }
    }
}
