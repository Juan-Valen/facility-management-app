package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.repository.ServiceLocator
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** One-off user messages (snackbars) shared by all screens. */
open class MessageBus {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Last message sent; handy for tests. */
    var last: String? = null
        private set

    open fun show(message: String) {
        last = message
        _messages.tryEmit(message)
    }
}

/** Manual DI: app-wide singletons. */
object AppGraph {
    val repository: WeCleanRepository get() = ServiceLocator.repository
    val messages = MessageBus()
}
