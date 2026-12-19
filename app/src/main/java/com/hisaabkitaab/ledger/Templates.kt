package com.hisaabkitaab.ledger

import androidx.room3.withWriteTransaction
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.Money
import com.hisaabkitaab.data.db.Template
import com.hisaabkitaab.data.db.TemplateLine
import com.hisaabkitaab.data.db.TemplateTag
import java.time.LocalDate

/** A template with its lines and tags, as the add screen needs it. */
data class TemplateDetail(val template: Template, val lines: List<TemplateLine>, val tagIds: List<Long>)

/**
 * One-tap templates ("Chai ₹20 from Cash", "Rent ₹18,000 split with a flatmate").
 *
 * A template is stored as real rows (template, template_line, template_tag), so merging a
 * category or tag updates templates too. Every template is checked by the ledger's rules when it
 * is saved, so using one can only fail if a bucket was archived since.
 *
 * Using a template with a different total scales every line in proportion, keeping the split:
 * a 70/30 rent template used for ₹20,000 gives ₹14,000 and ₹6,000. Leftover paise are placed
 * by [Money.allocate], so the lines still add up to zero exactly.
 */
class Templates(private val db: AppDatabase, private val ledger: Ledger) {
    private val ops = db.operationsDao()

    suspend fun list(): List<Template> = ops.templates()

    suspend fun detail(templateId: Long): TemplateDetail = db.withWriteTransaction {
        val t = ops.template(templateId) ?: refuse("Template $templateId does not exist")
        TemplateDetail(t, ops.templateLines(templateId), ops.templateTagIds(templateId))
    }

    /** Saves [draft] (date ignored) as a template called [name]. Returns its id. */
    suspend fun save(name: String, draft: TxnDraft, position: Int = 0): Long {
        val clean = validName(name)
        validate(draft)
        return db.withWriteTransaction { insert(clean, draft, position) }
    }

    private suspend fun insert(clean: String, draft: TxnDraft, position: Int): Long {
        val id = ops.insertTemplate(
            Template(name = clean, title = draft.title.clean(), kind = draft.kind, note = draft.note.clean(), position = position),
        )
        writeParts(id, draft)
        return id
    }

    /** Saves an existing transaction as a template. */
    suspend fun saveFrom(txnId: Long, name: String): Long = save(name, ledger.draftOf(txnId).withoutLineIds())

    /** Replaces a template's name and content. */
    suspend fun update(templateId: Long, name: String, draft: TxnDraft) {
        val clean = validName(name)
        validate(draft)
        db.withWriteTransaction { replace(templateId, clean, draft) }
    }

    private suspend fun replace(templateId: Long, clean: String, draft: TxnDraft) {
        val t = ops.template(templateId) ?: refuse("Template $templateId does not exist")
        ops.updateTemplate(t.copy(name = clean, title = draft.title.clean(), kind = draft.kind, note = draft.note.clean()))
        ops.clearTemplateLines(templateId)
        ops.clearTemplateTags(templateId)
        writeParts(templateId, draft)
    }

    suspend fun delete(templateId: Long): Unit = db.withWriteTransaction { ops.deleteTemplate(templateId) }

    /**
     * A draft from a template, on [onDate]. With [total], every line is scaled so the money
     * going in adds up to [total] paise.
     */
    suspend fun draft(templateId: Long, onDate: LocalDate, total: Long? = null): TxnDraft {
        val d = detail(templateId)
        val amounts = d.lines.map {
            it.amount ?: refuse("Template ${d.template.name} has a line without an amount")
        }
        val scaled = if (total == null) amounts else scale(amounts, total)
        return TxnDraft(
            kind = d.template.kind,
            onDate = onDate,
            title = d.template.title,
            note = d.template.note,
            tagIds = d.tagIds.toSet(),
            lines = d.lines.mapIndexed { i, l -> LineDraft(l.bucketId, scaled[i], l.note) },
        )
    }

    /** Records a transaction from a template. Returns its id. */
    suspend fun use(templateId: Long, onDate: LocalDate, total: Long? = null): Long =
        ledger.create(draft(templateId, onDate, total))

    /** Checked outside the write transaction: the ledger's check opens its own. */
    private suspend fun validate(draft: TxnDraft) {
        val problems = ledger.check(draft.withoutLineIds())
        if (problems.isNotEmpty()) throw LedgerException(problems)
    }

    private suspend fun writeParts(templateId: Long, draft: TxnDraft) {
        ops.insertTemplateLines(
            draft.lines.mapIndexed { i, l ->
                TemplateLine(templateId = templateId, bucketId = l.bucketId, amount = l.amount, note = l.note.clean(), position = i)
            },
        )
        if (draft.tagIds.isNotEmpty()) ops.insertTemplateTags(draft.tagIds.sorted().map { TemplateTag(templateId, it) })
    }

    private fun validName(name: String) = name.trim().ifEmpty { refuse("A template needs a name") }

    private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }

    private fun TxnDraft.withoutLineIds() = copy(lines = lines.map { it.copy(id = null) })

    companion object {
        /**
         * Scales balanced [amounts] so the positive ones add up to [total], keeping their
         * proportions. Pure; the result still adds up to zero, and no line becomes zero unless
         * [total] is too small to give every line a paisa (then it is refused).
         */
        fun scale(amounts: List<Long>, total: Long): List<Long> {
            require(total > 0) { "A template total must be above zero" }
            val inIdx = amounts.indices.filter { amounts[it] > 0 }
            val outIdx = amounts.indices.filter { amounts[it] < 0 }
            require(inIdx.isNotEmpty() && outIdx.isNotEmpty()) { "A template needs money going in and out" }
            val ins = Money.allocate(total, inIdx.map { amounts[it] })
            val outs = Money.allocate(-total, outIdx.map { -amounts[it] })
            val result = LongArray(amounts.size)
            inIdx.forEachIndexed { k, i -> result[i] = ins[k] }
            outIdx.forEachIndexed { k, i -> result[i] = outs[k] }
            require(result.none { it == 0L }) { "That total is too small to share between every line" }
            return result.asList()
        }

        private fun refuse(message: String): Nothing = throw LedgerException(listOf(LedgerProblem.Invalid(message)))
    }
}
