package com.digihori.pgp.player

import com.digihori.pgp.core.api.DisplaySymbol
import com.digihori.pgp.core.api.InputResult
import com.digihori.pgp.core.api.OperatingMode
import com.digihori.pgp.core.api.PocketKey
import com.digihori.pgp.core.emulator.machine.pc1245.Pc1245BasicDialect
import com.digihori.pgp.core.emulator.machine.pc1245.Pc1245RamCall
import com.digihori.pgp.core.rom.MachineId
import com.digihori.pgp.core.source.basic.BasicCodeMeaning
import com.digihori.pgp.input.HostKeyState
import com.digihori.pgp.player.skin.PlayerSkinCatalog
import com.digihori.pgp.player.skin.SkinDefinition
import com.digihori.pgp.player.skin.withFixedModeIndicators
import com.digihori.pgp.player.skin.withUpdatedKeyLayout

/** In-memory BASIC and machine-code preview for the Player. */
public class Pc1245TrialSession {
    private val machineId = MachineId("pc-1245")
    public val skin: SkinDefinition = requireNotNull(PlayerSkinCatalog.forMachine(machineId))
        .withUpdatedKeyLayout().withFixedModeIndicators()
    public val keyboard: PlayerKeyboard = requireNotNull(PlayerKeyboardCatalog.forMachine(machineId))

    private val keys = HostKeyState(::typeKey) { InputResult.Accepted }
    private val heldPhysicalKeys = mutableSetOf<String>()
    private var repeatingKey: RepeatingKey? = null
    private class RepeatingKey(val owner: String, val input: () -> Unit) {
        var remaining = REPEAT_DELAY_MS
    }
    private val line = StringBuilder()
    private val keywordSpans = mutableListOf<IntRange>()
    private val machine = Pc1245RamCall()
    private val basic = Pc1245TrialBasic(machine::peek, ::poke, ::call)
    private var position = 0
    private var viewStart = 0
    private var errorCode: Int? = null
    private var programError: ProgramError? = null
    private var listedLine: Pc1245TrialBasic.Line? = null
    private data class ProgramError(val number: Int, val statementOffset: Int)
    private var cursorVisible = true
    private var numericOutput = false
    private var callFromProgram = false
    public var operatingMode: OperatingMode = OperatingMode.RUN
        private set
    private var pendingRunPrompt = false
    public val isExecuting: Boolean get() = isCalling || basic.readyToStep || pendingRunPrompt
    private var displayingVideoRam = false
    private var shifted = false
    private var result: String? = null
    private var lastDirectInput: String? = null
    private var revision = 0L

    public val isCalling: Boolean get() = machine.state == Pc1245RamCall.State.RUNNING

    private val editing: Boolean get() = line.isNotEmpty()
    private val hasInputCursor: Boolean get() = editing || basic.inlineInputPrompt != null
    private val displayedCursor: Int get() = basic.inlineInputPrompt.orEmpty().length + position

    public val displayText: String
        get() = (result ?: if (editing) basic.inlineInputPrompt.orEmpty() + line else basic.inputPrompt.orEmpty())
            .drop(viewStart).take(COLUMNS)

    public fun toggleOperatingMode() {
        releaseAllKeys()
        machine.stop()
        basic.stop()
        clearEditor()
        shifted = false
        operatingMode = if (operatingMode == OperatingMode.RUN) OperatingMode.PROGRAM else OperatingMode.RUN
        if (operatingMode == OperatingMode.RUN) clearRunVideo()
        revision++
    }

    /** Only the block over an existing character blinks. */
    public fun blinkCursor(): Boolean {
        if (!hasInputCursor || position >= line.length) return false
        cursorVisible = !cursorVisible
        revision++
        return true
    }

