package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Role
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TeamViewModelTest {
    @BeforeTest
    fun setUp() = TestMain.set()

    @AfterTest
    fun tearDown() = TestMain.reset()

    private fun me(id: String, role: Role) = MutableStateFlow<Me?>(Me(id, "Me", role = role.name, permissions = Permissions.forRole(role)))

    private val people = listOf(
        UserSummary("1", "Maya Manager", role = "Manager"),
        UserSummary("2", "Sam Supervisor", role = "Supervisor"),
        UserSummary("3", "Wes Worker", "wes@x.fi", role = "Worker"),
        UserSummary("4", "Nina New", role = "Pending"),
        UserSummary("5", "Olli Old", role = "Inactive"),
    )

    @Test
    fun requestsFiltersAndSearch() {
        val s = TeamUiState(myId = "1", myRole = "Manager", people = people)
        assertEquals(listOf("4"), s.requests.map { it.id })
        // "All" = people with access, most powerful first; pending and inactive are elsewhere.
        assertEquals(listOf("1", "2", "3"), s.shown.map { it.id })
        assertEquals(3, s.count(TeamFilter.All))
        assertEquals(listOf("5"), s.copy(filter = TeamFilter.Inactive).shown.map { it.id })
        assertEquals(listOf("3"), s.copy(query = "WES@").shown.map { it.id })
    }

    @Test
    fun sameRulesAsTheServer() {
        val manager = TeamUiState(myId = "1", myRole = "Manager", people = people)
        val supervisor = manager.copy(myId = "2", myRole = "Supervisor")
        assertFalse(manager.canChange(people[0], "Worker"))          // not your own role
        assertTrue(manager.canChange(people[1], "Manager"))
        assertFalse(supervisor.canChange(people[2], "Manager"))      // only a Manager hands out Manager
        assertFalse(supervisor.canChange(people[0], "Inactive"))     // ...or takes it away
        assertTrue(supervisor.canChange(people[2], "Supervisor"))
        assertTrue(supervisor.canChange(people[3], "Worker"))        // approve a request
        assertFalse(supervisor.canEdit(people[0]))
    }

    @Test
    fun changingARoleUpdatesTheListAndTheAuditLog() {
        val bus = MessageBus()
        val vm = TeamViewModel(MockRepository(), bus, me("u0", Role.Manager))
        vm.load()
        val aino = vm.uiState.value.people.first { it.id == "u1" }
        vm.setRole(aino, "Supervisor")
        assertEquals("Supervisor", vm.uiState.value.people.first { it.id == "u1" }.role)
        val log = vm.uiState.value.changes.single()
        assertEquals("Worker" to "Supervisor", log.oldRole to log.newRole)
        vm.decline(vm.uiState.value.people.first { it.id == "u2" })
        assertEquals("Inactive", vm.uiState.value.people.first { it.id == "u2" }.role)
        assertEquals(2, vm.uiState.value.changes.size)
    }

    @Test
    fun supervisorsCantPromoteToManager() {
        val vm = TeamViewModel(MockRepository(role = Role.Supervisor), MessageBus(), me("u3", Role.Supervisor))
        vm.load()
        vm.setRole(vm.uiState.value.people.first { it.id == "u1" }, "Manager")
        assertEquals("Worker", vm.uiState.value.people.first { it.id == "u1" }.role)
        assertTrue(vm.uiState.value.changes.isEmpty())
    }
}
