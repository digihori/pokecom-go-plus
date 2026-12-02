package com.digihori.pgp.player

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** The BASIC subset used by the ROM-free Player session. */
internal class Pc1245TrialBasic(
    private val peek: (Int) -> Int,
    private val poke: (Int, IntArray) -> Unit,
    private val call: (Int) -> Unit,
) {
    private val program = mutableMapOf<Int, String>()
    private val variables = mutableMapOf<String, Double>()
    private val stringVariables = mutableMapOf<String, String>()
    private var execution: List<Line> = emptyList()
    private var position = 0
    var currentLine: Int? = null
        private set
    var currentStatementOffset: Int = 0
        private set
    private val loops = mutableListOf<Loop>()
    private data class InputField(val variable: String, val prompt: String = "?", val inline: Boolean = false)
    private val pendingInput = ArrayDeque<InputField>()
    val inputPrompt: String? get() = pendingInput.firstOrNull()?.prompt
    val inlineInputPrompt: String? get() = pendingInput.firstOrNull()?.takeIf { it.inline }?.prompt
    var numericOutput = false
        private set
    var waitingForPrint = false
        private set
    val waitingForInput: Boolean get() = pendingInput.isNotEmpty()
    val waitingForStringInput: Boolean get() = pendingInput.firstOrNull()?.variable?.endsWith('$') == true
    val active: Boolean get() = position < execution.size || waitingForInput || waitingForPrint
    val readyToStep: Boolean get() = position < execution.size && !waitingForInput && !waitingForPrint

    data class Line(val number: Int, val statement: String, val statementOffset: Int = 0) {
        val text: String get() = "$number $statement"
    }

    private data class Loop(val variable: String, val end: Double, val increment: Double, val body: Int)

    fun store(number: Int, statement: String) {
        if (number !in 1..TRIAL_LINE_LIMIT) trialBasicError(4)
        if (statement.isEmpty()) program.remove(number) else program[number] = statement
    }

    fun list(from: Int = 1, backwards: Boolean = false): Line? {
        val number = if (backwards) program.keys.filter { it <= from }.maxOrNull()
            else program.keys.filter { it >= from }.minOrNull()
        return number?.let { Line(it, program.getValue(it)) }
    }

    fun run() {
        stop()
        execution = program.keys.sorted().flatMap { number ->
            val source = program.getValue(number)
            var start = 0
            buildList {
                for (separator in topLevelMatches(source, COLON)) {
                    val statement = source.substring(start, separator.range.first)
                    val trimmed = statement.trimStart()
                    add(Line(number, trimmed.trimEnd(), start + statement.length - trimmed.length))
                    start = separator.range.last + 1
                }
                val rest = source.substring(start)
                val tail = rest.trimStart()
                add(Line(number, if (tail.hasOpenTrialString()) tail else tail.trimEnd(), start + rest.length - tail.length))
            }
        }
    }

    fun newProgram() {
        stop()
        program.clear()
    }

    private fun clearVariables() {
        variables.clear()
        stringVariables.clear()
    }

    fun stop() {
        execution = emptyList()
        position = 0
        currentLine = null
        currentStatementOffset = 0
        loops.clear()
        waitingForPrint = false
        pendingInput.clear()
    }

    fun resumePrint() {
        waitingForPrint = false
        finishIfDone()
    }

    fun finishIfDone() { if (!active) stop() }

    fun acceptInput(text: String) {
        val field = pendingInput.firstOrNull() ?: return
        checkVariableType(field.variable)
        if (field.variable.endsWith('$')) {
            stringVariables[field.variable] = quotedText(text) ?: text
        } else {
            val value = try {
                number(text)
            } catch (error: TrialBasicError) {
                if (error.code == VARIABLE_TYPE_ERROR) throw error
                return
            }
            variables[field.variable] = value
        }
        pendingInput.removeFirst()
        pendingInput.firstOrNull()?.let { checkVariableType(it.variable) }
        finishIfDone()
    }

    fun step(): String? {
        check(readyToStep)
        val entry = execution[position++]
        currentLine = entry.number
        currentStatementOffset = entry.statementOffset
        return execute(entry.statement, inProgram = true)
    }

    fun execute(source: String, inProgram: Boolean = false): String? {
        // End of line terminates an open string. Interior separators still require a closing quote.
        val text = if (source.hasOpenTrialString()) source + '"' else source
        numericOutput = false
        if (text == "END") {
            stop()
            return null
        }
        if (text == "CLEAR") {
            clearVariables()
            return null
        }
        PRINT.matchEntire(text)?.let {
            val output = print(it.groupValues[1], inProgram)
            if (inProgram) waitingForPrint = true
            return output
        }
        POKE.matchEntire(text)?.let {
            val address = number(it.groupValues[1]).toMemoryAddress()
            val values = it.groupValues[2].split(',').map { value -> integer(value.trim()) }.toIntArray()
            poke(address, values)
            return null
        }
        CALL.matchEntire(text)?.let {
            call(number(it.groupValues[1]).toMemoryAddress())
            return null
        }
        INPUT.matchEntire(text)?.let {
            val fields = inputFields(it.groupValues[1])
            checkVariableType(fields.first().variable)
            pendingInput.addAll(fields)
            return inputPrompt
        }
        ASSIGN.matchEntire(text)?.let {
            val name = it.groupValues[1]
            checkVariableType(name)
            val expression = it.groupValues[2]
            if (name.endsWith('$')) {
                val value = stringValue(expression) ?: trialBasicError()
                stringVariables[name] = value
                return if (inProgram) null else value
            }
            val value = number(expression)
            variables[name] = value
            return if (inProgram) null else calculationResult(value)
        }
        if (!inProgram) return stringValue(text) ?: calculationResult(number(text))
        GOTO.matchEntire(text)?.let {
            jump(it.groupValues[1])
            return null
        }
        if (text.startsWith("IF")) return executeIf(text.drop(2).trimStart())
        FOR.matchEntire(text)?.let {
            val name = it.groupValues[1]
            checkVariableType(name)
            val start = number(it.groupValues[2])
            val limit = number(it.groupValues[3])
            val increment = it.groupValues[4].takeIf(String::isNotBlank)?.let(::number) ?: 1.0
            if (increment == 0.0) trialBasicError()
            variables[name] = start
            if (withinLimit(start, limit, increment)) {
                // Re-entering the same FOR after a jump replaces its previous frame.
                val previous = loops.indexOfLast { loop -> loop.body == position }
                if (previous >= 0) loops.subList(previous, loops.size).clear()
                loops.add(Loop(name, limit, increment, position))
            } else skipLoop()
            return null
        }
        NEXT.matchEntire(text)?.let {
            val loop = loops.lastOrNull() ?: trialBasicError()
            val name = it.groupValues[1]
            if (name.isNotEmpty() && name != loop.variable) trialBasicError()
            val value = finite(numberVariable(loop.variable) + loop.increment)
            variables[loop.variable] = value
            if (withinLimit(value, loop.end, loop.increment)) position = loop.body
            else loops.removeAt(loops.lastIndex)
            return null
        }
        trialBasicError()
    }

    private data class ListItem(val text: String, val separator: Char?)

    // A separator inside a string literal or parentheses belongs to the item.
    private fun listItems(text: String): List<ListItem> = buildList {
        var start = 0
        var quoted = false
        var depth = 0
        for ((index, character) in text.withIndex()) {
            if (character == '"') {
                quoted = !quoted
            } else if (!quoted) {
                when (character) {
                    '(' -> depth++
                    ')' -> depth--
                    ';', ',' -> if (depth == 0) {
                        val item = text.substring(start, index).trim()
                        if (item.isEmpty()) trialBasicError()
                        add(ListItem(item, character))
                        start = index + 1
                    }
                }
            }
        }
        val tail = text.substring(start).trim()
        if (quoted || depth != 0 || tail.isEmpty()) trialBasicError()
        add(ListItem(tail, null))
    }

    private fun print(arguments: String, inProgram: Boolean): String {
        val items = listItems(arguments)
        if (items.size == 1) {
            val text = stringValue(items.single().text)
            if (text != null) return text
            numericOutput = inProgram
            return format(number(items.single().text))
        }
        val commas = items.count { it.separator == ',' }
        if (commas > 0) {
            if (items.size != 2) trialBasicError()
            return items.joinToString("") { item ->
                val text = stringValue(item.text)
                if (text != null) text.take(PRINT_COLUMN_WIDTH).padEnd(PRINT_COLUMN_WIDTH)
                else numericField(number(item.text))
            }.trimEnd()
        }
        return items.joinToString("") { stringValue(it.text) ?: inlineNumber(number(it.text)) }
    }

    private fun inlineNumber(value: Double): String {
        val text = format(value).replace('E', 'ᴇ')
        return if ('.' !in text && 'ᴇ' !in text) "$text." else text
    }

    private fun numericField(value: Double): String {
        val text = inlineNumber(value)
        if (text.length <= PRINT_COLUMN_WIDTH) return text.padStart(PRINT_COLUMN_WIDTH)
        val exponent = floor(log10(abs(value))).toInt().coerceAtLeast(-323)
        val sign = if (exponent < 0) '-' else ' '
        val suffix = "ᴇ$sign${abs(exponent).toString().padStart(2, '0')}"
        val width = PRINT_COLUMN_WIDTH - suffix.length
        val mantissa = format(value / 10.0.pow(exponent)).take(width).padStart(width)
        return mantissa + suffix
    }

    private fun inputFields(arguments: String): List<InputField> {
        val items = listItems(arguments)
        return buildList {
            var index = 0
            while (index < items.size) {
                val item = items[index++]
                val prompt = quotedText(item.text)
                val field = if (prompt == null) item else items.getOrNull(index++) ?: trialBasicError()
                if (!VARIABLE.matches(field.text) || field.separator == ';') trialBasicError()
                add(InputField(field.text, prompt ?: "?", item.separator == ';'))
            }
        }
    }

    private fun compare(left: String, right: String): Int {
        val leftText = stringValue(left)
        val rightText = stringValue(right)
        if (leftText != null || rightText != null) {
            if (leftText == null || rightText == null) {
                number(if (leftText == null) left else right)
                trialBasicError()
            }
            return leftText.compareTo(rightText)
        }
        val a = number(left)
        val b = number(right)
        return when {
            a < b -> -1
            a > b -> 1
            else -> 0
        }
    }

    private fun executeIf(source: String): String? {
        val branch = topLevelMatches(source, IF_BRANCH).firstOrNull { match ->
            val before = source.substring(0, match.range.first).trimEnd()
            before.isNotEmpty() && !INCOMPLETE_CONDITION.containsMatchIn(before)
        } ?: trialBasicError()
        val action = source.substring(branch.range.first)
        val explicitThen = action.startsWith("THEN")
        val target = if (explicitThen) action.drop(4).trimStart() else action
        val lineNumber = explicitThen && LINE_NUMBER.matches(target)
        if (!condition(source.substring(0, branch.range.first).trim())) {
            // The condition also controls the statements after a colon on this line.
            while (position < execution.size && execution[position].number == currentLine) position++
            return null
        }
        if (lineNumber) {
            jump(target)
            return null
        }
        return execute(target, inProgram = true)
    }

    private fun condition(text: String): Boolean {
        val operator = topLevelMatches(text, CONDITION_OPERATOR)
        val split = operator.firstOrNull { it.value == "OR" }
            ?: operator.firstOrNull { it.value == "AND" }
        if (split != null) {
            val left = condition(text.substring(0, split.range.first).trim())
            val right = condition(text.substring(split.range.last + 1).trim())
            return if (split.value == "AND") left && right else left || right
        }
        val comparison = operator.singleOrNull()
        if (comparison == null) {
            if (operator.isEmpty() && text.startsWith('(') && text.endsWith(')')) {
                return condition(text.substring(1, text.lastIndex).trim())
            }
            trialBasicError()
        }
        val order = compare(text.substring(0, comparison.range.first), text.substring(comparison.range.last + 1))
        return when (comparison.value) {
            "=" -> order == 0
            "<>" -> order != 0
            "<" -> order < 0
            ">" -> order > 0
            "<=" -> order <= 0
            ">=" -> order >= 0
            else -> trialBasicError()
        }
    }

    private fun topLevelMatches(text: String, pattern: Regex): List<MatchResult> = buildList {
        var index = 0
        var depth = 0
        while (index < text.length) {
            when (text[index]) {
                '"' -> {
                    val close = text.indexOf('"', index + 1)
                    if (close < 0) break
                    index = close + 1
                    continue
                }
                '(' -> depth++
                ')' -> depth--
                else -> if (depth == 0) {
                    val match = pattern.matchAt(text, index)
                    if (match != null) {
                        add(match)
                        index = match.range.last + 1
                        continue
                    }
                }
            }
            index++
        }
    }

    private fun stringValue(text: String): String? {
        val expression = text.trim()
        if (!STRING_EXPRESSION.matches(expression)) return null
        return STRING_TERM.findAll(expression).joinToString("") { term ->
            quotedText(term.value) ?: run {
                checkVariableType(term.value)
                stringVariables[term.value].orEmpty()
            }
        }
    }

    private fun numberVariable(name: String): Double {
        checkVariableType(name)
        return variables[name] ?: 0.0
    }

    private fun checkVariableType(name: String) {
        val occupied = if (name.endsWith('$')) name.dropLast(1) in variables
            else "$name$" in stringVariables
        if (occupied) trialBasicError(VARIABLE_TYPE_ERROR)
    }

    private fun quotedText(text: String): String? = STRING.matchEntire(text)?.groupValues?.get(1)

    private fun withinLimit(value: Double, limit: Double, increment: Double): Boolean =
        if (increment > 0) value <= limit else value >= limit

    private fun skipLoop() {
        var nesting = 0
        while (position < execution.size) {
            val statement = execution[position++].statement
            if (FOR.matches(statement)) nesting++
            if (NEXT.matches(statement)) {
                if (nesting == 0) return
                nesting--
            }
        }
        trialBasicError()
    }

    private fun jump(target: String) {
        val number = target.toIntOrNull() ?: trialBasicError(4)
        val index = execution.indexOfFirst { it.number == number }
        if (index < 0) trialBasicError(4)
        position = index
    }

    private fun calculationResult(value: Double): String {
        numericOutput = true
        return format(value)
    }

    private fun integer(text: String): Int = number(text).toAddress()

    private fun number(text: String): Double = Expression(text).parse()

    private inner class Expression(private val text: String) {
        private var index = 0

        fun parse(): Double {
            val value = sum()
            if (current() != null) trialBasicError()
            return value
        }

        private fun sum(): Double {
            var value = product()
            while (true) {
                value = when {
                    take('+') -> finite(value + product())
                    take('-') -> finite(value - product())
                    else -> return value
                }
            }
        }

        private fun product(): Double {
            var value = unary()
            while (true) {
                value = when {
                    take('*') -> finite(value * unary())
                    take('/') -> {
                        val divisor = unary()
                        if (divisor == 0.0) trialBasicError(2)
                        finite(value / divisor)
                    }
                    else -> return value
                }
            }
        }

        private fun unary(): Double {
            if (take('+')) return unary()
            if (take('-')) return -unary()
            if (take('√')) return finite(sqrt(unary()))
            val value = atom()
            return if (take('^')) finite(value.pow(unary())) else value
        }

        private fun atom(): Double {
            if (take('π')) return PI
            if (take('(')) {
                val value = sum()
                if (!take(')')) trialBasicError()
                return value
            }
            if (take('&')) {
                val start = index
                while (text.getOrNull(index)?.let { it in '0'..'9' || it in 'A'..'F' } == true) index++
                return text.substring(start, index).toLongOrNull(16)?.toDouble() ?: trialBasicError()
            }
            val start = index
            val first = current() ?: trialBasicError()
            if (first in 'A'..'Z') {
                while (text.getOrNull(index)?.let { it in 'A'..'Z' } == true) index++
                val name = text.substring(start, index)
                if (name == "PEEK") {
                    // A parenthesized argument is parsed by atom() as a complete expression.
                    val negative = take('-')
                    if (!negative) take('+')
                    val argument = atom()
                    val address = if (negative) -argument else argument
                    return peek(address.toMemoryAddress()).toDouble()
                }
                if (name == "PI") return PI
                if (name.length != 1 || text.getOrNull(index) == '$') trialBasicError()
                return numberVariable(name)
            }
            while (text.getOrNull(index)?.let { it in '0'..'9' || it == '.' } == true) index++
            val mantissa = text.substring(start, index).toDoubleOrNull() ?: trialBasicError()
            if (!take('ᴇ')) return finite(mantissa)
            val sign = if (take('-')) -1 else { take('+'); 1 }
            val digits = index
            while (text.getOrNull(index)?.isDigit() == true) index++
            val exponent = text.substring(digits, index).toIntOrNull() ?: trialBasicError()
            return finite(mantissa * 10.0.pow(sign * exponent))
        }

        private fun current(): Char? {
            while (text.getOrNull(index) == ' ') index++
            return text.getOrNull(index)
        }

        private fun take(character: Char): Boolean {
            if (current() != character) return false
            index++
            return true
        }
    }

    private companion object {
        const val VARIABLE_TYPE_ERROR = 9
        const val PRINT_COLUMN_WIDTH = 8
        const val PI = 3.141592654
        val STRING = Regex(""""([^"]*)"""")
        val VARIABLE = Regex("[A-Z]\\$?")
        private const val QUOTED = "\"[^\"]*\""
        private const val STRING_OPERAND = "$QUOTED|[A-Z]\\$"
        val STRING_TERM = Regex(STRING_OPERAND)
        val STRING_EXPRESSION = Regex("(?:$STRING_OPERAND)(?: *\\+ *(?:$STRING_OPERAND))*")
        val PRINT = Regex("PRINT *(.+)")
        val POKE = Regex("POKE *([^,]+), *(.+)")
        val CALL = Regex("CALL *(.+)")
        val INPUT = Regex("INPUT *(.+)")
        val ASSIGN = Regex("(?:LET *)?([A-Z]\\$?) *= *(.+)")
        val LINE_NUMBER = Regex("-?[0-9]+")
        val GOTO = Regex("GOTO *(${LINE_NUMBER.pattern})")
        val COLON = Regex(":")
        val IF_BRANCH = Regex("THEN|GOTO|PRINT|INPUT|IF|FOR|NEXT|END|CLEAR|POKE|CALL|(?:LET *)?[A-Z]\\$? *=")
        val INCOMPLETE_CONDITION = Regex("(?:AND|OR|[<>=+*/-])$")
        val CONDITION_OPERATOR = Regex("AND|OR|<=|>=|<>|[=<>]")
        val FOR = Regex("FOR *([A-Z]) *= *(.+?) *TO *(.+?)(?: *STEP *(.+))?")
        val NEXT = Regex("NEXT *([A-Z]?)")

        fun finite(value: Double): Double = value.takeIf(Double::isFinite) ?: trialBasicError()
        fun format(value: Double): String =
            if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString().uppercase()

        fun Double.toMemoryAddress(): Int {
            if (this % 1.0 != 0.0) trialBasicError()
            return if (this in 0.0..65535.0) toInt() else -1
        }

        fun Double.toAddress(): Int {
            val value = toInt()
            if (this != value.toDouble()) trialBasicError()
            return value
        }
    }
}

internal class TrialBasicError(val code: Int) : Exception()
internal const val TRIAL_LINE_LIMIT = 999

internal fun trialBasicError(code: Int = 1): Nothing = throw TrialBasicError(code)

internal fun String.hasOpenTrialString(): Boolean = count { it == '"' } % 2 != 0
