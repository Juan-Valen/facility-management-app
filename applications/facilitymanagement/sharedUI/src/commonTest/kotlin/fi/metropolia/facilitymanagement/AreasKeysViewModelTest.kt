package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.repository.MockRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AreasKeysViewModelTest {
    private lateinit var bus: MessageBus
    private lateinit var repo: MockRepository

    @BeforeTest
    fun setUp() {
        TestMain.set()
        bus = MessageBus()
        repo = MockRepository()
    }

    @AfterTest
    fun tearDown() = TestMain.reset()

    @Test
    fun areasLoadAndSearchIncludesChemicals() {
        val vm = AreasViewModel(repo, bus)
        assertEquals(4, vm.uiState.value.areas.size)
        assertNotNull(vm.uiState.value.stats)
        vm.onQueryChange("degreaser")
        assertEquals(listOf("a4"), vm.uiState.value.visibleAreas.map { it.id })
    }

    @Test
    fun verifyPresentAndMissingRing() {
        val vm = AreasViewModel(repo, bus)
        vm.verifyKeyRing("k1")
        assertTrue("k1" in vm.uiState.value.verifiedKeyRingIds)
        vm.verifyKeyRing("k4") // missing
        assertTrue("k4" !in vm.uiState.value.verifiedKeyRingIds)
        assertEquals("Key ring could not be verified", bus.last)
    }

    @Test
    fun verifyingAndAuditingUseSeparateBusySets() {
        val vm = AreasViewModel(repo, bus)
        vm.verifyKeyRing("k1")
        vm.logAudit("a1")
        assertTrue(vm.uiState.value.verifyingRingIds.isEmpty())
        assertTrue(vm.uiState.value.auditingAreaIds.isEmpty())
        assertEquals(setOf("a1"), vm.uiState.value.auditedAreaIds)
    }

    @Test
    fun auditOnlyOnce() {
        val vm = AreasViewModel(repo, bus)
        vm.logAudit("a1")
        vm.logAudit("a1")
        assertEquals(setOf("a1"), vm.uiState.value.auditedAreaIds)
    }

    @Test
    fun keyCheckoutAndReturn() {
        val vm = KeysViewModel(repo, bus)
        val available = vm.uiState.value.keys.first { it.checkedOutBy == null }
        vm.checkout(available)
        val after = vm.uiState.value.keys.first { it.id == available.id }
        assertNotNull(after.checkedOutBy)
        vm.checkout(after) // already out → error
        assertTrue(bus.last!!.contains("Already checked out"))
        vm.returnKey(after)
        assertEquals(null, vm.uiState.value.keys.first { it.id == available.id }.checkedOutBy)
    }

    @Test
    fun createAndAssignNfcTagsThenFindTheSameKeys() {
        val vm = KeysViewModel(repo, bus)
        fun scan(uid: String) {
            vm.toggleNfcScan()
            vm.finishScan(uid, null)
        }
        scan("0412AB")
        vm.createRing("Storage")
        vm.refresh()
        scan("0412AB")
        assertEquals("Storage", vm.uiState.value.visibleKeys.single().name)
        val existing = vm.uiState.value.keys.first()
        scan("0456CD")
        vm.assignTag(existing.id)
        vm.refresh()
        scan("0456CD")
        assertEquals(existing.id, vm.uiState.value.visibleKeys.single().id)
        vm.toggleNfcScan()
        vm.finishScan(null, "NFC unavailable")
        assertEquals("NFC unavailable", vm.uiState.value.scanMessage)
        assertEquals(null, vm.uiState.value.pendingTag)
    }

    @Test
    fun keyFilters() {
        val vm = KeysViewModel(repo, bus)
        vm.setFilter(KeyFilter.Available)
        assertTrue(vm.uiState.value.visibleKeys.all { it.checkedOutBy == null })
        vm.setFilter(KeyFilter.CheckedOut)
        assertTrue(vm.uiState.value.visibleKeys.all { it.checkedOutBy != null })
        vm.onQueryChange("isolation")
        assertEquals(listOf("key4"), vm.uiState.value.visibleKeys.map { it.id })
    }
}
