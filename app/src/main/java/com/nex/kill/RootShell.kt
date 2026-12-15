package com.nex.kill

import java.util.concurrent.TimeUnit

object RootShell {
    fun isRoot(): Boolean = try {
        val p = Runtime.getRuntime().exec("su")
        p.outputStream.use { it.write("id\nexit\n".toByteArray()) }
        if (p.waitFor(6, TimeUnit.SECONDS)) {
            p.inputStream.bufferedReader().readText().contains("uid=0")
        } else {
            p.destroy()
            false
        }
    } catch (e: Exception) {
        false
    }

    fun run(cmds: List<String>): Boolean = try {
        val p = Runtime.getRuntime().exec("su")
        p.outputStream.use { o ->
            for (c in cmds) o.write((c + "\n").toByteArray())
            o.write("exit\n".toByteArray())
        }
        if (p.waitFor(40, TimeUnit.SECONDS)) {
            true
        } else {
            p.destroy()
            false
        }
    } catch (e: Exception) {
        false
    }
}
