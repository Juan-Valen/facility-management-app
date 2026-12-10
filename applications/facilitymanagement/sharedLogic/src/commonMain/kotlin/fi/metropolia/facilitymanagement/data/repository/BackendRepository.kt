package fi.metropolia.facilitymanagement.data.repository

import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.remote.NewProductRequest
import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest

/**
 * The app's data source when a server is used: every call goes to the WeClean server
 * (areas, products, cart & orders, audits, shifts, key sets and checkouts are all in the database).
 * No demo data: if the server is down, calls fail with [SERVER_DOWN]; HTTP errors become a [ServerError]
 * with the server's own message ("only 3 in stock").
 */
class BackendRepository(private val server: WeCleanRepository) : WeCleanRepository {

    override suspend fun isReachable(): Boolean = server.isReachable()

    private suspend fun <T> Result<T>.explained(): Result<T> {
        val e = exceptionOrNull() ?: return this
        ServerError.from(e)?.let { return Result.failure(it) }
        return if (!server.isReachable()) Result.failure(IllegalStateException(SERVER_DOWN)) else this
    }

    override suspend fun getMe() = server.getMe().explained()
    override suspend fun getUsers() = server.getUsers().explained()
    override suspend fun setUserRole(userId: String, role: String) = server.setUserRole(userId, role).explained()
    override suspend fun getRoleChanges() = server.getRoleChanges().explained()

    override suspend fun getShifts(from: String, to: String) = server.getShifts(from, to).explained()
    override suspend fun createShift(request: NewShiftRequest) = server.createShift(request).explained()
    override suspend fun updateShift(id: String, request: NewShiftRequest) = server.updateShift(id, request).explained()
    override suspend fun clockShift(id: String, out: Boolean) = server.clockShift(id, out).explained()
    override suspend fun deleteShift(id: String) = server.deleteShift(id).explained()

    override suspend fun searchProducts(query: String, status: StockStatus?) = server.searchProducts(query, status).explained()
    override suspend fun findProductByBarcode(barcode: String) = server.findProductByBarcode(barcode).explained()
    override suspend fun createProduct(request: NewProductRequest) = server.createProduct(request).explained()

    override suspend fun getCart() = server.getCart().explained()
    override suspend fun addToCart(productId: String, quantity: Int) = server.addToCart(productId, quantity).explained()
    override suspend fun setCartQuantity(productId: String, quantity: Int) = server.setCartQuantity(productId, quantity).explained()
    override suspend fun removeFromCart(productId: String) = server.removeFromCart(productId).explained()
    override suspend fun clearCart() = server.clearCart().explained()
    override suspend fun checkout(clientId: String?) = server.checkout(clientId).explained()
    override suspend fun getOrders() = server.getOrders().explained()
    override suspend fun getPendingOrders() = server.getPendingOrders().explained()
    override suspend fun getLowStock() = server.getLowStock().explained()
    override suspend fun getDashboard() = server.getDashboard().explained()
    override suspend fun setMinStock(productId: String, minStock: Int) = server.setMinStock(productId, minStock).explained()
    override suspend fun receiveRestock(items: Map<String, Int>) = server.receiveRestock(items).explained()
    override suspend fun approveOrder(id: String) = server.approveOrder(id).explained()
    override suspend fun rejectOrder(id: String) = server.rejectOrder(id).explained()

    override suspend fun getAreas() = server.getAreas().explained()
    override suspend fun getAreaStats() = server.getAreaStats().explained()
    override suspend fun logAudit(areaId: String, note: String?) = server.logAudit(areaId, note).explained()
    override suspend fun verifyKeyRing(keyRingId: String, nfcTag: String?) = server.verifyKeyRing(keyRingId, nfcTag).explained()

    override suspend fun registerDevice(token: String, platform: String) = server.registerDevice(token, platform).explained()
    override suspend fun unregisterDevice(token: String) = server.unregisterDevice(token).explained()
    override suspend fun getNotifications(after: String?) = server.getNotifications(after).explained()
    override suspend fun markNotificationsRead(upTo: String) = server.markNotificationsRead(upTo).explained()

    override suspend fun getChecklist(areaId: String, date: String?) = server.getChecklist(areaId, date).explained()
    override suspend fun addAreaTask(areaId: String, title: String) = server.addAreaTask(areaId, title).explained()
    override suspend fun removeAreaTask(taskId: String) = server.removeAreaTask(taskId).explained()
    override suspend fun editAreaTask(taskId: String, title: String?, move: String?) = server.editAreaTask(taskId, title, move).explained()
    override suspend fun assignTask(taskId: String, userId: String?) = server.assignTask(taskId, userId).explained()
    override suspend fun tickTask(taskId: String, date: String, note: String?, photoId: String?) =
        server.tickTask(taskId, date, note, photoId).explained()
    override suspend fun untickTask(taskId: String, date: String) = server.untickTask(taskId, date).explained()
    override suspend fun uploadTaskPhoto(jpeg: ByteArray) = server.uploadTaskPhoto(jpeg).explained()
    override suspend fun downloadTaskPhoto(photoId: String) = server.downloadTaskPhoto(photoId).explained()
    override suspend fun getReports(areaId: String) = server.getReports(areaId).explained()
    override suspend fun createReport(areaId: String, description: String, photoId: String?) = server.createReport(areaId, description, photoId).explained()
    override suspend fun resolveReport(id: String) = server.resolveReport(id).explained()

    override suspend fun getKeys() = server.getKeys().explained()
    override suspend fun checkoutKey(keyId: String, clientId: String?) = server.checkoutKey(keyId, clientId).explained()
    override suspend fun returnKey(keyId: String) = server.returnKey(keyId).explained()
    override suspend fun getKeyHistory(keyId: String) = server.getKeyHistory(keyId).explained()
    override suspend fun findKeyByTag(uid: String) = server.findKeyByTag(uid).explained()
    override suspend fun registerKeyTag(keyId: String, uid: String) = server.registerKeyTag(keyId, uid).explained()
}

/** An HTTP error from a running server: [status] code and the server's message, e.g. 409 "only 3 in stock". */
class ServerError(val status: Int, message: String) : Exception(message) {
    companion object {
        private val statusPattern = Regex("""(?:invalid: |HTTP )(\d{3})\b""")
        private val messagePattern = Regex(""""message"\s*:\s*"((?:[^"\\]|\\.)*)"""")

        /** Reads Ktor (ClientRequestException) and Retrofit (ApiHttpException) error texts; null if [e] isn't an HTTP error. */
        fun from(e: Throwable): ServerError? {
            if (e is ServerError) return e
            val text = e.message ?: return null
            val status = statusPattern.find(text)?.groupValues?.get(1)?.toInt() ?: return null
            val message = messagePattern.find(text)?.groupValues?.get(1)?.replace("\\\"", "\"")?.replaceFirstChar { it.uppercase() }
            return ServerError(status, message ?: "Request failed ($status)")
        }
    }
}

const val SERVER_DOWN = "Can't reach the WeClean server. Check that it is running."
