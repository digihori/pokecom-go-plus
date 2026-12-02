package com.digihori.pgp.player

import com.digihori.pgp.core.api.DisplaySymbol
import com.digihori.pgp.core.api.OperatingMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Pc1245TrialSessionTest {
    @Test fun screenKeysPrintHelloOnTheLcd() {
        val session = Pc1245TrialSession()
        session.tap("P", "R", "I", "N", "T", "SPACE", "SHIFT")
        assertTrue(DisplaySymbol.SHIFT in session.displayFrame().symbols)
        session.tap("W", "H", "E", "L", "L", "O", "SHIFT", "W", "ENTER")

        assertEquals("HELLO", session.displayText)
        val frame = session.displayFrame()
        assertEquals(listOf(DisplaySymbol.RUN), frame.symbols)
        assertEquals(16, frame.characterColumns)
        assertTrue(frame.isDotOn(0, 0))
        assertTrue(!frame.isDotOn(1, 0))
        assertTrue(frame.isDotOn(1, 3))
        assertTrue(!frame.isDotOn(25, 0))
    }

    @Test fun lcdUsesPc1245LetterDigitAndQuoteShapes() {
        val session = Pc1245TrialSession()
        session.tap("A", "NUM_9", "SHIFT", "W")
        val frame = session.displayFrame()
        val rows = (0..2).map { cell ->
            (0 until frame.dotRows).map { row ->
                (0 until frame.characterWidth).joinToString("") { column ->
                    if (frame.isDotOn(cell * frame.characterWidth + column, row)) "#" else "."
                }
            }
        }
        assertEquals(listOf(
            listOf("..#..", ".#.#.", "#...#", "#...#", "#####", "#...#", "#...#"),
            listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
            listOf(".#.#.", ".#.#.", "..#..", ".....", ".....", ".....", "....."),
        ), rows)
    }

    @Test fun invalidInputCanBeClearedAndSessionsAreIndependent() {
        val session = Pc1245TrialSession()
        session.tap("F", "O", "O", "ENTER")
        assertEquals("ERROR", session.displayText)
        session.tap("CLEAR")
        assertEquals("", session.displayText)

        session.tap("P")
        assertEquals("P", session.displayText)
        assertEquals("", Pc1245TrialSession().displayText)
    }

    @Test fun callWritesRamAndReturnsThroughNestedSc61860Call() {
        val session = Pc1245TrialSession()
        // CALL &C504, RTN, LIDP &C510, LIA &2A, STD, RTN.
        val program = listOf(0x78, 0xc5, 0x04, 0x37, 0x10, 0xc5, 0x10, 0x02, 0x2a, 0x52, 0x37)
        program.forEachIndexed { index, byte ->
            session.command("POKE ${0xc500 + index},$byte")
        }
        session.command("PRINT PEEK(&C500)")
        assertEquals("120", session.displayText)
        session.command("CALL &C500")
        assertTrue(session.isCalling)
        assertTrue(DisplaySymbol.BUSY in session.displayFrame().symbols)
        assertTrue(session.advanceCall())
        assertFalse(session.isCalling)
        assertEquals(">", session.displayText)
        session.command("PRINT PEEK(&C510)")
        assertEquals("42", session.displayText)
        Pc1245TrialSession().apply {
            command("PRINT PEEK(&C510)")
            assertEquals("0", displayText)
        }
    }

    @Test fun loopingCallYieldsAndBreakPreservesRam() {
        val session = Pc1245TrialSession()
        // JP &C500.
        session.command("POKE &C500,&79")
        session.command("POKE &C501,&C5")
        session.command("POKE &C502,0")
        session.command("CALL &C500")
        repeat(3) {
            assertFalse(session.advanceCall())
            assertTrue(session.isCalling)
        }
        session.tap("BREAK")
        assertFalse(session.isCalling)
        assertEquals("BREAK", session.displayText)
        session.command("PRINT PEEK(&C500)")
        assertEquals("121", session.displayText)
    }

    @Test fun callWritesLcdAndReturnsOnLeavingUserRam() {
        val session = Pc1245TrialSession()
        val program = listOf(0x10, 0xf8, 0x00, 0x02, 0x01, 0x52, 0x37)
        program.forEachIndexed { index, byte ->
            session.command("POKE ${0xc500 + index},$byte")
        }
        session.command("CALL &C500")
        assertTrue(session.advanceCall())
        assertTrue(session.displayFrame().isDotOn(0, 0))
        assertFalse(session.displayFrame().isDotOn(0, 1))
        assertTrue(session.advance())
        session.command("PEEK &F800")
        assertEquals("0", session.displayText)

        session.command("POKE &C500,&79")
        session.command("POKE &C501,0")
        session.command("POKE &C502,0")
        session.command("CALL &C500")
        assertTrue(session.advanceCall())
        assertEquals(">", session.displayText)
        session.command("POKE &C500,256")
        assertEquals("ERROR", session.displayText)
        session.command("PRINT PEEK(&C500)")
        assertEquals("121", session.displayText)
        session.command("CALL &F800")
        assertFalse(session.isCalling)
        assertEquals(">", session.displayText)
    }

    @Test fun trialMemoryAcceptsOnlyCanonicalAddresses() {
        val session = Pc1245TrialSession()
        for (address in listOf("&C000", "&C7FF")) {
            session.command("POKE $address,55")
            session.command("PRINT PEEK$address")
            assertEquals("55", session.displayText, address)
        }
        for (address in listOf("&BFFF", "&C800", "&D000", "&E800", "&F7FF", "&F900", "&10000", "&FFFFFFFF", "-1")) {
            session.command("POKE $address,0")
            assertEquals("", session.displayText, address)
            session.command("PRINT PEEK$address")
            assertEquals("0", session.displayText, address)
        }
        session.command("PRINT PEEK&C000")
        assertEquals("55", session.displayText)
        session.command("PRINT PEEK&F800")
        assertEquals("0", session.displayText) // RUN returned to the prompt after direct POKE.
        session.command("CALL &D7FF")
        assertFalse(session.isCalling)
        assertEquals(">", session.displayText)
        session.command("CALL &C7FF")
        assertTrue(session.isCalling)
        assertTrue(session.advanceCall())
        assertEquals(">", session.displayText)
    }

    @Test fun basicContinuesAfterIgnoringOrLeavingACallOutsideUserRam() {
        val session = Pc1245TrialSession()
        session.command("POKE &C500,&79")
        session.command("POKE &C501,&D5")
        session.command("POKE &C502,0")
        session.toggleOperatingMode()
        session.command("10 CALL &F800")
        session.command("20 CALL &C500")
        session.command("30 PRINT 42")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertTrue(session.isCalling)
        assertTrue(session.advance())
        assertFalse(session.isCalling)
        assertTrue(session.advance())
        assertEquals("42", session.displayText)
    }

    @Test fun externalKeyboardUsesTranslatedCharactersAndControlKeys() {
        val session = Pc1245TrialSession()
        fun type(text: String) {
            for (character in text) {
                val key = character.toString()
                assertTrue(session.physicalInput(key, down = true))
                assertTrue(session.physicalInput(key, down = false))
            }
        }
        session.tap("SHIFT") // A pending on-screen Shift does not remap a physical character.
        type("print \"wellx\b\"\r")
        assertEquals("WELL", session.displayText)
        type("poke &c500,&37\ncall &c500\n")
        assertTrue(session.advanceCall())
        type("print peek(&c500)\n")
        assertEquals("55", session.displayText)
        type("poke &c500,&2d\npoke &c501,1\ncall &c500\n")
        assertTrue(session.isCalling)
        type("\u001b")
        assertEquals("BREAK", session.displayText)
        assertFalse(session.isCalling)
        assertFalse(session.physicalInput("あ", down = true))
    }

    @Test fun leftRecallsOnlyTheMostRecentDirectExpressionForEditing() {
        val session = Pc1245TrialSession()
        session.command("9*9")
        session.command("1+2")
        assertEquals("3", session.displayText)
        session.tap("LEFT")
        assertEquals("1+2", session.displayText)
        assertTrue((15..19).all { session.displayFrame().isDotOn(it, 6) })
        session.tap("LEFT", "NUM_4", "ENTER")
        assertEquals("5", session.displayText)
        session.tap("LEFT")
        assertEquals("1+4", session.displayText)
    }

    @Test fun runModeCalculatesExpressionsAndStoresVariablesDirectly() {
        val session = Pc1245TrialSession()
        session.command("2+3*4")
        assertEquals("14", session.displayText)
        val lcd = session.displayFrame()
        assertTrue(lcd.isDotOn(67, 0)) // The first digit starts in cell 14.
        assertTrue(lcd.isDotOn(76, 5) && lcd.isDotOn(77, 6)) // Numeric result marker.
        assertFalse(lcd.isDotOn(2, 0))

        session.command("A=5")
        assertEquals("5", session.displayText)
        session.command("B=(A-2)/2")
        assertEquals("1.5", session.displayText)
        session.command("A*B")
        assertEquals("7.5", session.displayText)
        session.command("A=1/0")
        assertEquals("ERROR", session.displayText)
        session.command("A")
        assertEquals("5", session.displayText)
    }

    @Test fun proListsEditsAndDeletesNumberedLines() {
        val session = Pc1245TrialSession()
        session.command("10 END")
        assertEquals("ERROR", session.displayText)
        session.toggleOperatingMode()
        assertEquals(OperatingMode.PROGRAM, session.operatingMode)
        assertTrue(DisplaySymbol.PRO in session.displayFrame().symbols)
        session.command("20 END")
        session.command("10 PRINT 1")
        session.command("LIST")
        assertEquals("10:PRINT 1", session.displayText)
        session.tap("DOWN")
        assertEquals("20:END", session.displayText)
        session.tap("UP", "LEFT")
        assertEquals("10 PRINT 1", session.displayText)
        // Existing-character cursor blinks as a solid 5×7 block.
        assertTrue((0..6).all { row -> (15..19).all { session.displayFrame().isDotOn(it, row) } })
        assertTrue(session.blinkCursor())
        assertFalse(session.displayFrame().isDotOn(19, 6))
        session.tap("RIGHT")
        session.tap("NUM_2", "ENTER")
        assertEquals("10:PRINT 2", session.displayText)
        session.command("20")
        session.command("LIST 20")
        assertEquals("ERROR 4", session.displayText)
        session.command("NEW")
        session.toggleOperatingMode()
        session.command("RUN")
        assertFalse(session.isExecuting)
    }

    @Test fun storedKeywordsHaveOneCursorPositionAndQuotedTextDoesNot() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("10 PRINT \"PRINT\"")
        session.tap("LEFT", "RIGHT", "RIGHT", "RIGHT", "Z")
        assertEquals("10 PRINT \"PZINT\"", session.displayText)
        session.tap("ENTER", "LEFT", "RIGHT", "LEFT", "DELETE")
        assertEquals("10 \"PZINT\"", session.displayText)
    }

    @Test fun runWaitsForInputAndDisplayAndEvaluatesLoopsAndBranches() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        listOf(
            "10 INPUT A", "20 S=0", "30 FOR I=A TO 1 STEP -1", "40 S=S+I*2", "50 NEXT I",
            "60 IF S>=10 GOTO 80", "70 GOTO 90", "80 IF A=3 THEN PRINT S/(A-1)", "90 END",
        ).forEach { session.command(it) }
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("?", session.displayText)
        assertFalse(session.isExecuting)
        session.tap("NUM_3")
        val typed = session.displayFrame()
        assertTrue((5..9).all { typed.isDotOn(it, 6) })
        session.tap("ENTER")
        assertTrue(session.advance())
        assertEquals("6", session.displayText)
        assertFalse(session.isExecuting)
        assertTrue(session.displayFrame().isDotOn(76, 5))
        session.tap("ENTER")
        assertTrue(session.advance())
        assertEquals("", session.displayText)
    }

    @Test fun infiniteBasicProgramCanBreakAndReportErrorsByLine() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("10 GOTO 10")
        session.toggleOperatingMode()
        session.command("RUN")
        repeat(3) { assertFalse(session.advance()) }
        session.tap("BREAK")
        assertEquals("BREAK IN 10", session.displayText)
        assertFalse(session.isExecuting)
        session.toggleOperatingMode()
        session.command("10 PRINT 1/0")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("ERROR IN 10", session.displayText)
        assertFalse(session.isExecuting)
    }

    @Test fun screenKeysTypeShiftedSymbolsAndEvaluateNumericSymbols() {
        val session = Pc1245TrialSession()
        val symbols = listOf(
            "Q" to '!', "W" to '"', "E" to '#', "R" to '$', "T" to '%',
            "Y" to '&', "U" to '?', "I" to ':', "O" to ',', "P" to ';',
            "NUM_6" to '¥', "DIVIDE" to '^', "NUM_1" to '(', "NUM_2" to ')',
            "NUM_3" to '@', "MULTIPLY" to '<', "MINUS" to '>', "NUM_0" to 'π',
            "DOT" to '√', "PLUS" to 'ᴇ',
        )
        for ((key, glyph) in symbols) {
            session.tap("CLEAR", "SHIFT", key)
            assertEquals(glyph.toString(), session.displayText)
        }
        session.tap("CLEAR", "SHIFT", "NUM_0", "ENTER")
        assertEquals("3.141592654", session.displayText)
        session.tap("SHIFT", "DOT", "NUM_9", "ENTER")
        assertEquals("3", session.displayText)
        session.tap("NUM_1", "SHIFT", "PLUS", "NUM_2", "ENTER")
        assertEquals("100", session.displayText)
        session.tap("NUM_2", "SHIFT", "DIVIDE", "NUM_3", "ENTER")
        assertEquals("8", session.displayText)
    }

    @Test fun printJoinsWithSemicolonAndUsesTwoLcdColumnsWithComma() {
        val session = Pc1245TrialSession()
        session.command("PRINT \"A,;\";2;\"B\"")
        assertEquals("A,;2.B", session.displayText)
        session.command("PRINT 1,2")
        assertEquals("      1.      2.", session.displayText)
        session.command("PRINT \"A\",\"B\"")
        assertEquals("A       B", session.displayText)
        session.command("PRINT 1,2,3")
        assertEquals("ERROR", session.displayText)
    }

    @Test fun inputAcceptsPromptSeparatorsAndWaitsForEachVariable() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("10 INPUT \"A?\";A,\"B?\",B")
        session.command("20 PRINT A+B")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("A?", session.displayText)
        assertTrue((10..14).all { session.displayFrame().isDotOn(it, 6) })
        session.tap("NUM_2")
        assertEquals("A?2", session.displayText)
        session.tap("ENTER")
        assertEquals("B?", session.displayText)
        assertFalse(session.isExecuting)
        session.tap("NUM_3")
        assertEquals("3", session.displayText)
        session.tap("ENTER")
        assertTrue(session.advance())
        assertEquals("5", session.displayText)
    }

    @Test fun stringVariablesWorkInDirectModeAndInPrograms() {
        val session = Pc1245TrialSession()
        session.command("A$=\"ABC\"")
        session.command("B$=A$")
        session.command("PRINT B$;\"!\"")
        assertEquals("ABC!", session.displayText)

        session.toggleOperatingMode()
        session.command("10 INPUT A$")
        session.command("20 IF A$=\"A=THEN\" THEN PRINT A$")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("?", session.displayText)
        session.command("A=THEN")
        assertTrue(session.advance())
        assertEquals("A=THEN", session.displayText)
    }

    @Test fun savingProgramLineAddsSpaceAfterKeywordOutsideQuotes() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("10 PRINT\"ABC\"")
        assertEquals("10:PRINT \"ABC\"", session.displayText)
        session.command("20 PRINT\"IF=1\"")
        assertEquals("20:PRINT \"IF=1\"", session.displayText)
        session.command("LIST")
        assertEquals("10:PRINT \"ABC\"", session.displayText)
        session.tap("LEFT", "RIGHT")
        // Moving right from the keyword lands on the opening quote.
        assertTrue((45..49).all { session.displayFrame().isDotOn(it, 6) })
    }

    @Test fun savingProgramLineCompactsSpacesOutsideStringLiterals() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("20 A = 1")
        assertEquals("20:A=1", session.displayText)
        session.command("30 A = B * ( C + D )")
        assertEquals("30:A=B*(C+D)", session.displayText)
        session.command("10 IF A = 1            PRINT\"Y  ES")
        assertEquals("10:IF A=1 PRINT ", session.displayText)
        session.toggleOperatingMode()
        session.command("A=1")
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("Y  ES", session.displayText)
    }

    @Test fun firstProListArrowAfterAnErrorOpensTheFailingStatementForEditing() {
        for (arrow in listOf("UP", "DOWN")) {
            val session = Pc1245TrialSession()
            session.toggleOperatingMode()
            session.command("10 A=0")
            session.command("20 A=1: B=1/0")
            session.command("30 END")
            session.toggleOperatingMode()
            session.command("RUN")
            assertTrue(session.advance())
            assertEquals("ERROR IN 20", session.displayText)

            session.toggleOperatingMode()
            session.tap(arrow)
            assertEquals("20 A=1: B=1/0", session.displayText)
            session.tap("C", "ENTER")
            assertEquals("20:A=1: C=1/0", session.displayText)
            session.tap(arrow)
            assertEquals(if (arrow == "UP") "10:A=0" else "30:END", session.displayText)
        }
    }

    @Test fun colonStatementsResumeAfterPrintAndRespectGroupedConditions() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        listOf(
            "10 A=1:B=1:X=0",
            "20 IF A=1 AND B=1 PRINT \"YES\":X=1",
            "30 IF X=0 AND (A=1 OR B=1) PRINT \"NO\":END",
            "40 IF X=0 AND A=1 OR B=1 PRINT \"A:B\"",
            "50 IF X=1 AND (A=2 OR (B+1)=2) THEN PRINT \"GROUP\"",
            "60 FOR I=1 TO 2:X=X+1:NEXT I:PRINT X",
        ).forEach { session.command(it) }
        session.toggleOperatingMode()
        session.command("RUN")
        for (output in listOf("YES", "A:B", "GROUP", "3")) {
            assertTrue(session.advance())
            assertEquals(output, session.displayText)
            session.tap("ENTER")
        }
    }

    @Test fun keywordAbbreviationsWorkInDirectCommandsAndStoredLines() {
        val session = Pc1245TrialSession()
        session.command("P.1.5")
        assertEquals("1.5", session.displayText)
        session.command("PO.&C400,42")
        session.command("PE.&C400")
        assertEquals("42", session.displayText)
        session.command("P.\"P. PO.")
        assertEquals("P. PO.", session.displayText)
        session.command("I. A")
        assertEquals("?", session.displayText)
        session.command("42")
        session.command("A")
        assertEquals("42", session.displayText)
        session.command("CL.")
        session.command("A")
        assertEquals("0", session.displayText)

        session.toggleOperatingMode()
        session.command("10P.\"OK\"")
        assertEquals("10:PRINT \"OK\"", session.displayText)
        session.command("20 IF 1=1 T. P. 7")
        session.command("30 I. B")
        assertEquals("30:INPUT B", session.displayText)
        session.command("40 N. A")
        assertEquals("40:NEXT A", session.displayText)
        session.command("50 NE. B")
        assertEquals("50:NEXT B", session.displayText)
        session.command("60 CL.")
        assertEquals("60:CLEAR", session.displayText)
        session.command("70 C. &C400")
        assertEquals("70:CALL &C400", session.displayText)
        session.command("NEW.")
        assertEquals("ERROR", session.displayText)
        session.command("L.")
        assertEquals("10:PRINT \"OK\"", session.displayText)
        session.toggleOperatingMode()
        session.command("R.")
        assertTrue(session.advance())
        assertEquals("OK", session.displayText)
        session.tap("ENTER")
        assertTrue(session.advance())
        assertEquals("7", session.displayText)
    }

    @Test fun trialVariablesSurviveRunAndStringsUsePlusInExpressions() {
        val session = Pc1245TrialSession()
        session.command("A$=\"ABC\"")
        session.command("B$=\"DEF\"")
        session.command("N=1")
        session.command("A$+B$")
        assertEquals("ABCDEF", session.displayText)
        session.command("A$;B$")
        assertEquals("ERROR", session.displayText)
        session.command("PRINT A$;B$")
        assertEquals("ABCDEF", session.displayText)

        session.toggleOperatingMode()
        session.command("NEW")
        session.command("10 IF N=2 PRINT \"NO\"")
        session.command("999 IF N=1 PRINT A$+B$")
        for (line in listOf("0", "-1", "1000", "999999999999")) {
            session.command("$line END")
            assertEquals("ERROR 4", session.displayText)
        }
        session.toggleOperatingMode()
        repeat(2) {
            session.command("RUN")
            assertTrue(session.advance())
            assertEquals("ABCDEF", session.displayText)
            session.tap("ENTER")
        }
        session.command("CLEAR")
        session.command("N")
        assertEquals("0", session.displayText)
        session.command("PRINT A$+\"+\"+B$")
        assertEquals("+", session.displayText)
    }

    @Test fun openStringEndsAtTheEndOfEachDirectOrStoredLine() {
        val session = Pc1245TrialSession()
        session.command("A$=\"HELLO")
        session.command("PRINT A$")
        assertEquals("HELLO", session.displayText)

        session.toggleOperatingMode()
        session.command("10 A$=\"HELLO ")
        session.command("20 PRINT A$;\"WORLD")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("HELLO WORLD", session.displayText)
        session.tap("ENTER")

        session.toggleOperatingMode()
        session.command("10 IF A$=\"HELLO THEN PRINT A$")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("ERROR IN 10", session.displayText)
    }

    @Test fun clearReleasesVariableTypesAndPreservesProgramsAndRam() {
        val session = Pc1245TrialSession()
        session.command("A=5")
        session.command("B$=\"TEXT\"")
        session.command("POKE &C500,42")
        session.tap("CLEAR")
        session.command("A$=\"X\"")
        assertEquals("ERROR 9", session.displayText)
        session.command("CLEAR")
        session.command("A$=\"X\"")
        assertEquals("X", session.displayText)
        session.command("B")
        assertEquals("0", session.displayText)
        session.command("PEEK&C500")
        assertEquals("42", session.displayText)

        session.toggleOperatingMode()
        session.command("10 A=5")
        session.command("20 CLEAR")
        session.command("30 A$=\"Y\"")
        session.command("40 PRINT A$")
        session.toggleOperatingMode()
        session.command("CLEAR")
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("Y", session.displayText)
    }

    @Test fun numberAndStringVariablesCannotShareTheSameLetter() {
        val session = Pc1245TrialSession()
        for (letter in 'A'..'M') {
            session.command("$letter=5")
            session.command("${letter}$=\"X\"")
            assertEquals("ERROR 9", session.displayText)
            session.command("PRINT ${letter}$")
            assertEquals("ERROR 9", session.displayText)
            session.command("PRINT $letter")
            assertEquals("5", session.displayText)
        }
        for (letter in 'N'..'Z') {
            session.command("${letter}$=\"X\"")
            session.command("$letter=5")
            assertEquals("ERROR 9", session.displayText)
            session.command("PRINT $letter")
            assertEquals("ERROR 9", session.displayText)
            session.command("PRINT ${letter}$")
            assertEquals("X", session.displayText)
        }
        session.command("INPUT A$")
        assertEquals("ERROR 9", session.displayText)
    }

    @Test fun compactKeywordsAreSeparatedWhenAProgramLineIsStored() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("10 FORI=0TO2")
        assertEquals("10:FOR I=0 TO 2", session.displayText)
        session.command("20 PRINTI")
        assertEquals("20:PRINT I", session.displayText)
        session.tap("LEFT", "RIGHT", "NUM_7", "ENTER")
        assertEquals("20:PRINT 7", session.displayText)
        session.command("20 PRINTI")
        session.command("30 NEXTI")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertEquals("0", session.displayText)
        session.tap("ENTER")
        assertTrue(session.advance())
        assertEquals("1", session.displayText)
    }

    @Test fun peekAcceptsAnUnparenthesizedAddress() {
        val session = Pc1245TrialSession()
        session.command("POKE &C400,55")
        session.command("PEEK&C400")
        assertEquals("55", session.displayText)
        session.command("PRINT PEEK&C400+1")
        assertEquals("56", session.displayText)
        session.command("PRINT PEEK(&C3FF+1)")
        assertEquals("55", session.displayText)
    }

    @Test fun pokeByteListWritesConsecutiveVramColumnsAndHonorsBoundaries() {
        val session = Pc1245TrialSession()
        session.command("POKE &F800,&72,&7F,&7F,&6F,&42")
        val frame = session.displayFrame()
        val expected = listOf(0x72, 0x7f, 0x7f, 0x6f, 0x42)
        expected.forEachIndexed { column, byte ->
            for (row in 0 until frame.dotRows) {
                assertEquals(byte and (1 shl row) != 0, frame.isDotOn(column, row))
            }
        }
        assertTrue(session.isExecuting)
        assertTrue(session.advance())
        assertFalse(session.isExecuting)
        assertEquals("", session.displayText)
        expected.indices.forEach { column ->
            session.command("PRINT PEEK(${0xf800 + column})")
            assertEquals("0", session.displayText)
        }
        session.command("POKE &C7FF,41,42")
        session.command("PRINT PEEK&C7FF")
        assertEquals("41", session.displayText)
        session.command("PRINT PEEK&C800")
        assertEquals("0", session.displayText)
        session.command("POKE &C7FE,33,256")
        assertEquals("ERROR", session.displayText)
        session.command("PRINT PEEK&C7FE")
        assertEquals("0", session.displayText)
    }

    @Test fun programPublishesVramWritesBeforeReturningToTheRunPrompt() {
        val session = Pc1245TrialSession()
        session.command("POKE &C500,42")
        session.toggleOperatingMode()
        session.command("10 POKE &F800,1,2")
        session.command("20 POKE &F8FF,55")
        session.command("30 END")
        session.toggleOperatingMode()
        session.command("RUN")

        assertTrue(session.advance())
        assertTrue(session.displayFrame().isDotOn(0, 0))
        assertTrue(session.displayFrame().isDotOn(1, 1))
        assertTrue(session.advance())
        assertFalse(session.isExecuting)
        assertEquals("", session.displayText)
        session.command("POKE &F800,0")
        assertFalse(session.displayFrame().isDotOn(1, 1))
        assertTrue(session.advance())
        session.command("PEEK &F8FF")
        assertEquals("0", session.displayText)
        session.command("PEEK &C500")
        assertEquals("42", session.displayText)
    }

    @Test fun savedPokeLineCompactsWhitespaceBetweenDataFields() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("10 POKE &F800,             111,   128")
        assertEquals("10:POKE &F800,11", session.displayText)
        session.command("20 PRINT PEEK &F801")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertTrue(session.displayFrame().isDotOn(0, 0))
        assertTrue(session.advance())
        assertEquals("128", session.displayText)
    }

    @Test fun vramWritesArePublishedEvenWhenTheProgramNeverReturns() {
        val session = Pc1245TrialSession()
        session.toggleOperatingMode()
        session.command("10 POKE &F800,7")
        session.command("20 GOTO 20")
        session.toggleOperatingMode()
        session.command("RUN")
        assertTrue(session.advance())
        assertTrue(session.displayFrame().isDotOn(0, 2))
        assertTrue(session.isExecuting)
        assertFalse(session.advance())
        assertTrue(session.displayFrame().isDotOn(0, 2))
        session.tap("BREAK", "CLEAR")
        session.command("PEEK &F800")
        assertEquals("0", session.displayText)
    }

    @Test fun heldTrialKeysRepeatUntilReleased() {
        val session = Pc1245TrialSession()
        session.tap("SHIFT")
        assertTrue(session.press("P", "finger"))
        assertEquals(";", session.displayText)
        assertFalse(session.advanceKeyRepeat(399))
        assertTrue(session.advanceKeyRepeat(1))
        assertFalse(session.advanceKeyRepeat(79))
        assertTrue(session.advanceKeyRepeat(1))
        assertEquals(";;;", session.displayText)
        session.release("finger")
        assertFalse(session.advanceKeyRepeat(400))
        session.tap("CLEAR")

        assertTrue(session.physicalKey("x", "keyboard", down = true))
        assertTrue(session.physicalKey("x", "keyboard", down = true))
        assertEquals("X", session.displayText)
        assertTrue(session.advanceKeyRepeat(400))
        assertEquals("XX", session.displayText)
        assertTrue(session.physicalKey("", "keyboard", down = false))
        assertFalse(session.advanceKeyRepeat(400))

        session.tap("CLEAR", "NUM_1")
        assertTrue(session.press("ENTER", "finger"))
        assertFalse(session.advanceKeyRepeat(400))
        assertEquals("1", session.displayText)
        session.releaseAllKeys()
    }

    private fun Pc1245TrialSession.command(text: String) {
        for (character in text) {
            when (character) {
                '"' -> tap("SHIFT", "W")
                '$' -> tap("SHIFT", "R")
                '!' -> tap("SHIFT", "Q")
                ' ' -> tap("SPACE")
                '&' -> tap("SHIFT", "Y")
                ';' -> tap("SHIFT", "P")
                ':' -> tap("SHIFT", "I")
                '?' -> tap("SHIFT", "U")
                ',' -> tap("SHIFT", "O")
                '(' -> tap("SHIFT", "NUM_1")
                ')' -> tap("SHIFT", "NUM_2")
                '+' -> tap("PLUS")
                '.' -> tap("DOT")
                '-' -> tap("MINUS")
                '*' -> tap("MULTIPLY")
                '/' -> tap("DIVIDE")
                '=' -> tap("EQUALS")
                '<' -> tap("SHIFT", "MULTIPLY")
                '>' -> tap("SHIFT", "MINUS")
                in '0'..'9' -> tap("NUM_$character")
                else -> tap(character.toString())
            }
        }
        tap("ENTER")
    }

    private fun Pc1245TrialSession.tap(vararg names: String) {
        names.forEach { key ->
            assertTrue(press(key, key), key)
            release(key)
        }
    }
}
