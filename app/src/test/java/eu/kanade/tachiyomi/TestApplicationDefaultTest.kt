package eu.kanade.tachiyomi

import mihon.app.di.TestAppGraph
import mihon.app.di.appGraph
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TestApplicationDefaultTest {

    @Test
    fun `robolectric tests use TestApplication by default`() {
        val app = RuntimeEnvironment.getApplication()

        assertTrue(app is TestApplication)
        assertSame(app.applicationContext, app.appGraph.context)
    }

    @Test
    fun `test graph exposes the supplied application context`() {
        val app = RuntimeEnvironment.getApplication()

        val graph = TestAppGraph(app)

        assertSame(app.applicationContext, graph.context)
    }
}
