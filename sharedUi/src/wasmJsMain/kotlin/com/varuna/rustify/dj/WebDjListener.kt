package com.varuna.rustify.dj

import com.varuna.rustify.ui.WebLocale

/**
 * Browser speech input using the Web Speech API. Supported by Chromium-based browsers; availability
 * is detected at runtime because Firefox/Safari builds may not expose SpeechRecognition.
 */
class WebDjListener : DjListener {
    private var listening = false

    override fun isAvailable(): Boolean = supported()

    override fun listen(languageTag: String, onResult: (String) -> Unit, onError: () -> Unit) {
        stop()
        if (!startRecognition(languageTag.ifBlank { WebLocale.tag }, onResult, onError)) {
            onError()
        } else {
            listening = true
        }
    }

    override fun stop() {
        if (listening) stopRecognition()
        listening = false
    }
}

private fun supported(): Boolean = js(
    """(function() {
        if (typeof window === 'undefined') return false;
        var C = window.SpeechRecognition || window.webkitSpeechRecognition;
        if (!C) return false;
        try { return 'processLocally' in new C(); } catch (_) { return false; }
    })()"""
)

private fun startRecognition(
    language: String,
    onResult: (String) -> Unit,
    onError: () -> Unit
): Boolean = js(
    """(function(language, onResult, onError) {
        var C = window.SpeechRecognition || window.webkitSpeechRecognition;
        if (!C) return false;
        try {
            var r = new C();
            if (!("processLocally" in r)) return false;
            r.processLocally = true;
            r.lang = language;
            r.maxAlternatives = 1;
            r.interimResults = false;
            r.continuous = false;
            r.onresult = function(e) {
                var phrase = e && e.results && e.results[0] && e.results[0][0]
                    ? e.results[0][0].transcript : '';
                if (phrase) onResult(phrase); else onError();
            };
            r.onerror = function() { onError(); };
            r.onend = function() { window.__rustifyDjRecognition = null; };
            window.__rustifyDjRecognition = r;
            r.start();
            return true;
        } catch (_) { return false; }
    })(language, onResult, onError)"""
)

private fun stopRecognition(): Unit = js(
    "(function() { if (window.__rustifyDjRecognition) { try { window.__rustifyDjRecognition.abort(); } catch (_) {} window.__rustifyDjRecognition = null; } })()"
)
