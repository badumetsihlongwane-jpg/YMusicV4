package io.ymusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.cd_search
import io.ymusic.ui.resources.section_library
import io.ymusic.ui.resources.tab_home
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SonoraBottomNavigation(
    section: AppSection,
    searchOpen: Boolean,
    onHome: () -> Unit,
    onSearch: () -> Unit,
    onLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().background(DesignColors.SurfaceElevated)) {
        HorizontalDivider(color = DesignColors.Divider)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SonoraNavigationItem(
                selected = section == AppSection.Discover,
                label = stringResource(Res.string.tab_home),
                icon = Icons.Outlined.Home,
                onClick = onHome,
                modifier = Modifier.weight(1f),
            )
            SonoraNavigationItem(
                selected = searchOpen,
                label = stringResource(Res.string.cd_search),
                icon = Icons.Outlined.Search,
                onClick = onSearch,
                modifier = Modifier.weight(1f),
            )
            SonoraNavigationItem(
                selected = section == AppSection.Library,
                label = stringResource(Res.string.section_library),
                icon = Icons.Outlined.LibraryMusic,
                onClick = onLibrary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SonoraNavigationItem(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick, role = Role.Tab)
            .semantics { this.selected = selected }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) DesignColors.Accent else DesignColors.InkSecondary,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) DesignColors.Accent.copy(alpha = 0.16f) else Color.Transparent)
                .padding(horizontal = 18.dp, vertical = 3.dp)
                .size(22.dp),
        )
        Text(
            label,
            color = if (selected) DesignColors.InkStrong else DesignColors.InkSecondary,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}
