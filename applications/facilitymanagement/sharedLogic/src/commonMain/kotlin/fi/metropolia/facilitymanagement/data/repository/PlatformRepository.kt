package fi.metropolia.facilitymanagement.data.repository

/**
 * Backend repository for the current platform:
 * Android → [RetrofitRepository] (Retrofit + OkHttp), iOS → [RemoteRepository] (Ktor + Darwin).
 * Both implement the same [WeCleanRepository] contract, so the UI is unchanged.
 */
expect fun createRemoteRepository(): WeCleanRepository

/** Chat backend for the current platform (Android → Retrofit, iOS → Ktor). */
expect fun createRemoteChatRepository(): ChatRepository
