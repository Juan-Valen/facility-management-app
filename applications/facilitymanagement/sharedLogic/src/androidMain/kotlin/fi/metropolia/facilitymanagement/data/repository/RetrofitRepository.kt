package fi.metropolia.facilitymanagement.data.repository

import fi.metropolia.facilitymanagement.data.Barcodes
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.remote.RegisterTagRequest
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.remote.AddToCartRequest
import fi.metropolia.facilitymanagement.data.remote.AuditRequest
import fi.metropolia.facilitymanagement.data.remote.KeyCheckoutRequest
import fi.metropolia.facilitymanagement.data.remote.KeyVerifyRequest
import fi.metropolia.facilitymanagement.data.remote.LoginRequest
import fi.metropolia.facilitymanagement.data.remote.LoginResponse
import fi.metropolia.facilitymanagement.data.remote.NewProductRequest
import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest
import fi.metropolia.facilitymanagement.data.remote.DeviceRequest
import fi.metropolia.facilitymanagement.data.remote.ReadNotificationsRequest
import fi.metropolia.facilitymanagement.data.remote.AddTaskRequest
import fi.metropolia.facilitymanagement.data.remote.TickTaskRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.SetQuantityRequest
import fi.metropolia.facilitymanagement.data.remote.retrofit.RetrofitClient
import fi.metropolia.facilitymanagement.data.remote.retrofit.WeCleanService
import android.util.Log
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import kotlin.coroutines.cancellation.CancellationException

/** Android backend repository: Retrofit + OkHttp + kotlinx.serialization. */
class RetrofitRepository(private val service: WeCleanService = RetrofitClient.create()) : WeCleanRepository {

    /** Legacy email/password login (MSAL sign-in sets [Session] directly). */
    suspend fun login(email: String, password: String): Result<LoginResponse> = call {
        service.login(LoginRequest(email, password)).also {
            Session.clear()
            Session.token = it.token
            Session.user = it.user
        }
    }

    override suspend fun getMe() = call { service.getMe() }
    override suspend fun getUsers() = call { service.getUsers() }
    override suspend fun getRoleChanges() = call { service.getRoleChanges() }
    override suspend fun setUserRole(userId: String, role: String) = call<Unit> {
        val r = service.setUserRole(userId, fi.metropolia.facilitymanagement.data.remote.RoleRequest(role))
        if (!r.isSuccessful) throw ApiHttpException(r.code(), r.errorBody()?.string())
    }
    override suspend fun getShifts(from: String, to: String) = call { service.getShifts(from, to) }
    override suspend fun createShift(request: NewShiftRequest) = call { service.createShift(request) }
    override suspend fun updateShift(id: String, request: NewShiftRequest) = call { service.updateShift(id, request) }
    override suspend fun clockShift(id: String, out: Boolean) = call { if (out) service.clockOut(id) else service.clockIn(id) }
    override suspend fun deleteShift(id: String) = call<Unit> {
        val r = service.deleteShift(id)
        if (!r.isSuccessful) throw ApiHttpException(r.code(), r.errorBody()?.string())
    }
    override suspend fun getPendingOrders() = call { service.getPendingOrders() }
    override suspend fun getLowStock() = call { service.getLowStock() }
    override suspend fun getDashboard() = call { service.getDashboard() }
    override suspend fun setMinStock(productId: String, minStock: Int) =
        call { service.setMinStock(productId, fi.metropolia.facilitymanagement.data.remote.MinStockRequest(minStock)) }
    override suspend fun receiveRestock(items: Map<String, Int>) = call {
        service.receiveRestock(fi.metropolia.facilitymanagement.data.remote.RestockRequest(
            items.map { (id, q) -> fi.metropolia.facilitymanagement.data.remote.RestockLine(id, q) }))
    }
    override suspend fun approveOrder(id: String) = call { service.approveOrder(id) }
    override suspend fun rejectOrder(id: String) = call { service.rejectOrder(id) }

    override suspend fun searchProducts(query: String, status: StockStatus?) =
        call { service.getProducts(query.trim().ifEmpty { null }, status?.name) }
    override suspend fun findProductByBarcode(barcode: String): Result<Product?> =
        call<Product?> { service.getProductByBarcode(Barcodes.normalize(barcode)) }
            .recoverCatching { e -> if (e is ApiHttpException && e.code == 404) null else throw e }
    override suspend fun createProduct(request: NewProductRequest) = call { service.createProduct(request) }
    override suspend fun isReachable(): Boolean = try {
        val code = withTimeoutOrNull(10_000) { service.health().code() } // first call on a cold emulator is slow
        if (code !in 200..299) Log.i(TAG, "Server not reachable at ${ApiConfig.baseUrl} (${code?.let { "HTTP $it" } ?: "timeout"}), using demo data")
        code in 200..299
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.i(TAG, "Server not reachable at ${ApiConfig.baseUrl}, using demo data: $e")
        false
    }

