package com.replicated.launcher

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Requires ELF64 little-endian AArch64 with every PT_LOAD aligned to 16 KB or more. */
object ElfCheck {
    private const val EM_AARCH64 = 183
    private const val PT_LOAD = 1
    private const val MIN_ALIGN = 16384L

    fun requireCompatible(file: File) {
        RandomAccessFile(file, "r").use { input ->
            fun read(offset: Long, size: Int): ByteBuffer {
                val bytes = ByteArray(size)
                input.seek(offset)
                input.readFully(bytes)
                return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            }

            val header = read(0, 64)
            require(header.getInt(0) == 0x464C457F) { "${file.name}: not ELF" }
            require(header.get(4).toInt() == 2 && header.get(5).toInt() == 1) {
                "${file.name}: not 64-bit little-endian"
            }
            require(header.getShort(18).toInt() == EM_AARCH64) { "${file.name}: not arm64" }

            val tableOffset = header.getLong(32)
            val entrySize = header.getShort(54).toInt() and 0xFFFF
            val count = header.getShort(56).toInt() and 0xFFFF
            require(entrySize >= 56 && count > 0) { "${file.name}: bad program headers" }

            var loads = 0
            for (index in 0 until count) {
                val entry = read(tableOffset + index.toLong() * entrySize, 56)
                if (entry.getInt(0) != PT_LOAD) continue
                loads++
                require(entry.getLong(48) >= MIN_ALIGN) { "${file.name}: not 16 KB aligned" }
            }
            require(loads > 0) { "${file.name}: no loadable segments" }
        }
    }
}
