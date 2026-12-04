package com.luminatv.app.data.classifier

import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.ResolvedLanguageResult

interface LanguageResolver {
    fun resolve(
        raw: RawChannel,
        manualOverride: Set<LanguageCode>? = null
    ): ResolvedLanguageResult
}
