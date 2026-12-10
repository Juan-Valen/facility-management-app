package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.RoleChange
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Roles as the server names them. Pending = signed up, waiting for approval; Inactive = deactivated. */
object TeamRoles {
    const val Manager = "Manager"
    const val Supervisor = "Supervisor"
    const val Worker = "Worker"
    const val Pending = "Pending"
    const val Inactive = "Inactive"
    /** Roles that give access, most powerful first. */
    val active = listOf(Manager, Supervisor, Worker)
}

enum class TeamFilter(val role: String?) { All(null), Managers(TeamRoles.Manager), Supervisors(TeamRoles.Supervisor), Workers(TeamRoles.Worker), Inactive(TeamRoles.Inactive) }

@Immutable
data class TeamUiState(
    val myId: String = "",
    val myRole: String = "",
    val people: List<UserSummary> = emptyList(),
    val changes: List<RoleChange> = emptyList(),
    val query: String = "",
    val filter: TeamFilter = TeamFilter.All,
    val isLoading: Boolean = false,
    /** A role change being sent (its user id): that row shows progress, others stay usable. */
    val savingId: String? = null,
    val error: UiText? = null,
) {
    /** Access requests: people who signed up and wait for a manager (Slack-style approval inbox). */
    val requests: List<UserSummary> get() = people.filter { it.role == TeamRoles.Pending }

    val shown: List<UserSummary>
        get() {
            val q = query.trim()
            return people.filter { it.role != TeamRoles.Pending }
                .filter { filter.role == null && it.role != TeamRoles.Inactive || it.role == filter.role }
                .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.email.contains(q, ignoreCase = true) }
                .sortedWith(compareBy({ rank(it.role) }, { it.name.lowercase() }))
        }

    fun count(f: TeamFilter): Int = people.count { if (f.role == null) it.role in TeamRoles.active else it.role == f.role }

    /**
     * The same rules the server enforces (it checks again): nobody changes their own role, and only a
     * Manager gives or removes the Manager role. Supervisors manage Workers and Supervisors.
     */
    fun canChange(person: UserSummary, to: String): Boolean =
        person.id != myId && person.role != to &&
            (myRole == TeamRoles.Manager || (person.role != TeamRoles.Manager && to != TeamRoles.Manager))

    fun canEdit(person: UserSummary): Boolean = (TeamRoles.active + TeamRoles.Inactive).any { canChange(person, it) }

    private fun rank(role: String) = (TeamRoles.active + TeamRoles.Inactive).indexOf(role).let { if (it < 0) 99 else it }
}

/** Team & access (managers and supervisors): approve sign-ups, change roles, deactivate, see the audit log. */
class TeamViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    me: StateFlow<Me?> = AppGraph.user.me,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TeamUiState())
    val uiState: StateFlow<TeamUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { me.collect { m -> if (m != null) _uiState.update { it.copy(myId = m.id, myRole = m.role) } } }
    }

    fun load() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            repository.getUsers()
                .onSuccess { list -> _uiState.update { it.copy(people = list) } }
                .onFailure { e -> _uiState.update { it.copy(error = e.messageOr(text(Res.string.couldn_t_load_the_team))) } }
            repository.getRoleChanges().onSuccess { list -> _uiState.update { it.copy(changes = list) } }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun setQuery(value: String) = _uiState.update { it.copy(query = value.take(100)) }
    fun setFilter(value: TeamFilter) = _uiState.update { it.copy(filter = value) }

    /** Approve an access request with [role] (Worker by default: least privilege). */
    fun approve(person: UserSummary, role: String = TeamRoles.Worker) = setRole(person, role)
    fun decline(person: UserSummary) = setRole(person, TeamRoles.Inactive)

    fun setRole(person: UserSummary, role: String) {
        val s = _uiState.value
        if (s.savingId != null || !s.canChange(person, role)) return
        _uiState.update { it.copy(savingId = person.id) }
        viewModelScope.launch {
            repository.setUserRole(person.id, role)
                .onSuccess {
                    _uiState.update { st -> st.copy(people = st.people.map { if (it.id == person.id) it.copy(role = role) else it }) }
                    messages.show(text(if (role == TeamRoles.Inactive) Res.string.x_was_deactivated else Res.string.x_is_now_x, person.name, role))
                    repository.getRoleChanges().onSuccess { list -> _uiState.update { it.copy(changes = list) } }
                }
                .onFailure { e -> messages.show(text(Res.string.couldn_t_change_the_role_x, reason(e))) }
            _uiState.update { it.copy(savingId = null) }
        }
    }
}
