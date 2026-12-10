package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.NfcTag
import fi.metropolia.facilitymanagement.data.repository.ChatRepository
import fi.metropolia.facilitymanagement.data.repository.ChatServiceLocator
import fi.metropolia.facilitymanagement.data.repository.ServiceLocator
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.Permissions

/** One-off user messages (snackbars) shared by all screens. */
open class MessageBus {
    // replay = 1: a message sent before the snackbar host starts listening (e.g. a load error at
    // app start) is still shown once it subscribes.
    private val _messages = MutableSharedFlow<UiText>(replay = 1, extraBufferCapacity = 16)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    /** Last message sent; handy for tests. */
    var last: UiText? = null
        private set

    /** Resource key of the last message (tests), or its raw text. */
    val lastKey: String? get() = when (val m = last) { is UiText.Res -> m.key; is UiText.Raw -> m.text; null -> null }

    open fun show(message: UiText) {
        last = message
        _messages.tryEmit(message)
    }

    /** Text that is already final (server messages, platform errors). */
    fun show(message: String) = show(UiText.Raw(message))

    /** Called once a message is on screen, so it isn't replayed again (e.g. after rotation). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun markShown() = _messages.resetReplayCache()
}

/**
 * Links that open the app: `weclean://nfc?tag=<UID>` (the iOS Shortcuts NFC automation used while the
 * app has no NFC entitlement) runs the same flow as a real scan. Android and iOS pass the URL to [open].
 */
object DeepLinks {
    private val _nfcTags = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 4)
    val nfcTags: SharedFlow<String> = _nfcTags.asSharedFlow()

    /** true if the URL was a WeClean link and was handled. */
    fun open(url: String): Boolean {
        val tag = NfcTag.fromDeepLink(url) ?: return false
        return _nfcTags.tryEmit(tag)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun consumed() = _nfcTags.resetReplayCache()
}

/**
 * The signed-in user's role and permissions from `GET me`. Until it has loaded (or if it fails) the app
 * acts as a cleaner: nothing manager-only shows. The server checks the role on every call anyway.
 */
class UserSession {
    private val _me = MutableStateFlow<Me?>(null)
    val me: StateFlow<Me?> = _me.asStateFlow()
    private val _permissions = MutableStateFlow(Permissions.Cleaner)
    val permissions: StateFlow<Permissions> = _permissions.asStateFlow()

    fun set(me: Me?) {
        _me.value = me
        _permissions.value = me?.permissions ?: Permissions.Cleaner
    }

    /** Loads the user from the server; keeps the last known role if the call fails. */
    suspend fun load(repository: WeCleanRepository): Boolean =
        repository.getMe().onSuccess { set(it) }.isSuccess
}

/** Manual DI: app-wide singletons. */
object AppGraph {
    val user = UserSession()
    val notifications by lazy { NotificationCenter() }
    val repository: WeCleanRepository get() = ServiceLocator.repository
    val chatRepository: ChatRepository get() = ChatServiceLocator.repository
    val messages = MessageBus()
    /** Offline state and queued writes; null with demo data (nothing to sync). */
    val connectivity: fi.metropolia.facilitymanagement.data.offline.Connectivity?
        get() = repository as? fi.metropolia.facilitymanagement.data.offline.Connectivity
}
