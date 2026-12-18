package com.v2ray.ang.ui.main

import java.io.File
import kotlin.system.exitProcess

// Standalone QA only. stdin stays local and no input, native diagnostics,
// endpoint, certificate or parsed credentials are printed or written to disk.
fun main() {
    try {
        val source = TunnelProfiles.read(System.`in`)
        require(OpenAttachment.next(source) == null)
        val profile = TunnelProfiles.parse(source) as OpenSpec
        val core = File(File(object {}.javaClass.protectionDomain.codeSource.location.toURI()).parentFile, "evaluate")
        val process = ProcessBuilder(core.absolutePath, if (profile.hasCertificate) "cert" else "login")
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            process.outputStream.use { it.write(profile.engineText.toByteArray()) }
            if (process.waitFor() != 0) {
                println("Profile parser accepted, core evaluation rejected")
                exitProcess(3)
            }
        } finally { process.destroy() }
        println("Profile parser and offline core evaluation accepted")
    } catch (e: ProfileError) {
        val line = Regex("خط ([0-9]+)").find(e.hint)?.groupValues?.get(1) ?: "unknown"
        println("Parser rejected, line $line")
        exitProcess(2)
    } catch (_: Exception) {
        println("Import or evaluator unavailable")
        exitProcess(4)
    }
}
