package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.StockStatus

@Composable
internal fun SuggestedOrderScreen(vm: SuggestedOrderViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsState()
    LaunchedEffect(Unit) { vm.load() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back_to_supplies), tint = WeColors.Ink)
            }
            Text(
                stringResource(Res.string.suggested_order), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            if (state.lines.isNotEmpty()) TextButton(onClick = vm::resetQuantities) { Text(stringResource(Res.string.reset), color = WeColors.Primary) }
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "intro", contentType = "label") {
                Text(
                    stringResource(Res.string.products_below_their_minimum_stock_quantities),
                    color = WeColors.Muted, fontSize = 13.sp,
                )
            }
            when {
                state.error != null && state.lines.isEmpty() -> item(key = "error", contentType = "empty") {
                    EmptyNote(state.error?.asString().orEmpty(), stringResource(Res.string.try_again), vm::load)
                }
                state.loaded && state.lines.isEmpty() -> item(key = "empty", contentType = "empty") {
                    EmptyNote(stringResource(Res.string.everything_is_above_its_minimum), null, null)
                }
            }
            items(state.lines, key = { it.product.id }, contentType = { "line" }) { line ->
                ReorderRow(
                    line = line,
                    canManage = state.canManage,
                    onIncrement = { vm.increment(line.product.id) },
                    onDecrement = { vm.decrement(line.product.id) },
                    onEditMin = { vm.editMin(line.product.id) },
                )
            }
        }

        if (state.canManage && state.lines.isNotEmpty()) {
            Surface(color = WeColors.Surface, shadowElevation = 8.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row {
                        Text(stringResource(Res.string.x_product_s, state.productCount), color = WeColors.Muted, modifier = Modifier.weight(1f))
                        Text(stringResource(Res.string.x_items, state.totalQuantity), color = WeColors.Ink, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = vm::receiveDelivery,
                        enabled = !state.receiving && state.productCount > 0,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (state.receiving) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                            else Text(stringResource(Res.string.mark_delivery_received), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }
            }
        }
    }

    state.editingMin?.let { p -> MinStockDialog(p.name, p.minStock, onSave = { vm.saveMin(p.id, it) }, onDismiss = { vm.editMin(null) }) }
}

@Composable
private fun EmptyNote(text: String, action: String?, onAction: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center)
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action, color = WeColors.Primary) }
    }
}

@Composable
private fun ReorderRow(line: ReorderLine, canManage: Boolean, onIncrement: () -> Unit, onDecrement: () -> Unit, onEditMin: () -> Unit) {
    val p = line.product
    WeCard {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(p.id, color = WeColors.Muted, fontSize = 12.sp)
                }
                if (p.status == StockStatus.OutOfStock) StatusChip(stringResource(Res.string.out_of_stock), WeColors.RedBg, WeColors.RedFg)
                else StatusChip(stringResource(Res.string.x_left, p.stock), WeColors.RedBg, WeColors.RedFg)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.minimum_x, p.minStock), color = WeColors.Muted, fontSize = 13.sp)
                    if (canManage) {
                        TextButton(onClick = onEditMin, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(Res.string.change_minimum), color = WeColors.Primary, fontSize = 13.sp)
                        }
                    }
                }
                if (canManage) {
                    // 48 dp targets; TalkBack reads "Order quantity for X: 18".
                    IconButton(onClick = onDecrement, enabled = line.quantity > 0, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Remove, contentDescription = stringResource(Res.string.order_fewer_x, p.name), tint = WeColors.Navy)
                    }
                    val quantityDescription = stringResource(Res.string.order_quantity_for_x_x, p.name, line.quantity)
                    Text(
                        "${line.quantity}", color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 4.dp).semantics { contentDescription = quantityDescription }
                    )
                    IconButton(onClick = onIncrement, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.order_more_x, p.name), tint = WeColors.Navy)
                    }
                } else {
                    Text(stringResource(Res.string.suggested_x, line.quantity), color = WeColors.Ink, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun MinStockDialog(name: String, current: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("$current") }
    val value = text.toIntOrNull()?.takeIf { it in 0..100_000 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.minimum_stock)) },
        text = {
            Column {
                Text(stringResource(Res.string.x_is_low_stock_below_this, name), color = WeColors.Muted, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter(Char::isDigit).take(6) },
                    singleLine = true,
                    isError = value == null,
                    label = { Text(stringResource(Res.string.minimum)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = { TextButton(onClick = { value?.let(onSave) }, enabled = value != null) { Text(stringResource(Res.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
