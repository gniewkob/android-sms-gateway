// Modified by the gniewkob/android-sms-gateway fork (2026): colours for the Dispatching and
// Unknown states.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.ui.styles

import android.graphics.Color

val me.capcom.smsgateway.domain.ProcessingState.color: Int
    get() = when (this) {
        me.capcom.smsgateway.domain.ProcessingState.Pending -> Color.parseColor("#FFBB86FC")
        me.capcom.smsgateway.domain.ProcessingState.Cancelled -> Color.parseColor("#FF9E9E9E")
        me.capcom.smsgateway.domain.ProcessingState.Processed -> Color.parseColor("#FF6200EE")
        me.capcom.smsgateway.domain.ProcessingState.Sent -> Color.parseColor("#FF3700B3")
        me.capcom.smsgateway.domain.ProcessingState.Delivered -> Color.parseColor("#FF03DAC5")
        me.capcom.smsgateway.domain.ProcessingState.Failed -> Color.parseColor("#FF018786")
        // Fork: Dispatching shown like Processed; Unknown in amber so it stands out.
        me.capcom.smsgateway.domain.ProcessingState.Dispatching -> Color.parseColor("#FF6200EE")
        me.capcom.smsgateway.domain.ProcessingState.Unknown -> Color.parseColor("#FFFFA000")
    }