package com.harmonichq.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.semantics

/**
 * A field autofill leaves alone: Android is told it holds no autofillable data, so no password
 * manager offers to fill it or to save what was typed. Every Harmonic field but the sign-in ones.
 */
fun Modifier.noAutofill(): Modifier = semantics { contentDataType = ContentDataType.None }