    override suspend fun getCart() = call { service.getCart() }
    override suspend fun addToCart(productId: String, quantity: Int) =
        call { service.addToCart(AddToCartRequest(productId, quantity)) }
    override suspend fun setCartQuantity(productId: String, quantity: Int) =
        call { service.setCartQuantity(productId, SetQuantityRequest(quantity)) }
    override suspend fun removeFromCart(productId: String) = call { service.removeFromCart(productId) }
    override suspend fun clearCart() = call { service.clearCart() }
    override suspend fun checkout(clientId: String?) = call { service.checkout(clientId) }
    override suspend fun getOrders() = call { service.getOrders() }

    override suspend fun getAreas() = call { service.getAreas() }
    override suspend fun getAreaStats() = call { service.getAreaStats() }
    override suspend fun logAudit(areaId: String, note: String?) = call { service.logAudit(areaId, AuditRequest(note)) }
    override suspend fun verifyKeyRing(keyRingId: String, nfcTag: String?) =
        call { service.verifyKeyRing(keyRingId, KeyVerifyRequest(nfcTag)) }

    override suspend fun registerDevice(token: String, platform: String) = noContent { service.registerDevice(DeviceRequest(token, platform)) }
    override suspend fun unregisterDevice(token: String) = noContent { service.unregisterDevice(DeviceRequest(token)) }
    override suspend fun getNotifications(after: String?) = call { service.getNotifications(after) }
    override suspend fun markNotificationsRead(upTo: String) = noContent { service.markNotificationsRead(ReadNotificationsRequest(upTo)) }

    /** For 204 endpoints (Response<Unit>): non-2xx becomes an ApiHttpException like everywhere else. */
    private suspend fun noContent(block: suspend () -> retrofit2.Response<Unit>): Result<Unit> = call<Unit> {
        val r = block()
        if (!r.isSuccessful) throw ApiHttpException(r.code(), r.errorBody()?.string())
    }

    override suspend fun getChecklist(areaId: String, date: String?) = call { service.getChecklist(areaId, date) }
    override suspend fun assignTask(taskId: String, userId: String?) =
        call { service.assignTask(taskId, fi.metropolia.facilitymanagement.data.remote.AssignTaskRequest(userId)) }
    override suspend fun addAreaTask(areaId: String, title: String) = call { service.addAreaTask(areaId, AddTaskRequest(title)) }
    override suspend fun editAreaTask(taskId: String, title: String?, move: String?) =
        call { service.editAreaTask(taskId, fi.metropolia.facilitymanagement.data.remote.EditTaskRequest(title, move)) }
    override suspend fun removeAreaTask(taskId: String) = call<Unit> {
        val r = service.removeAreaTask(taskId)
        if (!r.isSuccessful) throw ApiHttpException(r.code(), r.errorBody()?.string())
    }
    override suspend fun tickTask(taskId: String, date: String, note: String?, photoId: String?) =
        call { service.tickTask(taskId, TickTaskRequest(date, note, photoId)) }
    override suspend fun untickTask(taskId: String, date: String) = call { service.untickTask(taskId, date) }
    override suspend fun getReports(areaId: String) = call { service.getReports(areaId) }
    override suspend fun createReport(areaId: String, description: String, photoId: String?) =
        call { service.createReport(areaId, fi.metropolia.facilitymanagement.data.remote.NewReportRequest(description, photoId)) }
    override suspend fun resolveReport(id: String) = call { service.resolveReport(id) }
    override suspend fun uploadTaskPhoto(jpeg: ByteArray) =
        call { service.uploadTaskPhoto(jpeg.toRequestBody("image/jpeg".toMediaType())).photoId }
    override suspend fun downloadTaskPhoto(photoId: String) = call { service.downloadTaskPhoto(photoId).use { it.bytes() } }

    override suspend fun getKeys() = call { service.getKeys() }
    override suspend fun checkoutKey(keyId: String, clientId: String?) =
        call { service.checkoutKey(keyId, KeyCheckoutRequest(Session.user?.id ?: error("Not logged in")), clientId) }
    override suspend fun returnKey(keyId: String) = call { service.returnKey(keyId) }
    override suspend fun getKeyHistory(keyId: String) = call { service.getKeyHistory(keyId) }
    override suspend fun findKeyByTag(uid: String): Result<KeyItem?> =
        call<KeyItem?> { service.getKeyByTag(uid) }
            .recoverCatching { e -> if (e is ApiHttpException && e.code == 404) null else throw e }
    override suspend fun registerKeyTag(keyId: String, uid: String) = call { service.registerKeyTag(keyId, RegisterTagRequest(uid)) }

    /** Wraps every call; HTTP errors keep their status code in the message (e.g. "HTTP 409"). */
    private inline fun <T> call(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        Result.failure(ApiHttpException(e.code(), e.response()?.errorBody()?.string()))
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/** Non-2xx response: [code] is the HTTP status, [body] the raw error body (e.g. {"message":"..."}). */
class ApiHttpException(val code: Int, val body: String?) : Exception("HTTP $code${body?.let { ": $it" } ?: ""}")

private const val TAG = "WeCleanApi"
