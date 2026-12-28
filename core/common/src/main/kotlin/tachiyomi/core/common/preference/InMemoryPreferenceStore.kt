package tachiyomi.core.common.preference

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared, thread-safe implementation of [PreferenceStore] backed by memory.
 *
 * Each key maps to a single [InMemoryPreference] instance: every getter for
 * the same key returns that instance, so `set` and `delete` are visible to
 * all holders. A new store instance starts clean, apart from any
 * [initialPreferences] it is seeded with.
 */
class InMemoryPreferenceStore(
    initialPreferences: Sequence<InMemoryPreference<*>> = sequenceOf(),
) : PreferenceStore {

    private val preferences = ConcurrentHashMap<String, InMemoryPreference<*>>().apply {
        initialPreferences.forEach { preference ->
            put(preference.key(), preference)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> preference(key: String, defaultValue: T): Preference<T> {
        return preferences.computeIfAbsent(key) {
            InMemoryPreference(key, null, defaultValue)
        } as InMemoryPreference<T>
    }

    override fun getString(key: String, defaultValue: String): Preference<String> {
        return preference(key, defaultValue)
    }

    override fun getLong(key: String, defaultValue: Long): Preference<Long> {
        return preference(key, defaultValue)
    }

    override fun getInt(key: String, defaultValue: Int): Preference<Int> {
        return preference(key, defaultValue)
    }

    override fun getFloat(key: String, defaultValue: Float): Preference<Float> {
        return preference(key, defaultValue)
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> {
        return preference(key, defaultValue)
    }

    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> {
        return preference(key, defaultValue)
    }

    override fun <T> getObjectFromString(
        key: String,
        defaultValue: T,
        serializer: (T) -> String,
        deserializer: (String) -> T,
    ): Preference<T> {
        return preference(key, defaultValue)
    }

    override fun <T> getObjectFromInt(
        key: String,
        defaultValue: T,
        serializer: (T) -> Int,
        deserializer: (Int) -> T,
    ): Preference<T> {
        return preference(key, defaultValue)
    }

    override fun <T> getObjectSetFromStringSet(
        key: String,
        defaultValue: Set<T>,
        serializer: (T) -> String,
        deserializer: (String) -> T?,
    ): Preference<Set<T>> {
        return preference(key, defaultValue)
    }

    override fun getAll(): Map<String, *> {
        return preferences.values
            .filter { it.isSet() }
            .associate { it.key() to it.get() }
    }

    class InMemoryPreference<T>(
        private val key: String,
        initialValue: T?,
        private val defaultValue: T,
    ) : Preference<T> {

        @Volatile
        private var data: T? = initialValue

        private val changes = MutableStateFlow(initialValue ?: defaultValue)

        override fun key(): String = key

        override fun get(): T = data ?: defaultValue()

        override fun isSet(): Boolean = data != null

        @Synchronized
        override fun delete() {
            data = null
            changes.value = defaultValue
        }

        override fun defaultValue(): T = defaultValue

        override fun changes(): Flow<T> = changes.asStateFlow()

        override fun stateIn(scope: CoroutineScope): StateFlow<T> = changes.asStateFlow()

        @Synchronized
        override fun set(value: T) {
            data = value
            changes.value = value
        }
    }
}
