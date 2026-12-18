package com.shizhang.ledger.parser

import com.shizhang.ledger.domain.model.CaptureIssueType
import com.shizhang.ledger.domain.model.ParseOutcome
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentNotificationParsersTest {
    private val wx = WeChatPaymentParser()
    private val ali = AlipayPaymentParser()

    @Test
    fun wechat_expenseExtractsExactAmountMerchantAndNumber() {
        val result = wx.parse(snapshot("com.tencent.mm", "微信支付", "你已支付¥18.50，付款给晨光便利店，交易单号：4200001234567890"))
        val value = (result as ParseOutcome.Transaction).value
        assertEquals(PendingChannel.WECHAT, value.channel)
        assertEquals(1_850, value.amount)
        assertEquals(ParsedTransactionType.EXPENSE, value.transactionType)
        assertEquals("晨光便利店", value.merchant)
        assertEquals("4200001234567890", value.transactionNumber)
    }

    @Test
    fun alipay_salaryIsOnlySuggestedAndNotPostedHere() {
        val result = ali.parse(snapshot("com.eg.android.AlipayGphone", "支付宝", "工资到账 12,345.67元，来自示例公司"))
        val value = (result as ParseOutcome.Transaction).value
        assertEquals(1_234_567, value.amount)
        assertEquals(ParsedTransactionType.SALARY, value.transactionType)
        assertEquals(PendingChannel.ALIPAY, value.channel)
    }

    @Test
    fun refundTransferAndRechargeRemainDistinctRecognitionTypes() {
        val refund = ali.parse(snapshot("com.eg.android.AlipayGphone", "支付宝", "退款12.00元已到账"))
        assertEquals(ParsedTransactionType.REFUND, (refund as ParseOutcome.Transaction).value.transactionType)
        val transfer = wx.parse(snapshot("com.tencent.mm", "微信支付", "向张三转账100.00元成功"))
        assertEquals(ParsedTransactionType.TRANSFER, (transfer as ParseOutcome.Transaction).value.transactionType)
        val recharge = ali.parse(snapshot("com.eg.android.AlipayGphone", "支付宝", "账户充值200元成功"))
        assertEquals(ParsedTransactionType.RECHARGE, (recharge as ParseOutcome.Transaction).value.transactionType)
    }

    @Test
    fun hiddenOrAmbiguousContentIsRejectedExplicitly() {
        val hidden = ali.parse(snapshot("com.eg.android.AlipayGphone", "", ""))
        assertEquals(CaptureIssueType.HIDDEN_CONTENT, (hidden as ParseOutcome.Failed).type)
        val multi = wx.parse(snapshot("com.tencent.mm", "微信支付", "支付成功 18.00元，优惠前20.00元"))
        val failed = multi as ParseOutcome.Failed
        assertEquals(CaptureIssueType.PARSE_FAILED, failed.type)
        assertTrue(failed.issue.contains("多个"))
    }

    @Test
    fun ordinaryWeChatConversationIsNotTreatedAsPayment() {
        val result = wx.parse(snapshot("com.tencent.mm", "张三", "转账 100元，记得查收"))
        assertEquals(CaptureIssueType.UNSUPPORTED_NOTIFICATION, (result as ParseOutcome.Failed).type)
    }

    @Test
    fun unknownPaymentWithReliableAmountStaysUnknownForManualClassification() {
        val result = ali.parse(snapshot("com.eg.android.AlipayGphone", "支付宝", "特殊交易提醒 66.60元，请查看"))
        assertEquals(ParsedTransactionType.UNKNOWN, (result as ParseOutcome.Transaction).value.transactionType)
        assertEquals("请手动选择", result.value.issue?.takeLast(5))
    }

    @Test
    fun registryIgnoresOtherPackages() {
        val registry = PaymentParserRegistry()
        assertNull(registry.parse(snapshot("com.example.bank", "银行", "支付成功 10.00元")))
        assertEquals(PendingChannel.ALIPAY, registry.channelForPackage("com.eg.android.AlipayGphone"))
    }

    private fun snapshot(pkg: String, title: String, text: String) = NotificationSnapshot(
        packageName = pkg,
        notificationKey = "key",
        title = title,
        text = text,
        bigText = "",
        subText = "",
        textLines = emptyList(),
        postedAt = 1_700_000_000_000,
    )
}
