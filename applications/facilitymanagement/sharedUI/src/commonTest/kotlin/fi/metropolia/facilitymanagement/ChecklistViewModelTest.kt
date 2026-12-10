package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import fi.metropolia.facilitymanagement.data.Checklist
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.MockData
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Role
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChecklistViewModelTest {
    private val day = 20_791L
    private val area = MockData.areas.first()
    private lateinit var bus: MessageBus

    @BeforeTest
    fun setUp() {
        TestMain.set()
        bus = MessageBus()
    }

    @AfterTest
    fun tearDown() = TestMain.reset()

    private fun vm(repo: WeCleanRepository = MockRepository(), perms: Permissions = Permissions.Cleaner) =
        ChecklistViewModel(repo, bus, MutableStateFlow(perms)) { day }.also { it.open(area.id, area.name) }

    @Test
    fun opensTodaysChecklist() {
        val s = vm().uiState.value
        assertEquals(Dates.isoOf(day), s.date)
        assertEquals(MockData.checklist.size, s.tasks.size)
        assertEquals(0, s.percent)
        assertEquals(text(Res.string.x_of_x_done, 0, 5), s.progressText)
    }

    @Test
    fun tickAndUntickUpdateProgress() {
        val vm = vm()
        vm.toggle(vm.uiState.value.tasks[0])
        vm.toggle(vm.uiState.value.tasks[1])
        assertEquals(40, vm.uiState.value.percent)
        assertTrue(vm.uiState.value.tasks[0].mine)
        vm.toggle(vm.uiState.value.tasks[0])
        assertEquals(20, vm.uiState.value.percent)
        assertFalse(vm.uiState.value.tasks[0].done)
    }

    @Test
    fun cleanerCannotUndoSomeoneElsesTick() {
        val repo = MockRepository()
        val vm = vm(repo)
        // A task someone else ticked.
        val other = vm.uiState.value.tasks[0].copy(done = true, doneBy = "Alice", mine = false)
        vm.toggle(other)
        assertEquals(text(Res.string.someone_did_this_x, "Alice"), bus.last)
        assertFalse(vm.uiState.value.canUntick(other))
        assertTrue(vm(repo, Permissions.Manager).uiState.value.canUntick(other))
    }

    @Test
    fun failedTickRollsBack() {
        val failing = object : WeCleanRepository by MockRepository() {
            override suspend fun tickTask(taskId: String, date: String, note: String?, photoId: String?) =
                Result.failure<Checklist>(IllegalStateException("Can't reach the WeClean server."))
        }
        val vm = vm(failing)
        vm.toggle(vm.uiState.value.tasks[0])
        assertFalse(vm.uiState.value.tasks[0].done)
        assertTrue(vm.uiState.value.busyTaskIds.isEmpty())
        assertEquals("couldn_t_save_x", bus.lastKey)
    }

    @Test
    fun photoThatCantUploadStillTicks() {
        val noPhotos = object : WeCleanRepository by MockRepository() {
            override suspend fun uploadTaskPhoto(jpeg: ByteArray) =
                Result.failure<String>(IllegalStateException(fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN))
        }
        val vm = vm(noPhotos)
        vm.attachPhoto(vm.uiState.value.tasks[0], byteArrayOf(1))
        assertTrue(vm.uiState.value.tasks[0].done)
        assertEquals("photo_not_sent_ticked", bus.lastKey)
    }

    @Test
    fun photoProofIsUploadedThenTicked() {
        val vm = vm()
        val jpeg = byteArrayOf(-1, -40, -1, 0)
        vm.attachPhoto(vm.uiState.value.tasks[2], jpeg)
        val task = vm.uiState.value.tasks[2]
        assertTrue(task.done)
        assertNotNull(task.photoId)
        vm.viewPhoto(task)
        assertTrue(vm.uiState.value.viewingPhoto!!.contentEquals(jpeg))
        vm.closePhoto()
        assertNull(vm.uiState.value.viewingPhoto)
    }

    @Test
    fun onlyManagersEditTheList() {
        val cleaner = vm(MockRepository(role = Role.Worker))
        cleaner.onNewTaskTitleChange("Polish taps")
        cleaner.addTask()
        assertEquals(5, cleaner.uiState.value.tasks.size)

        val manager = vm(MockRepository(role = Role.Manager), Permissions.Manager)
        manager.onNewTaskTitleChange("Polish taps")
        manager.addTask()
        assertEquals(6, manager.uiState.value.tasks.size)
        assertEquals("", manager.uiState.value.newTaskTitle)
        manager.removeTask(manager.uiState.value.tasks.last())
        assertEquals(5, manager.uiState.value.tasks.size)
    }

    @Test
    fun closingClearsTheArea() {
        val vm = vm()
        vm.close()
        assertNull(vm.uiState.value.areaId)
        assertTrue(vm.uiState.value.tasks.isEmpty())
    }

    @Test
    fun managerAssignsATaskAndCanClearIt() {
        val vm = vm(perms = Permissions.Manager)
        val person = vm.uiState.value.staff.first()
        vm.assign(vm.uiState.value.tasks[0], person)
        assertEquals(person.name, vm.uiState.value.tasks[0].assignedToName)
        vm.assign(vm.uiState.value.tasks[0], null)
        assertEquals(null, vm.uiState.value.tasks[0].assignedToId)
    }

    @Test
    fun cleanersCantAssign() {
        val vm = vm()
        assertTrue(vm.uiState.value.staff.isEmpty())
        vm.assign(vm.uiState.value.tasks[0], MockData.people.first())
        assertEquals(null, vm.uiState.value.tasks[0].assignedToId)
    }

    @Test
    fun managerRenamesAndReordersTasks() {
        val vm = vm(MockRepository(role = Role.Manager), Permissions.Manager)
        val (a, b) = vm.uiState.value.tasks
        vm.renameTask(b, "  Mop floors ")
        vm.moveTask(vm.uiState.value.tasks[1], up = true)
        assertEquals(listOf(b.id to "Mop floors", a.id to a.title), vm.uiState.value.tasks.take(2).map { it.id to it.title })
        vm.moveTask(vm.uiState.value.tasks[0], up = true) // already first
        assertEquals(b.id, vm.uiState.value.tasks[0].id)
    }

    @Test
    fun reportAProblemWithAPhotoThenResolveIt() {
        val vm = vm(MockRepository(role = Role.Manager), Permissions.Manager)
        var sent = false
        vm.reportProblem("  Leaking tap ", byteArrayOf(1, 2), onSent = { sent = true })
        val r = vm.uiState.value.openReports.single()
        assertTrue(sent)
        assertEquals("Leaking tap", r.description)
        assertNotNull(r.photoId)
        vm.resolveReport(r)
        assertTrue(vm.uiState.value.openReports.isEmpty())
        assertTrue(vm.uiState.value.reports.single().resolved)
    }
}
