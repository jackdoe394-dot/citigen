package com.citigen.reader.news;

import com.prof18.rssparser.RssParser;
import com.prof18.rssparser.internal.AndroidXmlParser;
import com.prof18.rssparser.internal.ParserInput;
import com.prof18.rssparser.internal.XmlFetcher;

import kotlin.coroutines.Continuation;
import kotlinx.coroutines.Dispatchers;

import java.nio.charset.StandardCharsets;

/**
 * Java factory for RSS Parser's local XML parser.
 *
 * RSS Parser marks these constructors internal to Kotlin. Java sees their
 * public bytecode, so this keeps CITIGEN on its own OkHttp fetch path instead
 * of pulling in RSS Parser's OkHttp 5 network variant.
 */
public final class NewsRssParserBridgeJvm {
    private NewsRssParserBridgeJvm() {
    }

    public static RssParser createLocalParser() {
        return new RssParser(new LocalOnlyFetcher(), new AndroidXmlParser(
                StandardCharsets.UTF_8,
                Dispatchers.getDefault()
        ));
    }

    private static final class LocalOnlyFetcher implements XmlFetcher {
        @Override
        public Object fetchXml(String url, Continuation<? super ParserInput> continuation) {
            throw new UnsupportedOperationException("RSS Parser is used for local XML parsing only");
        }

        @Override
        public Object fetchXmlAsString(String url, Continuation<? super String> continuation) {
            throw new UnsupportedOperationException("RSS Parser is used for local XML parsing only");
        }
    }
}
