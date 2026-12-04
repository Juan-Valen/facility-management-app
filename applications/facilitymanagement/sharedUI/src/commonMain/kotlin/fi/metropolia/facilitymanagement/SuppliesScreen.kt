package fi.metropolia.facilitymanagement

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Sanitizer
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.StockStatus

@Composable
internal fun SuppliesScreen(vm: SuppliesViewModel, onOpenCart: () -> Unit, onOpenSuggestedOrder: () -> Unit = {}) {
    val state by vm.uiState.collectAsState()
    val scan = rememberBarcodeScanner(vm::onBarcodeScanned, vm::onScannerProblem)
    val filterOptions = remember {
        listOf(
            FilterOption<StockStatus>("All products", null),
            FilterOption("In stock", StockStatus.InStock),
            FilterOption("Low stock", StockStatus.LowStock),
            FilterOption("Out of stock", StockStatus.OutOfStock),
        )
    }
    val products = state.visibleProducts

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = if (state.cartCount > 0) 96.dp else 22.dp),
            verticalArrangement = ScreenSpacing
        ) {
            item(key = "search", contentType = "search") {
                SearchBar(
                    query = state.query,
                    onQueryChange = vm::onQueryChange,
                    filterOptions = filterOptions,
                    selectedFilter = state.stockFilter,
                    onFilterSelected = vm::setStockFilter,
                    placeholder = "Search name, ID or barcode",
                    trailing = {
                        IconButton(onClick = scan) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan barcode", tint = WeColors.Teal)
                        }
                    },
                )
            }
            if (state.canAddProducts && state.lowStockCount > 0 && state.scannedBarcode == null) {
                item(key = "low-stock", contentType = "low-stock") {
                    WeCard(onClick = onOpenSuggestedOrder) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.PriorityHigh, contentDescription = null, tint = WeColors.RedFg)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${state.lowStockCount} product(s) low on stock", color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text("Open the suggested order", color = WeColors.Muted, fontSize = 13.sp)
                            }
                            Text("›", color = WeColors.Muted, fontSize = 22.sp)
                        }
                    }
                }
            }
            val scanned = state.scannedProduct
            if (scanned != null) {
                item(key = "clear-scan", contentType = "label") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Scanned ${scanned.barcode}", color = WeColors.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::clearScan) { Text("Show all products", color = WeColors.Primary) }
                    }
                }
            } else if (state.query.isNotBlank() || state.stockFilter != null) {
                item(key = "count", contentType = "label") {
                    Text("${products.size} product(s) found", color = WeColors.Muted, fontSize = 13.sp)
                }
            }
            if (products.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    EmptyState(if (state.isLoading) "Loading…" else "No products found")
                }
            }
            items(products, key = { it.id }, contentType = { "product" }) { product ->
                ProductCard(
                    product = product,
                    inCart = state.inCart(product.id),
                    onDetails = { vm.showDetails(product) },
                    onAdd = { vm.addToCart(product) },
                    onIncrement = { vm.increment(product) },
                    onDecrement = { vm.decrement(product) },
                )
            }
        }

        if (state.cartCount > 0) {
            CartBar(
                count = state.cartCount,
                lines = state.cart.items.size,
                onClick = onOpenCart,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
        }
    }

    state.notFoundBarcode?.let { barcode ->
        NotFoundDialog(
            barcode = barcode,
            saving = state.savingProduct,
            onScanAgain = { vm.dismissNotFound(); scan() },
            onSearch = vm::searchInsteadOfScan,
            onCreate = if (state.canAddProducts) vm::createScannedProduct else null,
            onDismiss = vm::dismissNotFound,
        )
    }

    state.detailsProduct?.let { product ->
        AlertDialog(
            onDismissRequest = { vm.showDetails(null) },
            title = { Text(product.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${product.id} • Barcode ${product.barcode}", color = WeColors.Muted, fontSize = 12.sp)
                    Text(product.description)
                    if (product.details.isNotBlank()) Text(product.details)
                    Text("In stock: ${product.stock}", fontWeight = FontWeight.SemiBold)
                    val inCart = state.inCart(product.id)
                    if (inCart > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("In cart", modifier = Modifier.weight(1f))
                            QuantityStepper(
                                quantity = inCart,
                                max = product.stock,
                                onDecrement = { vm.decrement(product) },
                                onIncrement = { vm.increment(product) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (state.inCart(product.id) == 0) {
                    TextButton(onClick = { vm.addToCart(product) }, enabled = product.stock > 0) {
                        Text(if (product.stock > 0) "Add to Cart" else "Out of stock")
                    }
                } else {
                    TextButton(onClick = { vm.showDetails(null) }) { Text("Done") }
                }
            },
            dismissButton = { TextButton(onClick = { vm.showDetails(null) }) { Text("Close") } }
        )
    }
}

/** Sticky "View cart" bar shown while the cart has items. */
@Composable
private fun CartBar(count: Int, lines: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(14.dp),
        color = WeColors.Accent,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ShoppingCart, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(12.dp))
            Text("$count item(s) • $lines product(s)", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("View cart", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

/** Opens the platform scanner. [onProblem] gets a message to show when no code could be read. */
@Composable
internal expect fun rememberBarcodeScanner(onCode: (String) -> Unit, onProblem: (String) -> Unit): () -> Unit

internal const val CAMERA_UNAVAILABLE = "Camera isn't available. Type the barcode in the search bar."
internal const val NO_BARCODE_IN_PHOTO = "No barcode found in that photo. Try a sharper picture or type the code."
/** A scanned barcode with no product: scan again, search by name, or add it as a new product. */
@Composable
private fun NotFoundDialog(
    barcode: String,
    saving: Boolean,
    onScanAgain: () -> Unit,
    onSearch: () -> Unit,
    /** null: this role can't add products (a manager has to). */
    onCreate: ((name: String, description: String, stock: Int) -> Unit)?,
    onDismiss: () -> Unit,
) {
    var adding by rememberSaveable(barcode) { mutableStateOf(false) }
    var name by rememberSaveable(barcode) { mutableStateOf("") }
    var description by rememberSaveable(barcode) { mutableStateOf("") }
    var stockText by rememberSaveable(barcode) { mutableStateOf("0") }
    val stock = stockText.toIntOrNull()
    val valid = name.isNotBlank() && stock != null && stock >= 0

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (adding) "Add product" else "Product not found") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Barcode $barcode", color = WeColors.Muted, fontSize = 13.sp)
                if (!adding) {
                    Text(
                        if (onCreate != null) "This barcode isn't in WeClean yet. Scan again, search by name, or add it as a new product."
                        else "This barcode isn't in WeClean yet. Scan again or search by name; a manager can add new products."
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onScanAgain) { Text("Scan again") }
                        TextButton(onClick = onSearch) { Text("Search by name") }
                    }
                } else {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(50) }, singleLine = true,
                        label = { Text("Name") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = description, onValueChange = { description = it.take(250) },
                        label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = stockText, onValueChange = { stockText = it.filter(Char::isDigit).take(6) }, singleLine = true,
                        label = { Text("In stock") }, isError = stock == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (adding) {
                TextButton(onClick = { onCreate?.invoke(name, description, stock ?: 0) }, enabled = valid && !saving) {
                    Text(if (saving) "Saving…" else "Save")
                }
            } else if (onCreate != null) {
                TextButton(onClick = { adding = true }) { Text("Add product") }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (adding) adding = false else onDismiss() }, enabled = !saving) {
                Text(if (adding) "Back" else "Close")
            }
        },
    )
}

@Composable
private fun ProductCard(
    product: Product,
    inCart: Int,
    onDetails: () -> Unit,
    onAdd: () -> Unit,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    WeCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    product.id, color = WeColors.Navy, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(WeColors.SectionBlue)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
                if (inCart > 0) {
                    Spacer(Modifier.width(6.dp))
                    StatusChip("In cart: $inCart", WeColors.GreenBg, WeColors.GreenFg)
                }
                Spacer(Modifier.weight(1f))
                StockChip(product)
            }
            Spacer(Modifier.height(8.dp))
            Row {
                ProductThumb()
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(product.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(product.description, color = WeColors.Muted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = onDetails,
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = WeColors.Ink, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Product Details", color = WeColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                if (inCart > 0) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        QuantityStepper(quantity = inCart, max = product.stock, onDecrement = onDecrement, onIncrement = onIncrement)
                    }
                } else {
                    Button(
                        onClick = onAdd,
                        enabled = product.status != StockStatus.OutOfStock,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = WeColors.Primary),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Filled.AddShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (product.status == StockStatus.OutOfStock) "Unavailable" else "Add to Cart",
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProductThumb(size: Int = 56) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(WeColors.SoftBlue),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.Sanitizer, contentDescription = null, tint = WeColors.Teal, modifier = Modifier.size((size / 2).dp))
    }
}

@Composable
internal fun StockChip(product: Product) = when (product.status) {
    StockStatus.InStock -> StatusChip("In Stock (${product.stock})", WeColors.BlueBg, WeColors.BlueFg, Icons.Filled.CheckCircle)
    StockStatus.LowStock -> StatusChip("Low Stock (${product.stock})", WeColors.RedBg, WeColors.RedFg, Icons.Filled.PriorityHigh)
    StockStatus.OutOfStock -> StatusChip("Out of Stock", WeColors.NeutralChip, WeColors.Muted)
}
