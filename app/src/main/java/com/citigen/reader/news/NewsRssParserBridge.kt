package com.citigen.reader.news

import com.prof18.rssparser.model.RssChannel
import kotlinx.coroutines.CancellationException

/**
 * Local-only entry point for RSS Parser.
 *
 * CITIGEN feeds are fetched with its existing bounded OkHttp bridge. This
 * wrapper intentionally never uses RSS Parser's own HTTP fetcher, so the app
 * keeps one networking stack and one set of timeouts/caches.
 */
internal object NewsRssParserBridge {
    private val parser = NewsRssParserBridgeJvm.createLocalParser()

    suspend fun parse(xml: String): RssChannel? = try {
        parser.parse(xml)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }
}
