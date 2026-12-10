package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.AreaTask
import fi.metropolia.facilitymanagement.data.Checklist
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.ProblemReport
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.currentLocalEpochDay
import fi.metropolia.facilitymanagement.data.offline.isConnectionError
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ChecklistUiState(
    val areaId: String? = null,
    val areaName: String = "",
    val date: String = "",
    val checklist: Checklist? = null,
    val isLoading: Boolean = false,
    /** Tasks with a tick/untick/photo call running. */
    val busyTaskIds: Set<String> = emptySet(),
    /** Managers add and remove tasks and see everyone's progress. */
    val canEdit: Boolean = false,
    val newTaskTitle: String = "",
    /** People a manager can assign tasks to. */
    val staff: List<UserSummary> = emptyList(),
    /** Photo proof being viewed (decoded by the screen). */
    val viewingPhoto: ByteArray? = null,
    /** Problems reported in this area, open ones first. */
    val reports: List<ProblemReport> = emptyList(),
    val sendingReport: Boolean = false,
    val error: UiText? = null,
) {
    val openReports: List<ProblemReport> get() = reports.filterNot { it.resolved }
    val tasks: List<AreaTask> get() = checklist?.tasks.orEmpty()
    val percent: Int get() = checklist?.percent ?: 0
    val progressText: UiText? get() = checklist?.let { text(Res.string.x_of_x_done, it.done, it.total) }
    /** Cleaners undo only their own ticks; managers any. */
    fun canUntick(task: AreaTask): Boolean = task.done && (task.mine || canEdit)
}

/**
 * The checklist of one area for today: tick tasks, add a photo proof, managers edit the list.
 * Each call returns the whole checklist from the server, which replaces the state (no drift).
 */
class ChecklistViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    permissions: StateFlow<Permissions> = AppGraph.user.permissions,
    private val todayEpochDay: () -> Long = ::currentLocalEpochDay,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChecklistUiState(canEdit = permissions.value.planShifts))
    val uiState: StateFlow<ChecklistUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch { permissions.collect { p -> _uiState.update { it.copy(canEdit = p.planShifts) } } }
    }

    fun open(areaId: String, areaName: String) {
        _uiState.update {
            ChecklistUiState(areaId = areaId, areaName = areaName, date = Dates.isoOf(todayEpochDay()), canEdit = it.canEdit, staff = it.staff)
        }
        load()
        if (_uiState.value.canEdit && _uiState.value.staff.isEmpty()) viewModelScope.launch {
            repository.getUsers().onSuccess { list -> _uiState.update { it.copy(staff = list) } }
        }
    }

    fun close() {
        loadJob?.cancel()
        _uiState.update { ChecklistUiState(canEdit = it.canEdit, staff = it.staff) }
    }

    fun refresh() = load()

    private fun load() {
        val s = _uiState.value
        val area = s.areaId ?: return
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, error = null) }
        loadJob = viewModelScope.launch {
            repository.getChecklist(area, s.date)
                .onSuccess { list -> apply(list) }
                .onFailure { e -> _uiState.update { it.copy(error = e.messageOr(text(Res.string.couldn_t_load_the_checklist))) } }
            // Reports need a connection; offline the list just stays as it was.
            repository.getReports(area).onSuccess { list -> _uiState.update { if (it.areaId == area) it.copy(reports = list) else it } }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    /** Applies a server checklist if it is still for the open area and day. */
    private fun apply(list: Checklist) = _uiState.update {
        if (it.areaId == list.areaId && it.date == list.date) it.copy(checklist = list) else it
    }

    fun toggle(task: AreaTask) {
        val s = _uiState.value
        if (task.id in s.busyTaskIds) return
        if (task.done) {
            if (!s.canUntick(task)) {
                messages.show(text(Res.string.someone_did_this_x, task.doneBy ?: text(Res.string.someone)))
                return
            }
            run(task.id, optimistic = task.copy(done = false, doneBy = null, mine = false)) { repository.untickTask(task.id, s.date) }
        } else {
            run(task.id, optimistic = task.copy(done = true, mine = true)) { repository.tickTask(task.id, s.date) }
        }
    }

    /** Photo proof from the camera / gallery: upload, then tick the task with it. */
    fun attachPhoto(task: AreaTask, jpeg: ByteArray) {
        val s = _uiState.value
        if (task.id in s.busyTaskIds) return
        run(task.id, optimistic = task.copy(done = true, mine = task.mine || !task.done)) {
            repository.uploadTaskPhoto(jpeg).fold(
                onSuccess = { photoId -> repository.tickTask(task.id, s.date, photoId = photoId) },
                // No connection: keep the work ticked (a plain tick can queue offline); the photo can be added later.
                onFailure = { e ->
                    if (!isConnectionError(e) || task.done) Result.failure(e)
                    else repository.tickTask(task.id, s.date).onSuccess { messages.show(text(Res.string.photo_not_sent_ticked)) }
                },
            )
        }
    }

    fun viewPhoto(task: AreaTask) {
        task.photoId?.let { viewPhoto(it) }
    }

    fun viewPhoto(id: String) {
        viewModelScope.launch {
            repository.downloadTaskPhoto(id)
                .onSuccess { bytes -> _uiState.update { it.copy(viewingPhoto = bytes) } }
                .onFailure { messages.show(text(Res.string.couldn_t_load_the_photo)) }
        }
    }

    fun closePhoto() = _uiState.update { it.copy(viewingPhoto = null) }

    /** Optimistic: show [optimistic] at once, then the server's checklist, or roll back. */
    private fun run(taskId: String, optimistic: AreaTask, call: suspend () -> Result<Checklist>) {
        val before = _uiState.value.checklist
        _uiState.update { s ->
            s.copy(
                busyTaskIds = s.busyTaskIds + taskId,
                checklist = s.checklist?.let { c -> c.copy(tasks = c.tasks.map { if (it.id == taskId) optimistic else it }) },
            )
        }
        viewModelScope.launch {
            call()
                .onSuccess { list -> apply(list) }
                .onFailure { e ->
                    _uiState.update { it.copy(checklist = before) }
                    messages.show(text(Res.string.couldn_t_save_x, reason(e)))
                }
            _uiState.update { it.copy(busyTaskIds = it.busyTaskIds - taskId) }
        }
    }

    // Managers
    fun onNewTaskTitleChange(value: String) = _uiState.update { it.copy(newTaskTitle = value.take(200)) }

    fun addTask() {
        val s = _uiState.value
        val area = s.areaId ?: return
        val title = s.newTaskTitle.trim()
        if (!s.canEdit || title.isEmpty()) return
        viewModelScope.launch {
            repository.addAreaTask(area, title)
                .onSuccess { list ->
                    _uiState.update { it.copy(newTaskTitle = "") }
                    if (list.date == _uiState.value.date) apply(list) else load()
                }
                .onFailure { messages.show(text(Res.string.couldn_t_add_the_task_x, reason(it))) }
        }
    }

    /** Managers: who should do [task] ([person] null = nobody in particular). */
    fun assign(task: AreaTask, person: UserSummary?) {
        val s = _uiState.value
        if (!s.canEdit || task.id in s.busyTaskIds || person?.id == task.assignedToId) return
        run(task.id, optimistic = task.copy(assignedToId = person?.id, assignedToName = person?.name)) { repository.assignTask(task.id, person?.id) }
    }

    fun renameTask(task: AreaTask, title: String) {
        val t = title.trim().take(200)
        val s = _uiState.value
        if (!s.canEdit || t.isEmpty() || t == task.title || task.id in s.busyTaskIds) return
        run(task.id, optimistic = task.copy(title = t)) { repository.editAreaTask(task.id, title = t) }
    }

    fun moveTask(task: AreaTask, up: Boolean) {
        val s = _uiState.value
        if (!s.canEdit || task.id in s.busyTaskIds) return
        viewModelScope.launch {
            repository.editAreaTask(task.id, move = if (up) "up" else "down")
                .onSuccess { list -> if (list.date == _uiState.value.date) apply(list) else load() }
                .onFailure { messages.show(text(Res.string.couldn_t_save_x, reason(it))) }
        }
    }

    /** Report a problem here, with an optional photo; [onSent] runs once it is saved (else the dialog stays open). */
    fun reportProblem(description: String, jpeg: ByteArray?, onSent: () -> Unit) {
        val s = _uiState.value
        val area = s.areaId ?: return
        if (description.isBlank() || s.sendingReport) return
        _uiState.update { it.copy(sendingReport = true) }
        viewModelScope.launch {
            val photo = jpeg?.let { repository.uploadTaskPhoto(it).getOrElse { e -> null.also { messages.show(text(Res.string.couldn_t_save_x, reason(e))) } } }
            if (jpeg == null || photo != null) {
                repository.createReport(area, description.trim(), photo)
                    .onSuccess { r ->
                        _uiState.update { it.copy(reports = listOf(r) + it.reports) }
                        messages.show(text(Res.string.problem_reported))
                        onSent()
                    }
                    .onFailure { messages.show(text(Res.string.couldn_t_save_x, reason(it))) }
            }
            _uiState.update { it.copy(sendingReport = false) }
        }
    }

    fun resolveReport(report: ProblemReport) {
        if (!_uiState.value.canEdit) return
        viewModelScope.launch {
            repository.resolveReport(report.id)
                .onSuccess { r -> _uiState.update { s -> s.copy(reports = s.reports.filterNot { it.id == r.id } + r) } }
                .onFailure { messages.show(text(Res.string.couldn_t_save_x, reason(it))) }
        }
    }

    fun removeTask(task: AreaTask) {
        if (!_uiState.value.canEdit) return
        viewModelScope.launch {
            repository.removeAreaTask(task.id)
                .onSuccess { load() }
                .onFailure { messages.show(text(Res.string.couldn_t_remove_the_task_x, reason(it))) }
        }
    }
}
