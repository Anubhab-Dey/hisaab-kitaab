package com.hisaabkitaab.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.ForeignKey.Companion.CASCADE
import androidx.room3.ForeignKey.Companion.RESTRICT
import androidx.room3.ForeignKey.Companion.SET_NULL
import androidx.room3.Index
import androidx.room3.PrimaryKey
import java.time.LocalDate
import java.time.LocalTime

/*
 * Every phase 1 table, as approved in the data model design. Ground rules (see docs/decisions/):
 * - Money is whole paise in a 64-bit integer. Rates are exact decimal text.
 * - Moments in time (created_at, archived_at...) are epoch milliseconds. A day the user picked
 *   is a calendar day (LocalDate), never a moment.
 * - Buckets, tags and attachments cannot be hard-deleted while anything uses them (RESTRICT);
 *   they are archived instead. Deleting a transaction removes what belongs only to it (CASCADE).
 * - Later phases only add tables, or add columns that are optional or have a default.
 */

// ---------------------------------------------------------------------------------------------
// Ledger core: bucket, its four detail tables, txn and line.
// ---------------------------------------------------------------------------------------------

/** Anything money sits in: an account, a person, a category, or a bookkeeping bucket. */
@Entity(tableName = "bucket", indices = [Index("kind")])
data class Bucket(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: BucketKind,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    /** Set when archived: hidden from pickers, history kept. */
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(
    tableName = "account",
    foreignKeys = [ForeignKey(Bucket::class, ["id"], ["bucket_id"], onDelete = CASCADE)],
)
data class AccountDetail(
    @PrimaryKey @ColumnInfo(name = "bucket_id") val bucketId: Long,
    val type: AccountType,
    /** Hidden from Home, lists and totals until the app is unlocked. */
    @ColumnInfo(name = "is_private") val isPrivate: Boolean = false,
    @ColumnInfo(name = "in_net_worth") val inNetWorth: Boolean = true,
    val last4: String? = null,
    val note: String? = null,
)

@Entity(
    tableName = "category",
    foreignKeys = [
        ForeignKey(Bucket::class, ["id"], ["bucket_id"], onDelete = CASCADE),
        ForeignKey(CategoryDetail::class, ["bucket_id"], ["parent_id"], onDelete = RESTRICT),
    ],
    indices = [Index("parent_id")],
)
data class CategoryDetail(
    @PrimaryKey @ColumnInfo(name = "bucket_id") val bucketId: Long,
    /** Parent category, any depth; null for a top-level category. */
    @ColumnInfo(name = "parent_id") val parentId: Long? = null,
    val direction: CategoryDirection,
    val icon: String? = null,
    val colour: String? = null,
)

@Entity(
    tableName = "person",
    foreignKeys = [ForeignKey(Bucket::class, ["id"], ["bucket_id"], onDelete = CASCADE)],
)
data class PersonDetail(
    @PrimaryKey @ColumnInfo(name = "bucket_id") val bucketId: Long,
    val note: String? = null,
)

@Entity(
    tableName = "system",
    foreignKeys = [ForeignKey(Bucket::class, ["id"], ["bucket_id"], onDelete = CASCADE)],
    indices = [Index("role", unique = true)],
)
data class SystemDetail(
    @PrimaryKey @ColumnInfo(name = "bucket_id") val bucketId: Long,
    val role: SystemRole,
)

/** One real event. Its lines always add up to zero. */
@Entity(tableName = "txn", indices = [Index("on_date"), Index("deleted_at")])
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: TxnKind,
    /** The calendar day the user picked. */
    @ColumnInfo(name = "on_date") val onDate: LocalDate,
    @ColumnInfo(name = "at_time") val atTime: LocalTime? = null,
    val title: String? = null,
    val note: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** Set while the transaction is in the 30-day bin. */
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
)

