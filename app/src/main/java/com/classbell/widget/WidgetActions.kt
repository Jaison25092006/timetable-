package com.classbell.widget

import androidx.compose.runtime.Composable
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import com.classbell.MainActivity

/** Tapping the widget opens the app, which lands on its Home tab. */
@Composable
internal fun openHomeAction(): Action = actionStartActivity<MainActivity>()