    public fun press(keyName: String, owner: String): Boolean {
        val key = PocketKey.entries.find { it.name == keyName } ?: return false
        val originalShift = shifted
        if (keys.press(owner, key) != InputResult.Accepted) return false
        repeatingKey = when (key) {
            PocketKey.SHIFT, PocketKey.ENTER, PocketKey.BREAK, PocketKey.CLEAR -> null
            else -> RepeatingKey(owner) {
                val savedShift = shifted
                shifted = originalShift
                typeKey(key)
                shifted = savedShift
            }
        }
        return true
    }

    public fun release(owner: String) {
        keys.release(owner)
        stopRepeating(owner)
    }

    public fun releaseAllKeys() {
        keys.releaseAll()
        cancelPhysicalKeys()
        repeatingKey = null
    }

    public fun cancelPhysicalKeys() {
        if (repeatingKey?.owner?.let { it in heldPhysicalKeys } == true) repeatingKey = null
        heldPhysicalKeys.clear()
    }

    /** Hardware key events on hosts that do not supply native repeat events. */
    public fun physicalKey(text: String, owner: String, down: Boolean): Boolean {
        if (!down) {
            stopRepeating(owner)
            return heldPhysicalKeys.remove(owner)
        }
        if (owner in heldPhysicalKeys) return true
        if (!physicalInput(text, down = true)) return false
        heldPhysicalKeys.add(owner)
        repeatingKey = when (text) {
            "\r", "\n", "\u001b" -> null
            else -> RepeatingKey(owner) { physicalInput(text, down = true) }
        }
        return true
    }

    /** Advances the held key's repeat on the host's UI thread. */
    public fun advanceKeyRepeat(elapsedMilliseconds: Int): Boolean {
        val key = repeatingKey ?: return false
        key.remaining -= elapsedMilliseconds
        if (key.remaining > 0) return false
        key.remaining = (key.remaining + REPEAT_INTERVAL_MS).coerceAtLeast(1)
        val before = revision
        key.input()
        return revision != before
    }

    private fun stopRepeating(owner: String) {
        if (repeatingKey?.owner == owner) repeatingKey = null
    }

    /** Handles a layout-translated key from an external keyboard. */
    public fun physicalInput(text: String, down: Boolean): Boolean {
        val character = text.singleOrNull() ?: return false
        val control = when (character) {
            '\n', '\r' -> PocketKey.ENTER
            '\b' -> PocketKey.BACKSPACE
            '\u007f' -> PocketKey.DELETE
            '\u001c' -> PocketKey.LEFT
            '\u001d' -> PocketKey.RIGHT
            '\u001e' -> PocketKey.UP
            '\u001f' -> PocketKey.DOWN
            '\u001b' -> PocketKey.BREAK
            else -> null
        }
        val printable = when (character) {
            in 'a'..'z' -> character.uppercaseChar()
            '\\' -> '¥'
            else -> character
        }
        if (control == null && printable != ' ' && printable !in trialGlyphs) return false
        if (!down) return true
        if (control != null) {
            typeKey(control)
        } else if (!isExecuting && !basic.waitingForPrint) {
            appendCharacter(printable)
            shifted = false
            revision++
        }
        return true
    }

    /** Advances at most one CPU slice or a small batch of BASIC statements. */
    public fun advance(): Boolean {
        if (pendingRunPrompt) {
            clearRunVideo()
            revision++
            return true
        }
        if (isCalling) return advanceCall()
        if (!basic.readyToStep) return false
        repeat(BASIC_SLICE) {
            val previousDisplay = machine.displayRevision
            val wasDisplayingVideoRam = displayingVideoRam
            val output = try {
                basic.step()
            } catch (error: TrialBasicError) {
                showError(error.code)
                revision++
                return true
            }
            if (output != null) {
                result = output
                displayingVideoRam = false
                numericOutput = basic.numericOutput
                followCursor()
                revision++
                return true
            }
            val videoChanged = machine.displayRevision != previousDisplay ||
                (!wasDisplayingVideoRam && displayingVideoRam)
            if (!isCalling && !basic.active) {
                basic.finishIfDone()
                result = null
                finishRunVideo(videoChanged)
            }
            // Publish writes before another statement can replace the image or return to the prompt.
            if (videoChanged || isCalling || !basic.readyToStep) {
                revision++
                return true
            }
        }
        return false
    }

