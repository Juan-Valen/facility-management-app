package fi.metropolia.facilitymanagement.data.remote

import kotlinx.serialization.Serializable

// Request/response bodies that are not plain domain models.

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class UserDto(val id: String, val name: String, val role: String)

@Serializable
data class LoginResponse(val token: String, val user: UserDto)

/** POST cart/items — adds [quantity] to the existing quantity. */
@Serializable
data class AddToCartRequest(val productId: String, val quantity: Int = 1)

/** PUT cart/items/{productId} — sets the absolute quantity (0 removes). */
@Serializable
data class SetQuantityRequest(val quantity: Int)

@Serializable
data class MinStockRequest(val minStock: Int)

@Serializable
data class RoleRequest(val role: String)

@Serializable
data class RestockLine(val productId: String, val quantity: Int)

@Serializable
data class RestockRequest(val items: List<RestockLine>)

@Serializable
data class AuditRequest(val note: String? = null)

@Serializable
data class AuditResponse(val id: String, val areaId: String, val createdAt: String)

@Serializable
data class KeyVerifyRequest(val nfcTag: String? = null)

@Serializable
data class KeyVerifyResponse(val keyRingId: String, val verified: Boolean)

@Serializable
data class KeyCheckoutRequest(val employeeId: String)

@Serializable
data class ApiError(val message: String)

/** POST shifts (managers). Times "HH:MM". */
@Serializable
data class NewShiftRequest(
    val date: String,
    val title: String,
    val employeeId: String,
    val type: String,
    val startTime: String,
    val endTime: String,
    val areaId: String? = null,
    val notes: String = "",
    /** Create only: also plan it on the next 0–12 weeks. */
    val repeatWeeks: Int = 0,
)

/** POST tasks/{id}/done */
@Serializable
data class TickTaskRequest(val date: String? = null, val note: String? = null, val photoId: String? = null)

@Serializable
data class AddTaskRequest(val title: String)

@Serializable
data class AssignTaskRequest(val userId: String?)

/** PATCH tasks/{id} (managers): rename and/or move "up" / "down". */
@Serializable
data class EditTaskRequest(val title: String? = null, val move: String? = null)

@Serializable
data class TaskPhotoResponse(val photoId: String)

/** POST/DELETE devices — push token of this device. */
@Serializable
data class DeviceRequest(val token: String, val platform: String = "")

@Serializable
data class ReadNotificationsRequest(val upTo: String)

/** PUT keys/{id}/tag — puts an NFC tag (UID, uppercase hex) on a key set. */
@Serializable
data class RegisterTagRequest(val uid: String)

/** POST products — a scanned product that isn't in WeClean yet. */
@Serializable
data class NewProductRequest(val barcode: String, val name: String, val description: String = "", val stock: Int = 0)

/** POST chat/conversations — returns the existing 1:1 conversation or creates it. */
@Serializable
data class StartChatRequest(val participantId: String)

/** POST chat/conversations/{id}/messages. [replyToId] must be a message in the same conversation. */
@Serializable
data class SendMessageRequest(
    val text: String,
    val clientId: String,
    val replyToId: String? = null,
    /** From `POST chat/conversations/{id}/images`; [text] may then be empty (photo without caption). */
    val imageId: String? = null,
)

/** Response of `POST chat/conversations/{id}/images`. */
@Serializable
data class UploadImageResponse(val imageId: String)

/** POST areas/{id}/reports */
@Serializable
data class NewReportRequest(val description: String, val photoId: String? = null)
