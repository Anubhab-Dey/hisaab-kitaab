package com.hisaabkitaab.manage

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.codeOf
import com.hisaabkitaab.entry.EntryForm
import com.hisaabkitaab.ledger.AccountSave
import com.hisaabkitaab.ledger.OpeningChange
import com.hisaabkitaab.ledger.PersonSave
import com.hisaabkitaab.money.Calculator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate

/**
 * An opening balance as typed: the amount (calculator text, never negative) and which way it
 * goes. For an account, [owed] means you owe it (a card bill, a loan); for a person, it means
 * you owe them. Stored as one signed number: positive is money in the account, or the person
 * owing you.
 */
data class OpeningInput(val text: String = "", val owed: Boolean = false, val date: LocalDate) {
    /** The amount in paise, signed; zero when empty; null when the text is not a finished sum. */
    val signed: Long?
        get() {
            if (text.isBlank()) return 0
            val p = Calculator.preview(text) ?: return null
            if (p < 0) return null
            return if (owed) -p else p
        }

    companion object {
        fun of(info: OpeningInfo?, today: LocalDate, owedByDefault: Boolean = false): OpeningInput =
            if (info == null) OpeningInput(owed = owedByDefault, date = today)
            else OpeningInput(EntryForm.plainAmount(kotlin.math.abs(info.amount)), info.amount < 0, info.onDate)
    }
}

/** Why an account or person form cannot be saved yet. Screens show [message]. */
enum class BucketFormProblem(val message: String) {
    NO_NAME("Give it a name"),
    BAD_LAST4("Last four digits should be four numbers, or left empty"),
    BAD_OPENING("The opening balance is not a finished amount"),
}

/** Whether an opening balance needs saving: it changed, or its day did. Zero removes it. */
private fun openingChange(input: OpeningInput, savedAmount: Long, savedDate: LocalDate?): OpeningChange? {
    val amount = input.signed ?: return null
    val changed = amount != savedAmount || (amount != 0L && savedDate != null && savedDate != input.date)
    return if (changed) OpeningChange(amount, input.date) else null
}