    public fun advanceCall(): Boolean {
        if (!isCalling) return false
        val previousDisplay = machine.displayRevision
        machine.advance()
        val videoChanged = machine.displayRevision != previousDisplay
        if (videoChanged) displayingVideoRam = true
        if (!isCalling) {
            if (machine.state == Pc1245RamCall.State.FAULTED) showError()
            else {
                result = if (callFromProgram) null else ">"
                basic.finishIfDone()
                if (!basic.active) finishRunVideo(videoChanged)
            }
            callFromProgram = false
        }
        if (isCalling && !videoChanged) return false
        revision++
        return true
    }

    private fun finishRunVideo(videoChanged: Boolean) {
        if (videoChanged) pendingRunPrompt = true else clearRunVideo()
    }

    private fun clearRunVideo() {
        machine.clearVideoRam()
        displayingVideoRam = false
        pendingRunPrompt = false
    }

    public fun displayFrame(): PlayerDisplayFrame {
        val dots = ByteArray(COLUMNS * GLYPH_WIDTH * ROWS)
        if (displayingVideoRam) {
            machine.copyDotColumns().forEachIndexed { column, bits ->
                for (row in 0 until ROWS) {
                    if (bits.toInt() and (1 shl row) != 0) dots[row * COLUMNS * GLYPH_WIDTH + column] = 1
                }
            }
        } else {
            val number = displayText
            val numericMarker = numericOutput && '.' !in number && 'E' !in number
            val text = when {
                errorCode == 4 || errorCode == 9 -> " $displayText"
                errorCode != null -> " ERROR $errorCode" + displayText.removePrefix("ERROR")
                displayText.startsWith("BREAK IN ") -> " $displayText"
                numericOutput -> {
                    val width = COLUMNS - if (numericMarker) 1 else 0
                    number.replace('E', 'ᴇ').take(width).padStart(width)
                }
                result == null && !editing && basic.waitingForInput -> basic.inputPrompt.orEmpty()
                result == null && !editing -> ">"
                else -> displayText
            }
            text.take(COLUMNS).forEachIndexed { cell, character ->
                val glyph = trialGlyphs[character] ?: return@forEachIndexed
                glyph.forEachIndexed { row, bits ->
                    for (column in 0 until GLYPH_WIDTH) {
                        if (bits.digitToInt(32) and (1 shl (GLYPH_WIDTH - 1 - column)) != 0) {
                            dots[row * COLUMNS * GLYPH_WIDTH + cell * GLYPH_WIDTH + column] = 1
                        }
                    }
                }
            }
            if (numericMarker) {
                val finalCell = (COLUMNS - 1) * GLYPH_WIDTH
                for (row in ROWS - 2 until ROWS) {
                    for (column in 1..2) dots[row * COLUMNS * GLYPH_WIDTH + finalCell + column] = 1
                }
            }
            if (hasInputCursor) {
                val cell = displayedCursor - viewStart
                if (cell in 0 until COLUMNS && position >= line.length) {
                    for (column in 0 until GLYPH_WIDTH) dots[(ROWS - 1) * COLUMNS * GLYPH_WIDTH + cell * GLYPH_WIDTH + column] = 1
                } else if (cell in 0 until COLUMNS && cursorVisible) {
                    for (row in 0 until ROWS) {
                        for (column in 0 until GLYPH_WIDTH) dots[row * COLUMNS * GLYPH_WIDTH + cell * GLYPH_WIDTH + column] = 1
                    }
                }
            }
        }
        val symbols = buildList {
            add(if (operatingMode == OperatingMode.RUN) DisplaySymbol.RUN else DisplaySymbol.PRO)
            if (shifted) add(DisplaySymbol.SHIFT)
            if (isExecuting || basic.active) add(DisplaySymbol.BUSY)
        }
        return PlayerDisplayFrame(COLUMNS, GLYPH_WIDTH, ROWS, 1, 1, 1, symbols, true, revision, dots)
    }

