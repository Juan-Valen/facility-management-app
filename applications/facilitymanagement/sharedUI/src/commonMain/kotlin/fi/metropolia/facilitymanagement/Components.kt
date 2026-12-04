package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun WeCleanHeader(showCart: Boolean, cartCount: Int, onRefresh: () -> Unit, onCart: () -> Unit, onSettings: () -> Unit, onDashboard: (() -> Unit)? = null) {
    Surface(color = WeColors.Surface, shadowElevation = 1.dp) {
        Row(
            // Edge-to-edge: keep the header below the status bar (clock, battery).
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(62.dp).padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(WeColors.LogoBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Business, contentDescription = stringResource(Res.string.weclean_logo), tint = WeColors.Teal, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(stringResource(Res.string.weclean), color = WeColors.Navy, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRefresh) {
                Icon(Icons.Filled.Sync, contentDescription = stringResource(Res.string.refresh), tint = WeColors.Ink)
            }
            if (showCart) {
                IconButton(onClick = onCart) {
                    BadgedBox(badge = { if (cartCount > 0) Badge { Text("$cartCount") } }) {
                        Icon(Icons.Outlined.ShoppingCart, contentDescription = stringResource(Res.string.cart), tint = WeColors.Muted)
                    }
                }
            }
            if (onDashboard != null) {
                IconButton(onClick = onDashboard) {
                    Icon(Icons.Outlined.Insights, contentDescription = stringResource(Res.string.dashboard), tint = WeColors.Ink)
                }
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(Res.string.settings), tint = WeColors.Ink)
            }
        }
    }
}

/** Option shown in the filter menu of [SearchBar]. `value == null` means "All". */
internal data class FilterOption<T>(val label: String, val value: T?)

@Composable
internal fun <T> SearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    filterOptions: List<FilterOption<T>> = emptyList(),
    selectedFilter: T? = null,
    onFilterSelected: (T?) -> Unit = {},
    placeholder: String = stringResource(Res.string.search),
    /** Extra button before the filter, e.g. the barcode scanner on Supplies. */
    trailing: (@Composable () -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    Surface(
        color = WeColors.Surface,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.height(50.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = WeColors.Muted)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(placeholder, color = WeColors.Muted, fontSize = 15.sp, maxLines = 1)
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    // Search key on the keyboard just closes it; results already update while typing.
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    textStyle = TextStyle(color = WeColors.Ink, fontSize = 15.sp),
                    cursorBrush = SolidColor(WeColors.Teal),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder }
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.clear), tint = WeColors.Muted)
                }
            }
            trailing?.invoke()
            // No filter options → no filter button (a button that does nothing is confusing).
            if (filterOptions.isEmpty() && query.isEmpty() && trailing == null) Spacer(Modifier.width(12.dp))
            if (filterOptions.isNotEmpty()) Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Filled.Tune, contentDescription = stringResource(Res.string.filter),
                        tint = if (selectedFilter != null) WeColors.Teal else WeColors.Muted
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    filterOptions.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    option.label,
                                    fontWeight = if (option.value == selectedFilter) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = { onFilterSelected(option.value); menuOpen = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatusChip(text: String, bg: Color, fg: Color, icon: ImageVector? = null, bordered: Boolean = false) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(bg)
            .then(if (bordered && !WeTheme.palette.dark) Modifier.border(1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(50)) else Modifier)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun WeCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val colors = CardDefaults.cardColors(containerColor = WeColors.Surface)
    val elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, colors = colors, elevation = elevation) { content() }
    } else {
        Card(modifier = modifier.fillMaxWidth(), shape = shape, colors = colors, elevation = elevation) { content() }
    }
}

/** − qty + control used on product cards and in the cart. */
@Composable
internal fun QuantityStepper(
    quantity: Int,
    max: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.height(48.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, WeColors.Border, RoundedCornerShape(8.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onDecrement, modifier = Modifier.size(48.dp)) {
            Icon(
                if (quantity <= 1) Icons.Outlined.Delete else Icons.Filled.Remove,
                contentDescription = if (quantity <= 1) stringResource(Res.string.remove) else stringResource(Res.string.decrease), tint = WeColors.Navy
            )
        }
        Text(
            "$quantity", color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            textAlign = TextAlign.Center, modifier = Modifier.width(32.dp)
        )
        IconButton(onClick = onIncrement, enabled = quantity < max, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.increase), tint = if (quantity < max) WeColors.Navy else WeColors.Border)
        }
    }
}

/** Shared scan card used for NFC (Keys) and barcode (Supplies). */
@Composable
internal fun ScanCard(
    icon: ImageVector,
    buttonText: String,
    onScan: () -> Unit,
    statusText: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
) {
    WeCard {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (compact) 16.dp else 23.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val outer = if (compact) 120.dp else 190.dp
            Box(Modifier.size(outer), contentAlignment = Alignment.Center) {
                Box(Modifier.size(outer).clip(CircleShape).background(WeColors.ScanRing1))
                Box(Modifier.size(outer * 0.81f).clip(CircleShape).background(WeColors.ScanRing2))
                Box(Modifier.size(outer * 0.67f).clip(CircleShape).background(WeColors.ScanRing3))
                Box(Modifier.size(outer * 0.5f).clip(CircleShape).background(WeColors.ScanDisc), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(outer * 0.24f))
                }
            }
            if (statusText != null) {
                Spacer(Modifier.height(8.dp))
                Text(statusText, color = WeColors.Muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onScan,
                enabled = enabled,
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 13.dp)
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(9.dp))
                Text(buttonText, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = WeColors.Muted, fontSize = 14.sp)
    }
}

internal val ScreenPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 22.dp)
internal val ScreenSpacing = Arrangement.spacedBy(14.dp)

