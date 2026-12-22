package com.zirakusa.gatewayhub.assistant.agent

import java.io.File

/** Several files replaced together, or none of them. */
internal object AtomicFiles {
    /**
     * Writes every file as «name.restore», then moves each current one to «name.prev» and the new one in. If any step
     * fails, what was moved goes back and the new files are deleted. The «.prev» copies go only when all is in place.
     */
    fun replace(dir: File, files: Map<String, String>): Boolean {
        val fresh = files.mapValues { (name, _) -> File(dir, "$name.restore") }
        try {
            for ((name, text) in files) fresh.getValue(name).writeText(text)
        } catch (_: Exception) {
            fresh.values.forEach { it.delete() }
            return false
        }
        val moved = mutableListOf<String>()
        val placed = mutableListOf<String>()
        for (name in files.keys) {
            val target = File(dir, name); val prev = File(dir, "$name.prev")
            prev.delete()
            val keptOld = !target.exists() || target.renameTo(prev)
            if (keptOld && target.exists().not()) moved += name
            if (!keptOld || !fresh.getValue(name).renameTo(target)) {
                // Back as it was.
                for (n in placed) File(dir, n).delete()
                for (n in moved) File(dir, "$n.prev").takeIf { it.exists() }?.renameTo(File(dir, n))
                fresh.values.forEach { it.delete() }
                return false
            }
            placed += name
        }
        files.keys.forEach { File(dir, "$it.prev").delete() }
        return true
    }
}
