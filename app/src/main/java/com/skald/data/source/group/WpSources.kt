/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source.group

import com.skald.data.source.OnlineSource
import com.skald.data.source.html.LIGHTNOVELWP_SITES
import com.skald.data.source.html.LightnovelwpSource
import com.skald.data.source.html.NOVELFIRE_SITES
import com.skald.data.source.html.NovelfireSource
import com.skald.data.source.html.READNOVELFULL_SITES
import com.skald.data.source.html.READWN_SITES
import com.skald.data.source.html.ReadnovelfullSource
import com.skald.data.source.html.ReadwnSource

/**
 * WordPress-flavoured template families ported from lnreader-plugins:
 * lightnovelwp, readwn, readnovelfull and novelfire. Each generated site table
 * is mapped through its one template class, exactly like `MADARA_SITES`.
 */
val WP_SOURCES: List<OnlineSource> = buildList {
    LIGHTNOVELWP_SITES.mapTo(this, ::LightnovelwpSource)
    READWN_SITES.mapTo(this, ::ReadwnSource)
    READNOVELFULL_SITES.mapTo(this, ::ReadnovelfullSource)
    NOVELFIRE_SITES.mapTo(this, ::NovelfireSource)
}
