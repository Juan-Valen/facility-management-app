package fi.metropolia.facilitymanagement

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MainViewModelTest {
    private val vm = MainViewModel()

    @Test
    fun openCartSwitchesToSupplies() {
        vm.openCart()
        assertTrue(vm.uiState.value.showCart)
        assertEquals(MainTab.Supplies, vm.uiState.value.selectedTab)
    }

    @Test
    fun selectingTabClosesCart() {
        vm.openCart()
        vm.selectTab(MainTab.Shifts)
        assertFalse(vm.uiState.value.showCart)
        assertEquals(MainTab.Shifts, vm.uiState.value.selectedTab)
    }
}

class NfcNavigationTest {
    @Test
    fun openNfcShowsKeysTabAndClosesCart() {
        val vm = MainViewModel()
        vm.openCart()
        vm.openNfc()
        assertTrue(vm.uiState.value.showNfc)
        assertFalse(vm.uiState.value.showCart)
        assertEquals(MainTab.Keys, vm.uiState.value.selectedTab)
        vm.selectTab(MainTab.Areas)
        assertFalse(vm.uiState.value.showNfc)
    }

    @Test
    fun deepLinkEmitsTag() {
        assertTrue(DeepLinks.open("weclean://nfc?tag=04a23b1c5d6e80"))
        assertEquals("04A23B1C5D6E80", DeepLinks.nfcTags.replayCache.single())
        DeepLinks.consumed()
        assertFalse(DeepLinks.open("https://example.com"))
    }
}
