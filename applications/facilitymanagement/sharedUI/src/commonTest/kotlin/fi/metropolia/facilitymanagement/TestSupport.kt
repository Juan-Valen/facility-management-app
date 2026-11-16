package fi.metropolia.facilitymanagement

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/** Runs viewModelScope eagerly so MockRepository results are visible immediately. */
@OptIn(ExperimentalCoroutinesApi::class)
object TestMain {
    fun set() = Dispatchers.setMain(UnconfinedTestDispatcher())
    fun reset() = Dispatchers.resetMain()
}
