package com.hisaabkitaab.data.db

/**
 * Every "kind" or "type" the database stores is saved as a fixed lowercase word ([code]),
 * never as a number or list position. Renaming a Kotlin constant or reordering a list can
 * therefore never re-label old data. The codes are pinned by a unit test: changing one is a
 * breaking change and needs a note in docs/decisions/.
 *
 * Lists that later phases extend (transaction kind, account type) are checked here in Kotlin,
 * not by a database CHECK, so a later phase can add a value without rebuilding a table.
 */
interface Coded {
    val code: String
}

/** Looks a code up in an enum, or returns null for a word this version does not know. */
inline fun <reified E> codeOf(code: String): E? where E : Enum<E>, E : Coded =
    enumValues<E>().firstOrNull { it.code == code }

/** What a bucket is. Each kind has its own one-to-one detail table. */
enum class BucketKind(override val code: String) : Coded {
    ACCOUNT("account"),
    PERSON("person"),
    CATEGORY("category"),
    SYSTEM("system"),
}

enum class AccountType(override val code: String) : Coded {
    BANK("bank"),
    CASH("cash"),
    CARD("card"),
    WALLET("wallet"),
    LOAN("loan"),
    INVESTMENT("investment"),
    DEPOSIT("deposit"),
}

enum class CategoryDirection(override val code: String) : Coded {
    SPENDING("spending"),
    INCOME("income"),
}

/** Bookkeeping buckets. Seeded once when the database is created, never shown in pickers. */
enum class SystemRole(override val code: String, val defaultName: String) : Coded {
    OPENING("opening", "Opening balances"),
    ADJUSTMENT("adjustment", "Adjustments"),
    VALUE_CHANGE("value_change", "Value changes"),
}

/**
 * What the user meant by a transaction. The ledger writer checks that the kind fits the lines;
 * reports never trust the kind alone for money (spend always comes from category lines).
 * Later phases add values (write_off, group_bill, instalment, revaluation...).
 */
enum class TxnKind(override val code: String) : Coded {
    SPEND("spend"),
    INCOME("income"),
    TRANSFER("transfer"),
    REPAYMENT("repayment"),
    REFUND("refund"),
    OPENING("opening"),
    ADJUSTMENT("adjustment"),
}

enum class TxnLinkKind(override val code: String) : Coded {
    REFUND_OF("refund_of"),
    RELATED("related"),
}

enum class MergeKind(override val code: String) : Coded {
    CATEGORY("category"),
    TAG("tag"),
    PERSON("person"),
}
