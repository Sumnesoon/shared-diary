package com.ShareDiary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ShareDiary.data.Entry
import com.ShareDiary.ui.theme.Palette

internal fun filterDiaryEntries(entries: List<Entry>, query: String, texts: Map<Long, List<String>>): List<Entry> {
    val term = query.trim()
    if (term.isEmpty()) return entries
    return entries.filter { entry ->
        entry.title.contains(term, ignoreCase = true) ||
            texts[entry.id].orEmpty().any { it.contains(term, ignoreCase = true) }
    }
}

@Composable
internal fun DiarySearchField(query: String, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    BasicTextField(
        value = query, onValueChange = change, singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Palette.Text),
        cursorBrush = SolidColor(Palette.Primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { contentDescription = "搜索日记或批注" },
        decorationBox = { field ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(Palette.Surface2, CircleShape)
                .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Search, null, Modifier.size(18.dp), tint = Palette.TextMuted)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("搜索日记或批注", style = MaterialTheme.typography.bodyMedium, color = Palette.TextMuted)
                    field()
                }
                if (query.isNotEmpty()) TonalIconButton(AppIcons.Close, "清空搜索", { change("") }, iconSize = 16.dp)
            }
        }
    )
}
