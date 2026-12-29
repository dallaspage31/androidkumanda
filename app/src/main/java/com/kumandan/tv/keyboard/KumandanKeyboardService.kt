package com.kumandan.tv.keyboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kumandan.tv.keyboard.KeyboardLayoutModel.KeyAction
import com.kumandan.tv.keyboard.KeyboardLayoutModel.KeySpec
import com.kumandan.tv.keyboard.KeyboardLayoutModel.KeyboardMode
import com.kumandan.tv.keyboard.KeyboardLayoutModel.NavDir
import java.util.Locale

/**
 * Lightweight, emoji-free, D-Pad wrap-friendly & active-microphone Android TV keyboard.
 */
class KumandanKeyboardService : InputMethodService() {

    private val uiHandler = Handler(Looper.getMainLooper())

    private var rootLayout: LinearLayout? = null
    private var topBarRow: LinearLayout? = null
    private var gridRowsContainer: LinearLayout? = null
    private var statusTextView: TextView? = null
    private var btnMicView: TextView? = null

    private val topButtons = mutableListOf<TextView>()
    private val topActions = mutableListOf<() -> Unit>()
    private val keyViews = mutableListOf<List<TextView>>()
    private var currentRows: List<List<KeySpec>> = emptyList()

    private var currentMode: KeyboardMode = KeyboardMode.LETTERS_LOWER
    private var isUrlField: Boolean = false
    private var isPasswordField: Boolean = false
    private var imeActionLabel: String = "ARA"
    private var imeActionId: Int = EditorInfo.IME_ACTION_SEARCH

    // activeZone: 0 = top Mic/Chips bar, 1 = keyboard key grid
    private var activeZone: Int = 1
    private var topIndex: Int = 0
    private var gridRow: Int = 0
    private var gridCol: Int = 0
    private var prevActiveZone: Int = -1
    private var prevTopIndex: Int = -1
    private var prevGridRow: Int = -1
    private var prevGridCol: Int = -1

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening: Boolean = false

    private var centerLongPressFired: Boolean = false
    private val swallowedUpKeyCodes = mutableSetOf<Int>()

