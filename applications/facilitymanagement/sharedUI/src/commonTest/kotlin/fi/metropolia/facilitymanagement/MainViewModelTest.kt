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
