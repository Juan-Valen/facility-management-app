package fi.metropolia.facilitymanagement

import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CrashReporterTest {
    private class Recording : CrashReporter {
        val logs = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        override fun log(message: String) { logs += message }
        override fun record(error: Throwable) { errors += error }
    }

    @AfterTest
    fun reset() { Crash.reporter = CrashReporter.None }

    @Test
    fun guardReturnsTheValueWhenNothingFails() = runTest {
        val r = Recording().also { Crash.reporter = it }
        assertEquals(42, Crash.guard("test") { 42 })
        assertTrue(r.errors.isEmpty())
    }

    @Test
    fun guardReportsAndSwallowsUnexpectedErrors() = runTest {
        val r = Recording().also { Crash.reporter = it }
        val boom = IllegalStateException("boom")
        assertNull(Crash.guard("offline sync") { throw boom })
        assertEquals(listOf<Throwable>(boom), r.errors)
        assertEquals(listOf("background error in offline sync"), r.logs)
    }

    @Test
    fun guardPassesCancellationOn() = runTest {
        val r = Recording().also { Crash.reporter = it }
        assertFailsWith<CancellationException> { Crash.guard("poll") { throw CancellationException("left screen") } }
        assertTrue(r.errors.isEmpty())
    }

    @Test
    fun defaultReporterDoesNothing() = runTest {
        assertNull(Crash.guard("x") { error("ignored") })
    }
}
