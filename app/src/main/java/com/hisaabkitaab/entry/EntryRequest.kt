package com.hisaabkitaab.entry

/** Why the add and edit sheet is open. Saved as a short text so it survives rotation. */
sealed interface EntryRequest {
    val code: String

    data object New : EntryRequest {
        override val code get() = "new"
    }

    data class Edit(val txnId: Long) : EntryRequest {
        override val code get() = "edit:$txnId"
    }

    /** A new transaction copied from this one, dated today. */
    data class CopyOf(val txnId: Long) : EntryRequest {
        override val code get() = "copy:$txnId"
    }

    /** A new refund (or cashback) of this purchase. */
    data class RefundOf(val purchaseId: Long) : EntryRequest {
        override val code get() = "refund:$purchaseId"
    }

    /** A repayment with this person, from their page in the People tab. */
    data class PayBack(val personId: Long) : EntryRequest {
        override val code get() = "payback:$personId"
    }

    companion object {
        fun decode(code: String?): EntryRequest? {
            if (code == null) return null
            if (code == "new") return New
            val id = code.substringAfter(':').toLongOrNull() ?: return null
            return when (code.substringBefore(':')) {
                "edit" -> Edit(id)
                "refund" -> RefundOf(id)
                "copy" -> CopyOf(id)
                "payback" -> PayBack(id)
                else -> null
            }
        }
    }
}
