package vn.edu.uit.nearby.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.util.Locale

private val vietnamese = Locale.forLanguageTag("vi-VN")

internal fun priceText(price: Long, free: Boolean): String =
    if (free) "Miễn phí" else "${NumberFormat.getIntegerInstance(vietnamese).format(price)} ₫"

internal fun distanceText(distanceMeters: Long?): String? = distanceMeters?.let {
    if (it < 1000) "$it m" else String.format(vietnamese, "%.1f km", it / 1000.0)
}

internal fun postedText(timestamp: String): String? {
    val posted = runCatching { Instant.parse(timestamp) }.getOrNull() ?: return null
    val elapsed = Duration.between(posted, Instant.now())
    return when {
        elapsed.toMinutes() < 1 -> "Vừa đăng"
        elapsed.toHours() < 1 -> "${elapsed.toMinutes()} phút trước"
        elapsed.toDays() < 1 -> "${elapsed.toHours()} giờ trước"
        else -> "${elapsed.toDays()} ngày trước"
    }
}

internal fun conditionText(condition: String): String = when (condition) {
    "NEW" -> "Mới"
    "LIKE_NEW" -> "Như mới"
    "USED" -> "Đã qua sử dụng"
    "WORN" -> "Có dấu hiệu sử dụng"
    else -> "Chưa rõ tình trạng"
}

internal fun tierText(tier: String): String = when (tier) {
    "HIGHLY_TRUSTED" -> "Rất uy tín"
    "TRUSTED" -> "Uy tín"
    "STANDARD" -> "Thành viên"
    "CAUTION" -> "Cần lưu ý"
    else -> "Thành viên mới"
}

@Composable
internal fun ListingImage(url: String?, description: String?, modifier: Modifier = Modifier) {
    if (url.isNullOrBlank()) {
        PhotoPlaceholder(modifier)
    } else {
        SubcomposeAsyncImage(
            model = url,
            contentDescription = description,
            modifier = modifier,
            contentScale = ContentScale.Crop,
            loading = { PhotoPlaceholder(Modifier.fillMaxSize()) },
            error = { PhotoPlaceholder(Modifier.fillMaxSize()) },
        )
    }
}

@Composable
private fun PhotoPlaceholder(modifier: Modifier) {
    Box(modifier.background(Sage), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = Muted, modifier = Modifier.size(30.dp))
    }
}

@Composable
internal fun Pill(
    label: String,
    modifier: Modifier = Modifier,
    background: Color = Sage,
    contentColor: Color = Forest,
) {
    Text(
        label,
        modifier = modifier.clip(CircleShape).background(background).padding(horizontal = 8.dp, vertical = 4.dp),
        color = contentColor,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun StatusPill(status: String, modifier: Modifier = Modifier) {
    val label = when (status) {
        "ACTIVE" -> "Đang bán"
        "RESERVED" -> "Đã giữ"
        "SOLD" -> "Đã bán"
        else -> "Tạm ẩn"
    }
    val background = if (status == "RESERVED") Color(0xFFFFE0B7) else Leaf
    Pill(label, modifier, background)
}

@Composable
internal fun LoadingPanel(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
    }
}

@Composable
internal fun MessagePanel(message: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier = Modifier.padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(message, color = Muted, textAlign = TextAlign.Center)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}
