package com.kumandan.tv.keyboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kumandan.tv.R
import java.util.Locale

class VoiceCaptureActivity : AppCompatActivity() {

    private lateinit var titleText: TextView
    private lateinit var statusText: TextView
    private lateinit var partialText: TextView
    private lateinit var btnRetry: Button
    private lateinit var btnConfirm: Button
    private lateinit var btnCancel: Button

    private var speechRecognizer: SpeechRecognizer? = null
    private var lastRecognizedText: String = ""
    private var forIme: Boolean = false
    private var autoSubmit: Boolean = false
    private var triedIntentFallback: Boolean = false

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginRecognition()
        } else {
            if (!launchRecognizerIntentFallback()) {
                statusText.text =
                    "Mikrofon izni verilmedi. Ayarlar veya Hızlandır (ADB) sekmesinden izin verip tekrar deneyin."
                btnRetry.requestFocus()
            }
        }
    }

    private val systemSpeechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val matches = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val text = matches?.firstOrNull()?.trim().orEmpty()
        if (res.resultCode == Activity.RESULT_OK && text.isNotEmpty()) {
            deliverAndFinish(text)
        } else {
            statusText.text = "Sesli giriş tamamlanamadı. Tekrar deneyin."
            btnRetry.requestFocus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        forIme = intent?.getBooleanExtra(EXTRA_FOR_IME, false) ?: false
        autoSubmit = intent?.getBooleanExtra(EXTRA_AUTO_SUBMIT, true) ?: true
        val prompt = intent?.getStringExtra(EXTRA_PROMPT)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "Sesli Arama ve Yazma (Türkçe)"

        buildUi(prompt)

        val hasAudioPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasAudioPerm) {
            beginRecognition()
        } else {
            statusText.text = "Mikrofon izni isteniyor..."
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun buildUi(prompt: String) {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val pad = (22 * density).toInt()
        val gap = (12 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            minimumWidth = (460 * density).toInt()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                cornerRadius = 14f * density
                setStroke((2 * density).toInt(), Color.parseColor("#38BDF8"))
            }
        }

        titleText = TextView(this).apply {
            text = prompt
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        root.addView(titleText)

        statusText = TextView(this).apply {
            text = "Mikrofon hazırlanıyor..."
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        root.addView(statusText)

        partialText = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding((14 * density).toInt(), (12 * density).toInt(), (14 * density).toInt(), (12 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = 8f * density
                setStroke((1 * density).toInt(), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = gap
                bottomMargin = gap
            }
        }
        root.addView(partialText)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        btnRetry = Button(this).apply {
            text = "Tekrar Dinle"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.tv_focus_selector)
            setOnClickListener {
                lastRecognizedText = ""
                partialText.text = ""
                beginRecognition()
            }
        }
        btnConfirm = Button(this).apply {
            text = if (forIme || !autoSubmit) "Yaz" else "Ara"
            isAllCaps = false
            isEnabled = false
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.tv_btn_success_selector)
            setOnClickListener {
                if (lastRecognizedText.isNotBlank()) {
                    deliverAndFinish(lastRecognizedText)
                }
            }
        }
        btnCancel = Button(this).apply {
            text = "Vazgeç"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.tv_btn_danger_selector)
            setOnClickListener {
                setResult(Activity.RESULT_CANCELED)
                finish()
            }
        }

        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = (8 * density).toInt()
        }
        val lpEnd = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        btnRow.addView(btnRetry, lp)
        btnRow.addView(btnConfirm, lp)
        btnRow.addView(btnCancel, lpEnd)
        root.addView(btnRow)

        setContentView(root)
    }

    private fun beginRecognition() {
        destroyRecognizer()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            if (!launchRecognizerIntentFallback()) {
                showMissingSpeechEngineHint()
            }
            return
        }

        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    statusText.text = "Dinleniyor... Kumandadaki mikrofona konuşun"
                    statusText.setTextColor(Color.parseColor("#22C55E"))
                }

                override fun onBeginningOfSpeech() {
                    statusText.text = "Ses algılandı..."
                }

                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    statusText.text = "Metne çevriliyor..."
                    statusText.setTextColor(Color.parseColor("#38BDF8"))
                }

                override fun onError(error: Int) {
                    if (lastRecognizedText.isNotBlank()) {
                        deliverAndFinish(lastRecognizedText)
                        return
                    }
                    if ((error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) &&
                        !triedIntentFallback &&
                        launchRecognizerIntentFallback()
                    ) {
                        return
                    }
                    statusText.setTextColor(Color.parseColor("#FBBF24"))
                    statusText.text = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Ses anlaşılamadı. 'Tekrar Dinle'ye basın."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Ses servisi ağa bağlanamadı (hata $error)."
                        SpeechRecognizer.ERROR_AUDIO -> "Mikrofon sesi alınamadı (hata $error)."
                        else -> "Ses tanıma hatası ($error). Tekrar deneyin."
                    }
                    btnRetry.requestFocus()
                }

                override fun onResults(results: Bundle?) {
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = list?.firstOrNull()?.trim().orEmpty()
                    if (best.isNotEmpty()) {
                        deliverAndFinish(best)
                    } else if (lastRecognizedText.isNotBlank()) {
                        deliverAndFinish(lastRecognizedText)
                    } else {
                        statusText.text = "Metin algılanamadı. Tekrar deneyin."
                        btnRetry.requestFocus()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = list?.firstOrNull()?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        lastRecognizedText = text
                        partialText.text = text
                        btnConfirm.isEnabled = true
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val recogIntent = buildSpeechIntent()
            statusText.text = "Dinleme başlatılıyor..."
            sr.startListening(recogIntent)
            btnCancel.requestFocus()
        } catch (_: Throwable) {
            if (!launchRecognizerIntentFallback()) {
                showMissingSpeechEngineHint()
            }
        }
    }

    private fun buildSpeechIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale("tr", "TR").toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_PROMPT, titleText.text.toString())
        }
    }

    private fun launchRecognizerIntentFallback(): Boolean {
        if (triedIntentFallback) return false
        triedIntentFallback = true
        val intent = buildSpeechIntent()
        val resolved = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) ?: return false
        if (resolved.activityInfo == null) return false
        return try {
            systemSpeechLauncher.launch(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun showMissingSpeechEngineHint() {
        statusText.setTextColor(Color.parseColor("#F87171"))
        statusText.text =
            "TV'de ses tanıma motoru kapalı görünüyor. Kumandan -> Hızlandır (ADB) -> PartnerKey/Uygulama menüsünden 'Google Asistan (katniss)' paketini aktif bırakın."
        btnCancel.requestFocus()
    }

    private fun deliverAndFinish(text: String) {
        val clean = text.trim()
        if (forIme) {
            VoiceResultBus.publish(clean, submit = autoSubmit)
        }
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_VOICE_TEXT, clean))
        finish()
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
        }
        speechRecognizer = null
    }

    override fun onDestroy() {
        destroyRecognizer()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_FOR_IME = "extra_for_ime"
        const val EXTRA_PROMPT = "extra_prompt"
        const val EXTRA_AUTO_SUBMIT = "extra_auto_submit"
        const val EXTRA_VOICE_TEXT = "extra_voice_text"
    }
}
