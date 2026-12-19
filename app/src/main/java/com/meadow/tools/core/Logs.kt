package com.meadow.tools.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Logs {
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()
    private var file: File? = null
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val lock = Any()

    fun init(dir: File) { file = File(dir, "engine.log"); file?.delete() }
    fun i(tag: String, msg: String) = append("I", tag, msg)
    fun w(tag: String, msg: String) = append("W", tag, msg)
    fun e(tag: String, msg: String) = append("E", tag, msg)

    private fun append(level: String, tag: String, msg: String) {
        val line = fmt.format(Date()) + " " + level + "/" + tag + ": " + msg
        synchronized(lock) {
            _lines.value = (_lines.value + line).takeLast(400)
            try { file?.appendText(line + System.lineSeparator()) } catch (_: Exception) {}
        }
    }
    fun clear() { synchronized(lock) { _lines.value = emptyList() } }
}
