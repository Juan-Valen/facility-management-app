package fi.metropolia.facilitymanagement.data.repository

actual fun createRemoteRepository(): WeCleanRepository = RemoteRepository()

actual fun createRemoteChatRepository(): ChatRepository = RemoteChatRepository()
