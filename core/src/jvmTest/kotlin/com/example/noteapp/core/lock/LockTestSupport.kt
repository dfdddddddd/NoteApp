package com.example.noteapp.core.lock

/** As the screens do it, but without anyone writing the code down in between. */
fun NoteLocks.choosePassword(password: String, language: RecoveryWords.Language, nowMillis: Long): List<String> =
    preparePassword(password, language, nowMillis).also { keep(it, nowMillis) }.words

fun NoteLocks.changeCode(language: RecoveryWords.Language, nowMillis: Long): List<String> =
    prepareCode(language).also { keep(it, nowMillis) }.words
