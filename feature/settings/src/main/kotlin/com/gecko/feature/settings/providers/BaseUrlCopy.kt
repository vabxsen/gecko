package com.gecko.feature.settings.providers

import com.gecko.core.common.net.BaseUrlProblem

/** Shown under a custom base URL field that can't be saved. */
internal fun BaseUrlProblem.message(): String = when (this) {
    BaseUrlProblem.NotAUrl -> "Enter a full address, like https://api.example.com/v1."
    BaseUrlProblem.InsecureRemoteHost -> "Use https:// for this address. Plain http:// only works for " +
        "servers on your own network, so your key is never sent unencrypted."
}
