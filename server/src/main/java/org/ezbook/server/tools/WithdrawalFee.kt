package org.ezbook.server.tools

private val feeAmount = Regex("""(?:手续费|服务费)[\s:：¥￥]*([0-9]+(?:\.[0-9]+)?)(?![0-9.]|\s*[%％])""")
private val concession = Regex("优惠|减免|免收|免费|免手续费|抵扣|折扣|返还")

// 补充旧自定义模板中缺失的符号约定，不修改用户保存的提示词。
fun withTransferFeeConvention(prompt: String): String {
    if ("fee" !in prompt || "手续费" in prompt) return prompt
    return prompt + "\n转账金额约定：money 为到账本金，不含手续费。实际收取的手续费或服务费填负数（如 0.10 元填 fee=-0.10），明确的优惠填正数。未列费用或免手续费填 fee=0，不得按费率推算。"
}

// 旧规则可能返回费用绝对值。仅在原文明确标注同一笔提现费用时纠正。
fun normalizeWithdrawalFee(text: String, fee: Double): Double {
    if (fee <= 0 || "提现" !in text || concession.containsMatchIn(text)) return fee
    val amount = feeAmount.findAll(text).singleOrNull()?.groupValues?.get(1)?.toDoubleOrNull()
    return if (amount == fee) -fee else fee
}
