package com.varuna.rustify.dj

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Windows desktop speech input backed by the built-in System.Speech recognizer (SAPI).
 * Recognition is one-shot, uses the selected locale, and never records audio to disk.
 */
class DesktopDjListener : DjListener {
    @Volatile private var process: Process? = null
    private val active = AtomicBoolean(false)

    override fun isAvailable(): Boolean =
        System.getProperty("os.name").lowercase(Locale.ROOT).contains("windows") &&
            runCatching {
                val p = ProcessBuilder("where.exe", "powershell.exe").redirectErrorStream(true).start()
                p.waitFor() == 0
            }.getOrDefault(false)

    override fun listen(languageTag: String, onResult: (String) -> Unit, onError: () -> Unit) {
        stop()
        if (!isAvailable() || !active.compareAndSet(false, true)) {
            onError()
            return
        }
        val locale = languageTag.ifBlank { Locale.getDefault().toLanguageTag() }
            .replace("'", "''")
        val script = """
            [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new()
            Add-Type -AssemblyName System.Speech
            ${'recognizer = $null
            try {
              $culture = [System.Globalization.CultureInfo]::GetCultureInfo('$locale')
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($culture)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}recognizer = ${'null
            try {
              $culture = [System.Globalization.CultureInfo]::GetCultureInfo('$locale')
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($culture)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}null
            try {
              ${'culture = [System.Globalization.CultureInfo]::GetCultureInfo('$locale')
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($culture)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}culture = [System.Globalization.CultureInfo]::GetCultureInfo('${'locale')
              $recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($culture)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}locale')
              ${'recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new($culture)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}recognizer = [System.Speech.Recognition.SpeechRecognitionEngine]::new(${'culture)
              $recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}culture)
              ${'recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              $recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}recognizer.LoadGrammar([System.Speech.Recognition.DictationGrammar]::new())
              ${'recognizer.SetInputToDefaultAudioDevice()
              $result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}recognizer.SetInputToDefaultAudioDevice()
              ${'result = $recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}result = ${'recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if ($null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}recognizer.Recognize([TimeSpan]::FromSeconds(15))
              if (${'null -ne $result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}null -ne ${'result -and -not [string]::IsNullOrWhiteSpace($result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}result -and -not [string]::IsNullOrWhiteSpace(${'result.Text)) {
                [Console]::WriteLine($result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}result.Text)) {
                [Console]::WriteLine(${'result.Text)
              }
            } catch {
              [Console]::Error.WriteLine($_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}result.Text)
              }
            } catch {
              [Console]::Error.WriteLine(${'_.Exception.Message)
              exit 2
            } finally {
              if ($null -ne $recognizer) { $recognizer.Dispose() }
            }
}_.Exception.Message)
              exit 2
            } finally {
              if (${'null -ne $recognizer) { $recognizer.Dispose() }
            }
}null -ne ${'recognizer) { $recognizer.Dispose() }
            }
}recognizer) { ${'recognizer.Dispose() }
            }
}recognizer.Dispose() }
            }
        """.trimIndent()
        Thread({
            try {
                val p = ProcessBuilder(
                    "powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-Command", script
                ).redirectErrorStream(true).start()
                process = p
                val output = BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8))
                    .use { it.readText().trim() }
                val exit = p.waitFor()
                if (active.get()) {
                    if (exit == 0 && output.isNotBlank()) onResult(output) else onError()
                }
                if (exit != 0 && output.isNotBlank()) {
                    System.err.println("Rustify DJ speech recognition: $output")
                }
            } catch (_: Throwable) {
                if (active.get()) onError()
            } finally {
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
}
