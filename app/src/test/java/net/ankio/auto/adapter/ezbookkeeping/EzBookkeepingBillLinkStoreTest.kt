package net.ankio.auto.adapter.ezbookkeeping

import org.junit.Assert.*
import org.junit.Test

class EzBookkeepingBillLinkStoreTest {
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

    @Test fun evictsOldestAfterTwoThousand() {
        val links = BillLinks()
        for (id in 1L..2001L) links.put("a", id, id.toString())
        val restored = BillLinks(links.toJson())
        assertNull(restored.get("a", 1))
        assertEquals("2", restored.get("a", 2))
        assertEquals("2001", restored.get("a", 2001))
    }
}
