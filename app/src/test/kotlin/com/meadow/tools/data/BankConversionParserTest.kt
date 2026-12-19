package com.meadow.tools.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BankConversionParserTest {
    @Test
    fun parsesKeepSkipAndOptionObject() {
        val content = """```json
            {"items":[
              {"source_row":2,"action":"keep","stem":"题干原文","answer":"B","options":{"A":"第一项","B":"第二项"}},
              {"source_row":5,"action":"skip","reason":"答案格式示例"}
            ]}
            ```""".trimIndent()
        val items = BankConversionParser.parse(content)
        assertEquals(2, items.size)
        assertEquals(2, items[0].sourceRow)
        assertEquals(false, items[0].skip)
        assertEquals(listOf("第一项", "第二项"), items[0].options.map { it.text })
        assertEquals("A", items[0].options[0].letter.toString())
        assertEquals(true, items[1].skip)
        assertEquals("答案格式示例", items[1].reason)
    }

    @Test
    fun acceptsFencedTopLevelArrayResponse() {
        val content = """```json
            [
              {"source_row":2,"action":"skip","reason":"示例"},
              {"source_row":3,"action":"skip","reason":"示例"}
            ]
            ```""".trimIndent()
        val items = BankConversionParser.parse(content)
        assertEquals(listOf(2, 3), items.map { it.sourceRow })
    }

    @Test
    fun selectChunkRowsIgnoresContextAndRequiresEveryExpectedRow() {
        val parsed = BankConversionParser.parse(
            """{"items":[
              {"source_row":1,"action":"skip","reason":"表头"},
              {"source_row":2,"action":"keep","stem":"题2","answer":"A","options":{"A":"甲","B":"乙"}},
              {"source_row":3,"action":"keep","stem":"题3","answer":"B","options":{"A":"甲","B":"乙"}}
            ]}"""
        )
        val selected = BankConversionParser.selectChunkRows(parsed, listOf(2, 3))
        assertEquals(listOf(2, 3), selected.map { it.sourceRow })

        val missing = runCatching {
            BankConversionParser.selectChunkRows(parsed, listOf(2, 3, 4))
        }.exceptionOrNull()
        assertTrue(missing is IllegalArgumentException)
        assertTrue(missing!!.message!!.contains("缺少行"))
    }

    @Test
    fun rejectsDuplicateSourceRows() {
        val parsed = BankConversionParser.parse(
            """{"items":[
              {"source_row":2,"action":"skip","reason":"a"},
              {"source_row":2,"action":"skip","reason":"b"}
            ]}"""
        )
        val error = runCatching { BankConversionParser.selectChunkRows(parsed, listOf(2)) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message!!.contains("重复返回"))
    }

    @Test
    fun promptContainsDemoHeaderRulesAndOnlyCurrentRowsAsProcessRows() {
        val rows = listOf(
            SourceRow(1, listOf("题干", "答案", "选项A", "选项B")),
            SourceRow(2, listOf("题2", "A", "甲", "乙")),
            SourceRow(3, listOf("题3", "B", "甲", "乙"))
        )
        val prompt = BankConversionParser.buildPrompt(BankChunk(listOf(rows[1]), listOf(rows[0], rows[2])), rows)
        assertTrue(prompt.contains("题干、答案、选项A、选项B、选项C、选项D"))
        assertTrue(prompt.contains("source_row"))
        assertTrue(prompt.contains("context 行"))
        assertTrue(prompt.contains("\"r\":1"))
        assertTrue(prompt.contains("\"r\":2"))
        assertTrue(prompt.contains("每个 source_row 必须且只能返回一次"))
    }
}
