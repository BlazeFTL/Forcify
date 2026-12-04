package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.AppState
import com.example.ui.theme.StateCached
import com.example.ui.theme.StateCachedBg
import com.example.ui.theme.StateEvading
import com.example.ui.theme.StateEvadingBg
import com.example.ui.theme.StateForeground
import com.example.ui.theme.StateForegroundBg
import com.example.ui.theme.StateFree
import com.example.ui.theme.StateFreeBg
import com.example.ui.theme.StateWorking
import com.example.ui.theme.StateWorkingBg

@Composable
fun stateColors(state: AppState): Pair<Color, Color> = when (state) {
    AppState.FOREGROUND -> StateForegroundBg to StateForeground
    AppState.WORKING_STATE -> StateWorkingBg to StateWorking
    AppState.BACKGROUND_RUNNING -> StateForegroundBg to StateForeground
    AppState.EVADING_RESTRICTIONS -> StateEvadingBg to StateEvading
    AppState.BACKGROUND_FREE -> StateFreeBg to StateFree
    AppState.CACHED -> StateCachedBg to StateCached
}

@Composable
fun AppStatusBadge(
    state: AppState,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor) = stateColors(state)

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bgColor)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (state) {
            AppState.WORKING_STATE -> Icon(
                imageVector = Icons.Default.HourglassTop,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(12.dp)
            )
            AppState.EVADING_RESTRICTIONS -> Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(12.dp)
            )
            AppState.BACKGROUND_FREE -> Icon(
                imageVector = Icons.Default.AcUnit,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(12.dp)
            )
            else -> Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(textColor)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = state.label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor
        )
    }
}
