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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.CartItem
import fi.metropolia.facilitymanagement.data.OrderSummary

/** Full-screen cart: review quantities, clear, place order, see recent orders. */
@Composable
internal fun CartScreen(vm: SuppliesViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsState()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val cart = state.cart

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back_to_supplies), tint = WeColors.Ink)
            }
            Text(stringResource(Res.string.cart_x, state.cartCount), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            if (!cart.isEmpty) {
                TextButton(onClick = { confirmClear = true }) { Text(stringResource(Res.string.clear), color = WeColors.RedFg) }
            }
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (cart.isEmpty) {
                item(key = "empty", contentType = "empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(Res.string.your_cart_is_empty), color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(Res.string.add_supplies_from_the_supplies_tab), color = WeColors.Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = onBack) { Text(stringResource(Res.string.browse_supplies), color = WeColors.Primary) }
                    }
                }
            }
            items(cart.items, key = { it.product.id }, contentType = { "cart-item" }) { item ->
                CartRow(
                    item = item,
                    onIncrement = { vm.increment(item.product) },
                    onDecrement = { vm.decrement(item.product) },
                    onRemove = { vm.removeFromCart(item.product) },
                )
            }
            if (state.canApprove && state.pendingOrders.isNotEmpty()) {
                item(key = "approvals-title", contentType = "label") {
                    Text(
                        stringResource(Res.string.waiting_for_your_approval_x, state.pendingOrders.size), color = WeColors.Ink, fontWeight = FontWeight.Bold,
                        fontSize = 16.sp, modifier = Modifier.padding(top = 14.dp).semantics { heading() }
                    )
                }
                items(state.pendingOrders, key = { "pending-${it.id}" }, contentType = { "pending" }) { order ->
                    ApprovalRow(order, busy = order.id in state.deciding,
                        onApprove = { vm.approveOrder(order.id) }, onReject = { vm.rejectOrder(order.id) })
                }
            }
            if (state.orders.isNotEmpty()) {
                item(key = "orders-title", contentType = "label") {
                    Text(
                        stringResource(Res.string.recent_orders), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        modifier = Modifier.padding(top = 14.dp)
                    )
                }
                items(state.orders, key = { "order-${it.id}" }, contentType = { "order" }) { OrderRow(it) }
            }
        }

        if (!cart.isEmpty) {
            CheckoutBar(
                totalQuantity = state.cartCount,
                lines = cart.items.size,
                busy = state.cartBusy,
                onCheckout = vm::checkout,
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(Res.string.clear_cart)) },
            text = { Text(stringResource(Res.string.all_x_item_s_will_be, state.cartCount)) },
            confirmButton = {
                TextButton(onClick = { vm.clearCart(); confirmClear = false }) { Text(stringResource(Res.string.clear), color = WeColors.RedFg) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(Res.string.cancel)) } }
        )
    }
}

@Composable
private fun CartRow(item: CartItem, onIncrement: () -> Unit, onDecrement: () -> Unit, onRemove: () -> Unit) {
    val p = item.product
    WeCard {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                ProductThumb(48)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp)
                    Text(stringResource(Res.string.x_x_in_stock, p.id, p.stock), color = WeColors.Muted, fontSize = 12.sp)
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(Res.string.remove_x, p.name), tint = WeColors.Muted)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.quantity >= p.stock) {
                    Text(stringResource(Res.string.max_stock_reached), color = WeColors.RedFg, fontSize = 12.sp)
                }
                Spacer(Modifier.weight(1f))
                QuantityStepper(quantity = item.quantity, max = p.stock, onDecrement = onDecrement, onIncrement = onIncrement)
            }
        }
    }
}

@Composable
private fun OrderRow(order: OrderSummary) {
    Surface(color = WeColors.Surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Receipt, contentDescription = null, tint = WeColors.Navy)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(order.id, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(stringResource(Res.string.x_item_s, order.totalQuantity), color = WeColors.Muted, fontSize = 12.sp)
            }
            when (order.status) {
                "PENDING" -> StatusChip(stringResource(Res.string.waiting_for_approval), WeColors.BlueBg, WeColors.BlueFg)
                "QUEUED" -> StatusChip(stringResource(Res.string.waiting_to_sync), WeColors.PurpleBg, WeColors.PurpleFg)
                "REJECTED" -> StatusChip(stringResource(Res.string.rejected), WeColors.RedBg, WeColors.RedFg)
                else -> StatusChip(stringResource(Res.string.approved), WeColors.GreenBg, WeColors.GreenFg)
            }
        }
    }
}

/** A cleaner's order the manager approves or rejects (rejecting returns the stock). */
@Composable
private fun ApprovalRow(order: OrderSummary, busy: Boolean, onApprove: () -> Unit, onReject: () -> Unit) {
    WeCard {
        Column(Modifier.padding(14.dp)) {
            Text("${order.id} • ${order.userName}", color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(stringResource(Res.string.x_item_s_x, order.totalQuantity, order.createdAt.take(10)), color = WeColors.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onApprove, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
                ) { Text(stringResource(Res.string.approve)) }
                OutlinedButton(onClick = onReject, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(Res.string.reject), color = WeColors.RedFg)
                }
            }
        }
    }
}

@Composable
private fun CheckoutBar(totalQuantity: Int, lines: Int, busy: Boolean, onCheckout: () -> Unit) {
    Surface(color = WeColors.Surface, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row {
                Text(stringResource(Res.string.products), color = WeColors.Muted, modifier = Modifier.weight(1f))
                Text("$lines", color = WeColors.Ink, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            Row {
                Text(stringResource(Res.string.total_items), color = WeColors.Muted, modifier = Modifier.weight(1f))
                Text("$totalQuantity", color = WeColors.Ink, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = WeColors.Border)
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onCheckout,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    else Text(stringResource(Res.string.place_order), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}