    private fun typeKey(key: PocketKey): InputResult {
        if (key == PocketKey.BREAK && (isCalling || basic.active || pendingRunPrompt)) {
            val number = basic.currentLine
            machine.stop()
            basic.stop()
            clearEditor()
            result = if (number == null) "BREAK" else "BREAK IN $number"
            shifted = false
            revision++
            return InputResult.Accepted
        }
        if (isExecuting || (basic.waitingForPrint && key != PocketKey.ENTER)) {
            return InputResult.UnsupportedKey(key)
        }
        when (key) {
            PocketKey.SHIFT -> {
                shifted = !shifted
                revision++
                return InputResult.Accepted
            }
            PocketKey.CLEAR, PocketKey.BREAK -> {
                clearEditor()
                if (operatingMode == OperatingMode.RUN && !basic.active) clearRunVideo()
            }
            PocketKey.ENTER -> submit()
            PocketKey.UP, PocketKey.DOWN -> {
                if (operatingMode != OperatingMode.PROGRAM) return InputResult.UnsupportedKey(key)
                val error = programError
                programError = null
                val failedLine = error?.let { basic.list(it.number)?.takeIf { entry -> entry.number == it.number } }
                if (error != null && failedLine != null) {
                    showLine(failedLine)
                    editListedLine(failedLine, error.statementOffset)
                } else {
                    val current = listedLine?.number
                    val previous = key == PocketKey.UP
                    val target = current?.let { it + if (previous) -1 else 1 } ?: if (previous) TRIAL_LINE_LIMIT else 1
                    basic.list(target, backwards = previous)?.let(::showLine)
                }
            }
            PocketKey.LEFT, PocketKey.RIGHT -> {
                val listed = listedLine
                val recall = lastDirectInput
                if (!shifted && key == PocketKey.LEFT && line.isEmpty() && recall != null) {
                    clearEditor()
                    line.append(recall)
                    position = line.length
                } else if (line.isEmpty() && listed != null) {
                    editListedLine(listed)
                } else if (shifted && key == PocketKey.LEFT) {
                    deleteAtCursor()
                } else if (shifted && key == PocketKey.RIGHT) {
                    if (line.length < MAX_LINE_LENGTH) replaceEditorText(position, position, " ")
                } else {
                    position = if (key == PocketKey.LEFT) previousPosition() else nextPosition()
                }
            }
            PocketKey.BACKSPACE -> if (position > 0) {
                val previous = previousPosition()
                replaceEditorText(previous, position, "")
                position = previous
            }
            PocketKey.DELETE -> deleteAtCursor()
            else -> {
                val character = when {
                    shifted && key in shiftedCharacters -> shiftedCharacters.getValue(key)
                    key in PocketKey.A..PocketKey.Z -> key.name[0]
                    key in PocketKey.NUM_0..PocketKey.NUM_9 -> key.name.last()
                    else -> plainCharacters[key] ?: return InputResult.UnsupportedKey(key)
                }
                appendCharacter(character)
            }
        }
        shifted = false
        cursorVisible = true
        followCursor()
        revision++
        return InputResult.Accepted
    }

    private fun appendCharacter(character: Char) {
        if (position == line.length && line.length >= MAX_LINE_LENGTH) return
        replaceEditorText(position, nextPosition(), character.toString())
        position++
        cursorVisible = true
        followCursor()
        result = null
        lastDirectInput = null
        errorCode = null
        displayingVideoRam = false
        numericOutput = false
    }

    private fun previousPosition(): Int =
        keywordSpans.firstOrNull { it.last + 1 == position }?.first ?: (position - 1).coerceAtLeast(0)

    private fun nextPosition(): Int =
        keywordSpans.firstOrNull { it.first == position }?.let { it.last + 1 }
            ?: (position + 1).coerceAtMost(line.length)

