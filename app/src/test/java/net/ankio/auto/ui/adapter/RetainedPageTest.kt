package net.ankio.auto.ui.adapter

import org.ezbook.server.constant.DataType
import org.ezbook.server.db.model.AppDataModel
import org.ezbook.server.db.model.RuleModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetainedPageTest {
    @Test fun equivalentApiResponsesCanKeepTheBoundObjects() {
        assertTrue(AppDataModel().sameRecordAs(AppDataModel()))
        assertTrue(rule().sameRuleAs(rule()))
    }

    @Test fun dataRefreshDoesNotHideChangesToRawTextImagesOrActions() {
        val edits = listOf<AppDataModel.() -> Unit>(
            { id++ }, { time++ }, { type = DataType.OCR }, { app = "fixture" },
            { data = "entry" }, { image = "synthetic" }, { match = true },
            { rule = "rule" }, { version = "v1" }, { issue++ }
        )
        for (edit in edits) {
            assertFalse(AppDataModel().sameRecordAs(AppDataModel().apply(edit)))
        }
    }

    @Test fun ruleRefreshIncludesSwitchesAndEditorFieldsEvenWhenTimestampIsUnchanged() {
        val edits = listOf<RuleModel.() -> Unit>(
            { id++ }, { updateAt++ }, { enabled = !enabled }, { autoRecord = !autoRecord },
            { app = "fixture" }, { type = "OCR" }, { name = "new" }, { systemRuleName = "renamed" },
            { creator = "user" }, { struct = "{}" }, { js = "true" }
        )
        for (edit in edits) {
            assertFalse(rule().sameRuleAs(rule().apply(edit)))
        }
    }

    private fun rule() = RuleModel().apply { updateAt = 1L }
}
