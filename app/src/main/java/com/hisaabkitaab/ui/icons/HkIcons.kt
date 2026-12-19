package com.hisaabkitaab.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's line icons, drawn like the sample screens: 24 px grid, 1.8 px round strokes. Kept
 * in code (no icon library) so the set stays small and consistent. `Icon(tint = ...)` colours
 * them.
 */
object HkIcons {
    val Home = icon("home", "M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
    val List = icon("list", "M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01")
    val People = icon(
        "people", circle(9f, 8f, 4f), "M2 21c0-4 3-6 7-6s7 2 7 6M16 4.5a4 4 0 0 1 0 7M22 21c0-3-1.5-5-4-5.6",
    )
    val Plans = icon("plans", rect(3f, 5f, 18f, 16f, 2f), "M3 10h18M8 3v4M16 3v4")
    val More = icon("more", circle(5f, 12f, 1.2f), circle(12f, 12f, 1.2f), circle(19f, 12f, 1.2f))
    val Add = icon("add", "M12 5v14M5 12h14")
    val Search = icon("search", circle(11f, 11f, 7f), "M20 20l-4-4")
    val Edit = icon("edit", "M4 20h4L19 9l-4-4L4 16z", "M13 7l4 4")
    val Close = icon("close", "M6 6l12 12M18 6L6 18")
    val Back = icon("back", "M19 12H5M11 18l-6-6 6-6")
    val ChevronRight = icon("chevron", "M9 6l6 6-6 6")
    val Filter = icon("filter", "M4 6h16M7 12h10M10 18h4")
    val Bin = icon("bin", "M4 7h16M10 11v6M14 11v6", "M6 7l1 13h10l1-13M9 7V4h6v3")
    val Undo = icon("undo", "M9 14L4 9l5-5", "M4 9h11a5 5 0 0 1 0 10h-3")
    val Copy = icon("copy", rect(8f, 8f, 13f, 13f, 2f), "M16 8V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h3")
    val Check = icon("check", "M5 12l5 5L20 7")
    val Backspace = icon("backspace", "M22 5H9l-6 7 6 7h13z", "M17 9l-5 6M12 9l5 6")
    val Calendar = Plans
    val Clock = icon("clock", circle(12f, 12f, 9f), "M12 7v5l3 2")
    val Archive = icon("archive", rect(3f, 4f, 18f, 5f, 1f), "M5 9v10a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V9M10 13h4")
    val Merge = icon("merge", "M6 3v6a6 6 0 0 0 6 6h6M15 12l3 3-3 3", "M18 3v3")
    val Move = icon("move", "M5 9l-3 3 3 3M9 5l3-3 3 3M15 19l-3 3-3-3M19 9l3 3-3 3M2 12h20M12 2v20")
    val Scale = icon("scale", "M12 3v18M5 21h14M3 7h18", "M6 7l-3 7a3 3 0 0 0 6 0zM18 7l-3 7a3 3 0 0 0 6 0z")
    val Repeat = icon("repeat", "M17 2l3 3-3 3M4 11V9a4 4 0 0 1 4-4h12M7 22l-3-3 3-3M20 13v2a4 4 0 0 1-4 4H4")
    val Split = icon("split", "M12 3v7M12 10l-6 6v5M12 10l6 6v5")
    val Insights = icon("insights", "M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z", circle(12f, 12f, 3f))
    val Backup = icon("backup", "M14 3H6v18h12V7z", "M14 3v4h4M9 13h6M9 17h6")
    val Restore = icon("restore", "M3 12a9 9 0 1 0 3-6.7L3 8", "M3 3v5h5")
    val Lock = icon("lock", rect(5f, 11f, 14f, 10f, 2f), "M8 11V7a4 4 0 0 1 8 0v4")
    val Eye = icon("eye", "M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z", circle(12f, 12f, 3f))
    val EyeOff = icon("eye_off", "M2 12s4-7 10-7c2 0 3.8.7 5.3 1.7M21 10c.6.9 1 2 1 2s-4 7-10 7c-2 0-3.8-.7-5.3-1.7", "M3 3l18 18M9.9 9.9a3 3 0 0 0 4.2 4.2")
    val Fingerprint = icon(
        "fingerprint",
        "M6.5 19.5A11 11 0 0 1 5 13a7 7 0 0 1 14 0v1", "M9 20.5a14 14 0 0 1-1-7.5 4 4 0 0 1 8 0c0 2.5-.3 4.8-1 7",
        "M12 13c0 3-.4 5.5-1.5 8", "M4 8.5A10 10 0 0 1 20 8.5",
    )
    val Bell = icon("bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4z", "M10 21h4")
    val Info = icon("info", circle(12f, 12f, 9f), "M12 11v5M12 8h.01")
    val Appearance = icon("appearance", circle(12f, 12f, 9f), "M12 3v18", "M12 3a9 9 0 0 1 0 18z")
    val Sun = icon(
        "sun", circle(12f, 12f, 4f),
        "M12 2v2M12 20v2M2 12h2M20 12h2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4",
    )
    val Moon = icon("moon", "M20 14.5A8.5 8.5 0 1 1 9.5 4a7 7 0 0 0 10.5 10.5z")
    val Phone = icon("phone", rect(7f, 2f, 10f, 20f, 2f), "M11 18h2")
    val Palette = icon("palette", rect(3f, 3f, 8f, 8f, 2f), rect(13f, 3f, 8f, 8f, 2f), rect(3f, 13f, 8f, 8f, 2f), circle(17f, 17f, 4f))

    // --- Categories, accounts, people ---------------------------------------------------------
    val Tag = icon("tag", "M3 12V4h8l10 10-8 8z", circle(7.5f, 8.5f, 1f))
    val Card = icon("card", rect(3f, 6f, 18f, 14f, 2f), "M3 10h18M16 15h2")
    val Bank = icon("bank", "M3 10l9-6 9 6M5 10v8M9.7 10v8M14.3 10v8M19 10v8M3 21h18")
    val Cash = icon("cash", rect(2f, 6f, 20f, 12f, 2f), circle(12f, 12f, 2.5f), "M6 12h.01M18 12h.01")
    val Wallet = icon("wallet", "M3 7a2 2 0 0 1 2-2h13v4", "M3 7v11a2 2 0 0 0 2 2h15V9H5a2 2 0 0 1-2-2z", "M16 14.5h.01")
    val Person = icon("person", circle(12f, 8f, 4f), "M4 21c0-4 4-6 8-6s8 2 8 6")
    val Food = icon("food", "M7 3v18M4.5 3v5a2.5 2.5 0 0 0 5 0V3", "M18 21V3c-2.5 1.5-4 4-4 8h4")
    val Clothes = icon("clothes", "M8 3L3 6l2 4 3-1v12h8V9l3 1 2-4-5-3c0 2-1.8 3-4 3S8 5 8 3z")
    val Travel = icon("travel", "M22 2L11 13", "M22 2l-7 20-4-9-9-4z")
    val Hobby = icon("hobby", "M9 18V5l12-2v13", circle(6f, 18f, 3f), circle(18f, 16f, 3f))
    val Shopping = icon("bag", "M5 8h14l-1 13H6z", "M9 8V6a3 3 0 0 1 6 0v2")
    val Bills = icon("bills", "M6 3h12v18l-3-2-3 2-3-2-3 2z", "M9 8h6M9 12h6M9 16h3")
    val Health = icon("health", "M12 20s-7-4.5-9-9.5A4.5 4.5 0 0 1 12 7a4.5 4.5 0 0 1 9 3.5C19 15.5 12 20 12 20z")
    val Fuel = icon("fuel", "M4 21V5a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v16M3 21h12M4 10h10", "M14 8l3 3v6a2 2 0 0 0 4 0V9l-3-3")
    val Gift = icon("gift", rect(3f, 8f, 18f, 4f, 1f), "M5 12v9h14v-9M12 8v13", "M12 8c-2-4-6-4-6-1.5S9 8 12 8zM12 8c2-4 6-4 6-1.5S15 8 12 8z")
    val Salary = icon("salary", rect(2f, 6f, 20f, 12f, 2f), circle(12f, 12f, 2.5f), "M6 9v6M18 9v6")
    val Education = icon("education", "M4 5a2 2 0 0 1 2-2h14v16H6a2 2 0 0 0-2 2z", "M4 19V5M20 19v2H6")
    val Entertainment = icon("entertainment", "M8 5l11 7-11 7z")
    val Transport = icon("transport", rect(4f, 4f, 16f, 13f, 3f), "M4 11h16M8 21l1.5-4M16 21l-1.5-4M8 14h.01M16 14h.01")
    val Groceries = icon("groceries", "M3 4h2l2.5 11h11L21 7H6.2", circle(9f, 19.5f, 1.5f), circle(17f, 19.5f, 1.5f))

    // --- Builders -----------------------------------------------------------------------------

    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { data ->
                addPath(
                    pathData = addPathNodes(data),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}" +
            "h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"
}

/**
 * Icons a category, account or person can carry, by the key stored in its `icon` column.
 * An unknown key (from a newer app, or a typo) falls back to [HkIcons.Tag] instead of failing.
 */
object BucketIcons {
    val all: Map<String, ImageVector> = linkedMapOf(
        "food" to HkIcons.Food,
        "groceries" to HkIcons.Groceries,
        "household" to HkIcons.Home,
        "home" to HkIcons.Home,
        "clothes" to HkIcons.Clothes,
        "bag" to HkIcons.Shopping,
        "shopping" to HkIcons.Shopping,
        "travel" to HkIcons.Travel,
        "transport" to HkIcons.Transport,
        "fuel" to HkIcons.Fuel,
        "bills" to HkIcons.Bills,
        "health" to HkIcons.Health,
        "hobby" to HkIcons.Hobby,
        "entertainment" to HkIcons.Entertainment,
        "education" to HkIcons.Education,
        "gift" to HkIcons.Gift,
        "salary" to HkIcons.Salary,
        "phone" to HkIcons.Phone,
        "card" to HkIcons.Card,
        "bank" to HkIcons.Bank,
        "cash" to HkIcons.Cash,
        "wallet" to HkIcons.Wallet,
        "person" to HkIcons.Person,
        "tag" to HkIcons.Tag,
    )

    fun forKey(key: String?): ImageVector = key?.let { all[it.trim().lowercase()] } ?: HkIcons.Tag
}
