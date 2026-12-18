package com.henriquesebastiao.downtify.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing

/**
 * The small "E" next to the title of a song the server tags explicit, as the web app and every
 * music app draw it. [contentDescription] is what TalkBack reads ("Explicit"); the letter itself is
 * not read. [large] fits a headline (Now Playing) instead of a list row's title. Its colors default
 * to the muted text color under the surface's; on a colored surface (the cover's scheme) pass that
 * surface's pair.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExplicitBadge(
    contentDescription: String,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.surface,
) {
    val size = if (large) 20.dp else 16.dp
    val base = MaterialTheme.typography.labelSmallEmphasized
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clearAndSetSemantics {
                this.contentDescription = contentDescription
                role = Role.Image
            }
            .sizeIn(minWidth = size, minHeight = size, maxHeight = size)
            .background(color, RoundedCornerShape(if (large) 5.dp else 4.dp))
            .padding(horizontal = 3.dp),
    ) {
        Text(
            "E",
            color = contentColor,
            style = base.copy(
                fontSize = if (large) 13.sp else 10.sp,
                lineHeight = if (large) 13.sp else 10.sp,
                letterSpacing = 0.sp,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
            maxLines = 1,
        )
    }
}

@PhonePreviews
@Composable
private fun ExplicitBadgePreview() {
    DowntifyTheme {
        Surface {
            Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bad Words", style = MaterialTheme.typography.titleMedium)
                    ExplicitBadge("Explicit", Modifier.padding(start = Spacing.sm))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bad Words", style = MaterialTheme.typography.headlineMedium)
                    ExplicitBadge("Explicit", Modifier.padding(start = Spacing.sm), large = true)
                }
            }
        }
    }
}
