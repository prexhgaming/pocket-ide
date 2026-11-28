package com.pocketide.data.local

import android.content.Context
import com.pocketide.domain.model.Project
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Serializable wrapper so the registry is a single JSON document. */
@Serializable
data class ProjectList(val projects: List<Project> = emptyList())

/**
 * Pure JSON codec for the project registry. Kept free of Android types so the format can be
 * unit-tested; the Android-backed registry only adds SharedPreferences storage.
 */
object ProjectRegistryCodec {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(projects: List<Project>): String =
        json.encodeToString(ProjectList.serializer(), ProjectList(projects))

    /** Decodes the registry, returning an empty list for blank or corrupted documents. */
    fun decode(raw: String?): List<Project> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(ProjectList.serializer(), raw).projects }
            .getOrElse { emptyList() }
    }
}

/** Storage abstraction for the project registry. */
interface ProjectRegistry {
    fun load(): List<Project>
    fun save(projects: List<Project>)
}

/** SharedPreferences-backed registry used by the app. */
class SharedPreferencesProjectRegistry(context: Context) : ProjectRegistry {

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun load(): List<Project> = ProjectRegistryCodec.decode(preferences.getString(KEY_PROJECTS, null))

    override fun save(projects: List<Project>) {
        preferences.edit().putString(KEY_PROJECTS, ProjectRegistryCodec.encode(projects)).apply()
    }

    companion object {
        const val PREFERENCES_NAME = "pocketide_projects"
        private const val KEY_PROJECTS = "projects_json"
    }
}

/** In-memory registry used by unit tests and previews. */
class InMemoryProjectRegistry(initial: List<Project> = emptyList()) : ProjectRegistry {

    private var projects: List<Project> = initial

    override fun load(): List<Project> = projects

    override fun save(projects: List<Project>) {
        this.projects = projects
    }
}
