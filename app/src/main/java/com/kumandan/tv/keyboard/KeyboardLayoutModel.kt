package com.kumandan.tv.keyboard

/**
 * Pure, emoji-free, Android-free keyboard grid layout and D-Pad wrap navigation logic.
 */
object KeyboardLayoutModel {

    enum class KeyboardMode {
        LETTERS_LOWER,
        LETTERS_UPPER,
        SYMBOLS_WEB
    }

    enum class NavDir {
        LEFT,
        RIGHT,
        UP,
        DOWN
    }

    enum class KeyAction {
        TEXT,
        SHIFT,
        TOGGLE_SYMBOLS,
        SPACE,
        BACKSPACE,
        CLEAR,
        ENTER_SUBMIT
    }

    data class KeySpec(
        val label: String,
        val output: String = label,
        val action: KeyAction = KeyAction.TEXT,
        val weight: Float = 1f
    )

    fun buildRows(mode: KeyboardMode, actionLabel: String = "ARA"): List<List<KeySpec>> {
        return when (mode) {
            KeyboardMode.LETTERS_LOWER -> listOf(
                listOf("q", "w", "e", "r", "t", "y", "u", "ı", "o", "p", "ğ", "ü").map { KeySpec(it) },
                listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ş", "i", ".").map { KeySpec(it) },
                listOf(
                    KeySpec("BÜYÜK", "", KeyAction.SHIFT, weight = 1.25f),
                    KeySpec("z"), KeySpec("x"), KeySpec("c"), KeySpec("v"), KeySpec("b"),
                    KeySpec("n"), KeySpec("m"), KeySpec("ö"), KeySpec("ç"), KeySpec("/"),
                    KeySpec("SİL", "", KeyAction.BACKSPACE, weight = 1.25f)
                ),
                bottomRow(modeLabel = "123", auxLabel = "-", auxOutput = "-", actionLabel = actionLabel)
            )

            KeyboardMode.LETTERS_UPPER -> listOf(
                listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P", "Ğ", "Ü").map { KeySpec(it) },
                listOf("A", "S", "D", "F", "G", "H", "J", "K", "L", "Ş", "İ", ".").map { KeySpec(it) },
                listOf(
                    KeySpec("küçük", "", KeyAction.SHIFT, weight = 1.25f),
                    KeySpec("Z"), KeySpec("X"), KeySpec("C"), KeySpec("V"), KeySpec("B"),
                    KeySpec("N"), KeySpec("M"), KeySpec("Ö"), KeySpec("Ç"), KeySpec("/"),
                    KeySpec("SİL", "", KeyAction.BACKSPACE, weight = 1.25f)
                ),
                bottomRow(modeLabel = "123", auxLabel = "_", auxOutput = "_", actionLabel = actionLabel)
            )

            KeyboardMode.SYMBOLS_WEB -> listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "-", "_").map { KeySpec(it) },
                listOf("@", "#", "?", "=", "&", ":", "/", ".", ",", ";", "(", ")").map { KeySpec(it) },
                listOf(
                    KeySpec("ABC", "", KeyAction.TOGGLE_SYMBOLS, weight = 1.25f),
                    KeySpec("+"), KeySpec("*"), KeySpec("!"), KeySpec("%"), KeySpec("'"),
                    KeySpec("\""), KeySpec("https://", "https://", weight = 1.35f),
                    KeySpec(".nl"), KeySpec(".to"), KeySpec(".live"),
                    KeySpec("SİL", "", KeyAction.BACKSPACE, weight = 1.25f)
                ),
                bottomRow(modeLabel = "ABC", auxLabel = ".biz", auxOutput = ".biz", actionLabel = actionLabel)
            )
        }
    }

    private fun bottomRow(
        modeLabel: String,
        auxLabel: String,
        auxOutput: String,
        actionLabel: String
    ): List<KeySpec> {
        return listOf(
            KeySpec(modeLabel, "", KeyAction.TOGGLE_SYMBOLS, weight = 1.4f),
            KeySpec(auxLabel, auxOutput, KeyAction.TEXT, weight = 1.1f),
            KeySpec("BOŞLUK", " ", KeyAction.SPACE, weight = 4.6f),
            KeySpec(".com", ".com", KeyAction.TEXT, weight = 1.5f),
            KeySpec("TEMİZLE", "", KeyAction.CLEAR, weight = 1.6f),
            KeySpec(actionLabel.ifBlank { "TAMAM" }, "", KeyAction.ENTER_SUBMIT, weight = 2.0f)
        )
    }

    fun quickChipsFor(isUrlField: Boolean, isPasswordField: Boolean): List<String> {
        if (isPasswordField) return emptyList()
        return if (isUrlField) {
            listOf("https://", "www.", ".com", ".nl", ".to", ".live", ".biz")
        } else {
            listOf("izle", "türkçe dublaj", "altyazılı", "1080p", ".com")
        }
    }

    /**
     * Navigates a jagged key grid with horizontal wrap-around and proportional vertical mapping.
     * Note: pressing UP from row 0 stays on row 0 (so the IME service can route UP to the top Mic/Chip bar).
     */
    fun moveFocus(
        rows: List<List<KeySpec>>,
        row: Int,
        col: Int,
        dir: NavDir
    ): Pair<Int, Int> {
        if (rows.isEmpty()) return 0 to 0
        val safeRow = row.coerceIn(0, rows.lastIndex)
        val curRowList = rows[safeRow]
        if (curRowList.isEmpty()) return safeRow to 0
        val safeCol = col.coerceIn(0, curRowList.lastIndex)

        return when (dir) {
            NavDir.LEFT -> {
                val nextCol = if (safeCol > 0) safeCol - 1 else curRowList.lastIndex
                safeRow to nextCol
            }
            NavDir.RIGHT -> {
                val nextCol = if (safeCol < curRowList.lastIndex) safeCol + 1 else 0
                safeRow to nextCol
            }
            NavDir.UP -> {
                if (safeRow == 0) {
                    0 to safeCol
                } else {
                    val targetRow = safeRow - 1
                    targetRow to mapColumnProportionally(curRowList, safeCol, rows[targetRow])
                }
            }
            NavDir.DOWN -> {
                if (safeRow == rows.lastIndex) {
                    safeRow to safeCol
                } else {
                    val targetRow = safeRow + 1
                    targetRow to mapColumnProportionally(curRowList, safeCol, rows[targetRow])
                }
            }
        }
    }

    private fun mapColumnProportionally(
        fromRow: List<KeySpec>,
        fromCol: Int,
        toRow: List<KeySpec>
    ): Int {
        if (toRow.isEmpty()) return 0
        val fromRatio = normalizedCenter(fromRow, fromCol)
        var bestCol = 0
        var bestDist = Float.MAX_VALUE
        for (i in toRow.indices) {
            val d = kotlin.math.abs(normalizedCenter(toRow, i) - fromRatio)
            if (d < bestDist) {
                bestDist = d
                bestCol = i
            }
        }
        return bestCol
    }

    private fun normalizedCenter(row: List<KeySpec>, col: Int): Float {
        val total = row.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1f)
        var before = 0f
        for (i in 0 until col) {
            before += row[i].weight
        }
        return (before + row[col].weight * 0.5f) / total
    }

    fun containsEmojiOrPictograph(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp == 0xFE0F ||
                cp == 0x200D
            ) {
                return true
            }
            i += Character.charCount(cp)
        }
        return false
    }
}
