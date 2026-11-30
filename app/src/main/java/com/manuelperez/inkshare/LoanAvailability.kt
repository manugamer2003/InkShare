package com.manuelperez.inkshare

object LoanAvailability {
    fun outstanding(uid: String, loans: List<Loan>): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        loans.filter { it.lenderUid == uid && !it.closed }.forEach { loan ->
            require(loan.remaining.size == loan.items.size)
            loan.items.forEachIndexed { index, item ->
                val count = loan.remaining[index]
                require(count in 0..item.quantity)
                if (count > 0) result[item.key] = Math.addExact(result[item.key] ?: 0, count)
            }
        }
        return result
    }
    fun label(total: Int, lent: Int?): String = if (lent == null)
        Texts.get(R.string.loan_availability_en_total_disponibilidad_sin_confirmar, total)
    else Texts.get(R.string.loan_availability_disponibles_prestadas_en_total, (total - lent).coerceAtLeast(0), lent, total) +
        if (lent > total) Texts.get(R.string.loan_availability_revisa_el_total_de_tu) else ""
}