    private fun deleteAtCursor() {
        if (position < line.length) replaceEditorText(position, nextPosition(), "")
    }

    private fun replaceEditorText(start: Int, end: Int, replacement: String) {
        val change = replacement.length - (end - start)
        val spans = keywordSpans.listIterator()
        while (spans.hasNext()) {
            val span = spans.next()
            if (span.first >= end) spans.set((span.first + change)..(span.last + change))
            else if (span.last >= start) spans.remove()
        }
        line.deleteRange(start, end)
        line.insert(start, replacement)
    }

    private fun keywordSpans(text: CharSequence, statementStart: Int = 0): List<IntRange> = buildList {
        var index = statementStart
        var quoted = false
        while (index < text.length) {
            val character = text[index]
            if (character == '"') quoted = !quoted
            if (quoted || character !in 'A'..'Z') {
                index++
                continue
            }
            val word = keywords.firstOrNull { text.startsWith(it, index) }
            if (word == null) {
                index++
                continue
            }
            val start = index
            index += word.length
            while (text.getOrNull(index) == ' ') index++
            add(start until index)
            if (word == "REM") break
        }
    }

    private fun normalizeKeywordSpacing(statement: String): String {
        val spaces = mutableSetOf<Int>()
        for (span in keywordSpans(statement)) {
            val previous = statement.getOrNull(span.first - 1)
            if (previous != null && (previous.isLetterOrDigit() || previous in "$)\"")) {
                spaces.add(span.first)
            }
            val next = span.last + 1
            if (next < statement.length && statement[span.last] != ' ') spaces.add(next)
        }
        val normalized = StringBuilder(statement)
        for (offset in spaces.sortedDescending()) normalized.insert(offset, ' ')
        return normalized.toString()
    }

    private fun expandKeywordAbbreviations(statement: String): String =
        abbreviationTokens.replace(statement) { match ->
            keywordAbbreviations[match.value] ?: match.value
        }

    private fun compactPokeArguments(statement: String): String {
        val poke = keywordSpans(statement).firstOrNull {
            statement.substring(it.first, it.last + 1).trimEnd() == "POKE"
        } ?: return statement
        val end = poke.last + 1
        val arguments = statement.substring(end)
        if ('"' in arguments) return statement
        return statement.take(end) + arguments.replace(pokeFieldSeparator, ",")
    }

    private fun followCursor() {
        val cursor = displayedCursor
        viewStart = viewStart.coerceIn((cursor - COLUMNS + 1).coerceAtLeast(0), cursor)
    }

    private fun clearEditor() {
        line.clear()
        keywordSpans.clear()
        position = 0
        viewStart = 0
        errorCode = null
        result = null
        lastDirectInput = null
        listedLine = null
        displayingVideoRam = false
        pendingRunPrompt = false
        numericOutput = false
        cursorVisible = true
    }

    private fun showLine(entry: Pc1245TrialBasic.Line) {
        clearEditor()
        listedLine = entry
        result = "${entry.number}:${entry.statement}"
    }

    private fun editListedLine(entry: Pc1245TrialBasic.Line, statementOffset: Int = 0) {
        line.append(entry.text)
        val statementStart = entry.number.toString().length + 1
        position = statementStart + statementOffset.coerceAtMost(entry.statement.length)
        keywordSpans.addAll(keywordSpans(line, statementStart))
        result = null
    }

