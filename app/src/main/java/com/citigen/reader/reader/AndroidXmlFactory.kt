package com.citigen.reader.reader

import javax.xml.parsers.DocumentBuilderFactory

/**
 * Android-safe XML factory.
 *
 * Some transitive jars ship `META-INF/services/javax.xml.parsers.DocumentBuilderFactory`
 * pointing at desktop Xerces. When that entry survives packaging, the first
 * `newInstance()` throws `FactoryConfigurationError` on the phone (this crashed
 * EPUB import right after a download). The service files are excluded at build
 * time; this helper also clears the property and falls back to the platform
 * implementation so a stray entry can never break parsing again.
 */
object AndroidXmlFactory {
    fun newDocumentBuilderFactory(): DocumentBuilderFactory {
        System.clearProperty("javax.xml.parsers.DocumentBuilderFactory")
        return runCatching { DocumentBuilderFactory.newInstance() }.getOrElse {
            Class.forName("org.apache.harmony.xml.parsers.DocumentBuilderFactoryImpl")
                .getDeclaredConstructor()
                .newInstance() as DocumentBuilderFactory
        }
    }
}
