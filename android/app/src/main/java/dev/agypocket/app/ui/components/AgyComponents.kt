package dev.agypocket.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.agypocket.app.data.model.ConnectionStatus
import dev.agypocket.app.ui.theme.ToneDanger
import dev.agypocket.app.ui.theme.ToneDangerContainer
import dev.agypocket.app.ui.theme.ToneSuccess
import dev.agypocket.app.ui.theme.ToneSuccessContainer
import dev.agypocket.app.ui.theme.ToneWarning
import dev.agypocket.app.ui.theme.ToneWarningContainer

@Composable
fun StatusPill(
    status: ConnectionStatus,
    modifier: Modifier = Modifier,
    labelOverride: String? = null,
    onClick: (() -> Unit)? = null
) {
    val targetContainer = when (status) {
        ConnectionStatus.CONNECTED -> ToneSuccessContainer
        ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> ToneWarningContainer
        ConnectionStatus.AUTH_ERROR, ConnectionStatus.ERROR -> ToneDangerContainer
        ConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    val targetContent = when (status) {
        ConnectionStatus.CONNECTED -> ToneSuccess
        ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> ToneWarning
        ConnectionStatus.AUTH_ERROR, ConnectionStatus.ERROR -> ToneDanger
        ConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        label = "status-container"
    )
    val contentColor by animateColorAsState(
        targetValue = targetContent,
        label = "status-content"
    )

    val displayText = labelOverride?.takeIf { it.isNotBlank() } ?: when (status) {
        ConnectionStatus.CONNECTED -> "Bağlı"
        ConnectionStatus.CONNECTING -> "Bağlanıyor"
        ConnectionStatus.RECONNECTING -> "Yeniden bağlanıyor"
        ConnectionStatus.AUTH_ERROR -> "Yetki hatası"
        ConnectionStatus.ERROR -> "Hata"
        ConnectionStatus.DISCONNECTED -> "Çevrimdışı"
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            ),
        shape = RoundedCornerShape(999.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(contentColor, CircleShape)
            )
            Text(
                text = displayText,
                color = contentColor,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MetricChip(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    monospace: Boolean = true
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            color = color,
            fontFamily = if (monospace) FontFamily.Monospace else null,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1
        )
    }
}

@Composable
fun AgySegmentedButton(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val alpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0.72f,
        label = "segment-alpha"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            Color.Transparent
        },
        label = "segment-bg"
    )

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .graphicsLayer { this.alpha = alpha }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        content = content
    )
}