    private val longPressRunnable = Runnable {
        if (!isInputViewShown) return@Runnable
        if (activeZone == 1 && gridRow in currentRows.indices && gridCol in currentRows[gridRow].indices) {
            val spec = currentRows[gridRow][gridCol]
            when (spec.action) {
                KeyAction.BACKSPACE -> {
                    centerLongPressFired = true
                    deleteWordBeforeCursor()
                }
                KeyAction.TEXT -> {
                    if (currentMode == KeyboardMode.LETTERS_LOWER && spec.output.length == 1) {
                        centerLongPressFired = true
                        commitTextSafe(toTurkishUpper(spec.output))
                    }
                }
                else -> Unit
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        VoiceResultBus.setListener { res ->
            uiHandler.post {
                applyVoiceResult(res.text, res.submit)
            }
        }
    }

    override fun onDestroy() {
        VoiceResultBus.setListener(null)
        stopSpeechRecognition()
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean {
        // Keep webpages / movie search boxes clearly visible above the keyboard
        return false
    }

    override fun onCreateInputView(): View {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1120"))
            setPadding(
                (18 * density).toInt(),
                (8 * density).toInt(),
                (18 * density).toInt(),
                (8 * density).toInt()
            )
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (6 * density).toInt()
            }
        }
        topBarRow = topBar
        root.addView(topBar)

        val gridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        gridRowsContainer = gridContainer
        root.addView(gridContainer)

        val legend = TextView(this).apply {
            text = "Kısayollar: Kırmızı/Arama = Mikrofon  |  Geri Sar = Sil  |  İleri Sar = Boşluk  |  Oynat/Yeşil = Tamam  |  Sol-Sağ Uç = Hızlı Geçiş"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (5 * density).toInt(), 0, 0)
        }
        root.addView(legend)

        rootLayout = root
        rebuildTopBar()
        rebuildGridRows()
        refreshFocusVisuals()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inspectEditorInfo(info)
        currentMode = KeyboardMode.LETTERS_LOWER
        activeZone = 1
        gridRow = 0
        gridCol = 0
        rebuildTopBar()
        rebuildGridRows()
        refreshFocusVisuals()

        VoiceResultBus.consumePending()?.let { pending ->
            applyVoiceResult(pending.text, pending.submit)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        uiHandler.removeCallbacks(longPressRunnable)
        stopSpeechRecognition()
        swallowedUpKeyCodes.clear()
        super.onFinishInputView(finishingInput)
    }

    private fun inspectEditorInfo(info: EditorInfo?) {
        if (info == null) {
            isUrlField = false
            isPasswordField = false
            imeActionLabel = "ARA"
            imeActionId = EditorInfo.IME_ACTION_SEARCH
            return
        }
        val inputType = info.inputType
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val cls = inputType and InputType.TYPE_MASK_CLASS

        isUrlField = cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_URI ||
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
            )
        isPasswordField = cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )

        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        imeActionId = when (action) {
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_DONE -> action
            else -> EditorInfo.IME_ACTION_GO
        }
        imeActionLabel = when (imeActionId) {
            EditorInfo.IME_ACTION_GO -> "GİT"
            EditorInfo.IME_ACTION_SEARCH -> "ARA"
            EditorInfo.IME_ACTION_SEND -> "GÖNDER"
            EditorInfo.IME_ACTION_NEXT -> "SONRAKİ"
            else -> "TAMAM"
        }
    }

    private fun rebuildTopBar() {
        val bar = topBarRow ?: return
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        bar.removeAllViews()
        topButtons.clear()
        topActions.clear()

        val micBtn = makeKeyTextView(
            label = if (isListening) "Dinleniyor..." else "Mikrofon (Sesle Yaz)",
            textSizeSp = 12.5f,
            bold = true
        ).apply {
            setPadding((14 * density).toInt(), (6 * density).toInt(), (14 * density).toInt(), (6 * density).toInt())
        }
        btnMicView = micBtn
        topButtons.add(micBtn)
        topActions.add { toggleMicrophoneInput() }
        bar.addView(
            micBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (34 * density).toInt()
            ).apply { marginEnd = (8 * density).toInt() }
        )

        val chips = KeyboardLayoutModel.quickChipsFor(isUrlField = isUrlField, isPasswordField = isPasswordField)
        for (chip in chips) {
            val chipView = makeKeyTextView(label = chip, textSizeSp = 12f, bold = false).apply {
                setPadding((10 * density).toInt(), (5 * density).toInt(), (10 * density).toInt(), (5 * density).toInt())
            }
            topButtons.add(chipView)
            topActions.add { insertQuickChip(chip) }
            bar.addView(
                chipView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    (32 * density).toInt()
                ).apply { marginEnd = (6 * density).toInt() }
            )
        }

        val statusTv = TextView(this).apply {
            text = if (isListening) "Konuşun..." else ""
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setSingleLine()
            setPadding((6 * density).toInt(), 0, (6 * density).toInt(), 0)
        }
        statusTextView = statusTv
        bar.addView(statusTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val hideBtn = makeKeyTextView(label = "Gizle", textSizeSp = 12f, bold = true).apply {
            setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
        }
        topButtons.add(hideBtn)
        topActions.add {
            stopSpeechRecognition()
            requestHideSelf(0)
        }
        bar.addView(
            hideBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (34 * density).toInt()
            )
        )

        topIndex = topIndex.coerceIn(0, (topButtons.size - 1).coerceAtLeast(0))
        for (i in topButtons.indices) {
            topButtons[i].setOnClickListener {
                activeZone = 0
                topIndex = i
                refreshFocusVisuals()
                topActions.getOrNull(i)?.invoke()
            }
        }
        prevActiveZone = -1
    }

    private fun rebuildGridRows() {
        val container = gridRowsContainer ?: return
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        container.removeAllViews()
        currentRows = KeyboardLayoutModel.buildRows(currentMode, imeActionLabel)

        val rowsBuilt = mutableListOf<List<TextView>>()
        val keyHeight = (36 * density).toInt()
        val keyMargin = (3 * density).toInt()

        for (rIdx in currentRows.indices) {
            val rowSpec = currentRows[rIdx]
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rIdx < currentRows.lastIndex) bottomMargin = (4 * density).toInt()
                }
            }
            val rowViews = mutableListOf<TextView>()
            for (cIdx in rowSpec.indices) {
                val keySpec = rowSpec[cIdx]
                val tv = makeKeyTextView(
                    label = keySpec.label,
                    textSizeSp = if (keySpec.label.length > 2) 12.5f else 15f,
                    bold = keySpec.action != KeyAction.TEXT
                )
                tv.setOnClickListener {
                    activeZone = 1
                    gridRow = rIdx
                    gridCol = cIdx
                    refreshFocusVisuals()
                    executeKeySpec(keySpec)
                }
                rowViews.add(tv)
                rowLayout.addView(
                    tv,
                    LinearLayout.LayoutParams(0, keyHeight, keySpec.weight).apply {
                        if (cIdx < rowSpec.lastIndex) marginEnd = keyMargin
                    }
                )
            }
            rowsBuilt.add(rowViews)
            container.addView(rowLayout)
        }
        keyViews.clear()
        keyViews.addAll(rowsBuilt)

        gridRow = gridRow.coerceIn(0, (currentRows.size - 1).coerceAtLeast(0))
        val rowLen = currentRows.getOrNull(gridRow)?.size ?: 1
        gridCol = gridCol.coerceIn(0, (rowLen - 1).coerceAtLeast(0))
        prevActiveZone = -1
    }

    private fun makeKeyTextView(label: String, textSizeSp: Float, bold: Boolean): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setSingleLine()
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            isClickable = true
            isFocusable = false
        }
    }

    private fun styleTopButton(i: Int, focused: Boolean, density: Float) {
        val btn = topButtons.getOrNull(i) ?: return
        val isMic = (i == 0)
        val bgColor = when {
            isMic && isListening -> Color.parseColor("#DC2626")
            focused -> Color.parseColor("#0284C7")
            isMic -> Color.parseColor("#0F766E")
            else -> Color.parseColor("#1E293B")
        }
        btn.background = keyDrawable(bgColor, focused, density)
        btn.setTextColor(if (focused) Color.WHITE else Color.parseColor("#E2E8F0"))
    }

    private fun styleGridKey(r: Int, c: Int, focused: Boolean, density: Float) {
        val tv = keyViews.getOrNull(r)?.getOrNull(c) ?: return
        val spec = currentRows.getOrNull(r)?.getOrNull(c) ?: return
        val baseColor = when (spec.action) {
            KeyAction.ENTER_SUBMIT -> Color.parseColor("#059669")
            KeyAction.CLEAR -> Color.parseColor("#7F1D1D")
            KeyAction.BACKSPACE,
            KeyAction.SHIFT,
            KeyAction.TOGGLE_SYMBOLS -> Color.parseColor("#334155")
            KeyAction.SPACE -> Color.parseColor("#1E293B")
            KeyAction.TEXT -> Color.parseColor("#172033")
        }
        val bg = if (focused) Color.parseColor("#0284C7") else baseColor
        tv.background = keyDrawable(bg, focused, density)
        tv.setTextColor(if (focused) Color.WHITE else Color.parseColor("#F1F5F9"))
    }

    private fun refreshFocusVisuals(fullRedraw: Boolean = false) {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        if (fullRedraw || prevActiveZone == -1) {
            for (i in topButtons.indices) {
                styleTopButton(i, activeZone == 0 && topIndex == i, density)
            }
            for (r in keyViews.indices) {
                val rowList = keyViews[r]
                for (c in rowList.indices) {
                    styleGridKey(r, c, activeZone == 1 && gridRow == r && gridCol == c, density)
                }
            }
        } else {
            if (prevActiveZone == 0) {
                styleTopButton(prevTopIndex, false, density)
            } else if (prevActiveZone == 1) {
                styleGridKey(prevGridRow, prevGridCol, false, density)
            }
            if (activeZone == 0) {
                styleTopButton(topIndex, true, density)
            } else if (activeZone == 1) {
                styleGridKey(gridRow, gridCol, true, density)
            }
        }
        prevActiveZone = activeZone
        prevTopIndex = topIndex
        prevGridRow = gridRow
        prevGridCol = gridCol
    }

    private fun keyDrawable(fillColor: Int, focused: Boolean, density: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = 6f * density
            setStroke(
                ((if (focused) 2.5f else 1f) * density).toInt(),
                Color.parseColor(if (focused) "#38BDF8" else "#334155")
            )
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isInputViewShown) {
            return super.onKeyDown(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                moveDirectional(NavDir.LEFT)
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                moveDirectional(NavDir.RIGHT)
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                moveDirectional(NavDir.UP)
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                moveDirectional(NavDir.DOWN)
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER -> {
                if (event.repeatCount == 0) {
                    centerLongPressFired = false
                    uiHandler.removeCallbacks(longPressRunnable)
                    uiHandler.postDelayed(longPressRunnable, 450L)
                }
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (event.repeatCount == 0) {
                    stopSpeechRecognition()
                    requestHideSelf(0)
                }
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                performBackspace()
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (event.repeatCount == 0) commitTextSafe(" ")
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_PROG_GREEN -> {
                if (event.repeatCount == 0) performEnterSubmit()
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
            KeyEvent.KEYCODE_PROG_RED,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_VOICE_ASSIST -> {
                if (event.repeatCount == 0) toggleMicrophoneInput()
                swallowedUpKeyCodes.add(keyCode)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isInputViewShown && !swallowedUpKeyCodes.contains(keyCode)) {
            return super.onKeyUp(keyCode, event)
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            uiHandler.removeCallbacks(longPressRunnable)
            if (swallowedUpKeyCodes.remove(keyCode)) {
                if (!centerLongPressFired) {
                    triggerFocusedButton()
                }
                centerLongPressFired = false
                return true
            }
        }
        if (swallowedUpKeyCodes.remove(keyCode)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun moveDirectional(dir: NavDir) {
        if (activeZone == 0) {
            val topSize = topButtons.size.coerceAtLeast(1)
            when (dir) {
                NavDir.LEFT -> topIndex = (topIndex - 1 + topSize) % topSize
                NavDir.RIGHT -> topIndex = (topIndex + 1) % topSize
                NavDir.DOWN -> {
                    activeZone = 1
                    gridRow = 0
                    val r0Size = currentRows.firstOrNull()?.size ?: 1
                    val ratio = if (topSize > 1) topIndex.toFloat() / (topSize - 1) else 0f
                    gridCol = (ratio * (r0Size - 1)).toInt().coerceIn(0, (r0Size - 1).coerceAtLeast(0))
                }
                NavDir.UP -> Unit
            }
            refreshFocusVisuals()
            return
        }

        if (dir == NavDir.UP && gridRow == 0) {
            activeZone = 0
            val r0Size = currentRows.firstOrNull()?.size ?: 1
            val topSize = topButtons.size.coerceAtLeast(1)
            val ratio = if (r0Size > 1) gridCol.toFloat() / (r0Size - 1) else 0f
            topIndex = (ratio * (topSize - 1)).toInt().coerceIn(0, topSize - 1)
            refreshFocusVisuals()
            return
        }

        val (nr, nc) = KeyboardLayoutModel.moveFocus(currentRows, gridRow, gridCol, dir)
        gridRow = nr
        gridCol = nc
        refreshFocusVisuals()
    }

    private fun triggerFocusedButton() {
        if (activeZone == 0) {
            topActions.getOrNull(topIndex)?.invoke()
            return
        }
        val spec = currentRows.getOrNull(gridRow)?.getOrNull(gridCol) ?: return
        executeKeySpec(spec)
    }

    private fun executeKeySpec(spec: KeySpec) {
        when (spec.action) {
            KeyAction.TEXT,
            KeyAction.SPACE -> commitTextSafe(spec.output)
            KeyAction.SHIFT -> {
                currentMode = if (currentMode == KeyboardMode.LETTERS_UPPER) {
                    KeyboardMode.LETTERS_LOWER
                } else {
                    KeyboardMode.LETTERS_UPPER
                }
                rebuildGridRows()
                refreshFocusVisuals()
            }
            KeyAction.TOGGLE_SYMBOLS -> {
                currentMode = if (currentMode == KeyboardMode.SYMBOLS_WEB) {
                    KeyboardMode.LETTERS_LOWER
                } else {
                    KeyboardMode.SYMBOLS_WEB
                }
                rebuildGridRows()
                refreshFocusVisuals()
            }
            KeyAction.BACKSPACE -> performBackspace()
            KeyAction.CLEAR -> clearAllInputText()
            KeyAction.ENTER_SUBMIT -> performEnterSubmit()
        }
    }

    private fun commitTextSafe(text: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
    }

    private fun insertQuickChip(chip: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val needsSpace = !isUrlField &&
            !chip.startsWith(".") &&
            !chip.startsWith("http") &&
            before.isNotEmpty() &&
            !before.last().isWhitespace()
        ic.commitText(if (needsSpace) " $chip" else chip, 1)
    }

    private fun performBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun deleteWordBeforeCursor() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(32, 0)?.toString() ?: ""
        if (before.isEmpty()) return
        var count = 0
        var idx = before.length - 1
        while (idx >= 0 && before[idx].isWhitespace()) {
            count++
            idx--
        }
        while (idx >= 0 && !before[idx].isWhitespace()) {
            count++
            idx--
        }
        if (count > 0) {
            ic.deleteSurroundingText(count, 0)
        }
    }

    private fun clearAllInputText() {
        val ic = currentInputConnection ?: return
        val beforeLen = ic.getTextBeforeCursor(500, 0)?.length ?: 0
        val afterLen = ic.getTextAfterCursor(500, 0)?.length ?: 0
        if (beforeLen > 0 || afterLen > 0) {
            ic.deleteSurroundingText(beforeLen, afterLen)
        }
    }

    private fun performEnterSubmit() {
        val ic = currentInputConnection ?: return
        val handled = ic.performEditorAction(imeActionId)
        if (!handled) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        requestHideSelf(0)
    }

    private fun toggleMicrophoneInput() {
        if (isListening) {
            stopSpeechRecognition()
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPerm || !SpeechRecognizer.isRecognitionAvailable(this)) {
            launchVoiceCaptureDialogFallback()
            return
        }

        try {
            stopSpeechRecognition()
            val sr = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    updateMicUi("Dinleniyor... Konuşun")
                }

                override fun onBeginningOfSpeech() {
                    updateMicUi("Ses algılandı...")
                }

                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    updateMicUi("Çevriliyor...")
                }

                override fun onError(error: Int) {
                    val shouldFallback = error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                    stopSpeechRecognition()
                    if (shouldFallback) {
                        launchVoiceCaptureDialogFallback()
                    } else {
                        statusTextView?.text = "Ses alınamadı (kod $error)"
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val part = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (part.isNotEmpty()) {
                        statusTextView?.text = part
                    }
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    stopSpeechRecognition()
                    if (text.isNotEmpty()) {
                        applyVoiceResult(text, submit = false)
                    } else {
                        statusTextView?.text = "Anlaşılamadı, tekrar deneyin."
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale("tr", "TR").toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            isListening = true
            updateMicUi("Mikrofon açılıyor...")
            sr.startListening(intent)
        } catch (_: Throwable) {
            stopSpeechRecognition()
            launchVoiceCaptureDialogFallback()
        }
    }

    private fun updateMicUi(status: String) {
        btnMicView?.text = if (isListening) "Dinleniyor..." else "Mikrofon (Sesle Yaz)"
        statusTextView?.text = status
        styleTopButton(0, activeZone == 0 && topIndex == 0, resources.displayMetrics.density.coerceAtLeast(1f))
    }

    private fun stopSpeechRecognition() {
        isListening = false
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
        }
        speechRecognizer = null
        btnMicView?.text = "Mikrofon (Sesle Yaz)"
        styleTopButton(0, activeZone == 0 && topIndex == 0, resources.displayMetrics.density.coerceAtLeast(1f))
    }

    private fun launchVoiceCaptureDialogFallback() {
        try {
            val intent = Intent(this, VoiceCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(VoiceCaptureActivity.EXTRA_FOR_IME, true)
                putExtra(VoiceCaptureActivity.EXTRA_AUTO_SUBMIT, false)
                putExtra(VoiceCaptureActivity.EXTRA_PROMPT, "Klavyeye Sesle Yaz (Türkçe)")
            }
            startActivity(intent)
        } catch (_: Throwable) {
            statusTextView?.text = "Ses penceresi açılamadı."
        }
    }

    private fun applyVoiceResult(rawText: String, submit: Boolean) {
        val text = if (isUrlField) {
            rawText.lowercase(Locale("tr", "TR")).replace(" ", "")
        } else {
            rawText.trim()
        }
        if (text.isEmpty()) return

        val ic = currentInputConnection
        if (ic == null) {
            VoiceResultBus.publish(text, submit)
            return
        }
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val needsSpace = !isUrlField && before.isNotEmpty() && !before.last().isWhitespace()
        ic.commitText(if (needsSpace) " $text" else text, 1)
        statusTextView?.text = text
        if (submit) {
            performEnterSubmit()
        }
    }

    private fun toTurkishUpper(ch: String): String {
        return when (ch) {
            "i" -> "İ"
            "ı" -> "I"
            "ğ" -> "Ğ"
            "ü" -> "Ü"
            "ş" -> "Ş"
            "ö" -> "Ö"
            "ç" -> "Ç"
            else -> ch.uppercase(Locale.US)
        }
    }
}
