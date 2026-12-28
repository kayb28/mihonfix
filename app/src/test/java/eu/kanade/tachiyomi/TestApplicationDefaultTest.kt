package eu.kanade.tachiyomi

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import mihon.app.di.TestAppGraph
import mihon.app.di.appGraph
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class TestApplicationDefaultTest {

    @Test
    fun `test application serves test graph with real application context`() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        assertTrue(app is TestApplication)
        assertSame(app.applicationContext, app.appGraph.context)
    }

    @Test
    fun `test graph exposes the supplied application context`() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        val graph = TestAppGraph(app)

        assertSame(app.applicationContext, graph.context)
    }
}
