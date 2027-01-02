package com.agam.pixelhub.university

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The last timetable and attendance read from Amizone, kept in one JSON file on the phone. */
class UniversityStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val tmp = File(file.parentFile, "${file.name}.tmp")
    private val lock = Mutex()

    /** What was saved, or nothing at all when the file is missing or damaged. */
    suspend fun load(): UniversityData = locked {
        runCatching { json.decodeFromString(UniversityData.serializer(), file.readText()) }
            .getOrDefault(UniversityData())
    }

    /** Replaces the file in one step, so a failed write (an IOException) keeps the old data. */
    suspend fun save(data: UniversityData) = locked {
        tmp.writeText(json.encodeToString(UniversityData.serializer(), data))
        // Not File.renameTo: it only returns false on failure, and on Windows won't overwrite.
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        Unit
    }

    suspend fun clear() = locked {
        file.delete()
        tmp.delete()
        Unit
    }

    private suspend fun <T> locked(block: () -> T): T =
        withContext(Dispatchers.IO) { lock.withLock { block() } }
}
