package app.carlauncher

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Full-screen page over Home. Opaque: at a glance, two overlapping layers are unreadable. */
@Composable
fun Sheet(title: String, onClose: () -> Unit, extra: @Composable RowScope.() -> Unit = {}, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(Night).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 64.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 32.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            Txt(title, 54, bold = true, modifier = Modifier.weight(1f))
            extra()
            Box(Modifier.size(104.dp).clip(RoundedCornerShape(28.dp)).background(Tile).tap(28, onClick = onClose), Alignment.Center) {
                Glyph(Icons.Close, stringResource(R.string.close), 48)
            }
        }
        body()
    }

@Composable
fun Drawer(apps: List<AppEntry>, onOpen: (AppEntry) -> Unit, onSettings: () -> Unit, onClose: () -> Unit) =
    Sheet(stringResource(R.string.all_apps), onClose, {
        Box {
            Pill(stringResource(R.string.settings), onClick = onSettings)
            if (Updates.waiting) Dot(Modifier.align(Alignment.TopEnd).padding(12.dp))
        }
    }) {
        Txt(stringResource(R.string.pick_hint), 32, Dim, Modifier.padding(bottom = 24.dp))
        AppGrid(apps, onOpen)
    }

@Composable
fun Picker(apps: List<AppEntry>, onPick: (AppEntry?) -> Unit, onClose: () -> Unit) =
    Sheet(stringResource(R.string.pick_app), onClose, { Pill(stringResource(R.string.reset)) { onPick(null) } }) {
        AppGrid(apps, onPick)
    }

@Composable
private fun AppGrid(apps: List<AppEntry>, onClick: (AppEntry) -> Unit) =
    LazyVerticalGrid(GridCells.Adaptive(240.dp), contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(apps, key = { it.component }) { app -> AppTile(app) { onClick(app) } }
    }
