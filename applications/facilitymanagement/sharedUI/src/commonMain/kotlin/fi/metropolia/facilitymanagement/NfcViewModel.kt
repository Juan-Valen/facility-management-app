package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.NfcTag
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
import fi.metropolia.facilitymanagement.data.repository.ServerError
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the NFC screen shows in its main card. */
sealed interface NfcStatus {
    /** Big "Tap key ring" prompt. */
    data object Ready : NfcStatus
    /** The reader is on; waiting for a tag. */
    data object Scanning : NfcStatus
    /** A tag was read; asking the server which key set it is on. */
    data class Looking(val uid: String) : NfcStatus
    /** The tag belongs to [key]. [verified] is the result of "Verify" (null = not checked yet). */
    data class Found(val uid: String, val key: KeyItem, val verified: Boolean? = null) : NfcStatus
    /** No key set has this tag (managers can register it). */
    data class UnknownTag(val uid: String) : NfcStatus
    data class Problem(val message: UiText, val kind: NfcProblem) : NfcStatus
}

enum class NfcProblem { NoNfc, NfcOff, NotAllowed, ServerDown, Failed }

enum class NfcMode { Scan, Register }

@Immutable
data class NfcUiState(
    val status: NfcStatus = NfcStatus.Ready,
    val mode: NfcMode = NfcMode.Scan,
    /** Register mode: the key set the next scanned tag is put on. */
    val registerKeyId: String? = null,
    /** Key sets to pick from when registering a tag. */
    val keys: List<KeyItem> = emptyList(),
    val keyQuery: String = "",
    val manualUid: String = "",
    /** A check out / return / verify / register call is running. */
    val busy: Boolean = false,
    /** Only managers register tags (from the role's permissions). */
    val canRegister: Boolean = false,
) {
    val registerKey: KeyItem? get() = keys.firstOrNull { it.id == registerKeyId }
    val visibleKeys: List<KeyItem>
        get() {
            val q = keyQuery.trim()
            return if (q.isEmpty()) keys else keys.filter { it.name.contains(q, true) || it.area.contains(q, true) || it.tag.contains(q, true) }
        }
    val manualUidValid: Boolean get() = NfcTag.normalize(manualUid) != null
}

/**
 * NFC key ring flow: scan (or type) a tag → look up the key set → check out / return / verify.
 * Managers can also "scan to register" a tag on a key set. The platform reader is driven by the
 * screen (rememberNfcScanner); it reports back through [onTagScanned] and [onScanProblem].
 */
class NfcViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    permissions: StateFlow<Permissions> = AppGraph.user.permissions,
) : ViewModel() {

    private val _uiState = MutableStateFlow(NfcUiState(canRegister = permissions.value.registerTags))
    val uiState: StateFlow<NfcUiState> = _uiState.asStateFlow()
    private var lookup: Job? = null

    init {
        viewModelScope.launch { permissions.collect { setCanRegister(it.registerTags) } }
    }

    fun setCanRegister(allowed: Boolean) = _uiState.update {
        it.copy(canRegister = allowed, mode = if (allowed) it.mode else NfcMode.Scan)
    }

    fun setMode(mode: NfcMode) {
        if (mode == NfcMode.Register && !_uiState.value.canRegister) return
        lookup?.cancel()
        _uiState.update { it.copy(mode = mode, status = NfcStatus.Ready, busy = false) }
        if (mode == NfcMode.Register && _uiState.value.keys.isEmpty()) loadKeys()
    }

    fun onKeyQueryChange(query: String) = _uiState.update { it.copy(keyQuery = query) }
    fun selectKeyToRegister(keyId: String) = _uiState.update { it.copy(registerKeyId = keyId, status = NfcStatus.Ready) }
    fun clearKeyToRegister() = _uiState.update { it.copy(registerKeyId = null, status = NfcStatus.Ready) }
    fun onManualUidChange(value: String) = _uiState.update { it.copy(manualUid = value.take(40)) }

    private fun loadKeys() {
        viewModelScope.launch {
            repository.getKeys()
                .onSuccess { list -> _uiState.update { it.copy(keys = list) } }
                .onFailure { e -> _uiState.update { it.copy(status = problemFor(e)) } }
        }
    }

    /** The screen switched the reader on. */
    fun onScanStarted() {
        lookup?.cancel()
        _uiState.update { it.copy(status = NfcStatus.Scanning) }
    }

    fun cancelScan() {
        if (_uiState.value.status == NfcStatus.Scanning) _uiState.update { it.copy(status = NfcStatus.Ready) }
    }

    /** A tag from the platform reader. Ignored unless a scan is running (e.g. a late read after Cancel). */
    fun onTagScanned(uid: String) {
        if (_uiState.value.status != NfcStatus.Scanning) return
        handleTag(uid)
    }

    /** A tag from the deep link (iOS Shortcuts automation): same flow as a real scan. */
    fun onTagFromLink(uid: String) {
        _uiState.update { it.copy(mode = NfcMode.Scan) }
        handleTag(uid)
    }

    /** Manual entry for demos and devices without NFC. */
    fun lookUpManual() {
        val uid = NfcTag.normalize(_uiState.value.manualUid) ?: return
        handleTag(uid)
    }

    fun onScanProblem(message: String) {
        val kind = when (message) {
            NFC_UNAVAILABLE -> NfcProblem.NoNfc
            NFC_DISABLED -> NfcProblem.NfcOff
            NFC_NOT_ALLOWED -> NfcProblem.NotAllowed
            else -> NfcProblem.Failed
        }
        // The platform scanners report these constants; show them in the user's language.
        val shown = when (message) {
            NFC_UNAVAILABLE -> text(Res.string.nfc_unavailable)
            NFC_DISABLED -> text(Res.string.nfc_disabled)
            NFC_NOT_ALLOWED -> text(Res.string.nfc_not_allowed)
            NFC_READ_FAILED -> text(Res.string.nfc_read_failed)
            else -> UiText.Raw(message)
        }
        _uiState.update { it.copy(status = NfcStatus.Problem(shown, kind)) }
    }

    fun reset() {
        lookup?.cancel()
        _uiState.update { it.copy(status = NfcStatus.Ready, busy = false) }
    }

    private fun handleTag(rawUid: String) {
        val uid = NfcTag.normalize(rawUid) ?: return onScanProblem(NFC_READ_FAILED)
        val state = _uiState.value
        if (state.mode == NfcMode.Register && state.canRegister && state.registerKeyId != null) {
            register(state.registerKeyId, uid)
            return
        }
        lookup?.cancel()
        _uiState.update { it.copy(status = NfcStatus.Looking(uid)) }
        lookup = viewModelScope.launch {
            repository.findKeyByTag(uid)
                .onSuccess { key ->
                    _uiState.update { it.copy(status = if (key == null) NfcStatus.UnknownTag(uid) else NfcStatus.Found(uid, key)) }
                }
                .onFailure { e -> _uiState.update { it.copy(status = problemFor(e)) } }
        }
    }

    /** Unknown tag → manager picks a key set for it. */
    fun registerUnknownTagTo(keyId: String) {
        val status = _uiState.value.status as? NfcStatus.UnknownTag ?: return
        if (!_uiState.value.canRegister) return
        register(keyId, status.uid)
    }

    fun startRegisterForUnknownTag() {
        if (!_uiState.value.canRegister) return
        if (_uiState.value.keys.isEmpty()) loadKeys()
    }

    private fun register(keyId: String, uid: String) {
        if (!NfcTag.isUid(uid)) {
            _uiState.update { it.copy(status = NfcStatus.Problem(text(Res.string.that_isn_t_an_nfc_tag), NfcProblem.Failed)) }
            return
        }
        _uiState.update { it.copy(busy = true, status = NfcStatus.Looking(uid)) }
        viewModelScope.launch {
            repository.registerKeyTag(keyId, uid)
                .onSuccess { key ->
                    _uiState.update { s ->
                        s.copy(
                            status = NfcStatus.Found(uid, key),
                            keys = s.keys.map { if (it.id == key.id) key else it },
                            mode = NfcMode.Scan,
                            registerKeyId = null,
                        )
                    }
                    messages.show(text(Res.string.tag_registered_to_x, key.name))
                }
                .onFailure { e ->
                    val text = e.message.orEmpty()
                    _uiState.update {
                        it.copy(status = if ((e as? ServerError)?.status == 409 || "409" in text) NfcStatus.Problem(text(Res.string.this_tag_is_already_on_another), NfcProblem.Failed) else problemFor(e))
                    }
                }
            _uiState.update { it.copy(busy = false) }
        }
    }

    fun checkOut() = keyAction({ text(Res.string.checked_out_x, it) }) { repository.checkoutKey(it.id) }
    fun returnKey() = keyAction({ text(Res.string.returned_x, it) }) { repository.returnKey(it.id) }

    /** Confirms the scanned tag is the one registered on this key set and that the ring isn't out. */
    fun verify() {
        val found = _uiState.value.status as? NfcStatus.Found ?: return
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            repository.verifyKeyRing(found.key.id, found.uid)
                .onSuccess { r -> updateFound { it.copy(verified = r.verified) } }
                // Key sets that aren't shown in an area can't be verified by the server: the tag match is the check.
                .onFailure { updateFound { it.copy(verified = NfcTag.normalize(it.key.tag) == it.uid && it.key.checkedOutBy == null) } }
            _uiState.update { it.copy(busy = false) }
        }
    }

    private fun updateFound(change: (NfcStatus.Found) -> NfcStatus.Found) =
        _uiState.update { s -> (s.status as? NfcStatus.Found)?.let { s.copy(status = change(it)) } ?: s }

    private fun keyAction(done: (String) -> UiText, call: suspend (KeyItem) -> Result<KeyItem>) {
        val found = _uiState.value.status as? NfcStatus.Found ?: return
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            call(found.key)
                .onSuccess { key ->
                    updateFound { it.copy(key = key, verified = null) }
                    messages.show(done(key.name))
                }
                .onFailure { e -> messages.show(e.messageOr(text(Res.string.action_failed))) }
            _uiState.update { it.copy(busy = false) }
        }
    }

    private fun problemFor(e: Throwable): NfcStatus.Problem =
        if (e.message == SERVER_DOWN) NfcStatus.Problem(text(Res.string.server_down), NfcProblem.ServerDown)
        else NfcStatus.Problem(text(Res.string.couldn_t_look_up_the_tag), NfcProblem.Failed)
}