/**
 * Money moving into (positive) or out of (negative) one bucket. Never zero: a database trigger
 * refuses a zero amount (see [SchemaExtras]).
 *
 * [amount] is INR paise and is what every report uses. [origAmount], [origCurrency] and [rate]
 * keep what the user typed; in phase 1 they are always the same amount, "INR" and "1".
 */
@Entity(
    tableName = "line",
    foreignKeys = [
        ForeignKey(Txn::class, ["id"], ["txn_id"], onDelete = CASCADE),
        ForeignKey(Bucket::class, ["id"], ["bucket_id"], onDelete = RESTRICT),
    ],
    indices = [Index("txn_id"), Index("bucket_id")],
)
data class Line(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    val amount: Long,
    @ColumnInfo(name = "orig_amount") val origAmount: Long,
    @ColumnInfo(name = "orig_currency") val origCurrency: String,
    val rate: String,
    val note: String? = null,
    val position: Int,
)

// ---------------------------------------------------------------------------------------------
// Tags and people on transactions.
// ---------------------------------------------------------------------------------------------

@Entity(tableName = "tag", indices = [Index("name", unique = true)])
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Unique regardless of letter case. */
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val colour: String? = null,
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
)

@Entity(
    tableName = "txn_tag",
    primaryKeys = ["txn_id", "tag_id"],
    foreignKeys = [
        ForeignKey(Txn::class, ["id"], ["txn_id"], onDelete = CASCADE),
        ForeignKey(Tag::class, ["id"], ["tag_id"], onDelete = RESTRICT),
    ],
    indices = [Index("tag_id")],
)
data class TxnTag(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)

/** A tag on one line. A line's tags are its own plus its transaction's. */
@Entity(
    tableName = "line_tag",
    primaryKeys = ["line_id", "tag_id"],
    foreignKeys = [
        ForeignKey(Line::class, ["id"], ["line_id"], onDelete = CASCADE),
        ForeignKey(Tag::class, ["id"], ["tag_id"], onDelete = RESTRICT),
    ],
    indices = [Index("tag_id")],
)
data class LineTag(
    @ColumnInfo(name = "line_id") val lineId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)

/**
 * A person who was part of a transaction even when no money is owed ("dinner with Kaushik,
 * I paid"). "With X" means listed here or has a line in X's bucket.
 */
@Entity(
    tableName = "txn_person",
    primaryKeys = ["txn_id", "person_id"],
    foreignKeys = [
        ForeignKey(Txn::class, ["id"], ["txn_id"], onDelete = CASCADE),
        ForeignKey(PersonDetail::class, ["bucket_id"], ["person_id"], onDelete = RESTRICT),
    ],
    indices = [Index("person_id")],
)
data class TxnPerson(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "person_id") val personId: Long,
)

/** A refund or cashback pointing at its purchase, or a looser "related" link. */
@Entity(
    tableName = "txn_link",
    foreignKeys = [
        ForeignKey(Txn::class, ["id"], ["from_txn_id"], onDelete = CASCADE),
        ForeignKey(Txn::class, ["id"], ["to_txn_id"], onDelete = CASCADE),
    ],
    indices = [Index("from_txn_id", "to_txn_id", "kind", unique = true), Index("to_txn_id")],
)
data class TxnLink(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "from_txn_id") val fromTxnId: Long,
    @ColumnInfo(name = "to_txn_id") val toTxnId: Long,
    val kind: TxnLinkKind,
)

/** Edit history: a versioned JSON snapshot of the transaction, its lines and tags. */
@Entity(
    tableName = "txn_revision",
    foreignKeys = [ForeignKey(Txn::class, ["id"], ["txn_id"], onDelete = CASCADE)],
    indices = [Index("txn_id")],
)
data class TxnRevision(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "txn_id") val txnId: Long,
    val at: Long,
    val action: String,
    val snapshot: String,
)

// ---------------------------------------------------------------------------------------------
// Receipts.
// ---------------------------------------------------------------------------------------------

