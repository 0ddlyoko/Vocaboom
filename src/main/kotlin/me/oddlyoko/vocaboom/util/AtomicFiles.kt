package me.oddlyoko.vocaboom.util

import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Writes through a sibling temp file then renames it, so a crash mid-write never leaves a truncated file. */
fun Path.writeStringAtomically(text: String) = writeBytesAtomically(text.toByteArray(StandardCharsets.UTF_8))

/** [writeStringAtomically] for content that is not UTF-8 text, such as a `.properties` file. */
fun Path.writeBytesAtomically(bytes: ByteArray) {
    val temp = resolveSibling("$fileName.tmp")
    Files.write(temp, bytes)
    try {
        Files.move(temp, this, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (ignored: AtomicMoveNotSupportedException) {
        Files.move(temp, this, StandardCopyOption.REPLACE_EXISTING)
    }
}

/** Keeps an unreadable save as `<name>.broken` so the next save cannot silently overwrite the only copy. */
fun Path.keepBrokenCopy(): Path {
    val copy = resolveSibling("$fileName.broken")
    Files.copy(this, copy, StandardCopyOption.REPLACE_EXISTING)
    return copy
}
