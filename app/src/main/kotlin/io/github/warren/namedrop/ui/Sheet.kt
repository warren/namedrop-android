package io.github.warren.namedrop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.ui.theme.Ios

/** What the app's iOS-style sheets share: the card editor's, an import's review, and the swap screen's picker. */
val SheetShape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)

/** A sheet all the way up stops this far below the status bar. */
val SheetTopGap = 12.dp

/** The small bar at the top of a sheet that says it can be pulled down. */
@Composable
fun SheetGrabber() = Box(
    Modifier.padding(top = 6.dp).size(width = 36.dp, height = 5.dp)
        .background(Ios.colors.tertiaryLabel, RoundedCornerShape(50)),
)

/** Hidden or full height: no half-open stop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberIosSheetState() = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

/**
 * A sheet like iOS's: rounded top, a small grabber, and a strip of the dimmed screen above it.
 * A sheet over another sits [topGap] lower, so the one behind peeks out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosSheet(state: SheetState, onDismissRequest: () -> Unit, topGap: Dp = SheetTopGap, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = state,
        modifier = Modifier.statusBarsPadding().padding(top = topGap),
        containerColor = Ios.colors.groupedBackground,
        shape = SheetShape,
        dragHandle = { SheetGrabber() },
        content = content,
    )
}
