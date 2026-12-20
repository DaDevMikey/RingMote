package io.github.dadevmikey.ringmote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.dadevmikey.ringmote.R

// Compose palette, geometry, and card rim adapted from OneUIDesignUpdated (see packaged license).
private val ringColors = darkColorScheme(
    primary = Color(0xFF387AFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1D3155),
    onPrimaryContainer = Color(0xFFB5D4FF),
    secondary = Color(0xFFB5D4FF),
    secondaryContainer = Color(0xFF303033),
    onSecondaryContainer = Color.White,
    background = Color(0xFF010102),
    onBackground = Color.White,
    surface = Color(0xFF17171A),
    surfaceContainer = Color(0xFF17171A),
    surfaceContainerHigh = Color(0xFF252528),
    surfaceContainerHighest = Color(0xFF303033),
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFFA3A3A7),
    outline = Color(0xFF76767C),
    outlineVariant = Color(0xFF3A3A3D),
    error = Color(0xFFFF8B8B)
)

private val ringTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = base.bodyMedium.copy(letterSpacing = 0.sp),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
    )
}

@Composable
internal fun RingUiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ringColors,
        typography = ringTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(22.dp),
            extraLarge = RoundedCornerShape(28.dp)
        )
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
    }
}

@Composable
internal fun BaseCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.02f)))
        )
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun RingScreenLayout(
    scroll: ScrollState,
    selectedPage: String,
    navigationEnabled: Boolean,
    onSelect: (String) -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    val showNavigation = navigationEnabled && WindowInsets.ime.getBottom(density) == 0
    var navigationHeight by remember { mutableIntStateOf(0) }
    val clearance = if (showNavigation) with(density) { navigationHeight.toDp() } else 0.dp
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            modifier = Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .then(if (showNavigation) Modifier else Modifier.navigationBarsPadding().imePadding())
                .verticalScroll(scroll)
                .padding(start = 20.dp, end = 20.dp, bottom = clearance + 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content
        )
        if (showNavigation) {
            RingNavigation(selectedPage, onSelect, Modifier.align(Alignment.BottomCenter)
                .onSizeChanged { navigationHeight = it.height })
        }
    }
}

private enum class RingTab(val page: String, val outline: Int, val filled: Int) {
    HOME("Home", R.drawable.ic_oui_home_outline, R.drawable.ic_oui_home),
    TRAINING("Training", R.drawable.ic_oui_tips_outline, R.drawable.ic_oui_tips),
    SETTINGS("Settings", R.drawable.ic_oui_settings_outline, R.drawable.ic_oui_settings)
}

@Composable
private fun RingNavigation(selectedPage: String, onSelect: (String) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.mandatorySystemGestures)
                .only(WindowInsetsSides.Bottom))
            .padding(start = 28.dp, end = 28.dp, top = 7.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 342.dp).fillMaxWidth(),
            shape = RoundedCornerShape(34.dp),
            color = colors.surfaceContainerHigh.copy(alpha = 0.94f),
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.035f)))
            ),
            shadowElevation = 4.dp
        ) {
            Row(
                Modifier.fillMaxWidth().padding(5.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                RingTab.entries.forEach { tab ->
                    val selected = selectedPage == tab.page
                    val tint = if (selected) colors.onSurface else colors.onSurfaceVariant
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(30.dp))
                            .background(if (selected) colors.surfaceContainerHighest else Color.Transparent)
                            .selectable(selected, role = Role.Tab) { onSelect(tab.page) }
                            .heightIn(min = 55.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                    ) {
                        Icon(painterResource(if (selected) tab.filled else tab.outline), contentDescription = null,
                            modifier = Modifier.size(24.dp), tint = tint)
                        Text(
                            tab.page,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}
