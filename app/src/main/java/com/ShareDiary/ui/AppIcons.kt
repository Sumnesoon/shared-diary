package com.ShareDiary.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private fun outline(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        addPath(PathParser().parsePathString(path).toNodes(), fill = null,
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()

object AppIcons {
    val Search = outline("Search", "M3 10a7 7 0 1 0 14 0a7 7 0 1 0 -14 0zM15 15l6 6")
    val Back = outline("Back", "M20 12H4m7-7-7 7 7 7")
    val Notebook = outline("Notebook", "M6 3h12a1 1 0 0 1 1 1v17H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM8 3v18")
    val Book = outline("Book", "M12 6C9 4 5 4 2 5v14c4-1 7-1 10 1 3-2 6-2 10-1V5c-3-1-7-1-10 1zm0 0v14")
    val NotebookAdd = outline("NotebookAdd", "M13 21H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h12v9M8 3v18M18 14v8m-4-4h8")
    val Join = outline("Join", "M5.5 7a3.5 3.5 0 1 0 7.0 0a3.5 3.5 0 1 0 -7.0 0M2.5 20c0-4 2.5-6 6.5-6 2 0 4 .5 5 1.5M18 12v8m-4-4h8")
    val Write = outline("Write", "M12 4H5a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h13a2 2 0 0 0 2-2v-7M10 15l1-4 8-8 3 3-8 8z")
    val Edit = outline("Edit", "M4 20l1-5L17 3l4 4L9 19zM14 6l4 4")
    val Add = outline("Add", "M12 4v16M4 12h16")
    val Date = outline("Date", "M5 5h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V7q0-2 2-2zM7 3v4m10-4v4M3 10h18")
    val Leaderboard = ImageVector.Builder("Leaderboard", 24.dp, 24.dp, 24f, 24f).apply {
        fun circle(x: Float, y: Float, radius: Float, filled: Boolean) {
            val d = "M ${x-radius} $y a $radius $radius 0 1 0 ${2*radius} 0 a $radius $radius 0 1 0 ${-2*radius} 0 z"
            val ink = SolidColor(Color.Black)
            addPath(PathParser().parsePathString(d).toNodes(), fill = if (filled) ink else null,
                stroke = if (filled) null else ink, strokeLineWidth = 1.2f)
        }
        circle(12f, 12f, 9f, false)
        circle(12f, 12f, 5f, false)
        circle(12f, 12f, 2.2f, true)
        circle(17.4f, 4.8f, 1.65f, true)
        circle(3f, 12f, 1.35f, true)
        circle(15f, 16f, 1.1f, true)
    }.build()
    val People = outline("People", "M4 7a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM14 7a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM1 20a6 6 0 0 1 12 0M14 14.8a6 6 0 0 1 9 5.2")
    val Bell = outline("Bell", "M4 17c2-2 2-4 2-7a6 6 0 0 1 12 0c0 3 0 5 2 7zM10 20q2 2 4 0")
    val Refresh = outline("Refresh", "M3 10a9 9 0 0 1 15-5l3 3m0-5v5h-5M21 14a9 9 0 0 1-15 5l-3-3m0 5v-5h5")
    val More = outline("More", "M11.2 5a0.8 0.8 0 1 0 1.6 0a0.8 0.8 0 1 0 -1.6 0M11.2 12a0.8 0.8 0 1 0 1.6 0a0.8 0.8 0 1 0 -1.6 0M11.2 19a0.8 0.8 0 1 0 1.6 0a0.8 0.8 0 1 0 -1.6 0")
    val ChevronRight = outline("ChevronRight", "M9 5l7 7-7 7")
    val ChevronDown = outline("ChevronDown", "M5 9l7 7 7-7")
    val ChevronUp = outline("ChevronUp", "M5 15l7-7 7 7")
    val Copy = outline("Copy", "M8 8h12v13H8zM16 4V3H4v13h1")
    val UserEdit = outline("UserEdit", "M5.5 7a3.5 3.5 0 1 0 7.0 0a3.5 3.5 0 1 0 -7.0 0M2.5 20c0-4 2.5-6 6.5-6 2 0 4 .5 5 1.5M14 21l1-3 5-5 2 2-5 5z")
    val Settings = outline("Settings", "M10 3h4l.6 2.1 2 .9 2-.6 2 3.3-1.5 1.6v3.4l1.5 1.6-2 3.3-2-.6-2 .9L14 21h-4l-.6-2.1-2-.9-2 .6-2-3.3 1.5-1.6v-3.4L3.4 8.7l2-3.3 2 .6 2-.9zM9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0")
    val Clock = outline("Clock", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0M12 6v6l4 2")
    val Alarm = outline("Alarm", "M4.5 13a7.5 7.5 0 1 0 15.0 0a7.5 7.5 0 1 0 -15.0 0M12 9v4l3 1M3 6l4-3m10 0 4 3M7 20l-1 2m11-2 1 2")
    val Shield = outline("Shield", "M12 2l8 3v6c0 5-3 8-8 11-5-3-8-6-8-11V5zM8 12l3 3 5-6")
    val Send = outline("Send", "M3 10l18-7-6 18-4-7zM11 14l10-11")
    val Check = outline("Check", "M4 12l5 5L20 6")
    val Close = outline("Close", "M6 6l12 12M18 6 6 18")
    val Delete = outline("Delete", "M3 6h18M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7")
    val UserMinus = outline("UserMinus", "M4 7a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0zM1.5 20a6 6 0 0 1 12 0M16 16h6")
    val Exit = outline("Exit", "M12 4H4v16h8m-2-8h11m-5-5 5 5-5 5")
    val Info = outline("Info", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0M12 11v6m0-10v.3")
    val Crown = outline("Crown", "M3 7l5 4 4-7 4 7 5-4-2 10H5zM6 20h12")
    val Person = outline("Person", "M8.3 7a3.7 3.7 0 1 0 7.4 0a3.7 3.7 0 1 0 -7.4 0M4 21c0-9 16-9 16 0")
    val History = outline("History", "M3 10a9 9 0 1 1 1 8M3 4v6h6M12 7v5l4 2")
    val Emoji = outline("Emoji", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0M8 9h.2m7.6 0h.2M8 14q4 5 8 0")
    val Eye = outline("Eye", "M2 12q10-15 20 0-10 15-20 0zM9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0")
    val EyeOff = outline("EyeOff", "M3 3l18 18M9 6q8-2 13 6-1 3-4 5M5 8l-3 4q6 10 15 6")
    val Download = outline("Download", "M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5")
    val Upload = outline("Upload", "M12 16V4m-5 5 5-5 5 5M4 16v5h16v-5")
    val Comment = outline("Comment", "M4 4h16v13H9l-5 4z")
    val Moon = outline("Moon", "M20.5 14a9 9 0 0 1-11-11 9 9 0 1 0 11 11z")
    val Bold = outline("Bold", "M7 4h6a4 4 0 0 1 0 8H7zm0 8h7a4 4 0 0 1 0 8H7z")
    val Underline = outline("Underline", "M6 3v8a6 6 0 0 0 12 0V3M4 21h16")
    val Strike = outline("Strike", "M17 6c-2-4-12-4-12 1 0 3 3 3 6 4m2 3c6 2 4 6 0 7-3 1-6 0-8-2M3 12h18")
    val Clear = Close
}
