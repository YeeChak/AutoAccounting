package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.Gson
import org.ezbook.server.constant.AssetsType
import org.ezbook.server.constant.BillType
import org.ezbook.server.constant.Setting
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.db.model.CurrencyModel
import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class EzBookkeepingMapperTest {
    private val mapper = EzBookkeepingMapper
    private val config = EzBookkeepingConfig("https://example.com", "token", defaultAccountName = "Wallet")
    private val snapshot = EzMetadataSnapshot(
        listOf(
            EzCachedAccount("1", "Wallet", null, "Wallet", "CNY", 1, 0),
            EzCachedAccount("2", "Card", "Bank", "Bank - Card", "CNY", 3, 1),
            EzCachedAccount("3", "Card", "USD Bank", "USD Bank - Card", "USD", 3, 2),
        ),
        listOf(
            EzCachedCategory("11", "Lunch", "10", "Food", CAT_TYPE_EXPENSE, 0),
            EzCachedCategory("12", "Other", "10", "Food", CAT_TYPE_EXPENSE, 1),
            EzCachedCategory("21", "Other", "20", "Income", CAT_TYPE_INCOME, 0),
            EzCachedCategory("31", "General Transfer", "30", "Transfer", CAT_TYPE_TRANSFER, 0),
            EzCachedCategory("32", "Credit repayment", "30", "Transfer", CAT_TYPE_TRANSFER, 1),
        ),
        (1..12).map { EzCachedTag(it.toString(), "Tag $it") },
    )

    @Test fun discountedTransferReusesVerifiedPrincipalAndCreditsOnlyDestination() {
        val bill = BillInfoModel(id = 8, time = 1700000000000, type = BillType.Transfer, money = 24.20,
            fee = 4.15, accountNameFrom = "Wallet", accountNameTo = "Bank - Card", cateName = "General Transfer")
        val main = mapper.buildTransactionRequest(bill, snapshot, config)
        val extra = checkNotNull(mapper.buildTransferExtra(bill, main, snapshot))
        assertEquals(2005L, main.sourceAmount)
        assertEquals(2005L, main.destinationAmount)
        assertEquals(415L, extra.sourceAmount)
        assertEquals(TX_TYPE_ADJUSTMENT, extra.type)
        assertEquals(main.destinationAccountId, extra.sourceAccountId)
        assertNotEquals(main.clientSessionId, extra.clientSessionId)
        val ticket = PendingUpload(bill.id, bill.time, "scope")
        var history = RemoteLink("scope", bill.id, "principal", planKey = uploadPlan(main, null))
        val checked = mutableListOf<String>()
        val posted = mutableListOf<EzTransactionCreateRequest>()
        fun run(order: EzTransactionCreateRequest = main) = guardedUpload(ticket, order, extra, null,
            history, null, {}, { history = it }, { id, _ -> checked.add(id) }) { posted.add(it); "bonus" }
        assertThrows(EzBookkeepingException.Conflict::class.java) { run(main.copy(sourceAmount = 2006)) }
        assertEquals("bonus", run().feeId)
        run()
        assertEquals(listOf(extra), posted)
        assertEquals(listOf("principal", "principal", "bonus"), checked)
        val removed = mutableListOf<String>()
        deleteLinkedBill(history, {}) { removed.add(it) }
        assertEquals(listOf("bonus", "principal"), removed)
        for (bad in listOf(bill.copy(fee = 25.0), bill.copy(accountNameTo = "USD Bank - Card"))) {
            assertThrows(EzBookkeepingException.MappingError::class.java) {
                mapper.buildTransactionRequest(bad, snapshot, config)
            }
        }
    }

    @Test fun metadataReplacementRefreshesIndexesEvenWithSameLabels() {
        val bill = BillInfoModel(id = 12, time = 1700000000000, type = BillType.Expend, money = 5.0,
            accountNameFrom = "Wallet", cateName = "Food - Lunch")
        val replacement = snapshot.copy(accounts = listOf(snapshot.accounts.first().copy(id = "55")),
            categories = listOf(snapshot.categories.first().copy(id = "66")))
        val old = mapper.buildTransactionRequest(bill, snapshot, config)
        val new = mapper.buildTransactionRequest(bill, replacement, config)
        assertEquals("55", new.sourceAccountId)
        assertEquals("66", new.categoryId)
        assertEquals(old, mapper.buildTransactionRequest(bill, snapshot, config))
    }

    @Test fun foregroundRecoveryCoalescesWithoutReplacingActiveWorker() {
        val signals = RetrySignals()
        assertTrue(signals.shouldExpedite(10))
        assertFalse(signals.shouldExpedite(100))
        signals.started()
        assertFalse(signals.shouldExpedite(6000))
        signals.finished()
        assertTrue(signals.shouldExpedite(6001))
    }

    @Test fun unambiguousCardOnOlderBillSavesWithoutPromptBeforeDefault() {
        val accounts = snapshot.accounts + EzCachedAccount("99", "工商银行 1234", null, "工商银行 1234", "CNY", 1, 3)
        val bill = BillInfoModel(type = BillType.Expend, money = 5.0, accountNameFrom = "工行（1234）")
        assertNull(mapper.accountIssue(bill, accounts, ""))
        assertEquals("99", mapper.buildTransactionRequest(bill, snapshot.copy(accounts = accounts), config).sourceAccountId)
    }

    @Test fun missingPaymentRequiresExplicitChoiceUnlessDefaultResolves() {
        val bill = BillInfoModel(type = BillType.Expend, money = 8.48, app = "com.tencent.mm")
        for (name in listOf("", "Removed", "Card")) {
            val issue = mapper.accountIssue(bill, snapshot.accounts, name)
            assertEquals(EzAccountIssue.PAYMENT, issue)
            val error = assertThrows(EzBookkeepingException.MappingError::class.java) {
                mapper.buildTransactionRequest(bill, snapshot, config.copy(defaultAccountName = name))
            }
            assertEquals(issue, error.accountIssue)
        }
        assertEquals("", bill.accountNameFrom)
        assertNull(mapper.accountIssue(bill, snapshot.accounts, "Wallet"))
        val selected = bill.copy(accountNameFrom = "Bank - Card")
        assertNull(mapper.accountIssue(selected, snapshot.accounts, ""))
        assertEquals("2", mapper.buildTransactionRequest(selected, snapshot, config).sourceAccountId)
    }

    @Test fun transferNeedsTwoDistinctAccountsEvenWithDefault() {
        val bill = BillInfoModel(type = BillType.Transfer, money = 20.0)
        fun check(expected: EzAccountIssue?) =
            assertEquals(expected, mapper.accountIssue(bill, snapshot.accounts, "Wallet"))
        check(EzAccountIssue.TRANSFER_FROM)
        bill.accountNameFrom = "Wallet"
        check(EzAccountIssue.TRANSFER_TO)
        bill.accountNameTo = "wallet"
        check(EzAccountIssue.SAME_ACCOUNT)
        bill.accountNameTo = "Bank - Card"
        check(null)
    }

    @Test fun checkRespectsIncomeDestinationRefundAndLocalOnlyRecords() {
        val bill = BillInfoModel(type = BillType.Income, money = 23.10)
        fun issue(b: BillInfoModel) = mapper.accountIssue(b, snapshot.accounts, "")
        assertEquals(EzAccountIssue.RECEIPT, issue(bill))
        assertNull(issue(bill.copy(accountNameTo = "Wallet")))
        assertNull(issue(bill.copy(type = BillType.IncomeRefund, extendData = "42")))
        assertNull(issue(bill.copy(groupId = 9)))
        assertNull(mapper.accountIssue(bill, emptyList(), ""))
    }

    @Test fun freeCampusCardTopUpCreatesOnlyOneTransfer() {
        val metadata = snapshot.copy(accounts = listOf(
            EzCachedAccount("1", "微信零钱", null, "微信零钱", "CNY", 1, 0),
            EzCachedAccount("2", "校园卡", null, "校园卡", "CNY", 1, 1),
        ), categories = snapshot.categories.filter { it.type == CAT_TYPE_TRANSFER })
        val bill = BillInfoModel(id = 99, type = BillType.Transfer, money = 50.0,
            accountNameFrom = "微信零钱", accountNameTo = "校园卡", shopItem = "校园卡充值")
        val main = mapper.buildTransactionRequest(bill, metadata, config)
        val fee = mapper.buildTransferFee(bill, main, metadata)
        val sent = mutableListOf<EzTransactionCreateRequest>()
        uploadLinkedBill("scope", bill.id, main, fee, null, {}) {
            sent.add(it)
            "42"
        }
        val transfer = sent.single()
        assertEquals(TX_TYPE_TRANSFER, transfer.type)
        assertEquals("1", transfer.sourceAccountId)
        assertEquals("2", transfer.destinationAccountId)
        assertEquals(5000L, transfer.sourceAmount)
        assertEquals(transfer.sourceAmount, transfer.destinationAmount)
    }

    @Test fun withdrawalSeparatesPrincipalFromFee() {
        val bill = BillInfoModel(id = 98, type = BillType.Transfer, money = 100.0, fee = -0.1,
            accountNameFrom = "Wallet", accountNameTo = "Bank - Card", shopItem = "零钱提现")
        val main = mapper.buildTransactionRequest(bill, snapshot, config)
        val metadata = snapshot.copy(categories = snapshot.categories +
            EzCachedCategory("88", "手续费", "80", "金融", CAT_TYPE_EXPENSE, 0))
        val fee = checkNotNull(mapper.buildTransferFee(bill, main, metadata))
        assertEquals(10000L, main.sourceAmount)
        assertEquals(main.sourceAmount, main.destinationAmount)
        assertEquals(10L, fee.sourceAmount)
        assertEquals("1", fee.sourceAccountId)
        assertEquals("88", fee.categoryId)
        assertEquals(TX_TYPE_EXPENSE, fee.type)
        assertNull(fee.destinationAccountId)
        assertNull(fee.destinationAmount)
        assertEquals(main.time, fee.time)
        assertEquals("autoaccounting-bill-98-fee", fee.clientSessionId)
        assertTrue(fee.comment.contains("提现手续费"))
        assertEquals("12", mapper.buildTransferFee(bill, main, snapshot)?.categoryId)
        val uncategorized = snapshot.copy(categories = listOf(
            EzCachedCategory("71", "未细分", "70", "食品餐饮", CAT_TYPE_EXPENSE, 0),
            EzCachedCategory("81", "未细分", "80", "其他", CAT_TYPE_EXPENSE, 0),
        ))
        assertEquals("81", mapper.buildTransferFee(bill, main, uncategorized)?.categoryId)
        assertNull(mapper.buildTransferFee(bill.copy(fee = 0.1), main, snapshot))
        assertNull(mapper.buildTransferFee(bill.copy(fee = 0.0), main, snapshot))
        assertNull(mapper.buildTransferFee(bill, main.copy(type = TX_TYPE_EXPENSE), snapshot))
        assertThrows(EzBookkeepingException.MappingError::class.java) {
            mapper.buildTransferFee(bill, main, snapshot.copy(categories = emptyList()))
        }
    }

    @Test fun importsOnlySelectableLeaves() {
        val account = EzAccount("1", " Cards ", "0", 3, ACCOUNT_TYPE_MULTI_SUB, "USD")
        val card = EzAccount("2", " Wallet ", "1", 3, ACCOUNT_TYPE_SINGLE, "USD")
        val leaves = mapper.flattenAccounts(listOf(
            account.copy(subAccounts = listOf(card, card.copy(id = "3", hidden = true))),
            card.copy(id = "4", parentId = "0"), account.copy(id = "5", hidden = true),
        ))
        assertEquals(listOf("Cards - Wallet", "Wallet"), leaves.map { it.displayName })
        assertEquals(AssetsType.CREDIT, mapper.toAutoAssets(leaves).first().type)
        assertTrue(mapper.toAutoAssets(leaves).first().extras.contains("\"ezbAccountId\":\"2\""))

        val child = EzCategory("11", "Lunch", "10", CAT_TYPE_EXPENSE)
        val parent = EzCategory("10", "Food", "0", CAT_TYPE_EXPENSE, subCategories =
            listOf(child, child.copy(id = "12", hidden = true), child.copy(id = "13", type = CAT_TYPE_INCOME)))
        val tree = mapOf(CAT_TYPE_EXPENSE to listOf(parent, parent.copy(id = "20", hidden = true)))
        assertEquals(listOf("11"), mapper.flattenCategories(tree).map { it.id })
        assertEquals(listOf("-1", "10"), mapper.toAutoCategories(tree, "book").map { it.remoteParentId })
        val (tags, cached) = mapper.toAutoTags(
            listOf(EzTag("1", "Travel", "a"), EzTag("2", "Hidden", "a", hidden = true)), emptyList()
        )
        assertEquals("其他", tags.single().group)
        assertEquals("1", cached.single().id)
    }

    @Test fun mapsExpenseWithHalfUpTimeSafeCommentAndTags() {
        val bill = BillInfoModel(id = 9, type = BillType.Expend, money = 1.005, time = 1_700_000_000_123,
            cateName = "Unknown", remark = "😀".repeat(300), tags = (1..12).joinToString(",") { "TAG $it" })
        val request = mapper.buildTransactionRequest(bill, snapshot, config, TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals(101L, request.sourceAmount)
        assertEquals(1_700_000_000L, request.time)
        assertEquals(480, request.utcOffset)
        assertEquals("12", request.categoryId)
        assertEquals("autoaccounting-bill-9", request.clientSessionId)
        assertEquals(10, request.tagIds!!.size)
        assertEquals(255, request.comment.codePointCount(0, request.comment.length))
        assertTrue(request.comment.endsWith("[原分类: Unknown]"))
        assertFalse(Gson().toJson(request).contains("destination"))
        assertEquals("11", mapper.buildTransactionRequest(bill.copy(cateName = " food - LUNCH "), snapshot, config).categoryId)
    }

    @Test fun mapsCrossCurrencyTransferAndConfigCategory() {
        val bill = BillInfoModel(type = BillType.Transfer, money = 12.34, accountNameFrom = "USD Bank - Card",
            accountNameTo = "Wallet", currency = CurrencyModel(code = "USD", baseCurrency = "CNY", rate = 7.1).toJson())
        val defaults = config.copy(defaultTransferCategoryId = "32")
        val request = mapper.buildTransactionRequest(bill, snapshot, defaults)
        assertEquals("32", request.categoryId)
        assertEquals(1234L, request.sourceAmount)
        assertEquals(8761L, request.destinationAmount)
        val invalidRate = bill.copy(currency = CurrencyModel(code = "USD", baseCurrency = "CNY", rate = 0.0).toJson())
        assertEquals(1234L, mapper.buildTransactionRequest(invalidRate, snapshot, defaults).destinationAmount)
    }

    @Test fun reversesRateForBaseCurrencyToOriginalCurrency() {
        val bill = BillInfoModel(type = BillType.Transfer, money = 12.34, accountNameFrom = "Wallet",
            accountNameTo = "USD Bank - Card",
            currency = CurrencyModel(code = "USD", baseCurrency = "CNY", rate = 7.1).toJson())
        val request = mapper.buildTransactionRequest(bill, snapshot, config)
        assertEquals(1234L, request.sourceAmount)
        assertEquals(174L, request.destinationAmount)
    }

    @Test fun keepsSourceAmountWhenRateIsForUnrelatedCurrencies() {
        val foreignAccounts = snapshot.copy(accounts = snapshot.accounts.map {
            when (it.id) {
                "1" -> it.copy(currency = "EUR")
                "3" -> it.copy(currency = "JPY")
                else -> it
            }
        })
        val bill = BillInfoModel(type = BillType.Transfer, money = 12.34, accountNameFrom = "Wallet",
            accountNameTo = "USD Bank - Card",
            currency = CurrencyModel(code = "USD", baseCurrency = "CNY", rate = 7.1).toJson())
        val request = mapper.buildTransactionRequest(bill, foreignAccounts, config)
        assertEquals(1234L, request.sourceAmount)
        assertEquals(request.sourceAmount, request.destinationAmount)
    }

    @Test fun listsOnlyPositiveExpensesAndMapsSelectorFields() {
        val original = EzTransactionItem("42", categoryId = "11", time = 1_700_000_000L,
            sourceAccountId = "1", sourceAmount = 1234, comment = "Original")
        val list = mapper.toBookBills(listOf(
            original, original.copy(id = "43", category = EzTransactionCategoryRef(name = " Dining ")),
            original.copy(id = "44", sourceAmount = -1234), original.copy(id = "45", type = TX_TYPE_INCOME),
            original.copy(id = " "),
        ), snapshot.categories)
        assertEquals(listOf("42", "43"), list.map { it.remoteId })
        val row = list.first()
        assertEquals(EzBookkeepingAdapter.BOOK_REMOTE_ID, row.remoteBookId)
        assertEquals(Setting.HASH_BILL, row.type)
        assertEquals(12.34, row.money, 0.0)
        assertEquals(1_700_000_000_000L, row.time)
        assertEquals("Original", row.remark)
        assertEquals(listOf("Lunch", "Dining"), list.map { it.category })
    }

    @Test fun linkedRefundReusesOriginalCategoryAndAccountWithBoundedComment() {
        val original = EzTransactionItem("42", categoryId = "11", sourceAccountId = "2", sourceAmount = 2500)
        val bill = BillInfoModel(type = BillType.IncomeRefund, money = 12.34,
            extendData = ", 42, 43", remark = "😀".repeat(255))
        val request = mapper.buildTransactionRequest(bill, snapshot, config, refundOriginal = original)
        assertEquals(TX_TYPE_EXPENSE, request.type)
        assertEquals(-1234L, request.sourceAmount)
        assertEquals("11", request.categoryId)
        assertEquals("2", request.sourceAccountId)
        assertNull(request.destinationAccountId)
        assertTrue(request.comment.endsWith("[退款原账单: #42]"))
        assertEquals(255, request.comment.codePointCount(0, request.comment.length))

        val explicitAccount = bill.copy(accountNameFrom = "Wallet", remark = "Return [退款原账单: #42]")
        val withOverride = mapper.buildTransactionRequest(explicitAccount, snapshot, config,
            refundOriginal = original.copy(categoryId = "hidden"))
        assertEquals("1", withOverride.sourceAccountId)
        assertEquals("12", withOverride.categoryId)
        assertEquals(explicitAccount.remark, withOverride.comment)
    }

    @Test fun missingOriginalDetailsFallBackButUnlinkedRefundRemainsIncome() {
        val bill = BillInfoModel(type = BillType.IncomeRefund, money = 12.34)
        val unlinked = mapper.buildTransactionRequest(bill, snapshot, config)
        assertEquals(TX_TYPE_INCOME, unlinked.type)
        assertEquals(1234L, unlinked.sourceAmount)
        assertEquals("21", unlinked.categoryId)

        val linked = mapper.buildTransactionRequest(bill.copy(extendData = "42"), snapshot, config)
        assertEquals(TX_TYPE_EXPENSE, linked.type)
        assertEquals(-1234L, linked.sourceAmount)
        assertEquals("12", linked.categoryId)
        assertEquals("1", linked.sourceAccountId)
        assertEquals("[退款原账单: #42]", linked.comment)
    }

    @Test fun mapsRepaymentsAndRejectsAmbiguousOrInvalidInputs() {
        val bill = BillInfoModel(type = BillType.ExpendRepayment, money = 12.34,
            accountNameFrom = "Wallet", accountNameTo = "bank - card")
        val request = mapper.buildTransactionRequest(bill, snapshot, config)
        assertEquals(TX_TYPE_TRANSFER, request.type)
        assertEquals("32", request.categoryId)
        assertEquals("2", request.destinationAccountId)
        assertEquals(1234L, request.destinationAmount)
        assertEquals(TX_TYPE_EXPENSE, mapper.buildTransactionRequest(bill.copy(accountNameTo = ""), snapshot, config).type)
        assertEquals("3", mapper.buildTransactionRequest(
            BillInfoModel(type = BillType.Income, money = 12.34, accountNameTo = "USD Bank - Card"), snapshot, config,
        ).sourceAccountId)
        for (invalid in listOf(bill.copy(accountNameTo = "Card"), bill.copy(accountNameTo = "Wallet"),
            bill.copy(money = Double.NaN), bill.copy(money = 0.001), bill.copy(money = Double.MAX_VALUE))) {
            assertThrows(EzBookkeepingException.MappingError::class.java) { mapper.buildTransactionRequest(invalid, snapshot, config) }
        }
    }
}