/** A receipt photo or PDF, stored once in app storage under its SHA-256. */
@Entity(tableName = "attachment", indices = [Index("sha256", unique = true)])
data class Attachment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sha256: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    val mime: String,
    val size: Long,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

@Entity(
    tableName = "txn_attachment",
    primaryKeys = ["txn_id", "attachment_id"],
    foreignKeys = [
        ForeignKey(Txn::class, ["id"], ["txn_id"], onDelete = CASCADE),
        ForeignKey(Attachment::class, ["id"], ["attachment_id"], onDelete = RESTRICT),
    ],
    indices = [Index("attachment_id")],
)
data class TxnAttachment(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "attachment_id") val attachmentId: Long,
)

// ---------------------------------------------------------------------------------------------
// Templates. Real rows, not text, so merging a category updates templates too.
// ---------------------------------------------------------------------------------------------

@Entity(tableName = "template")
data class Template(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val title: String? = null,
    val kind: TxnKind,
    val note: String? = null,
    val position: Int = 0,
)

@Entity(
    tableName = "template_line",
    foreignKeys = [
        ForeignKey(Template::class, ["id"], ["template_id"], onDelete = CASCADE),
        ForeignKey(Bucket::class, ["id"], ["bucket_id"], onDelete = RESTRICT),
    ],
    indices = [Index("template_id"), Index("bucket_id")],
)
data class TemplateLine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "template_id") val templateId: Long,
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    /** Paise, or null when the amount is asked each time. */
    val amount: Long? = null,
    val note: String? = null,
    val position: Int,
)

@Entity(
    tableName = "template_tag",
    primaryKeys = ["template_id", "tag_id"],
    foreignKeys = [
        ForeignKey(Template::class, ["id"], ["template_id"], onDelete = CASCADE),
        ForeignKey(Tag::class, ["id"], ["tag_id"], onDelete = RESTRICT),
    ],
    indices = [Index("tag_id")],
)
data class TemplateTag(
    @ColumnInfo(name = "template_id") val templateId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)

// ---------------------------------------------------------------------------------------------
// Reconcile, settings, Home layout, merges.
// ---------------------------------------------------------------------------------------------

/** Each time an account balance was checked against reality, and the adjustment it made. */
@Entity(
    tableName = "reconciliation",
    foreignKeys = [
        ForeignKey(AccountDetail::class, ["bucket_id"], ["account_id"], onDelete = RESTRICT),
        ForeignKey(Txn::class, ["id"], ["adjust_txn_id"], onDelete = SET_NULL),
    ],
    indices = [Index("account_id"), Index("adjust_txn_id")],
)
data class Reconciliation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "on_date") val onDate: LocalDate,
    @ColumnInfo(name = "real_balance") val realBalance: Long,
    @ColumnInfo(name = "adjust_txn_id") val adjustTxnId: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Theme, number style, week / month / year start, lock settings. In the DB so backup has it. */
@Entity(tableName = "setting")
data class Setting(
    @PrimaryKey val key: String,
    val value: String,
)

/**
 * Whether private accounts are showing right now. Empty (the default, and what every open of the
 * database resets it to) means hidden; one row means shown. The live views read it, so showing
 * or hiding changes every list and total at once and no screen can forget it. It is session
 * state, not a setting: SchemaExtras empties it each time the database opens. See decision 0012.
 */
@Entity(tableName = "private_shown")
data class PrivateShown(@PrimaryKey val id: Int = 1)

/** The Home layout, so it comes back with a backup. */
@Entity(tableName = "home_card")
data class HomeCard(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val position: Int,
    val kind: String,
    val enabled: Boolean = true,
    val config: String? = null,
)

/** A merge of categories, tags or people, with the rows it moved, so it can be undone. */
@Entity(tableName = "merge_log")
data class MergeLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: MergeKind,
    @ColumnInfo(name = "from_id") val fromId: Long,
    @ColumnInfo(name = "into_id") val intoId: Long,
    val at: Long,
    val moved: String,
)
