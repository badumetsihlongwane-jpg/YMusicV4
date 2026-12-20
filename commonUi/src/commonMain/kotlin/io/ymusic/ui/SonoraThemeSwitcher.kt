package io.ymusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.sonora_done
import io.ymusic.ui.resources.sonora_theme_amber
import io.ymusic.ui.resources.sonora_theme_amoled
import io.ymusic.ui.resources.sonora_theme_crimson
import io.ymusic.ui.resources.sonora_theme_light
import io.ymusic.ui.resources.sonora_theme_midnight
import io.ymusic.ui.resources.sonora_theme_obsidian
import io.ymusic.ui.resources.sonora_theme_ocean
import io.ymusic.ui.resources.sonora_theme_picker_title
import io.ymusic.ui.resources.sonora_theme_system
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal data class SonoraThemeOption(
    val themeKey: String,
    val label: StringResource,
    val surfacePreview: Color,
    val cardPreview: Color,
    val accentPreview: Color,
)

internal val SonoraThemeOptions: List<SonoraThemeOption> = listOf(
    SonoraThemeOption("dark", Res.string.sonora_theme_obsidian, Color(0xFF0B0E0C), Color(0xFF181F1A), Color(0xFFC8F36A)),
    SonoraThemeOption("midnight", Res.string.sonora_theme_midnight, Color(0xFF0A0D18), Color(0xFF171D33), Color(0xFF9E8CFF)),
    SonoraThemeOption("ocean", Res.string.sonora_theme_ocean, Color(0xFF071116), Color(0xFF11232D), Color(0xFF38D9FF)),
    SonoraThemeOption("crimson", Res.string.sonora_theme_crimson, Color(0xFF140B0E), Color(0xFF26151B), Color(0xFFFF5C77)),
    SonoraThemeOption("amber", Res.string.sonora_theme_amber, Color(0xFF120E09), Color(0xFF241C12), Color(0xFFFFB74D)),
    SonoraThemeOption("amoled", Res.string.sonora_theme_amoled, Color(0xFF000000), Color(0xFF121612), Color(0xFFC8F36A)),
    SonoraThemeOption("light", Res.string.sonora_theme_light, Color(0xFFF7F8F3), Color(0xFFFFFFFF), Color(0xFF4CAF50)),
    SonoraThemeOption("system", Res.string.sonora_theme_system, Color(0xFF202622), Color(0xFFEAECE6), Color(0xFFC8F36A)),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SonoraThemeGrid(
    currentTheme: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeKey = if (currentTheme.isBlank()) "dark" else currentTheme
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        maxItemsInEachRow = 2,
    ) {
        SonoraThemeOptions.forEach { option ->
            val selected = option.themeKey == activeKey
            val shape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (selected) DesignColors.Accent.copy(alpha = 0.14f) else DesignColors.SurfaceElevated)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) DesignColors.Accent else DesignColors.OutlineSoft.copy(alpha = 0.35f),
                        shape = shape,
                    )
                    .clickable(role = Role.RadioButton) { onSelect(option.themeKey) }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(option.surfacePreview)
                        .border(1.dp, DesignColors.OutlineSoft.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(option.accentPreview),
                    )
                }
                Text(
                    stringResource(option.label),
                    style = TextStyle(
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (selected) DesignColors.Accent else DesignColors.InkStrong,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = DesignColors.Accent,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SonoraThemePickerDialog(
    currentTheme: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ElevatedBarDialog(
        title = stringResource(Res.string.sonora_theme_picker_title),
        onDismiss = onDismiss,
        canScrollBackward = false,
        canScrollForward = false,
        buttons = {
            DialogSecondaryButton(stringResource(Res.string.sonora_done), onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SonoraThemeGrid(
                currentTheme = currentTheme,
                onSelect = onSelect,
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}
