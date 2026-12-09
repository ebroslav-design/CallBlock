package com.example.callblocker

data class BlockRule(
    val id: String,
    val value: String,
    val type: String, // "region", "keyword", "number"
    val sim: Int      // 0 = Обе SIM, 1 = SIM 1, 2 = SIM 2
)
