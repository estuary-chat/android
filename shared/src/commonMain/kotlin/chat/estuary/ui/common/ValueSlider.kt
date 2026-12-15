package chat.estuary.ui.common

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * A slider over [valueRange] (in [steps] steps between its ends, 0 for any value), showing the
 * caller's [value]: Material's slider with its [SliderState] kept here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ValueSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
) {
    val state = remember(steps, valueRange) { SliderState(value = value, steps = steps, trackRange = valueRange) }
    // The caller's value, also when it changes on its own (before the slider reads it).
    if (state.value != value) state.value = value
    Slider(
        state = state,
        onValueChange = { moved ->
            state.value = moved
            onValueChange(moved)
        },
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
    )
}
