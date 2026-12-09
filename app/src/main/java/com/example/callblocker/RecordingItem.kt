package com.example.callblocker

import java.io.File

data class RecordingItem(
    val file: File,
    val number: String,
    val dateFormatted: String,
    val sizeKb: Long
)
