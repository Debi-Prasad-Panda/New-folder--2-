package com.luminatv.app.data.adapter

import com.luminatv.app.core.model.SourceMode
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IptvAdapterFactory @Inject constructor(
    private val restJsonAdapter: RestJsonAdapter,
    private val m3uAdapter: M3uAdapter,
    private val xtreamAdapter: XtreamAdapter
) {
    fun get(sourceMode: SourceMode): IptvSourceAdapter {
        return when (sourceMode) {
            SourceMode.REST_JSON -> restJsonAdapter
            SourceMode.M3U_XMLTV -> m3uAdapter
            SourceMode.XTREAM_CODES -> xtreamAdapter
        }
    }
}
