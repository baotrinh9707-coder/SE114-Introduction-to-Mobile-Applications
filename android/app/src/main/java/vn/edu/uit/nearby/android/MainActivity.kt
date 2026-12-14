package vn.edu.uit.nearby.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel

internal val Mint = Color(0xFFF3F8F4)
internal val Forest = Color(0xFF294722)
internal val Leaf = Color(0xFFA9C77B)
internal val Sage = Color(0xFFE6F0E7)
internal val Ink = Color(0xFF19261C)
internal val Muted = Color(0xFF526458)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Forest,
                    primaryContainer = Leaf,
                    onPrimaryContainer = Ink,
                    background = Mint,
                    onBackground = Ink,
                    surface = Color.White,
                    onSurface = Ink,
                    surfaceVariant = Sage,
                    onSurfaceVariant = Muted,
                ),
            ) {
                NearbyApp()
            }
        }
    }
}

@Composable
private fun NearbyApp(model: ListingsViewModel = viewModel()) {
    val gridState = rememberLazyGridState()
    val detail = model.detail
    BackHandler(enabled = detail != DetailState.Closed, onBack = model::closeListing)

    Box(Modifier.fillMaxSize().background(Mint).safeDrawingPadding()) {
        when (detail) {
            DetailState.Closed -> FeedScreen(
                state = model.feed,
                query = model.query,
                categories = model.categories,
                gridState = gridState,
                onQuery = model::updateQuery,
                onOpen = model::openListing,
                onRefresh = { model.refresh() },
                onMore = model::loadMore,
            )
            else -> DetailScreen(
                state = detail,
                categories = model.categories,
                onBack = model::closeListing,
                onRetry = model::openListing,
            )
        }
    }
}
