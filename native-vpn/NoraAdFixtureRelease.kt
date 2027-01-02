package com.v2ray.ang.ui.main

import android.app.Activity

/** Release builds have no synthetic ad configuration, storage or logging. */
internal object NoraAdFixture {
    fun enabled(@Suppress("UNUSED_PARAMETER") activity: Activity?): Boolean = false
    fun pending() = Unit
    fun released(@Suppress("UNUSED_PARAMETER") activity: Activity?) = Unit
}
