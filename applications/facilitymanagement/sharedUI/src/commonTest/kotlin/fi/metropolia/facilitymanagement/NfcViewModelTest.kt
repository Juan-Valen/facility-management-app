package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class DownRepository : WeCleanRepository by MockRepository() {
    override suspend fun findKeyByTag(uid: String) = Result.failure<KeyItem?>(IllegalStateException(SERVER_DOWN))
}

class NfcViewModelTest {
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

    private fun vm(r: WeCleanRepository = repo) = NfcViewModel(r, bus, kotlinx.coroutines.flow.MutableStateFlow(fi.metropolia.facilitymanagement.data.Permissions.Manager))

    @Test
    fun scannedTagOfAvailableKeyIsFoundAndCanBeCheckedOutAndReturned() {
        val vm = vm()
        vm.onScanStarted()
        assertEquals(NfcStatus.Scanning, vm.uiState.value.status)
        vm.onTagScanned("04A23B1C5D6E80")
        val found = assertIs<NfcStatus.Found>(vm.uiState.value.status)
        assertEquals("key2", found.key.id)
        assertNull(found.key.checkedOutBy)

        vm.checkOut()
        assertNotNull((vm.uiState.value.status as NfcStatus.Found).key.checkedOutBy)
        assertEquals(text(Res.string.checked_out_x, "Key Ring #11"), bus.last)
        vm.returnKey()
        assertNull((vm.uiState.value.status as NfcStatus.Found).key.checkedOutBy)
    }

    @Test
    fun checkedOutKeyShowsWhoHasIt() {
        val vm = vm()
        vm.onScanStarted()
        vm.onTagScanned("NF8821") // mock key1 "#NF-8821", out with Marcus Vance
        val found = assertIs<NfcStatus.Found>(vm.uiState.value.status)
        assertEquals("Marcus Vance", found.key.checkedOutBy)
    }

    @Test
    fun unknownTag() {
        val vm = vm()
        vm.onScanStarted()
        vm.onTagScanned("04FFFFFFFFFFFF")
        assertEquals(NfcStatus.UnknownTag("04FFFFFFFFFFFF"), vm.uiState.value.status)
    }

    @Test
    fun serverDownIsShownAsProblem() {
        val vm = vm(DownRepository())
        vm.onScanStarted()
        vm.onTagScanned("04A23B1C5D6E80")
        val problem = assertIs<NfcStatus.Problem>(vm.uiState.value.status)
        assertEquals(NfcProblem.ServerDown, problem.kind)
        assertEquals(text(Res.string.server_down), problem.message)
    }

    @Test
    fun lateTagAfterCancelIsIgnoredButDeepLinkAlwaysWorks() {
        val vm = vm()
        vm.onScanStarted()
        vm.cancelScan()
        vm.onTagScanned("04A23B1C5D6E80")
        assertEquals(NfcStatus.Ready, vm.uiState.value.status)
        vm.onTagFromLink("04a23b1c5d6e80")
        assertIs<NfcStatus.Found>(vm.uiState.value.status)
    }

    @Test
    fun platformProblemsMapToKinds() {
        val vm = vm()
        vm.onScanProblem(NFC_DISABLED)
        assertEquals(NfcProblem.NfcOff, (vm.uiState.value.status as NfcStatus.Problem).kind)
        vm.onScanProblem(NFC_UNAVAILABLE)
        assertEquals(NfcProblem.NoNfc, (vm.uiState.value.status as NfcStatus.Problem).kind)
        vm.onScanProblem(NFC_NOT_ALLOWED)
        assertEquals(NfcProblem.NotAllowed, (vm.uiState.value.status as NfcStatus.Problem).kind)
    }

    @Test
    fun manualEntryLooksUpNormalisedUid() {
        val vm = vm()
        vm.onManualUidChange("04:a2:3b:1c:5d:6e:80")
        assertTrue(vm.uiState.value.manualUidValid)
        vm.lookUpManual()
        assertEquals("04A23B1C5D6E80", (vm.uiState.value.status as NfcStatus.Found).uid)
    }

    @Test
    fun scanToRegisterPutsTagOnChosenKeySet() {
        val vm = vm()
        vm.setMode(NfcMode.Register)
        assertTrue(vm.uiState.value.keys.isNotEmpty())
        vm.selectKeyToRegister("key5")
        vm.onScanStarted()
        vm.onTagScanned("04112233445566")
        val found = assertIs<NfcStatus.Found>(vm.uiState.value.status)
        assertEquals("key5", found.key.id)
        assertEquals("04112233445566", found.key.tag)
        assertEquals(NfcMode.Scan, vm.uiState.value.mode)
        // The tag now finds that key set.
        vm.onTagFromLink("04112233445566")
        assertEquals("key5", (vm.uiState.value.status as NfcStatus.Found).key.id)
    }

    @Test
    fun registeringATagUsedElsewhereFails() {
        val vm = vm()
        vm.setMode(NfcMode.Register)
        vm.selectKeyToRegister("key5")
        vm.onScanStarted()
        vm.onTagScanned("04A23B1C5D6E80") // already on key2
        assertIs<NfcStatus.Problem>(vm.uiState.value.status)
    }

    @Test
    fun unknownTagCanBeRegisteredByManagerOnly() {
        val vm = vm()
        vm.onTagFromLink("04998877665544")
        vm.startRegisterForUnknownTag()
        vm.registerUnknownTagTo("key6")
        assertEquals("key6", (vm.uiState.value.status as NfcStatus.Found).key.id)

        val cleaner = vm()
        cleaner.setCanRegister(false)
        cleaner.setMode(NfcMode.Register)
        assertEquals(NfcMode.Scan, cleaner.uiState.value.mode)
        cleaner.onTagFromLink("04998877665511")
        cleaner.registerUnknownTagTo("key6")
        assertIs<NfcStatus.UnknownTag>(cleaner.uiState.value.status)
    }

    @Test
    fun verifyChecksTagAndPresence() {
        val vm = vm()
        vm.onTagFromLink("04A23B1C5D6E80")
        vm.verify()
        assertEquals(true, (vm.uiState.value.status as NfcStatus.Found).verified)
    }
}
