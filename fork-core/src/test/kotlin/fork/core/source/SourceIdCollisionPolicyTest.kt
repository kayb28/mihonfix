package fork.core.source

import fork.core.source.SourceIdCollisionPolicy.Claim
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * AUD20-#11: against the previous registration loop in AndroidSourceManager
 * (`mutableMap[source.id] = source` in load order) the winner of a
 * cross-extension id collision flipped with load order and was never
 * reported. These tests pin the deterministic, reported resolution.
 */
class SourceIdCollisionPolicyTest {

    private fun claim(pkg: String, id: Long, name: String) = Claim(id, pkg, name, name)

    @Test
    fun `collision winner does not depend on load order`() {
        val a = claim("eu.kanade.ext.a", 42L, "SourceFromA")
        val b = claim("eu.kanade.ext.b", 42L, "SourceFromB")

        val ab = SourceIdCollisionPolicy.resolve(listOf(a, b))
        val ba = SourceIdCollisionPolicy.resolve(listOf(b, a))

        assertEquals(listOf("SourceFromA"), ab.winners.map { it.sourceName })
        assertEquals(ab.winners.map { it.sourceName }, ba.winners.map { it.sourceName })
    }

    @Test
    fun `collision is reported with winner and shadowed claims`() {
        val resolution = SourceIdCollisionPolicy.resolve(
            listOf(
                claim("eu.kanade.ext.b", 42L, "SourceFromB"),
                claim("eu.kanade.ext.a", 42L, "SourceFromA"),
            ),
        )

        assertEquals(1, resolution.collisions.size)
        val collision = resolution.collisions.single()
        assertEquals(42L, collision.sourceId)
        assertEquals("eu.kanade.ext.a", collision.winner.extensionPackage)
        assertEquals(listOf("eu.kanade.ext.b"), collision.shadowed.map { it.extensionPackage })
    }

    @Test
    fun `no collision keeps every source and reports nothing`() {
        val resolution = SourceIdCollisionPolicy.resolve(
            listOf(
                claim("eu.kanade.ext.b", 2L, "B2"),
                claim("eu.kanade.ext.a", 1L, "A1"),
                claim("eu.kanade.ext.a", 3L, "A3"),
            ),
        )

        assertEquals(setOf(1L, 2L, 3L), resolution.winners.map { it.sourceId }.toSet())
        assertTrue(resolution.collisions.isEmpty())
    }

    @Test
    fun `three extensions on one id keep the first package and shadow the other two`() {
        val resolution = SourceIdCollisionPolicy.resolve(
            listOf(
                claim("eu.kanade.ext.c", 7L, "FromC"),
                claim("eu.kanade.ext.a", 7L, "FromA"),
                claim("eu.kanade.ext.b", 7L, "FromB"),
            ),
        )

        assertEquals(listOf("FromA"), resolution.winners.map { it.sourceName })
        assertEquals(
            listOf("eu.kanade.ext.b", "eu.kanade.ext.c"),
            resolution.collisions.single().shadowed.map { it.extensionPackage },
        )
    }

    @Test
    fun `duplicate id inside one package keeps the first provided source`() {
        val resolution = SourceIdCollisionPolicy.resolve(
            listOf(
                claim("eu.kanade.ext.a", 9L, "First"),
                claim("eu.kanade.ext.a", 9L, "Second"),
            ),
        )

        assertEquals(listOf("First"), resolution.winners.map { it.sourceName })
        assertTrue(resolution.collisions.isEmpty())
    }
}
