package eu.kanade.tachiyomi

import android.app.Application
import mihon.app.di.AppGraph
import mihon.app.di.TestAppGraph
import mihon.core.metro.GraphProvider

/**
 * [Application] for Robolectric tests: serves the reduced [TestAppGraph]
 * through the same [GraphProvider] seam the production [App] uses, so
 * `Context.appGraph` works unchanged.
 *
 * It is NOT registered in any manifest; it is the default
 * Application for Robolectric tests via `robolectric.properties`,
 * and `@Config` can override it per test class.
 */
class TestApplication : Application(), GraphProvider<AppGraph> {

    override val graph: AppGraph by lazy {
        TestAppGraph(applicationContext)
    }
}
