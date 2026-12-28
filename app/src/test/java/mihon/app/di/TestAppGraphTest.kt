package mihon.app.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TestAppGraphTest {

    @Test
    fun `unavailable member throws named assertion error that catch Exception does not swallow`() {
        val graph = TestAppGraph()
        var caughtAsException = false

        val error: TestGraphAccessError = try {
            graph.networkHelper
            throw AssertionError("Expected TestGraphAccessError")
        } catch (e: Exception) {
            caughtAsException = true
            throw e
        } catch (e: TestGraphAccessError) {
            e
        }

        assertFalse(caughtAsException)
        assertEquals("networkHelper", error.member)
        assertTrue(error.message!!.contains("networkHelper"))
    }

    @Test
    fun `both view model factories throw errors naming each factory`() {
        val graph = TestAppGraph()

        val factoryError = assertThrows(TestGraphAccessError::class.java) {
            graph.viewModelFactory
        }
        val metroFactoryError = assertThrows(TestGraphAccessError::class.java) {
            graph.metroViewModelFactory
        }

        assertEquals("viewModelFactory", factoryError.member)
        assertEquals("metroViewModelFactory", metroFactoryError.member)
    }

    @Test
    fun `context without a supplied context throws named assertion error`() {
        val error = assertThrows(TestGraphAccessError::class.java) {
            TestAppGraph().context
        }

        assertEquals("context", error.member)
    }
}
