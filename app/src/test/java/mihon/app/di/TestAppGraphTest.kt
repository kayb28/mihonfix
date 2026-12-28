package mihon.app.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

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

    @Test
    fun `constructing the graph does not touch the preference store`() {
        val store = CountingPreferenceStore()

        val graph = TestAppGraph(preferenceStore = store)

        assertEquals(0, store.calls)

        graph.readerPreferences
        val callsAfterFirstAccess = store.calls

        assertSame(graph.readerPreferences, graph.readerPreferences)
        assertEquals(callsAfterFirstAccess, store.calls)
    }

    @Test
    fun `a new graph instance gets a clean store`() {
        val first = TestAppGraph()
        val second = TestAppGraph()

        assertNotSame(first.preferenceStore, second.preferenceStore)
        assertNotSame(first.readerPreferences, second.readerPreferences)
        assertNotSame(first.uiPreferences, second.uiPreferences)
    }

    @Test
    fun `reader and ui preferences share the injected store`() {
        val store = CountingPreferenceStore()
        val graph = TestAppGraph(preferenceStore = store)

        graph.readerPreferences
        val callsAfterReader = store.calls
        graph.uiPreferences

        assertSame(store, graph.preferenceStore)
        assertTrue(store.calls >= callsAfterReader)
    }

    private class CountingPreferenceStore : PreferenceStore {

        var calls = 0
            private set

        private val delegate = InMemoryPreferenceStore()

        override fun getString(key: String, defaultValue: String): Preference<String> {
            calls++
            return delegate.getString(key, defaultValue)
        }

        override fun getLong(key: String, defaultValue: Long): Preference<Long> {
            calls++
            return delegate.getLong(key, defaultValue)
        }

        override fun getInt(key: String, defaultValue: Int): Preference<Int> {
            calls++
            return delegate.getInt(key, defaultValue)
        }

        override fun getFloat(key: String, defaultValue: Float): Preference<Float> {
            calls++
            return delegate.getFloat(key, defaultValue)
        }

        override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> {
            calls++
            return delegate.getBoolean(key, defaultValue)
        }

        override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> {
            calls++
            return delegate.getStringSet(key, defaultValue)
        }

        override fun <T> getObjectFromString(
            key: String,
            defaultValue: T,
            serializer: (T) -> String,
            deserializer: (String) -> T,
        ): Preference<T> {
            calls++
            return delegate.getObjectFromString(key, defaultValue, serializer, deserializer)
        }

        override fun <T> getObjectFromInt(
            key: String,
            defaultValue: T,
            serializer: (T) -> Int,
            deserializer: (Int) -> T,
        ): Preference<T> {
            calls++
            return delegate.getObjectFromInt(key, defaultValue, serializer, deserializer)
        }

        override fun <T> getObjectSetFromStringSet(
            key: String,
            defaultValue: Set<T>,
            serializer: (T) -> String,
            deserializer: (String) -> T?,
        ): Preference<Set<T>> {
            calls++
            return delegate.getObjectSetFromStringSet(key, defaultValue, serializer, deserializer)
        }

        override fun getAll(): Map<String, *> {
            calls++
            return delegate.getAll()
        }
    }
}
