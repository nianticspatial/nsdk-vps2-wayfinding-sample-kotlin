// Copyright 2026 Niantic Spatial.

package com.nianticspatial.nsdk.vps2e2e

import com.nianticspatial.nsdk.NsdkFrame

fun interface OnFrameUpdateListener {
    fun onFrameUpdate(frame: NsdkFrame)
}
