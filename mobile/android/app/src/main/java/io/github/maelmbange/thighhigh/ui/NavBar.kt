package io.github.maelmbange.thighhigh.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import kotlin.math.abs
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A tab of the bottom bar. */
data class NavItem(val icon: ImageVector, val label: String)

/**
 * The bottom bar, Material 3 style: full width, an icon over its label for
 * each tab, the tab shown in a pill of the accent color. The pill follows
 * the pages while they slide ([position], the page shown with its
 * fraction), fading from one tab to the next; a tab pops a little when picked.
 */
@Composable
fun NavBar(items: List<NavItem>, position: () -> Float, onSelect: (Int) -> Unit) {
    val selected by remember { derivedStateOf { position().roundToInt() } }
    Row(
        Modifier
            .fillMaxWidth()
            // Tinted by the cover like the top bar, down behind the system buttons.
            .background(barTint())
            .navigationBarsPadding()
            .height(80.dp),
    ) {
        items.forEachIndexed { i, item ->
            NavTab(item, i, i == selected, position, Modifier.weight(1f)) { onSelect(i) }
        }
    }
}

@Composable
private fun NavTab(item: NavItem, index: Int, selected: Boolean, position: () -> Float, modifier: Modifier, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val tint by animateColorAsState(
        if (selected) accent else TextColors.info,
        tween(250),
        label = "tab tint",
    )
    val pop = remember { Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected) {
            pop.snapTo(0.8f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium))
        }
    }
    Column(
        modifier
            .fillMaxHeight()
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .width(64.dp)
                .height(32.dp)
                .graphicsLayer {
                    // Full under the tab shown, fading as the pages slide away from it.
                    val near = (1f - abs(position() - index)).coerceIn(0f, 1f)
                    alpha = near
                    scaleX = 0.6f + 0.4f * near
                }
                .clip(appShape(16.dp))
                .background(if (Painterly.on) MaterialTheme.colorScheme.primaryContainer else accent.copy(alpha = 0.24f)),
        )
        Icon(
            item.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.offset(y = (-28).dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value },
        )
        Text(
            item.label,
            Modifier.offset(y = (-18).dp),
            color = tint,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}
