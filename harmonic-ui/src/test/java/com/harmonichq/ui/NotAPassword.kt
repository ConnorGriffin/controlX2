package com.harmonichq.ui

import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import org.junit.Assert.assertTrue

/**
 * Every field on screen is one autofill leaves alone: Android is told it holds no autofillable
 * data, so no password manager offers to fill it or to save what was typed. Only the Dexcom and
 * Tandem Source sign-in fields are autofillable.
 */
fun ComposeTestRule.assertNoAutofillFields() {
    val fields = onAllNodes(hasSetTextAction())
    assertTrue("a field is on screen", fields.fetchSemanticsNodes().isNotEmpty())
    fields.assertAll(notAutofilled)
}

/** A field autofill leaves alone. */
val notAutofilled = SemanticsMatcher.expectValue(SemanticsProperties.ContentDataType, ContentDataType.None)
