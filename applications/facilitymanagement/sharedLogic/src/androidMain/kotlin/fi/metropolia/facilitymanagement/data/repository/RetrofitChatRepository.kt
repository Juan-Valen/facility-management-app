package fi.metropolia.facilitymanagement.data.repository

import fi.metropolia.facilitymanagement.data.remote.SendMessageRequest
import fi.metropolia.facilitymanagement.data.remote.StartChatRequest
import fi.metropolia.facilitymanagement.data.remote.retrofit.RetrofitClient
import fi.metropolia.facilitymanagement.data.remote.retrofit.WeCleanService
import retrofit2.HttpException
import kotlin.coroutines.cancellation.CancellationException

/** Android chat repository on Retrofit (same endpoints as [RemoteChatRepository]). */
class RetrofitChatRepository(private val service: WeCleanService = RetrofitClient.create()) : ChatRepository {
    override suspend fun getMe() = call { service.getChatMe() }
    override suspend fun getContacts() = call { service.getChatContacts() }
    override suspend fun getConversations() = call { service.getConversations() }
    override suspend fun startConversation(participantId: String) = call { service.startConversation(StartChatRequest(participantId)) }
    override suspend fun getMessages(conversationId: String, afterMillis: Long?) = call { service.getMessages(conversationId, afterMillis) }
    override suspend fun sendMessage(conversationId: String, text: String, clientId: String) =
        call { service.sendMessage(conversationId, SendMessageRequest(text, clientId)) }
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
