package net.ankio.auto.adapter.ezbookkeeping

import org.junit.Assert.*
import org.junit.Test

class EzBookkeepingBillLinkStoreTest {
    @Test fun splitRetryResumesAfterRestartAndProtectsAgainstEdits() {
        var links = BillLinks()
        val main = EzTransactionCreateRequest(4, "4", 123L, 480, "1", 10000, "2", 10000,
            comment = "", clientSessionId = "main")
        val fee = main.copy(type = 3, sourceAmount = 10, destinationAccountId = null,
            destinationAmount = null, clientSessionId = "fee")
        val attempts = mutableListOf<String>()
        fun upload(part: EzTransactionCreateRequest?) = uploadLinkedBill(
            "a", 1, main, part, links.find("a", 1), links::put,
        ) {
            attempts.add(it.clientSessionId)
            if (attempts.size == 2) throw EzBookkeepingException.NetworkError()
            it.clientSessionId
        }
        assertThrows(EzBookkeepingException.NetworkError::class.java) { upload(fee) }
        links = BillLinks(links.toJson())
        assertThrows(EzBookkeepingException.MappingError::class.java) { upload(fee.copy(sourceAmount = 11)) }
        assertThrows(EzBookkeepingException.MappingError::class.java) { upload(null) }
        upload(fee)
        links = BillLinks(links.toJson())
        assertEquals("fee", upload(fee).feeId)
        assertEquals(listOf("main", "fee", "fee"), attempts)
        assertNull(links.find("b", 1))
    }

    @Test fun partialDeleteRetriesOnlyRemainingTransaction() {
        val links = BillLinks("""[{"scope":"a","billId":1,"remoteId":"old"}]""")
        assertEquals("old", links.find("a", 1)?.remoteId)
        links.put(RemoteLink("a", 2, "main", "fee"))
        val deleted = mutableListOf<String>()
        fun remove() = deleteLinkedBill(checkNotNull(links.find("a", 2)), links::put) {
            deleted.add(it)
            deleted.size != 2
        }
        assertThrows(EzBookkeepingException.ApiError::class.java) { remove() }
        remove()
        assertEquals(listOf("fee", "main", "main"), deleted)
    }

    @Test fun roundTripAndCleanup() {
        val links = BillLinks("invalid")
        links.put("a", 1, "42")
        links.put("a", 2, "43")
        val restored = BillLinks(links.toJson())
        assertEquals("42", restored.get("a", 1))
        restored.remove("a", 1)
        assertNull(restored.get("a", 1))
        assertEquals("43", restored.get("a", 2))
        restored.clear()
        assertNull(restored.get("a", 2))
    }

    @Test fun otherCredentialsCannotReadOrRemoveLink() {
        val config = EzBookkeepingConfig("https://example.org", "private-token")
        val scope = EzBookkeepingMetadataStore.identity(config)
        val other = EzBookkeepingMetadataStore.identity(config.copy(apiToken = "other"))
        val links = BillLinks()
        links.put(scope, 7, "remote")
        assertFalse(links.toJson().contains(config.apiToken))
        assertNull(links.get(other, 7))
        links.remove(other, 7)
        assertEquals("remote", links.get(scope, 7))
    }

    @Test fun incrementalJsonMatchesFullSerializationAcrossEditsAndEvictions() {
        val gson = com.google.gson.Gson()
        val links = BillLinks()
        val expected = linkedMapOf<Long, RemoteLink>()
        fun checkSnapshot() = assertEquals(gson.toJson(expected.values), links.toJson())
        fun add(link: RemoteLink) {
            expected.remove(link.billId)
            expected[link.billId] = link
            if (expected.size > 2000) expected.remove(expected.keys.first())
            links.put(link)
        }
        checkSnapshot()
        val special = RemoteLink("a", 1, "emoji😀,]\\\"<&\n", planKey = "x:y")
        add(special)
        checkSnapshot()
        add(special.copy(feeId = "fee"))
        checkSnapshot()
        val restored = BillLinks(gson.newBuilder().setPrettyPrinting().create().toJson(expected.values))
        restored.put("a", 2, "2")
        assertEquals(gson.toJson(listOf(special.copy(feeId = "fee"), RemoteLink("a", 2, "2"))), restored.toJson())
        for (id in 2L..2002L) {
            add(RemoteLink("a", id, "$id"))
            if (id >= 2000) checkSnapshot()
        }
        add(RemoteLink("b", 3, "changed"))
        checkSnapshot()
        links.remove("b", 3)
        expected.remove(3L)
        add(RemoteLink("a", 2003, "new"))
        checkSnapshot()
        links.clear()
        expected.clear()
        checkSnapshot()
    }

    @Test fun evictsOldestAfterTwoThousand() {
        val links = BillLinks()
        for (id in 1L..2001L) links.put("a", id, id.toString())
        val restored = BillLinks(links.toJson())
        assertNull(restored.get("a", 1))
        assertEquals("2", restored.get("a", 2))
        assertEquals("2001", restored.get("a", 2001))
    }
}
