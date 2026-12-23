package com.varuna.rustify.dj

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-shot Windows speech recognition through SAPI.
 *
 * PowerShell is resolved without relying on PATH because GUI-launched applications may inherit
 * a restricted environment. The recognizer is always disposed and no audio is written to disk.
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

        val requestedLocale = languageTag.ifBlank { Locale.getDefault().toLanguageTag() }
            .replace('_', '-')
            .replace("'", "''")
        val language = requestedLocale.substringBefore('-')
        val script = """
            [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new()
            Add-Type -AssemblyName System.Speech
            ${'recognizer = $null
            try {
              $installed = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers()
              $info = $installed | Where-Object {
                $_.Culture.Name -eq '${'' -or
                $_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer = ${'null
            try {
              $installed = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers()
              $info = $installed | Where-Object {
                $_.Culture.Name -eq '${'' -or
                $_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null
            try {
              ${'installed = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers()
              $info = $installed | Where-Object {
                $_.Culture.Name -eq '${'' -or
                $_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}installed = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers()
              ${'info = $installed | Where-Object {
                $_.Culture.Name -eq '${'' -or
                $_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info = ${'installed | Where-Object {
                $_.Culture.Name -eq '${'' -or
                $_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}installed | Where-Object {
                ${'_.Culture.Name -eq '${'' -or
                $_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Culture.Name -eq '${'' -or
                ${'_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Culture.TwoLetterISOLanguageName -eq '\${language}'
              } | Select-Object -First 1
              if (${'null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -eq ${'info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              ${'recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info)
              ${'recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.SetInputToDefaultAudioDevice()
              ${'result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result = ${'recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result -and -not [string]::IsNullOrWhiteSpace(${'result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)) {
                [Console]::WriteLine(${'result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Exception.Message)
              exit 2
            } finally {
              if (${'null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer) { ${'recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: ${'failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                $_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}' -or
                ${'_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Culture.TwoLetterISOLanguageName -eq '${''
              } | Select-Object -First 1
              if (${'null -eq $info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -eq ${'info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info) {
                throw "No Windows speech recognition language installed for \${requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              ${'recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info)
              ${'recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.SetInputToDefaultAudioDevice()
              ${'result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result = ${'recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result -and -not [string]::IsNullOrWhiteSpace(${'result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)) {
                [Console]::WriteLine(${'result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Exception.Message)
              exit 2
            } finally {
              if (${'null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer) { ${'recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: ${'failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if ($null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{language}'
              } | Select-Object -First 1
              if (${'null -eq $info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -eq ${'info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info) {
                throw "No Windows speech recognition language installed for ${'. Install the matching Speech language feature in Windows Settings."
              }
              ${'recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info)
              ${'recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.SetInputToDefaultAudioDevice()
              ${'result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result = ${'recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result -and -not [string]::IsNullOrWhiteSpace(${'result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)) {
                [Console]::WriteLine(${'result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Exception.Message)
              exit 2
            } finally {
              if (${'null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer) { ${'recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: ${'failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}{requestedLocale}. Install the matching Speech language feature in Windows Settings."
              }
              ${'recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'info)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}info)
              ${'recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.SetInputToDefaultAudioDevice()
              ${'result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result = ${'recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result -and -not [string]::IsNullOrWhiteSpace(${'result.Text)) {
                [Console]::WriteLine($result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)) {
                [Console]::WriteLine(${'result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}result.Text)
              } else {
                exit 3
              }
            } catch {
              [Console]::Error.WriteLine(${'_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}_.Exception.Message)
              exit 2
            } finally {
              if (${'null -ne $recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}null -ne ${'recognizer) { $recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer) { ${'recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: $failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}recognizer.Dispose() }
            }
        """.trimIndent()

        Thread({
            var child: Process? = null
            var recognizedText: String? = null
            var failure: String? = null
            try {
                child = ProcessBuilder(
                    shell, "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShell(script)
                ).redirectErrorStream(true).start()
                process = child

                val finished = child.waitFor(18, TimeUnit.SECONDS)
                if (!finished) child.destroyForcibly()
                val output = BufferedReader(InputStreamReader(child.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }

                if (finished && child.exitValue() == 0 && output.isNotBlank()) {
                    recognizedText = output
                } else {
                    failure = output.ifBlank { "recognition timed out or returned no speech" }
                }
            } catch (e: Throwable) {
                failure = e.message ?: "speech recognition failed"
            } finally {
                child?.destroy()
                // Release the one-shot session BEFORE invoking callbacks. The callback may
                // immediately re-arm recognition; cleanup must not deactivate that new session.
                val shouldNotify = active.compareAndSet(true, false)
                if (process === child) process = null
                if (shouldNotify) {
                    recognizedText?.let(onResult) ?: run {
                        System.err.println("Rustify DJ speech recognition: ${'failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
}failure")
                        onError()
                    }
                }
            }
        }, "rustify-dj-speech").apply {
            isDaemon = true
            start()
        }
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

        // Do not spawn a shell from isAvailable(): it may be called on the UI thread.
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence()
            .map { File(it, "powershell.exe") }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: "powershell.exe"
    }

    private fun encodePowerShell(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
}