    private fun submit() {
        val input = line.toString().trimStart()
        val entered = if (!basic.waitingForInput && input.hasOpenTrialString()) input else input.trimEnd()
        if (basic.waitingForPrint) {
            basic.resumePrint()
            clearEditor()
            if (!basic.active) clearRunVideo()
            return
        }
        if (entered.isEmpty() && !basic.waitingForStringInput) {
            if (result != null && !basic.waitingForInput) {
                clearEditor()
                if (operatingMode == OperatingMode.RUN) clearRunVideo()
            }
            return
        }
        clearEditor()
        try {
            if (basic.waitingForInput) {
                basic.acceptInput(entered)
                result = basic.inputPrompt
                if (!basic.active) clearRunVideo()
                followCursor()
                return
            }
            val statement = expandKeywordAbbreviations(entered)
            val numbered = numberedLine.matchEntire(statement)
            val listing = listCommand.matchEntire(statement)
            when {
                numbered != null && operatingMode == OperatingMode.PROGRAM -> {
                    val number = numbered.groupValues[1].toIntOrNull() ?: trialBasicError(4)
                    val compact = programSpacing.replace(numbered.groupValues[2]) { match ->
                        when {
                            match.value.startsWith('"') -> match.value
                            match.value.isBlank() -> " "
                            else -> match.value.trim()
                        }
                    }
                    val body = compactPokeArguments(normalizeKeywordSpacing(compact))
                    basic.store(number, body)
                    if (body.isNotEmpty()) showLine(Pc1245TrialBasic.Line(number, body))
                }
                listing != null && operatingMode == OperatingMode.PROGRAM -> {
                    val argument = listing.groupValues[1]
                    val from = if (argument.isEmpty()) 1 else argument.toIntOrNull() ?: trialBasicError(4)
                    if (from !in 1..TRIAL_LINE_LIMIT) trialBasicError(4)
                    showLine(basic.list(from) ?: trialBasicError(4))
                }
                statement == "NEW" && operatingMode == OperatingMode.PROGRAM -> {
                    programError = null
                    basic.newProgram()
                }
                statement == "RUN" && operatingMode == OperatingMode.RUN -> {
                    programError = null
                    clearRunVideo()
                    basic.run()
                }
                operatingMode == OperatingMode.RUN -> {
                    val output = basic.execute(compactPokeArguments(statement))
                    if (output != null) {
                        result = output
                        numericOutput = basic.numericOutput
                        if (!basic.waitingForInput) lastDirectInput = entered
                    } else if (!isCalling && !basic.active) {
                        if (displayingVideoRam) result = null
                        finishRunVideo(displayingVideoRam)
                    }
                }
                else -> trialBasicError()
            }
        } catch (error: TrialBasicError) {
            showError(error.code)
        }
    }

    private fun showError(code: Int = 1) {
        val number = basic.currentLine
        if (number != null) programError = ProgramError(number, basic.currentStatementOffset)
        basic.stop()
        clearEditor()
        errorCode = code
        val message = if (code == 4 || code == 9) "ERROR $code" else "ERROR"
        result = if (number == null) message else "$message IN $number"
    }

    private fun poke(address: Int, values: IntArray) {
        if (!machine.pokeBytes(address, values)) trialBasicError()
        if (values.indices.any { machine.isVideoRamAddress(address + it) }) {
            displayingVideoRam = true
            result = "READY"
        }
    }

    private fun call(address: Int) {
        callFromProgram = basic.currentLine != null
        if (!machine.start(address)) {
            if (!callFromProgram) result = ">"
            return
        }
        result = "RUNNING"
    }

