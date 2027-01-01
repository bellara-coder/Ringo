package com.example.ringo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ringo.ai.LiveTurnPhase
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.EmeraldSafe
import com.example.ui.theme.RingoBrandGradient
import com.example.ui.theme.RingoCoral
import com.example.ui.theme.RingoViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RingoOrb(
    phase: LiveTurnPhase,
    micAmplitude: Float = 0f,
    aiAmplitude: Float = 0f,
    size: Dp = 144.dp,
    contentDescription: String = "Ringo Voice Orb",
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val infinite = rememberInfiniteTransition(label = "ringoOrb")
    val idleBreath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath"
    )
    val phaseRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(5000)),
        label = "rot"
    )

    val rawEnergy = maxOf(micAmplitude * 1.4f, aiAmplitude * 1.6f).coerceIn(0f, 1f)
    val smoothEnergy by animateFloatAsState(
        targetValue = rawEnergy,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "energy"
    )

    val primaryColor by animateColorAsState(
        targetValue = when (phase) {
            LiveTurnPhase.SPEAKING -> ElectricTeal
            LiveTurnPhase.THINKING -> AmberGold
            LiveTurnPhase.ERROR -> CrimsonAlert
            LiveTurnPhase.OFFLINE -> Color(0xFF94A3B8)
            else -> RingoViolet
        },
        label = "orbPrimary"
    )
    val accentColor by animateColorAsState(
        targetValue = when (phase) {
            LiveTurnPhase.SPEAKING -> RingoViolet
            LiveTurnPhase.THINKING -> RingoCoral
            LiveTurnPhase.ERROR -> Color(0xFFFB7185)
            LiveTurnPhase.OFFLINE -> Color(0xFF64748B)
            else -> RingoCoral
        },
        label = "orbAccent"
    )

    val clickableMod = if (onClick != null) {
        Modifier
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
    } else Modifier

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .then(clickableMod)
            .semantics { this.contentDescription = contentDescription }
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseR = this.size.minDimension * 0.30f
            val pulseR = baseR * (1f + idleBreath * 0.08f + smoothEnergy * 0.32f)

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.42f), accentColor.copy(alpha = 0.14f), Color.Transparent),
                    center = center,
                    radius = this.size.minDimension * 0.50f
                ),
                radius = this.size.minDimension * 0.50f,
                center = center
            )

            // Expanding wave rings
            val ringScale = 1.18f + idleBreath * 0.12f + smoothEnergy * 0.25f
            drawCircle(
                color = accentColor.copy(alpha = 0.22f + smoothEnergy * 0.25f),
                radius = baseR * ringScale,
                center = center
            )

            // Rotating dual-hue inner core
            val rad = phaseRotation * (PI / 180.0)
            val shiftX = (cos(rad) * baseR * 0.22f).toFloat()
            val shiftY = (sin(rad) * baseR * 0.22f).toFloat()
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(primaryColor, accentColor),
                    start = Offset(center.x - pulseR + shiftX, center.y - pulseR + shiftY),
                    end = Offset(center.x + pulseR - shiftX, center.y + pulseR - shiftY)
                ),
                radius = pulseR,
                center = center
            )

            // Specular highlight
            drawCircle(
                color = Color.White.copy(alpha = 0.24f),
                radius = pulseR * 0.36f,
                center = Offset(center.x - pulseR * 0.25f, center.y - pulseR * 0.28f)
            )
        }
    }
}

@Composable
fun RingoStatusPill(
    phase: LiveTurnPhase,
    customText: String? = null,
    modifier: Modifier = Modifier
) {
    val (label, icon, bg, fg) = when (phase) {
        LiveTurnPhase.IDLE -> Quad(customText ?: "Ready", Icons.Default.GraphicEq, Color.White.copy(alpha = 0.10f), Color.White)
        LiveTurnPhase.CONNECTING -> Quad(customText ?: "Connecting...", Icons.Default.Sync, RingoViolet.copy(alpha = 0.24f), Color(0xFFD7CBFF))
        LiveTurnPhase.LISTENING -> Quad(customText ?: "Listening", Icons.Default.Hearing, EmeraldSafe.copy(alpha = 0.22f), Color(0xFF6EE7B7))
        LiveTurnPhase.THINKING -> Quad(customText ?: "Thinking...", Icons.Default.HourglassTop, AmberGold.copy(alpha = 0.22f), Color(0xFFFDE68A))
        LiveTurnPhase.SPEAKING -> Quad(customText ?: "Speaking", Icons.Default.VolumeUp, ElectricTeal.copy(alpha = 0.24f), Color(0xFF99F6E4))
        LiveTurnPhase.RECONNECTING -> Quad(customText ?: "Reconnecting...", Icons.Default.Sync, AmberGold.copy(alpha = 0.24f), Color(0xFFFDE68A))
        LiveTurnPhase.OFFLINE -> Quad(customText ?: "Offline Mode", Icons.Default.CloudOff, Color(0xFF334155), Color(0xFFE2E8F0))
        LiveTurnPhase.ERROR -> Quad(customText ?: "Error", Icons.Default.ErrorOutline, CrimsonAlert.copy(alpha = 0.25f), Color(0xFFFECDD3))
    }

    Surface(
        color = bg,
        shape = CircleShape,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(16.dp))
            Text(label, color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun RingoGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null
) {
    val haptic = LocalHapticFeedback.current
    Button(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled && !loading,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        contentPadding = PaddingValues(0.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.height(50.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .background(
                    brush = if (enabled && !loading) RingoBrandGradient
                    else Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    ),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    if (icon != null) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun RingoCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val border = if (highlighted) {
        BorderStroke(1.dp, RingoBrandGradient)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    }
    val container = if (highlighted) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    if (onClick != null) {
        Card(
            onClick = onClick,
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = container),
            border = border,
            modifier = modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    } else {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = container),
            border = border,
            modifier = modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
fun RingoEmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    RingoCard(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = CircleShape,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
                }
            }
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onAction, modifier = Modifier.height(48.dp)) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun RingoErrorBanner(
    message: String,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Retry",
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.ErrorOutline, contentDescription = "Error", tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            if (onRetry != null) {
                OutlinedButton(onClick = onRetry, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = retryLabel, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(retryLabel)
                }
            }
        }
    }
}

fun formatCountdownText(targetEpochMs: Long, nowEpochMs: Long = System.currentTimeMillis()): String {
    val diffSec = ((targetEpochMs - nowEpochMs) / 1000L).coerceAtLeast(0L)
    val days = diffSec / 86_400L
    val hours = (diffSec % 86_400L) / 3600L
    val mins = (diffSec % 3600L) / 60L
    val secs = diffSec % 60L
    return when {
        days > 0 -> "${days}d ${hours}h ${mins}m"
        hours > 0 -> String.format("%dh %02dm %02ds", hours, mins, secs)
        else -> String.format("%02dm %02ds", mins, secs)
    }
}
