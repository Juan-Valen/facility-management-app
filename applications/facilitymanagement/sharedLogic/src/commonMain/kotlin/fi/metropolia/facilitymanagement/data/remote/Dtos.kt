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

/** POST chat/conversations — returns the existing 1:1 conversation or creates it. */
@Serializable
data class StartChatRequest(val participantId: String)

/** POST chat/conversations/{id}/messages */
@Serializable
data class SendMessageRequest(val text: String, val clientId: String)
