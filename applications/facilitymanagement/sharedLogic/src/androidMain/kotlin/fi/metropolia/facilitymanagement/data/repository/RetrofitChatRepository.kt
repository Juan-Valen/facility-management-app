package fi.metropolia.facilitymanagement.data.repository

import fi.metropolia.facilitymanagement.data.remote.SendMessageRequest
import fi.metropolia.facilitymanagement.data.remote.StartChatRequest
import fi.metropolia.facilitymanagement.data.remote.retrofit.RetrofitClient
import fi.metropolia.facilitymanagement.data.remote.retrofit.WeCleanService
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import kotlin.coroutines.cancellation.CancellationException

/** Android chat repository on Retrofit (same endpoints as [RemoteChatRepository]). */
class RetrofitChatRepository(private val service: WeCleanService = RetrofitClient.create()) : ChatRepository {
    override suspend fun getMe() = call { service.getChatMe() }
    override suspend fun getContacts() = call { service.getChatContacts() }
    override suspend fun getConversations() = call { service.getConversations() }
    override suspend fun startConversation(participantId: String) = call { service.startConversation(StartChatRequest(participantId)) }
    override suspend fun getMessages(conversationId: String, afterMillis: Long?) = call { service.getMessages(conversationId, afterMillis) }
    override suspend fun getOlderMessages(conversationId: String, beforeMillis: Long, limit: Int) =
        call { service.getOlderMessages(conversationId, beforeMillis, limit) }
    override suspend fun sendMessage(conversationId: String, text: String, clientId: String, replyToId: String?, imageId: String?) =
        call { service.sendMessage(conversationId, SendMessageRequest(text, clientId, replyToId, imageId)) }
    override suspend fun uploadImage(conversationId: String, jpeg: ByteArray) =
        call { service.uploadImage(conversationId, jpeg.toRequestBody("image/jpeg".toMediaType())).imageId }
    override suspend fun downloadImage(conversationId: String, imageId: String) =
        call { service.downloadImage(conversationId, imageId).use { it.bytes() } }
    override suspend fun deleteMessage(conversationId: String, messageId: String) =
        call { service.deleteMessage(conversationId, messageId) }
    override suspend fun markRead(conversationId: String): Result<Unit> = call {
        val response = service.markRead(conversationId)
        if (!response.isSuccessful) throw HttpException(response)
    }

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
