package fi.metropolia.facilitymanagement.data.offline

import fi.metropolia.facilitymanagement.data.currentTimeMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

/** Small text files for the offline cache and the outbox (Android filesDir, iOS Application Support). */
interface BlobStore {
    fun read(name: String): String?
    fun write(name: String, text: String?)
}

class InMemoryBlobStore : BlobStore {
    private val files = mutableMapOf<String, String>()
    override fun read(name: String) = files[name]
    override fun write(name: String, text: String?) {
        if (text == null) files.remove(name) else files[name] = text
    }
}

/** The platform store (in memory when the platform isn't initialised, e.g. in unit tests). */
expect fun platformBlobStore(): BlobStore

/** Client id for a queued write; the server uses it as Idempotency-Key, so a retry never acts twice. */
fun newClientId(): String = "c${currentTimeMillis().toString(36)}${Random.nextLong().toULong().toString(36)}"

/** A write made while offline, replayed in order when the server is reachable again. [id] is its client id. */
@Serializable
sealed class PendingOp {
    abstract val id: String

    /** Absolute quantity (0 removes), so replaying it is safe. */
    @Serializable @SerialName("cart")
    data class SetCartQuantity(override val id: String, val productId: String, val quantity: Int) : PendingOp()

    @Serializable @SerialName("order")
    data class PlaceOrder(override val id: String, val localOrderId: String) : PendingOp()

    @Serializable @SerialName("key_out")
    data class CheckoutKey(override val id: String, val keyId: String, val keyName: String) : PendingOp()

    @Serializable @SerialName("key_in")
    data class ReturnKey(override val id: String, val keyId: String, val keyName: String) : PendingOp()

    @Serializable @SerialName("tick")
    data class TickTask(override val id: String, val taskId: String, val date: String, val title: String) : PendingOp()

    @Serializable @SerialName("untick")
    data class UntickTask(override val id: String, val taskId: String, val date: String, val title: String) : PendingOp()

    /** For messages: "Order", "Key set 1.1 check-out", … */
    val label: String
        get() = when (this) {
            is SetCartQuantity -> "Cart change"
            is PlaceOrder -> "Order"
            is CheckoutKey -> "$keyName check-out"
            is ReturnKey -> "$keyName return"
            is TickTask -> "\"$title\" done"
            is UntickTask -> "\"$title\" undone"
        }
}

/** What one [Outbox.drain] did. [stoppedBy] is set when it stopped early (offline / server trouble). */
data class DrainResult(val sent: Int, val dropped: List<Pair<PendingOp, String>>, val stoppedBy: Throwable?)

/**
 * Persistent queue of offline writes. Keeps the order they were made in, merges writes that cancel or
 * replace each other, and replays them one by one ([drain]).
 */
class Outbox(private val store: BlobStore, private val file: String = "outbox.json") {
    private val json = Json { ignoreUnknownKeys = true }
    private val _ops = MutableStateFlow(load())
    val ops: StateFlow<List<PendingOp>> = _ops.asStateFlow()
    private val mutex = Mutex()
    /** Server errors (5xx) per op; after [MAX_ATTEMPTS] the op is dropped so the queue can't block forever. */
    private val failures = mutableMapOf<String, Int>()

    val size: Int get() = _ops.value.size
    fun isEmpty(): Boolean = _ops.value.isEmpty()

    private fun load(): List<PendingOp> =
        store.read(file)?.let { runCatching { json.decodeFromString<List<PendingOp>>(it) }.getOrNull() }.orEmpty()

    private fun save(list: List<PendingOp>) {
        _ops.value = list
        store.write(file, json.encodeToString(list))
    }

    /**
     * Queues [op]. Merges:
     * - the same client id twice → once;
     * - a cart quantity replaces an earlier one for that product (unless an order was placed in between);
     * - tick + untick of the same task and day (either order) cancel out.
     */
    fun add(op: PendingOp) {
        val list = _ops.value.toMutableList()
        if (list.any { it.id == op.id }) return
        when (op) {
            is PendingOp.SetCartQuantity -> {
                val lastOrder = list.indexOfLast { it is PendingOp.PlaceOrder }
                val earlier = list.indexOfLast { it is PendingOp.SetCartQuantity && it.productId == op.productId }
                if (earlier > lastOrder) list.removeAt(earlier)
            }
            is PendingOp.TickTask -> {
                val undo = list.indexOfLast { it is PendingOp.UntickTask && it.taskId == op.taskId && it.date == op.date }
                if (undo >= 0) { list.removeAt(undo); save(list); return }
            }
            is PendingOp.UntickTask -> {
                val tick = list.indexOfLast { it is PendingOp.TickTask && it.taskId == op.taskId && it.date == op.date }
                if (tick >= 0) { list.removeAt(tick); save(list); return }
            }
            else -> Unit
        }
        list += op
        save(list)
    }

    /**
     * Sends the queue in order. Success removes an op; a [permanent] failure (the server said no, e.g. the key
     * was taken meanwhile) drops it and reports it; anything else stops, keeping the rest for the next try.
     */
    suspend fun drain(execute: suspend (PendingOp) -> Result<Unit>, permanent: (Throwable) -> Boolean): DrainResult =
        mutex.withLock {
            var sent = 0
            val dropped = mutableListOf<Pair<PendingOp, String>>()
            while (true) {
                val op = _ops.value.firstOrNull() ?: break
                val error = execute(op).exceptionOrNull()
                when {
                    error == null -> { sent++; failures.remove(op.id); remove(op.id) }
                    permanent(error) -> { dropped += op to (error.message ?: "refused"); remove(op.id) }
                    else -> {
                        val n = (failures[op.id] ?: 0) + 1
                        failures[op.id] = n
                        if (n >= MAX_ATTEMPTS && !isConnectionError(error)) {
                            dropped += op to (error.message ?: "server error"); remove(op.id); failures.remove(op.id)
                        } else {
                            return@withLock DrainResult(sent, dropped, error)
                        }
                    }
                }
            }
            DrainResult(sent, dropped, null)
        }

    private fun remove(id: String) = save(_ops.value.filterNot { it.id == id })

    fun clear() = save(emptyList())

    companion object {
        const val MAX_ATTEMPTS = 5
    }
}

/** No connection to the server (as opposed to the server answering with an error). */
fun isConnectionError(e: Throwable): Boolean = e.message == fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