    private companion object {
        const val COLUMNS = 16
        const val GLYPH_WIDTH = 5
        const val ROWS = 7
        const val MAX_LINE_LENGTH = 128
        const val BASIC_SLICE = 24
        const val REPEAT_DELAY_MS = 400
        const val REPEAT_INTERVAL_MS = 80
        val keywords = (0..0xff).mapNotNull {
            (Pc1245BasicDialect.definition.meaningOf(it) as? BasicCodeMeaning.Keyword)?.text
        }.sortedByDescending(String::length)
        val keywordAbbreviations = listOf(
            "LIST", "RUN", "PRINT", "INPUT", "IF", "THEN", "GOTO", "FOR",
            "TO", "STEP", "NEXT", "END", "LET", "CLEAR", "POKE", "PEEK", "CALL",
        ).flatMap { keyword ->
            (1 until keyword.length).map { length -> "${keyword.take(length)}." to keyword }
        }.groupBy({ it.first }, { it.second })
            .mapNotNull { (prefix, matches) -> matches.singleOrNull()?.let { prefix to it } }
            .toMap() + mapOf(
                "P." to "PRINT", "I." to "INPUT", "L." to "LIST", "T." to "THEN", "C." to "CALL",
            )
        // Consume quoted text and hex literals as a whole, before looking for abbreviations.
        val abbreviationTokens = Regex("\"[^\"]*(?:\"|$)|&[0-9A-F]+|[A-Z]+\\.")
        val programSpacing = Regex("\"[^\"]*(?:\"|$)| *[-=+*/^<>()] *| {2,}")
        val pokeFieldSeparator = Regex(" *, *")
        val numberedLine = Regex("(-?[0-9]+) *(.*)")
        val listCommand = Regex("LIST *(-?[0-9]+)?")
        val plainCharacters = mapOf(
            PocketKey.SPACE to ' ', PocketKey.PLUS to '+', PocketKey.MINUS to '-',
            PocketKey.MULTIPLY to '*', PocketKey.DIVIDE to '/', PocketKey.DOT to '.', PocketKey.EQUALS to '=',
        )
        val shiftedCharacters = mapOf(
            PocketKey.Q to '!', PocketKey.W to '"', PocketKey.E to '#', PocketKey.R to '$',
            PocketKey.T to '%', PocketKey.Y to '&', PocketKey.U to '?', PocketKey.I to ':',
            PocketKey.O to ',', PocketKey.P to ';', PocketKey.NUM_6 to '¥', PocketKey.DIVIDE to '^',
            PocketKey.NUM_1 to '(', PocketKey.NUM_2 to ')', PocketKey.NUM_3 to '@',
            PocketKey.MULTIPLY to '<', PocketKey.MINUS to '>', PocketKey.NUM_0 to 'π',
            PocketKey.DOT to '√', PocketKey.PLUS to 'ᴇ',
        )
    }
}

// Matched against PC-1245 BASIC PRINT output on the emulated LCD.
// One base-32 digit per row, most significant bit at the left edge of the character.
private val trialGlyphs = mapOf(
    'A' to "4ahhvhh", 'B' to "u99e99u", 'C' to "ehggghe", 'D' to "u99999u",
    'E' to "vgguggv", 'F' to "vgguggg", 'G' to "fggjhhe", 'H' to "hhhvhhh",
    'I' to "e44444e", 'J' to "72222ic", 'K' to "hikokih", 'L' to "ggggggv",
    'M' to "hrllhhh", 'N' to "hhpljhh", 'O' to "ehhhhhe", 'P' to "uhhuggg",
    'Q' to "ehhhlid", 'R' to "uhhukih", 'S' to "ehge1he", 'T' to "v444444",
    'U' to "hhhhhhe", 'V' to "hhhaa44", 'W' to "hhhllrh", 'X' to "hha4ahh",
    'Y' to "hha4444", 'Z' to "v1248gv", '0' to "ehjlphe", '1' to "4c4444e",
    '2' to "eh1248v", '3' to "v24e11u", '4' to "26aiv22", '5' to "vgu11he",
    '6' to "68guhhe", '7' to "v124444", '8' to "ehhehhe", '9' to "ehhf12c",
    '"' to "aa40000", '&' to "cik8lid", ',' to "000cc48",
    '(' to "2488842", ')' to "8422248", '?' to "eh12404", ':' to "0cc0cc0",
    '>' to "8421248", '<' to "248g842", '+' to "044v440", '-' to "000v000",
    '*' to "04lel40", '/' to "01248g0", '.' to "00000cc", '=' to "00v0v00",
    '!' to "4444404", '#' to "avaaava", '$' to "4fke5u4", '%' to "op248j3",
    ';' to "cc0cc48", '@' to "eh1dlle", '^' to "04ahh00", '¥' to "hav4v44",
    'π' to "vaaaaah", '√' to "7444kc4", 'ᴇ' to "voovoov",
)
