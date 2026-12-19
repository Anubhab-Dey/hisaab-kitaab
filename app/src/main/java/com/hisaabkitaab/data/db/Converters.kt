package com.hisaabkitaab.data.db

import androidx.room3.ColumnTypeConverter
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * How Kotlin values are written to SQLite columns.
 *
 * - A calendar day is stored as ISO text, "2026-12-14": it sorts correctly, reads clearly in
 *   SQL, and never moves when the phone changes time zone.
 * - A time of day is "HH:mm".
 * - Kinds are stored as their fixed [Coded.code] word.
 *
 * Reading a word this version does not know is a hard error with a clear message. That can
 * only happen with a database from a newer app, which restore refuses before it gets here.
 */
object Converters {
    private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    @ColumnTypeConverter fun dateToText(value: LocalDate?): String? = value?.toString()

    @ColumnTypeConverter fun textToDate(value: String?): LocalDate? = value?.let(LocalDate::parse)

    @ColumnTypeConverter fun timeToText(value: LocalTime?): String? = value?.format(timeFormat)

    @ColumnTypeConverter fun textToTime(value: String?): LocalTime? =
        value?.let { LocalTime.parse(it, timeFormat) }

    @ColumnTypeConverter fun bucketKindToText(value: BucketKind): String = value.code
    @ColumnTypeConverter fun textToBucketKind(value: String): BucketKind = decode(value)

    @ColumnTypeConverter fun accountTypeToText(value: AccountType): String = value.code
    @ColumnTypeConverter fun textToAccountType(value: String): AccountType = decode(value)

    @ColumnTypeConverter fun directionToText(value: CategoryDirection): String = value.code
    @ColumnTypeConverter fun textToDirection(value: String): CategoryDirection = decode(value)

    @ColumnTypeConverter fun systemRoleToText(value: SystemRole): String = value.code
    @ColumnTypeConverter fun textToSystemRole(value: String): SystemRole = decode(value)

    @ColumnTypeConverter fun txnKindToText(value: TxnKind): String = value.code
    @ColumnTypeConverter fun textToTxnKind(value: String): TxnKind = decode(value)

    @ColumnTypeConverter fun linkKindToText(value: TxnLinkKind): String = value.code
    @ColumnTypeConverter fun textToLinkKind(value: String): TxnLinkKind = decode(value)

    @ColumnTypeConverter fun mergeKindToText(value: MergeKind): String = value.code
    @ColumnTypeConverter fun textToMergeKind(value: String): MergeKind = decode(value)

    private inline fun <reified E> decode(code: String): E where E : Enum<E>, E : Coded =
        codeOf<E>(code)
            ?: error("Unknown ${E::class.simpleName} \"$code\" in the database (made by a newer app?)")
}
