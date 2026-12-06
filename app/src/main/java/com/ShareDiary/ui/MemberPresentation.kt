package com.ShareDiary.ui

import com.ShareDiary.data.Member

internal fun memberInitial(nickname: String): String {
    val points = nickname.codePoints().toArray()
    val first = points.firstOrNull { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }
        ?: points.firstOrNull { Character.isLetter(it) }
    return first?.let { String(Character.toChars(Character.toUpperCase(it))) } ?: "?"
}

internal fun rankMembers(members: List<Member>, counts: Map<String, Int>): List<Member> =
    members.distinctBy { it.ownerId }.sortedWith(
        compareByDescending<Member> { counts[it.ownerId] ?: 0 }.thenBy { it.ownerId }
    )

internal fun orbitRingSizes(satellites: Int): List<Int> = buildList {
    var remaining = satellites
    while (remaining > 0) {
        val capacity = if (isEmpty()) minOf(4, (satellites + 1) / 2) else (size + 1) * 4
        val used = minOf(capacity, remaining)
        add(used)
        remaining -= used
    }
}
