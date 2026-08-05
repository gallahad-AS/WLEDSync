package com.gallahad.wledsync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLogger {
    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs = _logs.asStateFlow()

    fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val formatted = "[$time] $message"
        val current = _logs.value.toMutableList()
        current.add(formatted)
        if (current.size > 100) {
            current.removeAt(0) // Keep the latest 100 logs
        }
        _logs.value = current
    }
}