package com.varuna.rustify.dj

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-shot Windows speech recognition through SAPI. PowerShell is resolved independently of PATH
 * (Windows applications launched from a GUI do not always inherit the shell's PATH).
 */
class DesktopDjListener : DjListener {
    @Volatile private var process: Process? = null
    private val active = AtomicBoolean(false)

    override fun isAvailable(): Boolean = isWindows() && powershellCandidate() != null

    override fun listen(languageTag: String, onResult: (String) -> Unit, onError: () -> Unit) {
        stop()
        val shell = powershellCandidate()
        if (!isWindows() || shell == null || !active.compareAndSet(false, true)) {
            onError()
            return
        }

        val locale = languageTag.ifBlank { Locale.getDefault().toLanguageTag() }
            .substringBefore('_')
            .replace("'", "''")
        val script = """
            [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new()
            Add-Type -AssemblyName System.Speech
            ${'$'}recognizer = ${'$'}null
            try {
              ${'$'}culture = [System.Globalization.CultureInfo]::GetCultureInfo('${locale}')
              ${'$'}installed = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers()
              ${'$'}info = ${'$'}installed | Where-Object { ${'$'}_.Culture.Name -eq ${' | Select-Object -First 1
              if (${'$'}null -eq ${'$'}info) {
                throw "No Windows speech recognition language installed for ${locale}. Install the matching Speech language feature in Windows Settings."
              }
              ${'$'}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'$'}info)
              ${'$'}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'$'}recognizer.SetInputToDefaultAudioDevice()
              ${'$'}result = ${'$'}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'$'}null -ne ${'$'}result -and -not [string]::IsNullOrWhiteSpace(${'$'}result.Text)) {
                [Console]::WriteLine(${'$'}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'$'}_.Exception.Message)
              exit 2
            } finally {
              if (${'$'}null -ne ${'$'}recognizer) { ${'$'}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }
                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                if (active.get()) {
                    if (finished && child.exitValue() == 0 && output.isNotBlank()) onResult(output)
                    else {
                        System.err.println("Rustify DJ speech recognition: ${output.ifBlank { "recognition timed out or returned no speech" }}")
                        onError()
                    }
                }
            } catch (e: Throwable) {
                if (active.get()) {
                    System.err.println("Rustify DJ speech recognition failed: ${e.message}")
                    onError()
                }
            } finally {
                child?.destroy()
                active.set(false)
                process = null
            }
        }, "rustify-dj-speech").apply { isDaemon = true; start() }
    }

    override fun stop() {
        active.set(false)
        process?.destroyForcibly()
        process = null
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").lowercase(Locale.ROOT).contains("windows")

    private fun powershellCandidate(): String? {
        val root = System.getenv("SystemRoot") ?: System.getenv("WINDIR")
        if (!root.isNullOrBlank()) {
            val systemPowerShell = File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (systemPowerShell.isFile) return systemPowerShell.absolutePath
            val sysnativePowerShell = File(root, "Sysnative\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (sysnativePowerShell.isFile) return sysnativePowerShell.absolutePath
        }
        // Do not spawn a shell from isAvailable(): it is called on the UI thread when the mic is tapped.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe" // ProcessBuilder reports a missing executable asynchronously.
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}culture.Name -or ${' | Select-Object -First 1
              if (${'$'}null -eq ${'$'}info) {
                throw "No Windows speech recognition language installed for ${locale}. Install the matching Speech language feature in Windows Settings."
              }
              ${'$'}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'$'}info)
              ${'$'}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'$'}recognizer.SetInputToDefaultAudioDevice()
              ${'$'}result = ${'$'}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'$'}null -ne ${'$'}result -and -not [string]::IsNullOrWhiteSpace(${'$'}result.Text)) {
                [Console]::WriteLine(${'$'}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'$'}_.Exception.Message)
              exit 2
            } finally {
              if (${'$'}null -ne ${'$'}recognizer) { ${'$'}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }
                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                if (active.get()) {
                    if (finished && child.exitValue() == 0 && output.isNotBlank()) onResult(output)
                    else {
                        System.err.println("Rustify DJ speech recognition: ${output.ifBlank { "recognition timed out or returned no speech" }}")
                        onError()
                    }
                }
            } catch (e: Throwable) {
                if (active.get()) {
                    System.err.println("Rustify DJ speech recognition failed: ${e.message}")
                    onError()
                }
            } finally {
                child?.destroy()
                active.set(false)
                process = null
            }
        }, "rustify-dj-speech").apply { isDaemon = true; start() }
    }

    override fun stop() {
        active.set(false)
        process?.destroyForcibly()
        process = null
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").lowercase(Locale.ROOT).contains("windows")

    private fun powershellCandidate(): String? {
        val root = System.getenv("SystemRoot") ?: System.getenv("WINDIR")
        if (!root.isNullOrBlank()) {
            val systemPowerShell = File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (systemPowerShell.isFile) return systemPowerShell.absolutePath
            val sysnativePowerShell = File(root, "Sysnative\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (sysnativePowerShell.isFile) return sysnativePowerShell.absolutePath
        }
        // Do not spawn a shell from isAvailable(): it is called on the UI thread when the mic is tapped.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe" // ProcessBuilder reports a missing executable asynchronously.
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Culture.TwoLetterISOLanguageName -eq ${' | Select-Object -First 1
              if (${'$'}null -eq ${'$'}info) {
                throw "No Windows speech recognition language installed for ${locale}. Install the matching Speech language feature in Windows Settings."
              }
              ${'$'}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'$'}info)
              ${'$'}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'$'}recognizer.SetInputToDefaultAudioDevice()
              ${'$'}result = ${'$'}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'$'}null -ne ${'$'}result -and -not [string]::IsNullOrWhiteSpace(${'$'}result.Text)) {
                [Console]::WriteLine(${'$'}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'$'}_.Exception.Message)
              exit 2
            } finally {
              if (${'$'}null -ne ${'$'}recognizer) { ${'$'}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }
                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                if (active.get()) {
                    if (finished && child.exitValue() == 0 && output.isNotBlank()) onResult(output)
                    else {
                        System.err.println("Rustify DJ speech recognition: ${output.ifBlank { "recognition timed out or returned no speech" }}")
                        onError()
                    }
                }
            } catch (e: Throwable) {
                if (active.get()) {
                    System.err.println("Rustify DJ speech recognition failed: ${e.message}")
                    onError()
                }
            } finally {
                child?.destroy()
                active.set(false)
                process = null
            }
        }, "rustify-dj-speech").apply { isDaemon = true; start() }
    }

    override fun stop() {
        active.set(false)
        process?.destroyForcibly()
        process = null
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").lowercase(Locale.ROOT).contains("windows")

    private fun powershellCandidate(): String? {
        val root = System.getenv("SystemRoot") ?: System.getenv("WINDIR")
        if (!root.isNullOrBlank()) {
            val systemPowerShell = File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (systemPowerShell.isFile) return systemPowerShell.absolutePath
            val sysnativePowerShell = File(root, "Sysnative\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (sysnativePowerShell.isFile) return sysnativePowerShell.absolutePath
        }
        // Do not spawn a shell from isAvailable(): it is called on the UI thread when the mic is tapped.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe" // ProcessBuilder reports a missing executable asynchronously.
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}culture.TwoLetterISOLanguageName } | Select-Object -First 1
              if (${'$'}null -eq ${'$'}info) {
                throw "No Windows speech recognition language installed for ${locale}. Install the matching Speech language feature in Windows Settings."
              }
              ${'$'}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'$'}info)
              ${'$'}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'$'}recognizer.SetInputToDefaultAudioDevice()
              ${'$'}result = ${'$'}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'$'}null -ne ${'$'}result -and -not [string]::IsNullOrWhiteSpace(${'$'}result.Text)) {
                [Console]::WriteLine(${'$'}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'$'}_.Exception.Message)
              exit 2
            } finally {
              if (${'$'}null -ne ${'$'}recognizer) { ${'$'}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }
                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                if (active.get()) {
                    if (finished && child.exitValue() == 0 && output.isNotBlank()) onResult(output)
                    else {
                        System.err.println("Rustify DJ speech recognition: ${output.ifBlank { "recognition timed out or returned no speech" }}")
                        onError()
                    }
                }
            } catch (e: Throwable) {
                if (active.get()) {
                    System.err.println("Rustify DJ speech recognition failed: ${e.message}")
                    onError()
                }
            } finally {
                child?.destroy()
                active.set(false)
                process = null
            }
        }, "rustify-dj-speech").apply { isDaemon = true; start() }
    }

    override fun stop() {
        active.set(false)
        process?.destroyForcibly()
        process = null
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").lowercase(Locale.ROOT).contains("windows")

    private fun powershellCandidate(): String? {
        val root = System.getenv("SystemRoot") ?: System.getenv("WINDIR")
        if (!root.isNullOrBlank()) {
            val systemPowerShell = File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (systemPowerShell.isFile) return systemPowerShell.absolutePath
            val sysnativePowerShell = File(root, "Sysnative\\WindowsPowerShell\\v1.0\\powershell.exe")
            if (sysnativePowerShell.isFile) return sysnativePowerShell.absolutePath
        }
        // Do not spawn a shell from isAvailable(): it is called on the UI thread when the mic is tapped.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe" // ProcessBuilder reports a missing executable asynchronously.
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
