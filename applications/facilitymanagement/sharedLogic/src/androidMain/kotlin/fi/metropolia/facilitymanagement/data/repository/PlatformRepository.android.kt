package fi.metropolia.facilitymanagement.data.repository

actual fun createRemoteRepository(): WeCleanRepository = RetrofitRepository()

actual fun createRemoteChatRepository(): ChatRepository = RetrofitChatRepository()