/** The account form: what it is called and what kind it is, and what it held before the app. */
data class AccountForm(
    val id: Long? = null,
    val name: String = "",
    val type: AccountType = AccountType.BANK,
    val last4: String = "",
    val note: String = "",
    val inNetWorth: Boolean = true,
    val opening: OpeningInput,
    /** The opening balance as stored when the form opened, so an unchanged one is left alone. */
    val savedOpening: Long = 0,
    val savedOpeningDate: LocalDate? = null,
    /** Hidden until private accounts are shown (decision 0012). */
    val isPrivate: Boolean = false,
    /** Whether it was private when the form opened, so an unchanged one is left alone. */
    val savedPrivate: Boolean = false,
) {
    val kind: AccountKind get() = AccountKind.of(type)

    /** Changes the type; while no opening amount is typed, its direction follows (cards and loans start as owed). */
    fun withType(next: AccountType): AccountForm {
        val o = if (opening.text.isBlank()) opening.copy(owed = AccountKind.of(next).usuallyOwed) else opening
        return copy(type = next, opening = o)
    }

    fun problems(): List<BucketFormProblem> = buildList {
        if (name.isBlank()) add(BucketFormProblem.NO_NAME)
        val digits = last4.trim()
        if (kind.hasLast4 && digits.isNotEmpty() && !Regex("\\d{4}").matches(digits)) add(BucketFormProblem.BAD_LAST4)
        if (opening.signed == null) add(BucketFormProblem.BAD_OPENING)
    }

    /** What the ledger saves, or null while [problems] is not empty. The opening goes only when it changed. */
    fun toSave(): AccountSave? {
        if (problems().isNotEmpty()) return null
        return AccountSave(
            id = id,
            name = name.trim(),
            type = type,
            inNetWorth = inNetWorth,
            last4 = last4.trim().takeIf { kind.hasLast4 && it.isNotEmpty() },
            note = note.trim().ifEmpty { null },
            opening = openingChange(opening, savedOpening, savedOpeningDate),
            isPrivate = isPrivate.takeIf { it != savedPrivate },
        )
    }

    fun encode(): String = buildJsonObject {
        put("v", 1)
        id?.let { put("id", it) }
        put("name", name)
        put("type", type.code)
        if (isPrivate) put("private", true)
        if (savedPrivate) put("saved_private", true)
        put("last4", last4)
        put("note", note)
        put("net", inNetWorth)
        putOpening(opening, savedOpening, savedOpeningDate)
    }.toString()

    companion object {
        fun forNew(today: LocalDate) = AccountForm(opening = OpeningInput(date = today))

        fun of(item: AccountItem, opening: OpeningInfo?, today: LocalDate) = AccountForm(
            id = item.id,
            name = item.name,
            type = item.type,
            last4 = item.last4.orEmpty(),
            note = item.note.orEmpty(),
            inNetWorth = item.inNetWorth,
            opening = OpeningInput.of(opening, today, AccountKind.of(item.type).usuallyOwed),
            savedOpening = opening?.amount ?: 0,
            savedOpeningDate = opening?.onDate,
            isPrivate = item.isPrivate,
            savedPrivate = item.isPrivate,
        )

        /** Reads [encode]'s text; null when it cannot be read. */
        fun decode(text: String?): AccountForm? = readJson(text) { o ->
            AccountForm(
                id = o.long("id"),
                name = o.str("name").orEmpty(),
                type = o.str("type")?.let { codeOf<AccountType>(it) } ?: AccountType.BANK,
                last4 = o.str("last4").orEmpty(),
                note = o.str("note").orEmpty(),
                inNetWorth = o["net"]?.jsonPrimitive?.booleanOrNull ?: true,
                opening = o.opening(),
                savedOpening = o.long("saved") ?: 0,
                savedOpeningDate = o.str("saved_date")?.let(LocalDate::parse),
                isPrivate = o["private"]?.jsonPrimitive?.booleanOrNull ?: false,
                savedPrivate = o["saved_private"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }
    }
}

/** The person form: their name, a note, and what was between you before the app. */
data class PersonForm(
    val id: Long? = null,
    val name: String = "",
    val note: String = "",
    val opening: OpeningInput,
    val savedOpening: Long = 0,
    val savedOpeningDate: LocalDate? = null,
) {
    fun problems(): List<BucketFormProblem> = buildList {
        if (name.isBlank()) add(BucketFormProblem.NO_NAME)
        if (opening.signed == null) add(BucketFormProblem.BAD_OPENING)
    }

    fun toSave(): PersonSave? {
        if (problems().isNotEmpty()) return null
        return PersonSave(
            id = id,
            name = name.trim(),
            note = note.trim().ifEmpty { null },
            opening = openingChange(opening, savedOpening, savedOpeningDate),
        )
    }

    fun encode(): String = buildJsonObject {
        put("v", 1)
        id?.let { put("id", it) }
        put("name", name)
        put("note", note)
        putOpening(opening, savedOpening, savedOpeningDate)
    }.toString()

    companion object {
        fun forNew(today: LocalDate, name: String = "") = PersonForm(name = name, opening = OpeningInput(date = today))

        fun of(item: PersonItem, opening: OpeningInfo?, today: LocalDate) = PersonForm(
            id = item.id,
            name = item.name,
            note = item.note.orEmpty(),
            // For a person "owed" means you owe them, which is a negative balance.
            opening = OpeningInput.of(opening, today),
            savedOpening = opening?.amount ?: 0,
            savedOpeningDate = opening?.onDate,
        )

        fun decode(text: String?): PersonForm? = readJson(text) { o ->
            PersonForm(
                id = o.long("id"),
                name = o.str("name").orEmpty(),
                note = o.str("note").orEmpty(),
                opening = o.opening(),
                savedOpening = o.long("saved") ?: 0,
                savedOpeningDate = o.str("saved_date")?.let(LocalDate::parse),
            )
        }
    }
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putOpening(o: OpeningInput, saved: Long, savedDate: LocalDate?) {
    put("opening", o.text)
    put("owed", o.owed)
    put("date", o.date.toString())
    put("saved", saved)
    savedDate?.let { put("saved_date", it.toString()) }
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.content
private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull

private fun JsonObject.opening() = OpeningInput(
    text = str("opening").orEmpty(),
    owed = this["owed"]?.jsonPrimitive?.booleanOrNull ?: false,
    date = LocalDate.parse(str("date")),
)

private fun <T> readJson(text: String?, read: (JsonObject) -> T): T? {
    if (text.isNullOrBlank()) return null
    return runCatching { read(Json.parseToJsonElement(text).jsonObject) }.getOrNull()
}
