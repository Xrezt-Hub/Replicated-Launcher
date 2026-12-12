package com.replicated.launcher

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

data class JavaRuntime(val home: File, val version: String)

class RuntimePackageManager(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val root = File(context.filesDir, "runtimes")
    private val active = File(root, "active")

    fun current(): JavaRuntime? {
        if (!active.isFile) return null
        val home = File(root, active.readText().trim())
        return if (File(home, JVM).isFile) JavaRuntime(home, version(home)) else null
    }

    /** Imports a .zip of an Android (bionic) arm64 JDK. Blocking; call off the main thread. */
    fun import(uri: Uri): JavaRuntime {
        root.mkdirs()
        val staging = File(root, "staging-${UUID.randomUUID()}")
        try {
            val input = requireNotNull(resolver.openInputStream(uri)) { "Cannot open file" }
            input.use { extract(it, staging) }

            val home = findHome(staging)
            val version = version(home)
            val major = version.substringBefore('.').substringBefore('+').substringBefore('-')
            require((major.toIntOrNull() ?: 0) >= 17) { "Java 17 or newer required, got $version" }

            home.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".so") }
                .forEach(ElfCheck::requireCompatible)

            val protected = protectedFiles(home)
            File(home, HASHES).writeText(
                protected.joinToString("\n") { "${sha256(it)} ${it.relativeTo(home).path}" }
            )
            protected.forEach { check(it.setReadOnly()) { "Cannot protect ${it.name}" } }

            val id = "jdk-${UUID.randomUUID()}"
            val target = File(root, id)
            check(home.renameTo(target)) { "Cannot install runtime" }

            val pending = File(root, "active.tmp")
            pending.writeText(id)
            check(pending.renameTo(active)) { "Cannot activate runtime" }

            root.listFiles()
                ?.filter { it.isDirectory && it.name != id && it != staging }
                ?.forEach { it.deleteRecursively() }
            return JavaRuntime(target, version)
        } finally {
            staging.deleteRecursively()
        }
    }

    fun verify(runtime: JavaRuntime) {
        val expected = File(runtime.home, HASHES).readLines().associate {
            it.substringAfter(' ') to it.substringBefore(' ')
        }
        val actual = protectedFiles(runtime.home)
        require(actual.size == expected.size) { "Runtime file set changed; import it again" }
        actual.forEach {
            require(expected[it.relativeTo(runtime.home).path] == sha256(it)) {
                "${it.name} was modified; import the runtime again"
            }
        }
    }

    private fun extract(source: InputStream, destination: File) {
        check(destination.mkdirs()) { "Cannot create staging directory" }
        val base = destination.canonicalPath + File.separator
        var total = 0L
        var entries = 0
        val buffer = ByteArray(1 shl 16)
        ZipInputStream(source.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= MAX_ENTRIES) { "Too many files in archive" }
                val out = File(destination, entry.name)
                require(out.canonicalPath.startsWith(base)) { "Unsafe path: ${entry.name}" }
                if (entry.isDirectory) {
                    out.mkdirs()
                    continue
                }
                out.parentFile?.mkdirs()
                out.outputStream().use { sink ->
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_BYTES) { "Archive is too large" }
                        sink.write(buffer, 0, count)
                    }
                }
            }
        }
        require(entries > 0) { "Not a zip archive" }
    }

    private fun findHome(staging: File): File {
        val candidates = listOf(staging) + staging.listFiles().orEmpty().filter { it.isDirectory }
        return requireNotNull(
            candidates.firstOrNull {
                File(it, JVM).isFile && File(it, "lib/modules").isFile && File(it, "release").isFile
            }
        ) { "No JDK found (need $JVM, lib/modules and release)" }
    }

    private fun version(home: File): String =
        File(home, "release").readLines()
            .firstOrNull { it.startsWith("JAVA_VERSION=") }
            ?.substringAfter('=')?.trim('"')
            ?: error("release file has no JAVA_VERSION")

    private fun protectedFiles(home: File): List<File> =
        home.walkTopDown()
            .filter { it.isFile && (it.name.endsWith(".so") || it.name == "modules") }
            .sortedBy { it.path }
            .toList()

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        file.inputStream().use {
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val JVM = "lib/server/libjvm.so"
        const val HASHES = "hashes.sha256"
        const val MAX_ENTRIES = 20_000
        const val MAX_BYTES = 1L shl 30
    }
}
