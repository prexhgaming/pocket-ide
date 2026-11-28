package com.pocketide.data.local

import com.pocketide.domain.model.Project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectRegistryCodecTest {

    private val projects = listOf(
        Project(id = "1", name = "Alpha", directoryName = "alpha", createdAt = 1L, lastOpenedAt = 2L),
        Project(id = "2", name = "Beta", directoryName = "beta", template = "kotlin"),
    )

    @Test
    fun `round trips projects through json`() {
        val json = ProjectRegistryCodec.encode(projects)
        val decoded = ProjectRegistryCodec.decode(json)
        assertEquals(projects, decoded)
    }

    @Test
    fun `returns an empty list for blank or corrupted input`() {
        assertTrue(ProjectRegistryCodec.decode(null).isEmpty())
        assertTrue(ProjectRegistryCodec.decode("").isEmpty())
        assertTrue(ProjectRegistryCodec.decode("{not json").isEmpty())
        assertTrue(ProjectRegistryCodec.decode("""{"projects": "wrong type"}""").isEmpty())
    }

    @Test
    fun `ignores unknown fields for forward compatibility`() {
        val json = """{"projects":[{"id":"1","name":"A","directoryName":"a","futureField":42}]}"""
        val decoded = ProjectRegistryCodec.decode(json)
        assertEquals(1, decoded.size)
        assertEquals("A", decoded.single().name)
    }

    @Test
    fun `in memory registry stores and replaces projects`() {
        val registry = InMemoryProjectRegistry()
        assertTrue(registry.load().isEmpty())

        registry.save(projects)
        assertEquals(2, registry.load().size)

        registry.save(projects.take(1))
        assertEquals(1, registry.load().size)
    }

    @Test
    fun `project display name falls back to the directory name`() {
        val project = Project(id = "1", name = "  ", directoryName = "fallback")
        assertEquals("fallback", project.displayName)
        assertNotEquals("", project.displayName)
    }
}
