package com.harmonichq.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The panel that slides up over a screen, as Bolus and Log carbs use it.
 *
 * A tap on the dimmed screen behind it does nothing. Swiping it down or Back closes it,
 * and so does the "Close" accessibility action, so closing never needs a gesture alone.
 * Put it last in a [Box] that fills the screen. [title] names the job.
 */
@Composable
fun BoxScope.HarmonicPanel(
    visible: Boolean,
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onClose)
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(HarmonicColors.Scrim)
                // Swallows taps, so the screen behind cannot be used and the panel stays open.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        )
    }
    AnimatedVisibility(
        visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
    ) {
        val drag = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, drag.value.roundToInt()) }
                .shadow(30.dp, shape)
                .background(HarmonicColors.Surface, shape)
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta -> scope.launch { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) } },
                    onDragStopped = { velocity ->
                        if (drag.value > 120f || velocity > 1500f) onClose() else drag.animateTo(0f)
                    },
                )
                .semantics { customActions = listOf(CustomAccessibilityAction("Close") { onClose(); true }) }
                .navigationBarsPadding(),
        ) {
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .background(HarmonicColors.Handle, RoundedCornerShape(2.dp))
                    .align(Alignment.CenterHorizontally),
            )
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                Box(Modifier.height(32.dp), contentAlignment = Alignment.CenterStart) {
                    Text(title, style = HarmonicType.PanelTitle)
                }
                content()
            }
        }
    }
}
